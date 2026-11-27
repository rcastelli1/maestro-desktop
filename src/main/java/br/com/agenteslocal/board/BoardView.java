package br.com.agenteslocal.board;

import br.com.agenteslocal.window.ModalStyle;
import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.TransferMode;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** Project Kanban board with editable columns and cards. */
public final class BoardView {
    private static final DateTimeFormatter CARD_DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final PseudoClass DRAGGING = PseudoClass.getPseudoClass("dragging");
    private static final PseudoClass DROP_TARGET = PseudoClass.getPseudoClass("drop-target");
    private static final PseudoClass DROP_BEFORE = PseudoClass.getPseudoClass("drop-before");
    private static final PseudoClass DROP_AFTER = PseudoClass.getPseudoClass("drop-after");
    private final BoardSpace space;
    private final Runnable changed;
    private final Stage owner;
    private final BoardService board = new BoardService();

    public BoardView(BoardSpace space, Runnable changed, Stage owner) {
        this.space = space;
        this.changed = changed;
        this.owner = owner;
    }

    public Node render() {
        VBox page = new VBox(20);
        page.getStyleClass().add("board-page");
        Label title = label("Quadro de tarefas", "page-title");
        Label subtitle = label("Organize cards em colunas. Os agentes podem consultar e mover cards pelo chat.", "subtitle");
        VBox heading = new VBox(5, title, subtitle);
        page.getChildren().add(new HBox(12, heading, flexibleSpace(),
                button("+ Novo card", "outline-button", this::createCard),
                button("+ Nova coluna", "primary-button", this::createColumn)));

        Node horizontal = renderColumns();
        VBox.setVgrow(horizontal, Priority.ALWAYS);
        page.getChildren().add(horizontal);
        return page;
    }

    public Node renderColumns() {
        if (space.columns.isEmpty()) {
            VBox empty = new VBox(12,
                    label("Este quadro ainda não tem colunas.", "board-empty"),
                    button("+ Criar primeira coluna", "primary-button", this::createColumn));
            empty.getStyleClass().add("board-empty-columns");
            return empty;
        }
        HBox lanes = new HBox(14);
        lanes.getStyleClass().add("board-lanes");
        for (BoardColumn column : space.columns) lanes.getChildren().add(columnView(column));
        ScrollPane horizontal = new ScrollPane(lanes);
        horizontal.getStyleClass().add("board-scroll");
        horizontal.setFitToHeight(false);
        horizontal.setPannable(true);
        return horizontal;
    }

    public void createCard() {
        if (space.columns.isEmpty()) {
            info("Crie uma coluna antes de adicionar cards.");
            return;
        }
        editCard(null, space.columns.getFirst());
    }

    public void createNewColumn() {
        createColumn();
    }

    private VBox columnView(BoardColumn column) {
        List<BoardCard> cards = board.cards(space, column.id);
        String tone = tone(column.title, space.columns.indexOf(column));
        VBox lane = new VBox(10);
        lane.getStyleClass().addAll("board-lane", tone);
        lane.setPrefWidth(320);
        lane.setMinWidth(320);
        lane.setMaxWidth(320);
        Region dot = new Region();
        dot.getStyleClass().add("board-lane-dot");
        Label name = label(column.title, "board-column-title");
        name.setMaxWidth(178);
        name.setEllipsisString("…");
        Label count = label(String.valueOf(cards.size()), "board-count");
        HBox header = new HBox(8, dot, name, count, flexibleSpace(),
                button("‹", "board-icon-button", () -> moveColumn(column, -1)),
                button("›", "board-icon-button", () -> moveColumn(column, 1)),
                button("⋯", "board-icon-button", () -> editColumn(column)));
        header.setAlignment(Pos.CENTER_LEFT);
        lane.getChildren().add(header);
        for (BoardCard card : cards) lane.getChildren().add(cardView(card, column, tone));
        Button add = button("+ Adicionar card", "board-add-button", () -> editCard(null, column));
        add.setMaxWidth(Double.MAX_VALUE);
        lane.getChildren().add(add);
        lane.setOnDragOver(event -> {
            if (board.card(space, event.getDragboard().getString()) != null) {
                event.acceptTransferModes(TransferMode.MOVE);
                lane.pseudoClassStateChanged(DROP_TARGET, true);
            }
            event.consume();
        });
        lane.setOnDragExited(event -> lane.pseudoClassStateChanged(DROP_TARGET, false));
        lane.setOnDragDropped(event -> {
            lane.pseudoClassStateChanged(DROP_TARGET, false);
            boolean moved = board.moveCard(space, event.getDragboard().getString(), column.id,
                    board.cards(space, column.id).size());
            event.setDropCompleted(moved);
            event.consume();
            if (moved) changed.run();
        });
        return lane;
    }

    private VBox cardView(BoardCard card, BoardColumn column, String tone) {
        VBox item = new VBox(10);
        item.getStyleClass().addAll("board-card", tone);
        Label title = label(card.title, "board-card-title");
        item.getChildren().add(title);
        if (!card.description.isBlank())
            item.getChildren().add(label(preview(card.description), "board-card-description"));
        HBox metadata = new HBox(8);
        metadata.getStyleClass().add("board-card-metadata");
        if (card.startDate != null && !card.startDate.isBlank())
            metadata.getChildren().add(label("Início " + formatDate(card.startDate), "board-card-date"));
        if (card.dueDate != null && !card.dueDate.isBlank()) {
            Label due = label(dueDateText(card.dueDate), "board-card-due");
            if (isDueSoon(card.dueDate)) due.getStyleClass().add("soon");
            metadata.getChildren().add(due);
        }
        long activeReminders = card.reminders == null ? 0 : card.reminders.stream().filter(reminder -> reminder.enabled).count();
        if (activeReminders > 0)
            metadata.getChildren().add(label("◷ " + activeReminders, "board-card-date"));
        if (!metadata.getChildren().isEmpty()) item.getChildren().add(metadata);
        HBox actions = new HBox(4, button("Editar", "board-card-action", () -> editCard(card, column)),
                flexibleSpace(), button("↑", "board-card-action", () -> moveCard(card, column, -1)),
                button("↓", "board-card-action", () -> moveCard(card, column, 1)));
        actions.setAlignment(Pos.CENTER_LEFT);
        item.getChildren().add(actions);
        item.setOnDragDetected(event -> {
            item.getStyleClass().add("board-card-drag-preview");
            item.applyCss();
            SnapshotParameters parameters = new SnapshotParameters();
            parameters.setFill(Color.TRANSPARENT);
            WritableImage preview = item.snapshot(parameters, null);
            item.getStyleClass().remove("board-card-drag-preview");
            item.applyCss();
            var dragboard = item.startDragAndDrop(TransferMode.MOVE);
            ClipboardContent content = new ClipboardContent();
            content.putString(card.id);
            dragboard.setContent(content);
            dragboard.setDragView(preview, Math.clamp(event.getX(), 0, preview.getWidth()),
                    Math.clamp(event.getY(), 0, preview.getHeight()));
            item.pseudoClassStateChanged(DRAGGING, true);
            event.consume();
        });
        item.setOnDragDone(event -> item.pseudoClassStateChanged(DRAGGING, false));
        item.setOnDragOver(event -> {
            if (!card.id.equals(event.getDragboard().getString())
                    && board.card(space, event.getDragboard().getString()) != null) {
                event.acceptTransferModes(TransferMode.MOVE);
                boolean after = event.getY() >= item.getHeight() / 2;
                item.pseudoClassStateChanged(DROP_BEFORE, !after);
                item.pseudoClassStateChanged(DROP_AFTER, after);
            }
            event.consume();
        });
        item.setOnDragExited(event -> clearDropPosition(item));
        item.setOnDragDropped(event -> {
            clearDropPosition(item);
            List<BoardCard> destination = board.cards(space, column.id);
            int position = destination.indexOf(card);
            if (event.getY() >= item.getHeight() / 2) position++;
            BoardCard source = board.card(space, event.getDragboard().getString());
            if (source != null && source.columnId.equals(column.id)
                    && destination.indexOf(source) < position) position--;
            boolean moved = board.moveCard(space, event.getDragboard().getString(), column.id,
                    position);
            event.setDropCompleted(moved);
            event.consume();
            if (moved) changed.run();
        });
        return item;
    }

    private void clearDropPosition(VBox item) {
        item.pseudoClassStateChanged(DROP_BEFORE, false);
        item.pseudoClassStateChanged(DROP_AFTER, false);
    }

    private void createColumn() {
        Dialog<ButtonType> dialog = dialog("Nova coluna");
        TextField name = new TextField();
        name.setPromptText("Nome da coluna");
        name.getStyleClass().add("input-field");
        Label error = label("", "board-error");
        dialog.getDialogPane().setContent(new VBox(9, label("NOME", "eyebrow"), name, error));
        validateName(dialog, name, error);
        if (accepted(dialog)) {
            board.addColumn(space, name.getText());
            changed.run();
        }
    }

    private void editColumn(BoardColumn column) {
        Dialog<ButtonType> dialog = dialog("Editar coluna");
        TextField name = new TextField(column.title);
        name.getStyleClass().add("input-field");
        Label error = label("", "board-error");
        Button delete = button("Excluir coluna", "outline-button", () -> {
            dialog.close();
            if (space.columns.size() <= 1) {
                info("O quadro precisa de pelo menos uma coluna.");
                return;
            }
            BoardColumn destination = space.columns.stream()
                    .filter(item -> !item.id.equals(column.id)).findFirst().orElseThrow();
            if (confirm("Excluir coluna", "Os cards serão movidos para “" + destination.title + "”. Excluir esta coluna?")) {
                board.removeColumn(space, column.id);
                changed.run();
            }
        });
        dialog.getDialogPane().setContent(new VBox(11, label("NOME", "eyebrow"), name, error, delete));
        validateName(dialog, name, error);
        if (accepted(dialog)) {
            board.renameColumn(column, name.getText());
            changed.run();
        }
    }

    private void editCard(BoardCard card, BoardColumn defaultColumn) {
        new BoardCardEditor(space, board, changed, owner).edit(card, defaultColumn);
    }

    private String formatDate(String isoDate) {
        try { return LocalDate.parse(isoDate).format(CARD_DATE_FORMAT); }
        catch (RuntimeException invalid) { return isoDate; }
    }

    private String dueDateText(String isoDate) {
        try {
            LocalDate date = LocalDate.parse(isoDate);
            if (date.equals(LocalDate.now())) return "Hoje";
            if (date.equals(LocalDate.now().plusDays(1))) return "Amanhã";
            return date.format(CARD_DATE_FORMAT);
        } catch (RuntimeException invalid) {
            return isoDate;
        }
    }

    private boolean isDueSoon(String isoDate) {
        try { return !LocalDate.parse(isoDate).isAfter(LocalDate.now().plusDays(1)); }
        catch (RuntimeException invalid) { return false; }
    }

    static String tone(String title, int position) {
        String value = title == null ? "" : title.toLowerCase(Locale.ROOT);
        if (value.contains("conclu") || value.contains("resol") || value.contains("entreg")
                || value.contains("feito") || value.contains("done")) return "tone-success";
        if (value.contains("novo") || value.contains("bloqueado")) return "tone-danger";
        if (value.contains("atendimento") || value.contains("revis")) return "tone-warning";
        if (value.contains("andamento") || value.contains("progresso")) return "tone-info";
        return switch (Math.floorMod(position, 3)) {
            case 1 -> "tone-info";
            case 2 -> "tone-success";
            default -> "tone-warning";
        };
    }

    private void moveColumn(BoardColumn column, int offset) {
        board.moveColumn(space, column.id, offset);
        changed.run();
    }

    private void moveCard(BoardCard card, BoardColumn column, int offset) {
        board.moveCard(space, card.id, column.id, card.position + offset);
        changed.run();
    }

    private void validateName(Dialog<ButtonType> dialog, TextField field, Label error) {
        Button save = (Button) dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getLast());
        save.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (field.getText().isBlank() || field.getText().trim().length() > 160) {
                error.setText("Informe um título de até 160 caracteres.");
                event.consume();
            }
        });
    }

    private boolean accepted(Dialog<ButtonType> dialog) {
        return dialog.showAndWait().filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE).isPresent();
    }

    private Dialog<ButtonType> dialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Salvar", ButtonBar.ButtonData.OK_DONE));
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(490);
        return dialog;
    }

    private boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.initOwner(owner);
        ModalStyle.apply(alert);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private void info(String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        alert.initOwner(owner);
        ModalStyle.apply(alert);
        alert.showAndWait();
    }

    private Button button(String title, String style, Runnable action) {
        Button button = new Button(title);
        button.getStyleClass().add(style);
        button.setOnAction(event -> action.run());
        return button;
    }

    private Label label(String value, String style) {
        Label label = new Label(value);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        return label;
    }

    private Region flexibleSpace() {
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        return space;
    }

    private String preview(String description) {
        String singleLine = description.replaceAll("\\s+", " ").trim();
        return singleLine.length() <= 150 ? singleLine : singleLine.substring(0, 149) + "…";
    }
}
