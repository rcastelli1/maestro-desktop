package br.com.agenteslocal.calendar;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.CalendarEvent;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.Gson;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;

public final class CalendarCheck {
    public static void main(String[] args) throws Exception {
        CalendarRemoteService.CalendarInfo google = new CalendarRemoteService.CalendarInfo("google", "primary", "Pessoal", "#4285f4");
        CalendarEvent googleEvent = CalendarRemoteService.googleEvent(JsonParser.parseString("""
                {"id":"1","summary":"Reunião","start":{"date":"2026-11-19"},
                 "end":{"date":"2026-11-20"},"hangoutLink":"https://meet.google.com/abc",
                 "htmlLink":"https://calendar.google.com/event/test",
                 "conferenceData":{"entryPoints":[{"entryPointType":"phone","label":"+55 11 1234-5678","pin":"123"}]},
                 "organizer":{"displayName":"Ana","email":"ana@example.com"},
                 "attendees":[{"displayName":"Ana","email":"ana@example.com","responseStatus":"accepted"}]}
                """).getAsJsonObject(), google);
        check(googleEvent != null && googleEvent.allDay && googleEvent.attendees.size() == 1,
                "Evento Google não preservou participantes ou dia inteiro.");
        check(googleEvent.attendees.getFirst().organizer && googleEvent.dialIn.contains("PIN 123")
                && googleEvent.eventUrl.startsWith("https://calendar.google.com/"),
                "Evento Google perdeu organizador, telefone ou link original.");
        check(CalendarWorkspaceView.occurs(googleEvent, LocalDate.of(2026, 11, 19))
                && !CalendarWorkspaceView.occurs(googleEvent, LocalDate.of(2026, 11, 20)),
                "O fim exclusivo do evento Google foi interpretado incorretamente.");
        CalendarRemoteService.CalendarInfo corporate = new CalendarRemoteService.CalendarInfo(
                "google", "corporate-calendar", "Trabalho", "#123456", "google:trabalho@example.com", true);
        CalendarEvent corporateEvent = CalendarRemoteService.googleEvent(JsonParser.parseString("""
                {"id":"1","summary":"Reunião corporativa","start":{"date":"2026-11-19"},
                 "end":{"date":"2026-11-20"}}
                """).getAsJsonObject(), corporate);
        check(corporateEvent != null && corporateEvent.id.startsWith("google:trabalho@example.com:corporate-calendar:"),
                "Eventos de contas diferentes não foram separados.");
        check(CalendarRemoteService.remoteEventId(corporate, corporateEvent).equals("1"),
                "A edição remota não encontrou o ID original do evento Google.");
        try {
            CalendarRemoteService.remoteEventId(corporate, googleEvent);
            throw new AssertionError("Um evento de outra conta foi aceito para edição remota.");
        } catch (java.io.IOException expected) { }
        CalendarEvent draft = new CalendarEvent();
        draft.title = "Planejamento";
        draft.description = "Equipe";
        draft.location = "Sala 1";
        draft.start = "2026-11-19T10:00:00Z";
        draft.end = "2026-11-19T11:00:00Z";
        var guest = new WorkspaceData.CalendarAttendee();
        guest.email = "ana@example.com";
        draft.attendees.add(guest);
        var payload = CalendarRemoteService.googleEventBody(draft);
        check(payload.getAsJsonObject("start").get("dateTime").getAsString().equals(draft.start)
                && payload.getAsJsonArray("attendees").get(0).getAsJsonObject().get("email").getAsString().equals(guest.email),
                "A criação remota perdeu data ou participante.");

        CalendarRemoteService.CalendarInfo microsoft = new CalendarRemoteService.CalendarInfo("microsoft", "cal", "Trabalho", "");
        CalendarEvent meeting = CalendarRemoteService.microsoftEvent(JsonParser.parseString("""
                {"id":"2","subject":"Daily","start":{"dateTime":"2026-11-19T10:00:00"},
                 "end":{"dateTime":"2026-11-19T10:15:00"},"isAllDay":false,
                 "body":{"content":"<p><b>Planejamento</b> da equipe</p>"},
                 "onlineMeeting":{"joinUrl":"https://teams.microsoft.com/l/meetup-join/test"},
                 "webLink":"https://outlook.office.com/calendar/item/test",
                 "organizer":{"emailAddress":{"name":"Rafa","address":"rafa@example.com"}},
                 "attendees":[{"emailAddress":{"name":"Ana","address":"ana@example.com"},
                               "status":{"response":"accepted"}}]}
                """).getAsJsonObject(), microsoft);
        check(meeting != null && meeting.attendees.size() == 2 && meeting.description.contains("Planejamento da equipe")
                && meeting.meetingUrl.startsWith("https://teams.microsoft.com/")
                && meeting.eventUrl.startsWith("https://outlook.office.com/"),
                "Evento Microsoft perdeu descrição, reunião ou participantes.");

        WorkspaceData data = new WorkspaceData();
        Project project = new Project();
        project.normalize();
        project.calendarEvents.add(googleEvent);
        project.googleCalendarEnabled = true;
        data.projects.add(project);
        WorkspaceData saved = new Gson().fromJson(new Gson().toJson(data), WorkspaceData.class);
        saved.normalize();
        check(saved.projects.getFirst().calendarEvents.size() == 1 && saved.projects.getFirst().googleCalendarEnabled,
                "Agenda e vínculo do projeto não persistiram.");

        Path home = Path.of(System.getenv("AGENTES_LOCAL_HOME"));
        CalendarAccountStore store = new CalendarAccountStore(home);
        store.put(new CalendarAccountStore.Account("google", "client-test", "refresh-test"));
        check(!Files.readString(home.resolve("calendar-accounts.dpapi")).contains("refresh-test"),
                "A sessão OAuth foi gravada sem proteção.");
        check(new CalendarAccountStore(home).get("google").refreshToken().equals("refresh-test"),
                "Não foi possível reabrir a sessão protegida.");
        store.put("google:pessoal@example.com", new CalendarAccountStore.Account(
                "google", "personal-client", "personal-refresh", "pessoal@example.com", true));
        store.put("google:trabalho@example.com", new CalendarAccountStore.Account(
                "google", "work-client", "work-refresh", "trabalho@example.com", true));
        CalendarRemoteService service = new CalendarRemoteService(new CalendarAccountStore(home));
        check(service.accountRefs("google").size() == 3 && service.accountRefs("google").stream()
                .filter(CalendarRemoteService.AccountRef::canWrite).count() == 2,
                "As duas contas Google e a conexão antiga não coexistiram.");
        service.disconnect("google:pessoal@example.com");
        check(service.accountRefs("google").size() == 2 && store.get("google:trabalho@example.com") != null,
                "Desconectar uma conta removeu a outra.");
        store.remove("google");
        check(new CalendarAccountStore(home).get("google") == null, "A desconexão manteve a sessão.");
        check(CalendarOAuthService.parseQuery("code=a%2Bb&state=x").get("code").equals("a+b"),
                "O callback OAuth não decodificou os parâmetros.");
        check(CalendarOAuthService.tokenError("google", 400,
                "{\"error\":\"invalid_request\",\"error_description\":\"client_secret is missing.\"}")
                .contains("Segredo do cliente"), "O erro do Google não explicou a credencial ausente.");
        check(!CalendarOAuthService.tokenError("google", 400,
                "{\"error\":\"invalid_grant\",\"error_description\":\"sensitive-token-value\"}")
                .contains("sensitive-token-value"), "O erro OAuth expôs conteúdo retornado pelo provedor.");
        String linkedDescription = "Reunião (https://meet.google.com/abc), detalhes em https://example.com/a_(b).";
        var linkedParts = CalendarLinkText.parse(linkedDescription);
        check(linkedParts.stream().filter(CalendarLinkText.Part::link).count() == 2
                        && linkedParts.stream().map(CalendarLinkText.Part::value).reduce("", String::concat)
                        .equals(linkedDescription)
                        && linkedParts.stream().anyMatch(part -> part.link()
                        && part.value().equals("https://example.com/a_(b)")),
                "Os links da descrição perderam pontuação ou texto.");
        check(CalendarLinkText.isWebLink("http://localhost:8080/status")
                        && !CalendarLinkText.isWebLink("file:///C:/secret")
                        && !CalendarLinkText.isWebLink("javascript:alert(1)"),
                "A Agenda aceitou um protocolo não permitido como link de navegador.");
        System.out.println("CalendarCheck: OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
