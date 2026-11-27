package br.com.agenteslocal.codex;

import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.Gson;

public final class CodexConversationContextCheck {
    public static void main(String[] args) {
        Project project = new Project();
        ChatThread direct = new ChatThread();
        direct.name = "Codex pessoal";
        direct.codexChat = true;
        direct.messages.add(ChatMessage.of("user", ChatThread.CODEX_ID, "Você", "pedido privado atual"));
        ChatThread group = new ChatThread();
        group.name = "Planejamento";
        group.messages.add(ChatMessage.of("user", "agent-1", "Você", "Prazo definido para sexta-feira"));
        group.messages.add(ChatMessage.of("agent", "agent-1", "Planejador", "Dividi em três tarefas"));
        ChatThread privateAgent = new ChatThread();
        privateAgent.name = "Conversa com Programador";
        privateAgent.privateAgentId = "agent-2";
        privateAgent.messages.add(ChatMessage.of("agent", "agent-2", "Programador", "A migração já foi aplicada"));
        project.chats.add(direct);
        project.chats.add(group);
        project.chats.add(privateAgent);

        String context = new CodexConversationContext().build(project, direct, "Veja a conversa com Programador");
        check(context.contains("A migração já foi aplicada"), "O chat de agente solicitado não entrou no contexto.");
        check(context.contains("Prazo definido para sexta-feira"), "O chat de grupo não pôde ser consultado.");
        check(!context.contains("pedido privado atual"), "O chat atual foi repetido como conversa externa.");
        check(context.indexOf("A migração já foi aplicada") < context.indexOf("Prazo definido para sexta-feira"),
                "A conversa citada não recebeu prioridade.");
        check(context.length() <= 20_000, "O contexto externo ultrapassou o limite.");

        ChatThread restored = new Gson().fromJson(new Gson().toJson(direct), ChatThread.class);
        restored.normalize();
        check(restored.isCodex() && restored.codexMayReadOtherChats && !restored.codexCanEditFiles,
                "O tipo e as permissões do chat Codex não foram preservados.");
        System.out.println("CodexConversationContextCheck: OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
