package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardReminder;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.Project;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/** Finds due card reminders and advances recurring reminders past the current time. */
public final class BoardReminderService {
    public record DueReminder(String projectName, String boardName, String cardTitle, String text) { }

    public List<DueReminder> collectDue(WorkspaceData workspace, long now) {
        List<DueReminder> due = new ArrayList<>();
        for (Project project : workspace.projects) {
            for (BoardSpace board : project.boards) {
                for (BoardCard card : board.cards) {
                    for (BoardReminder reminder : card.reminders) {
                        if (!reminder.enabled || reminder.nextAt <= 0 || reminder.nextAt > now) continue;
                        due.add(new DueReminder(project.name, board.name, card.title, reminder.text));
                        if ("none".equals(reminder.repeat)) reminder.enabled = false;
                        else reminder.nextAt = nextOccurrence(reminder.nextAt, reminder.repeat, now);
                    }
                }
            }
        }
        return due;
    }

    static long nextOccurrence(long scheduledAt, String repeat, long now) {
        ZonedDateTime base = Instant.ofEpochMilli(scheduledAt).atZone(java.time.ZoneId.systemDefault());
        ZonedDateTime current = Instant.ofEpochMilli(now).atZone(base.getZone());
        long steps = switch (repeat) {
            case "daily" -> Math.max(1, ChronoUnit.DAYS.between(base.toLocalDate(), current.toLocalDate()));
            case "weekly" -> Math.max(1, ChronoUnit.WEEKS.between(base.toLocalDate(), current.toLocalDate()));
            case "monthly" -> Math.max(1, ChronoUnit.MONTHS.between(
                    base.toLocalDate().withDayOfMonth(1), current.toLocalDate().withDayOfMonth(1)));
            default -> throw new IllegalArgumentException("Repetição de lembrete inválida.");
        };
        ZonedDateTime next = advance(base, repeat, steps);
        while (next.toInstant().toEpochMilli() <= now) next = advance(base, repeat, ++steps);
        return next.toInstant().toEpochMilli();
    }

    private static ZonedDateTime advance(ZonedDateTime base, String repeat, long steps) {
        return switch (repeat) {
            case "daily" -> base.plusDays(steps);
            case "weekly" -> base.plusWeeks(steps);
            case "monthly" -> base.plusMonths(steps);
            default -> throw new IllegalArgumentException("Repetição de lembrete inválida.");
        };
    }
}
