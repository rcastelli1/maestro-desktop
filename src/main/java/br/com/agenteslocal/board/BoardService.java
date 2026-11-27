package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Operations on the project board. Card positions are always contiguous within a column. */
public final class BoardService {
    public BoardColumn addColumn(BoardSpace project, String title) {
        String name = requiredTitle(title);
        BoardColumn column = new BoardColumn();
        column.title = name;
        project.columns.add(column);
        return column;
    }

    public void renameColumn(BoardColumn column, String title) {
        column.title = requiredTitle(title);
    }

    public void moveColumn(BoardSpace project, String columnId, int offset) {
        int current = columnIndex(project, columnId);
        int destination = current + offset;
        if (current < 0 || destination < 0 || destination >= project.columns.size()) return;
        BoardColumn column = project.columns.remove(current);
        project.columns.add(destination, column);
    }

    public void removeColumn(BoardSpace project, String columnId) {
        if (project.columns.size() <= 1) throw new IllegalArgumentException("O quadro precisa de uma coluna.");
        BoardColumn column = column(project, columnId);
        if (column == null) throw new IllegalArgumentException("Coluna não encontrada.");
        BoardColumn destination = project.columns.stream()
                .filter(item -> !item.id.equals(columnId)).findFirst().orElseThrow();
        for (BoardCard card : cards(project, columnId))
            moveCard(project, card.id, destination.id, cards(project, destination.id).size());
        project.columns.remove(column);
    }

    public BoardCard addCard(BoardSpace project, String columnId, String title, String description) {
        if (column(project, columnId) == null) throw new IllegalArgumentException("Coluna não encontrada.");
        BoardCard card = new BoardCard();
        card.columnId = columnId;
        card.title = requiredTitle(title);
        card.description = description == null ? "" : description.trim();
        card.position = cards(project, columnId).size();
        project.cards.add(card);
        return card;
    }

    public void editCard(BoardCard card, String title, String description) {
        card.title = requiredTitle(title);
        card.description = description == null ? "" : description.trim();
    }

    public boolean moveCard(BoardSpace project, String cardId, String columnId, int position) {
        BoardCard card = card(project, cardId);
        if (card == null || column(project, columnId) == null) return false;
        String sourceId = card.columnId;
        List<BoardCard> source = new ArrayList<>(cards(project, sourceId));
        source.remove(card);
        if (sourceId.equals(columnId)) {
            source.add(Math.clamp(position, 0, source.size()), card);
            number(source);
        } else {
            List<BoardCard> target = new ArrayList<>(cards(project, columnId));
            card.columnId = columnId;
            target.add(Math.clamp(position, 0, target.size()), card);
            number(source);
            number(target);
        }
        return true;
    }

    public void removeCard(BoardSpace project, String cardId) {
        BoardCard card = card(project, cardId);
        if (card == null) return;
        String columnId = card.columnId;
        project.cards.remove(card);
        number(cards(project, columnId));
    }

    public List<BoardCard> cards(BoardSpace project, String columnId) {
        return project.cards.stream().filter(card -> columnId.equals(card.columnId))
                .sorted(Comparator.comparingInt((BoardCard card) -> card.position)
                        .thenComparing(card -> card.createdAt)).toList();
    }

    public BoardCard card(BoardSpace project, String cardId) {
        if (cardId == null) return null;
        return project.cards.stream().filter(card -> card.id.equals(cardId)).findFirst().orElse(null);
    }

    public BoardColumn column(BoardSpace project, String columnId) {
        if (columnId == null) return null;
        return project.columns.stream().filter(column -> column.id.equals(columnId)).findFirst().orElse(null);
    }

    private int columnIndex(BoardSpace project, String columnId) {
        for (int i = 0; i < project.columns.size(); i++)
            if (project.columns.get(i).id.equals(columnId)) return i;
        return -1;
    }

    private void number(List<BoardCard> cards) {
        for (int i = 0; i < cards.size(); i++) cards.get(i).position = i;
    }

    private String requiredTitle(String title) {
        if (title == null || title.isBlank()) throw new IllegalArgumentException("Informe um título.");
        String trimmed = title.trim();
        if (trimmed.length() > 160) throw new IllegalArgumentException("O título deve ter até 160 caracteres.");
        return trimmed;
    }
}
