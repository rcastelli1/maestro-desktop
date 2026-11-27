package br.com.agenteslocal.board;

import br.com.agenteslocal.codex.SharedProjectContext;
import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.model.WorkspaceData.Task;
import com.google.gson.Gson;

import java.util.List;

public final class BoardCheck {
    public static void main(String[] args) {
        BoardService board = new BoardService();
        Project project = new Project();
        project.normalize();
        BoardSpace space = project.activeLocalBoard();
        check(space.columns.size() == 3, "As colunas padrão não foram criadas.");
        BoardColumn first = space.columns.getFirst();
        BoardColumn second = space.columns.get(1);
        BoardCard a = board.addCard(space, first.id, "Primeiro", "Descrição A");
        BoardCard b = board.addCard(space, first.id, "Segundo", "Descrição B");
        BoardCard c = board.addCard(space, first.id, "Terceiro", "Descrição C");
        check(board.moveCard(space, a.id, first.id, 2), "Não moveu dentro da coluna.");
        check(board.cards(space, first.id).equals(List.of(b, c, a)), "Ordem dos cards incorreta.");
        check(board.moveCard(space, b.id, second.id, 0), "Não moveu entre colunas.");
        check(board.cards(space, first.id).equals(List.of(c, a)) && c.position == 0 && a.position == 1,
                "A origem não foi renumerada.");
        check(board.cards(space, second.id).equals(List.of(b)) && b.position == 0,
                "O destino não foi atualizado.");
        check(!board.moveCard(space, a.id, "coluna-inexistente", 0), "Aceitou coluna inexistente.");
        check(!board.moveCard(space, "card-inexistente", second.id, 0), "Aceitou card inexistente.");

        BoardAgentActions actions = new BoardAgentActions();
        String command = "Movi o card. <maestro-board>{\"moves\":[{\"cardId\":\"" + a.id
                + "\",\"columnId\":\"" + second.id + "\",\"position\":0}]}</maestro-board>";
        BoardAgentActions.Result result = actions.apply(project, command);
        check(result.changes().size() == 1 && result.errors().isEmpty(), "O movimento do agente falhou.");
        check(result.visibleText().equals("Movi o card."), "O comando interno apareceu no chat.");
        check(board.cards(space, second.id).equals(List.of(a, b)), "Posição do agente incorreta.");
        BoardAgentActions.Result invalid = actions.apply(project,
                "<maestro-board>{\"moves\":[{\"cardId\":\"outro\",\"columnId\":\""
                        + second.id + "\"}]}</maestro-board>");
        check(invalid.changes().isEmpty() && !invalid.errors().isEmpty(), "Aceitou movimento inválido.");
        space.agentsCanMoveCards = false;
        BoardAgentActions.Result forbidden = actions.apply(project,
                "<maestro-board>{\"moves\":[{\"cardId\":\"" + a.id
                        + "\",\"columnId\":\"" + first.id + "\"}]}</maestro-board>");
        check(forbidden.changes().isEmpty() && !forbidden.errors().isEmpty()
                && a.columnId.equals(second.id), "Agente moveu card sem permissão.");
        space.agentsCanMoveCards = true;

        BoardSpace blank = new BoardSpace();
        blank.name = "Em branco";
        blank.allowEmptyColumns = true;
        blank.agentsCanMoveCards = false;
        blank.normalize();
        project.boards.add(blank);
        check(blank.columns.isEmpty(), "O modelo em branco criou colunas.");
        BoardSpace legacy = new Gson().fromJson("{\"name\":\"Quadro antigo\"}", BoardSpace.class);
        legacy.normalize();
        check(legacy.agentsCanMoveCards && legacy.columns.size() == 3,
                "Quadro antigo perdeu a permissão ou as colunas padrão.");

        Task task = new Task();
        ChatThread chat = project.activeChat();
        task.chatId = chat.id;
        String context = new SharedProjectContext().build(project, chat, task);
        check(context.contains(a.id) && context.contains(second.id) && context.contains("Descrição A"),
                "O agente não recebeu o quadro com IDs e descrições.");

        WorkspaceData saved = new WorkspaceData();
        saved.projects.add(project);
        WorkspaceData loaded = new Gson().fromJson(new Gson().toJson(saved), WorkspaceData.class);
        loaded.normalize();
        check(loaded.projects.getFirst().activeLocalBoard().cards.size() == 3, "Cards não persistiram.");
        check(loaded.projects.getFirst().activeLocalBoard().columns.size() == 3, "Colunas não persistiram.");
        BoardSpace loadedBlank = loaded.projects.getFirst().board(blank.id);
        check(loadedBlank != null && loadedBlank.columns.isEmpty() && !loadedBlank.agentsCanMoveCards,
                "Modelo em branco e permissão não persistiram.");
        board.removeColumn(space, second.id);
        check(board.card(space, a.id) != null && board.card(space, b.id) != null,
                "Excluir coluna apagou cards.");
        check(board.cards(space, first.id).size() == 3, "Cards não foram transferidos.");
        try {
            board.addCard(space, first.id, " ", "");
            throw new AssertionError("Aceitou card sem título.");
        } catch (IllegalArgumentException expected) { }
        System.out.println("BoardCheck: OK");
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
