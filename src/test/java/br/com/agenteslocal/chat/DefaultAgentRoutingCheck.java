package br.com.agenteslocal.chat;

import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.ChatAnnotation;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.Gson;

import java.util.List;

public final class DefaultAgentRoutingCheck {
    public static void main(String[] args) {
        Project project = new Project();
        Agent planner = new Agent();
        planner.name = "Planejador";
        Agent programmer = new Agent();
        programmer.name = "Programador";
        Agent reviewer = new Agent();
        reviewer.name = "Revisor";
        project.agents.addAll(List.of(planner, programmer, reviewer));
        project.normalize();

        check(project.defaultAgent() == planner);
        check(project.defaultAgentId.equals(planner.id));
        ChatThread group = project.activeChat();
        check(ChatRecipientSelector.resolve(project, group, programmer,
                "Pode começar?", false, List.of()) == planner);

        project.defaultAgentId = reviewer.id;
        check(ChatRecipientSelector.resolve(project, group, planner,
                "Pode começar?", false, List.of()) == reviewer);
        check(ChatRecipientSelector.resolve(project, group, planner,
                "@Programador, pode começar?", false, List.of()) == programmer);

        ChatAnnotation annotation = new ChatAnnotation();
        annotation.comment = "@Programador confira este trecho";
        check(ChatRecipientSelector.resolve(project, group, planner,
                "", false, List.of(annotation)) == programmer);
        check(ChatRecipientSelector.resolve(project, group, programmer,
                "Mensagem agendada", true, List.of()) == programmer);

        ChatThread privateChat = new ChatThread();
        privateChat.privateAgentId = planner.id;
        check(ChatRecipientSelector.resolve(project, privateChat, reviewer,
                "@Programador", false, List.of()) == planner);

        Project restored = new Gson().fromJson(new Gson().toJson(project), Project.class);
        restored.normalize();
        check(restored.defaultAgentId.equals(reviewer.id));
        restored.agents.removeIf(agent -> agent.id.equals(reviewer.id));
        restored.ensureDefaultAgent();
        check(restored.defaultAgentId.equals(planner.id));
        restored.agents.clear();
        restored.ensureDefaultAgent();
        check(restored.defaultAgent() == null && restored.defaultAgentId.isEmpty());
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Falha no roteamento do agente padrão");
    }
}
