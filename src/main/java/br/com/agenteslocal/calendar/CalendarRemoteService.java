package br.com.agenteslocal.calendar;

import br.com.agenteslocal.board.RichTextContent;
import br.com.agenteslocal.model.WorkspaceData.CalendarAttendee;
import br.com.agenteslocal.model.WorkspaceData.CalendarEvent;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Google Calendar accounts and read-only Microsoft Graph calendar adapter. */
public final class CalendarRemoteService {
    public record CalendarInfo(String provider, String id, String name, String color,
                               String accountKey, boolean writable) {
        public CalendarInfo(String provider, String id, String name, String color) {
            this(provider, id, name, color, provider, false);
        }
    }
    public record AccountRef(String key, String provider, String label, boolean canWrite) { }
    public record Snapshot(List<CalendarInfo> calendars, List<CalendarEvent> events) { }

    private final CalendarAccountStore accounts;
    private final CalendarOAuthService oauth = new CalendarOAuthService();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build();
    private final Map<String, CalendarOAuthService.Token> tokens = new java.util.concurrent.ConcurrentHashMap<>();

    public CalendarRemoteService(CalendarAccountStore accounts) { this.accounts = accounts; }

    public boolean connected(String provider) { return !accountRefs(provider).isEmpty(); }

    public List<AccountRef> accountRefs(String provider) {
        return accounts.entries().entrySet().stream()
                .filter(entry -> entry.getValue().provider().equals(provider))
                .map(entry -> new AccountRef(entry.getKey(), provider,
                        entry.getValue().accountId() == null || entry.getValue().accountId().isBlank()
                                ? "Conta anterior (reconecte para criar eventos)" : entry.getValue().accountId(),
                        entry.getValue().canWrite()))
                .sorted(java.util.Comparator.comparing(AccountRef::label)).toList();
    }

    public String connect(String provider, String clientId) throws Exception {
        return connect(provider, clientId, "");
    }

    public String connect(String provider, String clientId, String clientSecret) throws Exception {
        CalendarOAuthService.Token token = oauth.connect(provider, clientId, clientSecret);
        if (token.refreshToken().isBlank()) throw new IOException("A conta não concedeu acesso permanente. Tente conectar novamente.");
        String accountId = provider.equals("google") ? googleAccountId(token.accessToken()) : "";
        String key = provider.equals("google") ? "google:" + accountId.toLowerCase(java.util.Locale.ROOT) : provider;
        accounts.put(key, new CalendarAccountStore.Account(provider, clientId, token.refreshToken(), accountId,
                provider.equals("google"), clientSecret == null ? "" : clientSecret.strip()));
        tokens.put(key, token);
        if (provider.equals("google")) removeLegacyDuplicate(accountId);
        return key;
    }

    private void removeLegacyDuplicate(String accountId) {
        if (accounts.get("google") == null) return;
        try {
            String legacyAccountId = googleAccountId(accessToken("google"));
            if (legacyAccountId.equalsIgnoreCase(accountId)) {
                accounts.remove("google");
                tokens.remove("google");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            // Preserve the old connection if its account cannot be identified.
        }
    }

    private String googleAccountId(String access) throws IOException, InterruptedException {
        String id = string(get("https://www.googleapis.com/calendar/v3/users/me/calendarList/primary", access, "google"), "id");
        if (id.isBlank()) throw new IOException("O Google não informou qual conta foi conectada.");
        return id;
    }

    public void disconnect(String key) throws IOException {
        accounts.remove(key);
        tokens.remove(key);
    }

    public Snapshot load(String key, LocalDate firstDay, LocalDate afterLastDay) throws IOException, InterruptedException {
        CalendarAccountStore.Account account = accounts.get(key);
        if (account == null) throw new IOException("Conecte a conta primeiro.");
        String access = accessToken(key);
        return account.provider().equals("google") ? google(key, access, firstDay, afterLastDay)
                : microsoft(access, firstDay, afterLastDay);
    }

    private synchronized String accessToken(String key) throws IOException, InterruptedException {
        CalendarAccountStore.Account account = accounts.get(key);
        if (account == null) throw new IOException("Conecte a conta primeiro.");
        CalendarOAuthService.Token token = tokens.get(key);
        if (token == null || Instant.now().isAfter(token.expiresAt())) {
            token = oauth.refresh(account.provider(), account.clientId(), account.clientSecret(), account.refreshToken());
            if (!token.refreshToken().equals(account.refreshToken()))
                accounts.put(key, new CalendarAccountStore.Account(account.provider(), account.clientId(),
                        token.refreshToken(), account.accountId(), account.canWrite(), account.clientSecret()));
            tokens.put(key, token);
        }
        return token.accessToken();
    }

    private Snapshot google(String key, String access, LocalDate from, LocalDate to) throws IOException, InterruptedException {
        List<CalendarInfo> calendars = new ArrayList<>();
        String page = "";
        for (int index = 0; index < 4; index++) {
            String url = "https://www.googleapis.com/calendar/v3/users/me/calendarList?maxResults=100"
                    + (page.isBlank() ? "" : "&pageToken=" + enc(page));
            JsonObject data = get(url, access, "google");
            for (JsonElement item : array(data, "items")) {
                JsonObject entry = item.getAsJsonObject();
                String id = string(entry, "id");
                if (!id.isBlank()) calendars.add(new CalendarInfo("google", id,
                        string(entry, "summary"), string(entry, "backgroundColor"), key,
                        "owner".equals(string(entry, "accessRole")) || "writer".equals(string(entry, "accessRole"))
                                || "writerWithoutPrivateAccess".equals(string(entry, "accessRole"))));
            }
            page = string(data, "nextPageToken");
            if (page.isBlank()) break;
        }
        List<CalendarEvent> events = new ArrayList<>();
        for (CalendarInfo calendar : calendars) {
            page = "";
            for (int index = 0; index < 8; index++) {
                String url = "https://www.googleapis.com/calendar/v3/calendars/" + enc(calendar.id())
                        + "/events?singleEvents=true&orderBy=startTime&maxResults=250&timeMin="
                        + enc(from.atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
                        + "&timeMax=" + enc(to.atStartOfDay(ZoneId.systemDefault()).toInstant().toString())
                        + (page.isBlank() ? "" : "&pageToken=" + enc(page));
                JsonObject data = get(url, access, "google");
                for (JsonElement item : array(data, "items")) {
                    CalendarEvent event = googleEvent(item.getAsJsonObject(), calendar);
                    if (event != null) {
                        CalendarAccountStore.Account account = accounts.get(key);
                        if (account != null && account.accountId() != null && !account.accountId().isBlank())
                            event.calendarName = calendar.name() + " · " + account.accountId();
                        events.add(event);
                    }
                }
                page = string(data, "nextPageToken");
                if (page.isBlank()) break;
            }
        }
        return new Snapshot(calendars, events);
    }

    private Snapshot microsoft(String access, LocalDate from, LocalDate to) throws IOException, InterruptedException {
        List<CalendarInfo> calendars = new ArrayList<>();
        String url = "https://graph.microsoft.com/v1.0/me/calendars?$top=100";
        for (int index = 0; index < 4 && !url.isBlank(); index++) {
            JsonObject data = get(url, access, "microsoft");
            for (JsonElement item : array(data, "value")) {
                JsonObject entry = item.getAsJsonObject();
                String id = string(entry, "id");
                if (!id.isBlank()) calendars.add(new CalendarInfo("microsoft", id,
                        string(entry, "name"), string(entry, "hexColor")));
            }
            url = string(data, "@odata.nextLink");
        }
        List<CalendarEvent> events = new ArrayList<>();
        String start = from.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime().toString();
        String end = to.atStartOfDay(ZoneId.systemDefault()).toOffsetDateTime().toString();
        for (CalendarInfo calendar : calendars) {
            url = "https://graph.microsoft.com/v1.0/me/calendars/" + enc(calendar.id())
                    + "/calendarView?startDateTime=" + enc(start) + "&endDateTime=" + enc(end) + "&$top=250";
            for (int index = 0; index < 8 && !url.isBlank(); index++) {
                JsonObject data = get(url, access, "microsoft");
                for (JsonElement item : array(data, "value")) {
                    CalendarEvent event = microsoftEvent(item.getAsJsonObject(), calendar);
                    if (event != null) events.add(event);
                }
                url = string(data, "@odata.nextLink");
            }
        }
        return new Snapshot(calendars, events);
    }

    private JsonObject get(String url, String access, String provider) throws IOException, InterruptedException {
        if (provider.equals("google") && !url.startsWith("https://www.googleapis.com/calendar/v3/"))
            throw new IOException("Endereço de agenda Google inválido.");
        if (provider.equals("microsoft") && !url.startsWith("https://graph.microsoft.com/v1.0/"))
            throw new IOException("Endereço de agenda Microsoft inválido.");
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(25))
                .header("Authorization", "Bearer " + access)
                .header("Accept", "application/json")
                .header("Prefer", "outlook.timezone=\"UTC\"")
                .GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("A agenda " + provider + " respondeu com HTTP " + response.statusCode()
                    + ". Se a permissão expirou, desconecte e conecte a conta novamente.");
        return JsonParser.parseString(response.body()).getAsJsonObject();
    }

    public void createGoogleEvent(CalendarInfo calendar, CalendarEvent event) throws IOException, InterruptedException {
        ensureWritableGoogle(calendar);
        String access = accessToken(calendar.accountKey());
        String url = "https://www.googleapis.com/calendar/v3/calendars/" + enc(calendar.id())
                + "/events?sendUpdates=" + (event.attendees.isEmpty() ? "none" : "all");
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + access)
                .header("Content-Type", "application/json; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(googleEventBody(event).toString())).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200 && response.statusCode() != 201)
            throw new IOException("O Google recusou o evento em " + calendar.name() + " (HTTP " + response.statusCode() + ").");
    }

    public void updateGoogleEvent(CalendarInfo calendar, CalendarEvent original, CalendarEvent changes)
            throws IOException, InterruptedException {
        ensureWritableGoogle(calendar);
        String url = googleEventUrl(calendar, original) + "?sendUpdates=all";
        JsonObject body = googleEventBody(changes);
        if (changes.attendees.isEmpty()) body.add("attendees", new JsonArray());
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + accessToken(calendar.accountKey()))
                .header("Content-Type", "application/json; charset=utf-8")
                .method("PATCH", HttpRequest.BodyPublishers.ofString(body.toString())).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException("O Google não permitiu editar o evento em " + calendar.name()
                    + " (HTTP " + response.statusCode() + ").");
    }

    public void deleteGoogleEvent(CalendarInfo calendar, CalendarEvent event)
            throws IOException, InterruptedException {
        ensureWritableGoogle(calendar);
        String url = googleEventUrl(calendar, event) + "?sendUpdates=all";
        HttpRequest request = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + accessToken(calendar.accountKey()))
                .DELETE().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 204 && response.statusCode() != 200)
            throw new IOException("O Google não permitiu remover o evento de " + calendar.name()
                    + " (HTTP " + response.statusCode() + ").");
    }

    private void ensureWritableGoogle(CalendarInfo calendar) throws IOException {
        CalendarAccountStore.Account account = accounts.get(calendar.accountKey());
        if (!"google".equals(calendar.provider()) || account == null || !account.canWrite() || !calendar.writable())
            throw new IOException("Esta agenda não permite alterar eventos. Reconecte a conta ou escolha outra agenda.");
    }

    private static String googleEventUrl(CalendarInfo calendar, CalendarEvent event) throws IOException {
        return "https://www.googleapis.com/calendar/v3/calendars/" + enc(calendar.id())
                + "/events/" + enc(remoteEventId(calendar, event));
    }

    static String remoteEventId(CalendarInfo calendar, CalendarEvent event) throws IOException {
        String prefix = calendar.accountKey() + ":" + calendar.id() + ":";
        if (!"google".equals(event.provider) || !event.id.startsWith(prefix)
                || event.id.length() == prefix.length())
            throw new IOException("O evento não pertence à agenda Google selecionada.");
        return event.id.substring(prefix.length());
    }

    static JsonObject googleEventBody(CalendarEvent event) {
        JsonObject body = new JsonObject();
        body.addProperty("summary", event.title);
        body.addProperty("description", event.description);
        body.addProperty("location", event.location);
        JsonObject start = new JsonObject();
        JsonObject end = new JsonObject();
        String property = event.allDay ? "date" : "dateTime";
        start.addProperty(property, event.start);
        end.addProperty(property, event.end);
        body.add("start", start);
        body.add("end", end);
        if (!event.attendees.isEmpty()) {
            JsonArray guests = new JsonArray();
            for (CalendarAttendee person : event.attendees) {
                if (person.email == null || person.email.isBlank()) continue;
                JsonObject guest = new JsonObject();
                guest.addProperty("email", person.email);
                guests.add(guest);
            }
            body.add("attendees", guests);
        }
        return body;
    }

    static CalendarEvent googleEvent(JsonObject source, CalendarInfo calendar) {
        if ("cancelled".equals(string(source, "status"))) return null;
        CalendarEvent event = base(source, calendar);
        event.description = string(source, "description");
        event.location = string(source, "location");
        event.eventUrl = string(source, "htmlLink");
        event.meetingUrl = string(source, "hangoutLink");
        for (JsonElement endpoint : array(object(source, "conferenceData"), "entryPoints")) {
            JsonObject point = endpoint.getAsJsonObject();
            String type = string(point, "entryPointType");
            if ("video".equals(type) && event.meetingUrl.isBlank()) event.meetingUrl = string(point, "uri");
            if ("phone".equals(type)) {
                String number = string(point, "label");
                if (number.isBlank()) number = string(point, "uri");
                String pin = string(point, "pin");
                event.dialIn += (event.dialIn.isBlank() ? "" : "\n") + number
                        + (pin.isBlank() ? "" : " · PIN " + pin);
            }
        }
        JsonObject start = object(source, "start");
        JsonObject end = object(source, "end");
        event.allDay = start.has("date");
        event.start = event.allDay ? string(start, "date") : instant(string(start, "dateTime"));
        event.end = event.allDay ? string(end, "date") : instant(string(end, "dateTime"));
        event.recurrence = source.has("recurringEventId") ? "Evento recorrente" : "";
        for (JsonElement guest : array(source, "attendees")) {
            JsonObject attendee = guest.getAsJsonObject();
            event.attendees.add(attendee(string(attendee, "displayName"), string(attendee, "email"),
                    string(attendee, "responseStatus"), bool(attendee, "organizer")));
        }
        JsonObject organizer = object(source, "organizer");
        String organizerEmail = string(organizer, "email");
        markOrganizer(event, string(organizer, "displayName"), organizerEmail);
        return event.start.isBlank() ? null : event;
    }

    static CalendarEvent microsoftEvent(JsonObject source, CalendarInfo calendar) {
        if (bool(source, "isCancelled")) return null;
        CalendarEvent event = base(source, calendar);
        event.description = RichTextContent.plainText(string(object(source, "body"), "content"));
        event.location = string(object(source, "location"), "displayName");
        event.meetingUrl = string(object(source, "onlineMeeting"), "joinUrl");
        event.eventUrl = string(source, "webLink");
        event.allDay = bool(source, "isAllDay");
        event.start = microsoftDate(object(source, "start"), event.allDay);
        event.end = microsoftDate(object(source, "end"), event.allDay);
        event.recurrence = "seriesMaster".equals(string(source, "type"))
                || "occurrence".equals(string(source, "type")) ? "Evento recorrente" : "";
        for (JsonElement guest : array(source, "attendees")) {
            JsonObject attendee = guest.getAsJsonObject();
            JsonObject address = object(attendee, "emailAddress");
            event.attendees.add(attendee(string(address, "name"), string(address, "address"),
                    string(object(attendee, "status"), "response"), false));
        }
        JsonObject organizer = object(object(source, "organizer"), "emailAddress");
        String organizerEmail = string(organizer, "address");
        markOrganizer(event, string(organizer, "name"), organizerEmail);
        return event.start.isBlank() ? null : event;
    }

    private static void markOrganizer(CalendarEvent event, String name, String email) {
        if (email.isBlank()) return;
        for (CalendarAttendee attendee : event.attendees) {
            if (attendee.email.equalsIgnoreCase(email)) {
                attendee.organizer = true;
                if (attendee.name.isBlank()) attendee.name = name;
                return;
            }
        }
        event.attendees.add(0, attendee(name, email, "", true));
    }

    private static CalendarEvent base(JsonObject source, CalendarInfo calendar) {
        CalendarEvent event = new CalendarEvent();
        event.id = calendar.accountKey() + ":" + calendar.id() + ":" + string(source, "id");
        event.title = string(source, calendar.provider().equals("google") ? "summary" : "subject");
        if (event.title.isBlank()) event.title = "Sem título";
        event.provider = calendar.provider();
        event.calendarName = calendar.name();
        return event;
    }

    private static CalendarAttendee attendee(String name, String email, String status, boolean organizer) {
        CalendarAttendee attendee = new CalendarAttendee();
        attendee.name = name;
        attendee.email = email;
        attendee.status = status;
        attendee.organizer = organizer;
        return attendee;
    }

    private static String microsoftDate(JsonObject value, boolean allDay) {
        String text = string(value, "dateTime");
        if (text.isBlank()) return "";
        if (allDay) return text.substring(0, Math.min(10, text.length()));
        return instant(text);
    }

    private static String instant(String value) {
        if (value.isBlank()) return "";
        try { return Instant.parse(value).toString(); }
        catch (DateTimeParseException ignored) { }
        try { return java.time.OffsetDateTime.parse(value).toInstant().toString(); }
        catch (DateTimeParseException ignored) { }
        try { return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toString(); }
        catch (DateTimeParseException ignored) { return ""; }
    }

    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || value.isJsonNull() ? "" : value.getAsString();
    }

    private static JsonObject object(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static JsonArray array(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonArray() ? value.getAsJsonArray() : new JsonArray();
    }

    private static boolean bool(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && !value.isJsonNull() && value.getAsBoolean();
    }

    private static String enc(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
