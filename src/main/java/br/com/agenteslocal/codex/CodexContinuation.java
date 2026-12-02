package br.com.agenteslocal.codex;

import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Task;

import java.util.ArrayDeque;

public final class CodexContinuation {
    private CodexContinuation() { }

    public static String checkpoint(ChatThread chat, Task task) {
        var notes = new ArrayDeque<String>();
        for (int index = chat.messages.size() - 1; index >= 0 && notes.size() < 5; index--) {
            ChatMessage note = chat.messages.get(index);
            if (!task.id.equals(note.taskId) || !"progress".equals(note.kind) || !"note".equals(note.progressType)
                    || note.text == null || note.text.isBlank()) continue;
            notes.addFirst(note.text.substring(0, Math.min(1_200, note.text.length())));
        }
        if (notes.isEmpty()) return "";
        return "\nAtualizações anteriores desta tarefa (contexto):\n- " + String.join("\n- ", notes);
    }

    static String instruction(String checkpoint, boolean resumedSession) {
        String reference = resumedSession ? "Use a sessão retomada como referência."
                : "Reconstrua o ponto de parada pelo estado atual do projeto e pelas atualizações disponíveis.";
        return "Retome este mesmo pedido do ponto em que o limite de uso interrompeu a execução. "
                + "Verifique o que já foi feito e continue as etapas pendentes, sem repetir operações já concluídas. "
                + reference + checkpoint;
    }
}
