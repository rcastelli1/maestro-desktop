package br.com.agenteslocal.chat;

import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.ChatAnnotation;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;

import java.util.List;

public final class ChatRecipientSelector {
    private ChatRecipientSelector() { }

    public static Agent resolve(Project project, ChatThread chat, Agent selected, String text,
                                boolean fixedRecipient, List<ChatAnnotation> annotations) {
        if (chat.isPrivate()) return project.agent(chat.privateAgentId);
        if (fixedRecipient) return selected;

        Agent mentioned = ChatMentions.firstRecipient(project.agents, text == null ? "" : text);
        if (mentioned != null) return mentioned;
        if (annotations != null) {
            for (ChatAnnotation annotation : annotations) {
                if (annotation == null) continue;
                mentioned = ChatMentions.firstRecipient(project.agents,
                        annotation.comment == null ? "" : annotation.comment);
                if (mentioned != null) return mentioned;
            }
        }
        return project.defaultAgent();
    }
}
