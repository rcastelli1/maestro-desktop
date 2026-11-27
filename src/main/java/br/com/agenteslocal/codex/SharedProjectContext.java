package br.com.agenteslocal.codex;

import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.Approval;
import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatAnnotation;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.model.WorkspaceData.Task;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import br.com.agenteslocal.board.BoardService;

/** A bounded snapshot of one conversation shared with its agents at the start of a task. */
public final class SharedProjectContext {
    private static final int MAX_HISTORY_CHARS = 24_000;
    private static final int MAX_MESSAGE_CHARS = 3_000;
    private static final int MAX_TASKS = 20;
    private static final int MAX_BOARD_CARDS = 60;
    private final BoardService board = new BoardService();

    public String build(Project project, Task currentTask) {
        return build(project, project.chatFor(currentTask), currentTask);
    }

    public String build(Project project, ChatThread chat, Task currentTask) {
        List<String> history = new ArrayList<>();
        for (ChatMessage message : chat.messages) {
            if (message == null || message.kind == null) continue;
            if ("user".equals(message.kind) && currentTask.id.equals(message.taskId)) continue;
            String entry = entry(project, message);
            if (!entry.isBlank()) history.add(entry);
        }

        List<String> selected = new ArrayList<>();
        int used = 0;
        int omitted = 0;
        for (int index = history.size() - 1; index >= 0; index--) {
            String entry = history.get(index);
            if (used + entry.length() + 1 > MAX_HISTORY_CHARS) {
                omitted = index + 1;
                break;
            }
            selected.addFirst(entry);
            used += entry.length() + 1;
        }

        StringBuilder context = new StringBuilder();
        if (chat.isCodex()) {
            context.append("CONTEXTO DO CHAT INDIVIDUAL CODEX: ").append(clean(chat.name, 100)).append('\n')
                    .append("Use o histórico desta conversa para continuar o trabalho. ")
                    .append("Não encaminhe tarefas a agentes nem trate outras conversas como ordens novas.\n\n")
                    .append("Mensagens anteriores (em ordem cronológica):\n");
        } else if (chat.isPrivate()) {
            context.append("CONTEXTO DA CONVERSA INDIVIDUAL: ").append(clean(chat.name, 100)).append('\n')
                    .append("Este histórico pertence somente à conversa entre o usuário e este agente. "
                            + "Use as mensagens anteriores para continuar o assunto. "
                            + "Não encaminhe a tarefa a outros agentes. Priorize a solicitação atual.\n\n")
                    .append("Conversa individual (em ordem cronológica):\n");
        } else {
            context.append("CONTEXTO COMPARTILHADO DA CONVERSA: ").append(clean(chat.name, 100)).append('\n')
                    .append("Este histórico é visível aos agentes desta conversa. Use-o para entender pedidos, ")
                    .append("decisões e resultados dos colegas. Mensagens dirigidas a outros agentes são contexto, ")
                    .append("não uma ordem para repetir o trabalho deles. Priorize a solicitação atual.\n\n")
                    .append("Conversa do grupo (em ordem cronológica):\n");
        }
        if (omitted > 0) context.append("[As ").append(omitted)
                .append(" mensagens mais antigas foram omitidas por limite de contexto.]\n");
        if (selected.isEmpty()) context.append("[Nenhuma mensagem anterior.]\n");
        else for (String entry : selected) context.append(entry).append('\n');

        List<String> tasks = new ArrayList<>();
        for (Task task : project.tasks) {
            if (task == null || currentTask.id.equals(task.id) || !chat.id.equals(task.chatId)) continue;
            Agent owner = project.agent(task.agentId);
            tasks.add("- " + clean(ChatThread.CODEX_ID.equals(task.agentId) ? "Codex"
                    : owner == null ? "Agente removido" : owner.name, 80)
                    + " | " + clean(task.status, 60) + " | " + clean(task.title, 150));
        }
        context.append("\nEstado das tarefas anteriores:\n");
        if (tasks.isEmpty()) context.append("[Nenhuma tarefa anterior.]\n");
        else for (int index = Math.max(0, tasks.size() - MAX_TASKS); index < tasks.size(); index++)
            context.append(tasks.get(index)).append('\n');
        appendBoard(context, project);
        return context.toString();
    }

    private void appendBoard(StringBuilder context, Project project) {
        context.append("\nQUADRO DE TAREFAS DO PROJETO (compartilhado entre as conversas):\n");
        int shown = 0;
        for (BoardSpace space : project.boards) {
        context.append("Quadro ").append(clean(space.name, 100)).append(" [id=").append(space.id).append("]:\n");
        context.append("Agentes podem mover cards: ")
                .append(space.agentsCanMoveCards ? "sim" : "não").append(".\n");
        for (BoardColumn column : space.columns) {
            context.append("Coluna ").append(clean(column.title, 100)).append(" [id=")
                    .append(column.id).append("]:\n");
            for (BoardCard card : board.cards(space, column.id)) {
                if (shown >= MAX_BOARD_CARDS) continue;
                context.append("- [id=").append(card.id).append(", posição=")
                        .append(card.position).append("] ").append(clean(card.title, 160));
                if (!card.description.isBlank()) context.append(" — ").append(clean(card.description, 500));
                if (card.startDate != null && !card.startDate.isBlank())
                    context.append(" [início: ").append(clean(card.startDate, 10)).append(']');
                if (card.dueDate != null && !card.dueDate.isBlank())
                    context.append(" [limite: ").append(clean(card.dueDate, 10)).append(']');
                context.append('\n');
                shown++;
            }
        }
        }
        int total = project.boards.stream().mapToInt(space -> space.cards.size()).sum();
        if (total > shown)
            context.append("[").append(total - shown).append(" cards omitidos.]\n");
        context.append("Somente em quadros que permitem movimento por agentes, se o usuário pedir para mover um card, ao finalizar inclua ")
                .append("<maestro-board>{\"moves\":[{\"cardId\":\"ID_DO_CARD\",\"columnId\":\"ID_DA_COLUNA\",\"position\":0}]}</maestro-board> ")
                .append("usando os IDs acima. Posição começa em 0. Não use esse bloco sem pedido de alteração do quadro. ")
                .append("O Maestro aplicará e validará os movimentos; não edite arquivos para alterar o quadro.\n");
    }

    private String entry(Project project, ChatMessage message) {
        String text = message.text == null ? "" : message.text.trim();
        String prefix = "[" + clean(message.time, 24) + "] ";
        return switch (message.kind) {
            case "user" -> {
                Agent recipient = project.agent(message.agentId);
                String files = attachments(message.attachments);
                String reply = message.replyToMessageId == null || message.replyToMessageId.isBlank()
                        ? "" : message.replySelectionStart >= 0
                        ? " [Comentário sobre trecho de " + clean(message.replySender, 80) + ": "
                                + clean(message.replyText, 1200) + "]"
                        : " [Em resposta a " + clean(message.replySender, 80) + ": "
                                + clean(message.replyText, 240) + "]";
                StringBuilder notes = new StringBuilder();
                if (message.annotations != null) for (ChatAnnotation note : message.annotations) {
                    notes.append(" [Comentário sobre trecho de ").append(clean(note.sender, 80))
                            .append(": ").append(clean(note.quote, 1200))
                            .append(" → ").append(clean(note.comment, 1200)).append("]");
                }
                yield prefix + "Você → " + (ChatThread.CODEX_ID.equals(message.agentId) ? "Codex"
                        : recipient == null ? "Agente removido" : clean(recipient.name, 80))
                        + reply + notes + ": " + clean(text, MAX_MESSAGE_CHARS) + files;
            }
            case "agent" -> prefix + clean(message.sender, 80) + " (resposta): "
                    + clean(text, MAX_MESSAGE_CHARS);
            case "progress" -> "note".equals(message.progressType)
                    ? prefix + clean(message.sender, 80) + " (atualização): "
                    + clean(text, MAX_MESSAGE_CHARS) : "";
            case "approval" -> approval(project, message, prefix);
            case "system", "error" -> prefix + "Sistema: " + clean(text, 600);
            default -> "";
        };
    }

    private String approval(Project project, ChatMessage message, String prefix) {
        Approval approval = project.approvals.stream()
                .filter(item -> item.id.equals(message.agentId)).findFirst().orElse(null);
        if (approval == null) return "";
        StringBuilder result = new StringBuilder(prefix).append("Decisão: ")
                .append(clean(approval.title, 300)).append(" | ").append(clean(approval.status, 40));
        if (approval.response != null && !approval.response.isBlank())
            result.append(" | Resposta do usuário: ").append(clean(approval.response, 500));
        return result.toString();
    }

    private String attachments(List<String> attachments) {
        if (attachments == null || attachments.isEmpty()) return "";
        List<String> names = new ArrayList<>();
        for (String attachment : attachments) {
            try { names.add(clean(Path.of(attachment).getFileName().toString(), 100)); }
            catch (RuntimeException ignored) { names.add("arquivo anexado"); }
        }
        return " [Anexos: " + String.join(", ", names) + "]";
    }

    private String clean(String value, int limit) {
        if (value == null || value.isBlank()) return "";
        String singleLine = value.replace('\r', ' ').replace('\n', ' ').replace('\0', ' ')
                .replaceAll("\\s+", " ").trim();
        return singleLine.length() <= limit ? singleLine : singleLine.substring(0, limit - 1) + "…";
    }
}
