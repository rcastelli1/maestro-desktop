package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Applies only card moves explicitly emitted by an agent in its final answer. */
public final class BoardAgentActions {
    private static final Pattern BLOCK = Pattern.compile("(?s)<maestro-board>(.*?)</maestro-board>");
    private final BoardService board = new BoardService();

    public Result apply(Project project, String answer) {
        if (answer == null || !answer.contains("<maestro-board>"))
            return new Result(answer == null ? "" : answer, List.of(), List.of());
        Matcher matcher = BLOCK.matcher(answer);
        List<String> changes = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        StringBuffer visible = new StringBuffer();
        while (matcher.find()) {
            if (matcher.group(1).length() > 8_000) {
                errors.add("A atualização do quadro era grande demais.");
            } else {
                applyBlock(project, matcher.group(1), changes, errors);
            }
            matcher.appendReplacement(visible, "");
        }
        matcher.appendTail(visible);
        if (answer.contains("<maestro-board>") && changes.isEmpty() && errors.isEmpty())
            errors.add("A atualização do quadro veio incompleta.");
        String cleaned = visible.toString().trim();
        if (cleaned.isBlank() && !changes.isEmpty()) cleaned = "Atualizei o quadro de tarefas.";
        return new Result(cleaned, List.copyOf(changes), List.copyOf(errors));
    }

    private void applyBlock(Project project, String json, List<String> changes, List<String> errors) {
        try {
            JsonObject payload = JsonParser.parseString(json.trim()).getAsJsonObject();
            JsonArray moves = payload.getAsJsonArray("moves");
            if (moves == null || moves.isEmpty() || moves.size() > 20) {
                errors.add("O bloco de movimentos do quadro estava vazio ou era grande demais.");
                return;
            }
            for (JsonElement element : moves) {
                try {
                    JsonObject move = element.getAsJsonObject();
                    String cardId = move.get("cardId").getAsString();
                    String columnId = move.get("columnId").getAsString();
                    BoardSpace space = project.boards.stream()
                            .filter(item -> board.card(item, cardId) != null).findFirst().orElse(null);
                    BoardCard card = space == null ? null : board.card(space, cardId);
                    BoardColumn column = space == null ? null : board.column(space, columnId);
                    if (card == null || column == null) {
                        errors.add("Um card ou uma coluna do quadro não foi encontrado.");
                        continue;
                    }
                    if (!space.agentsCanMoveCards) {
                        errors.add("Os agentes não têm permissão para mover cards neste quadro.");
                        continue;
                    }
                    int position = move.has("position") ? move.get("position").getAsInt()
                            : board.cards(space, columnId).size();
                    if (board.moveCard(space, cardId, columnId, position))
                        changes.add(card.title + " → " + column.title);
                } catch (RuntimeException invalidMove) {
                    errors.add("Um movimento do quadro era inválido.");
                }
            }
        } catch (RuntimeException invalidJson) {
            errors.add("O agente enviou uma atualização do quadro inválida.");
        }
    }

    public record Result(String visibleText, List<String> changes, List<String> errors) { }
}
