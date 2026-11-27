package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardReminder;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.Gson;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

public final class BoardReminderCheck {
    public static void main(String[] args) {
        WorkspaceData data = new WorkspaceData();
        Project project = new Project();
        project.name = "Projeto";
        project.normalize();
        data.projects.add(project);
        BoardCard card = new BoardService().addCard(project.activeLocalBoard(),
                project.activeLocalBoard().columns.getFirst().id, "Entrega", "Descrição original");
        card.descriptionHtml = "<html><body><p><b>Entrega</b> hoje &amp; amanhã</p><ul><li>Revisar</li></ul></body></html>";
        card.description = RichTextContent.plainText(card.descriptionHtml);
        card.startDate = "2026-11-19";
        card.dueDate = "2026-11-23";
        check(card.description.contains("Entrega hoje & amanhã") && card.description.contains("Revisar"),
                "A descrição formatada não foi convertida para o contexto dos agentes.");

        long now = at(2026, 11, 19, 12, 0);
        BoardReminder single = reminder("Aviso único", at(2026, 11, 19, 11, 59), "none");
        BoardReminder daily = reminder("Aviso diário", at(2026, 11, 18, 9, 30), "daily");
        BoardReminder weekly = reminder("Aviso semanal", at(2026, 11, 12, 10, 0), "weekly");
        BoardReminder monthly = reminder("Aviso mensal", at(2026, 10, 31, 9, 0), "monthly");
        BoardReminder future = reminder("Futuro", at(2026, 11, 20, 10, 0), "none");
        card.reminders.addAll(List.of(single, daily, weekly, monthly, future));

        BoardReminderService service = new BoardReminderService();
        var due = service.collectDue(data, now);
        check(due.size() == 4 && due.stream().anyMatch(item -> item.text().equals("Aviso único")),
                "Os lembretes vencidos não foram identificados.");
        check(!single.enabled && future.enabled && future.nextAt > now,
                "O lembrete único foi repetido ou o futuro foi enviado.");
        check(daily.nextAt == at(2026, 11, 20, 9, 30), "Repetição diária incorreta.");
        check(weekly.nextAt == at(2026, 11, 26, 10, 0), "Repetição semanal incorreta.");
        check(monthly.nextAt == at(2026, 11, 30, 9, 0), "Repetição mensal incorreta.");
        check(service.collectDue(data, now).isEmpty(), "O mesmo lembrete foi enviado duas vezes.");

        WorkspaceData loaded = new Gson().fromJson(new Gson().toJson(data), WorkspaceData.class);
        loaded.normalize();
        BoardCard saved = loaded.projects.getFirst().activeLocalBoard().cards.getFirst();
        check(saved.reminders.size() == 5 && saved.startDate.equals(card.startDate)
                && saved.dueDate.equals(card.dueDate) && saved.descriptionHtml.equals(card.descriptionHtml),
                "Datas, formatação ou lembretes não persistiram.");
        BoardCard legacy = new Gson().fromJson("{\"title\":\"Antigo\",\"description\":\"Texto simples\"}", BoardCard.class);
        legacy.normalize();
        check(legacy.reminders.isEmpty() && RichTextContent.editorHtml(legacy).contains("Texto simples"),
                "Um card antigo deixou de abrir no editor.");
        System.out.println("BoardReminderCheck: OK");
    }

    private static BoardReminder reminder(String text, long at, String repeat) {
        BoardReminder item = new BoardReminder();
        item.text = text;
        item.nextAt = at;
        item.repeat = repeat;
        return item;
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        return LocalDateTime.of(year, month, day, hour, minute).atZone(ZoneId.systemDefault())
                .toInstant().toEpochMilli();
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
