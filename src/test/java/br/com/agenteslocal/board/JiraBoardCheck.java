package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.JiraBoardLink;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.List;

public final class JiraBoardCheck {
    public static void main(String[] args) {
        JsonObject config = JsonParser.parseString("""
                {"columnConfig":{"columns":[
                  {"name":"A fazer","statuses":[{"name":"To Do","id":"10"}]},
                  {"name":"Em andamento","statuses":[{"name":"In Progress","id":"20"}]}
                ]}}
                """).getAsJsonObject();
        var columns = JiraBoardService.columns(config);
        check(columns.size() == 2, "Colunas do Jira não foram lidas.");
        JsonObject source = JsonParser.parseString("""
                {"key":"ABC-12","fields":{"summary":"Corrigir login","status":{"name":"In Progress"},
                "assignee":{"displayName":"Ana"},"priority":{"name":"High"},
                "issuetype":{"name":"Bug"},"duedate":"2026-11-20"}}
                """).getAsJsonObject();
        var issue = JiraBoardService.issue(source, "https://demo.atlassian.net");
        check(issue.key().equals("ABC-12") && issue.assignee().equals("Ana"), "Card do Jira incompleto.");
        check(issue.url().equals("https://demo.atlassian.net/browse/ABC-12"), "Link do Jira incorreto.");
        var snapshot = new JiraBoardService.Snapshot(columns, List.of(issue), false);
        check(JiraBoardService.group(snapshot).get("Em andamento").size() == 1,
                "Card não foi colocado na coluna configurada.");

        Project project = new Project();
        project.normalize();
        WorkspaceData.BoardSpace secondBoard = new WorkspaceData.BoardSpace();
        secondBoard.name = "Planejamento";
        secondBoard.normalize();
        project.boards.add(secondBoard);
        JiraBoardLink first = new JiraBoardLink();
        first.cloudId = "site-id";
        first.siteUrl = "https://demo.atlassian.net";
        first.boardId = 42;
        first.boardName = "Produto";
        first.displayName = "Produto · minha visão";
        first.boardType = "scrum";
        project.jiraBoards.add(first);
        project.activeBoardId = first.id;
        WorkspaceData data = new WorkspaceData();
        data.projects.add(project);
        WorkspaceData loaded = new Gson().fromJson(new Gson().toJson(data), WorkspaceData.class);
        loaded.normalize();
        check(loaded.projects.getFirst().boards.size() == 2, "Vários quadros Maestro não persistiram.");
        check(loaded.projects.getFirst().jiraBoards.size() == 1, "Link do Jira não persistiu.");
        JiraBoardLink loadedLink = loaded.projects.getFirst().jiraBoards.getFirst();
        check(loadedLink.displayName.equals(first.displayName) && loadedLink.boardType.equals("scrum"),
                "Nome local e tipo do quadro Jira não persistiram.");
        check(loaded.projects.getFirst().activeBoardId.equals(first.id), "Quadro ativo não persistiu.");

        Project legacy = new Project();
        WorkspaceData.BoardCard card = new WorkspaceData.BoardCard();
        legacy.boardCards.add(card);
        legacy.normalize();
        check(legacy.boards.getFirst().cards.size() == 1 && legacy.boardCards.isEmpty(),
                "Quadro antigo não foi migrado.");
        System.out.println("JiraBoardCheck: OK");
    }

    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
    }
}
