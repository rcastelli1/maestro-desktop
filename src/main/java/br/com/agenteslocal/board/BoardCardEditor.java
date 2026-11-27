package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.BoardCard;
import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardReminder;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.window.ModalStyle;
import javafx.event.ActionEvent;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.web.HTMLEditor;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/** Edits a Maestro card with formatted text, dates, and any number of reminders. */
final class BoardCardEditor {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm");
    private final BoardSpace space;
    private final BoardService board;
    private final Runnable changed;
    private final Stage owner;

    BoardCardEditor(BoardSpace space, BoardService board, Runnable changed, Stage owner) {
        this.space = space;
        this.board = board;
        this.changed = changed;
        this.owner = owner;
    }

    void edit(BoardCard card, BoardColumn defaultColumn) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(card == null ? "Novo card" : "Editar card");
        dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Salvar", ButtonBar.ButtonData.OK_DONE));
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(760);

        TextField title = field(card == null ? "" : card.title, "Título do card");
        HTMLEditor description = new HTMLEditor();
        description.setHtmlText(RichTextContent.editorHtml(card));
        description.setPrefHeight(250);
        description.getStyleClass().add("board-rich-editor");

        ComboBox<BoardColumn> columns = new ComboBox<>();
        columns.getItems().addAll(space.columns);
        columns.setConverter(new StringConverter<>() {
            @Override public String toString(BoardColumn column) { return column == null ? "" : column.title; }
            @Override public BoardColumn fromString(String value) { return null; }
        });
        columns.setValue(card == null ? defaultColumn : board.column(space, card.columnId));
        columns.setMaxWidth(Double.MAX_VALUE);

        DatePicker start = datePicker(card == null ? "" : card.startDate);
        DatePicker due = datePicker(card == null ? "" : card.dueDate);
        HBox dates = new HBox(12, dateField("DATA DE INÍCIO", start), dateField("DATA LIMITE", due));

        VBox reminderRows = new VBox(9);
        List<ReminderFields> reminders = new ArrayList<>();
        if (card != null) for (BoardReminder reminder : card.reminders)
            addReminder(reminderRows, reminders, reminder);
        Button addReminder = button("+ Adicionar lembrete", () ->
                addReminder(reminderRows, reminders, newReminder(title.getText())));
        addReminder.getStyleClass().add("outline-button");
        Label error = label("", "board-error");
        VBox content = new VBox(13,
                label("TÍTULO", "eyebrow"), title,
                label("DESCRIÇÃO FORMATADA", "eyebrow"), description,
                label("COLUNA", "eyebrow"), columns,
                dates,
                label("LEMBRETES NO COMPUTADOR", "eyebrow"), reminderRows, addReminder, error);
        content.getStyleClass().add("board-card-editor-body");
        if (card != null) {
            Button delete = button("Excluir card", () -> {
                if (!confirm("Excluir card", "Excluir “" + card.title + "”?")) return;
                board.removeCard(space, card.id);
                dialog.close();
                changed.run();
            });
            delete.getStyleClass().add("danger-button");
            content.getChildren().add(delete);
        }
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(620);
        scroll.setMaxHeight(620);
        scroll.getStyleClass().add("board-card-editor-scroll");
        dialog.getDialogPane().setContent(scroll);

        Draft[] draft = new Draft[1];
        Button save = (Button) dialog.getDialogPane().lookupButton(dialog.getDialogPane().getButtonTypes().getLast());
        save.addEventFilter(ActionEvent.ACTION, event -> {
            try {
                draft[0] = readDraft(title, description, columns, start, due, reminders);
                error.setText("");
            } catch (IllegalArgumentException invalid) {
                error.setText(invalid.getMessage());
                event.consume();
            }
        });
        if (dialog.showAndWait().filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE).isEmpty()) return;
        Draft saved = draft[0];
        if (saved == null) return;
        BoardCard target = card == null
                ? board.addCard(space, saved.column().id, saved.title(), saved.plainText()) : card;
        if (card != null) board.editCard(target, saved.title(), saved.plainText());
        target.descriptionHtml = saved.html();
        target.startDate = saved.startDate();
        target.dueDate = saved.dueDate();
        target.reminders = saved.reminders();
        if (card != null && !saved.column().id.equals(card.columnId))
            board.moveCard(space, card.id, saved.column().id, board.cards(space, saved.column().id).size());
        changed.run();
    }

    private Draft readDraft(TextField title, HTMLEditor description, ComboBox<BoardColumn> columns,
                            DatePicker start, DatePicker due, List<ReminderFields> rows) {
        String name = title.getText().strip();
        if (name.isBlank() || name.length() > 160) throw new IllegalArgumentException("Informe um título de até 160 caracteres.");
        if (columns.getValue() == null) throw new IllegalArgumentException("Escolha uma coluna.");
        LocalDate startValue = selectedDate(start);
        LocalDate dueValue = selectedDate(due);
        if (startValue != null && dueValue != null && dueValue.isBefore(startValue))
            throw new IllegalArgumentException("A data limite deve ser igual ou posterior ao início.");
        List<BoardReminder> parsedReminders = new ArrayList<>();
        for (ReminderFields row : rows) {
            String message = row.text().getText().strip();
            if (message.isBlank()) throw new IllegalArgumentException("Escreva o texto de cada lembrete.");
            LocalDate reminderDate = selectedDate(row.date());
            if (reminderDate == null) throw new IllegalArgumentException("Escolha a data do lembrete.");
            LocalTime time;
            try { time = LocalTime.parse(row.time().getText().strip(), TIME_FORMAT); }
            catch (DateTimeParseException invalid) {
                throw new IllegalArgumentException("Informe o horário do lembrete como HH:mm.");
            }
            long at = reminderDate.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (row.enabled().isSelected() && at <= System.currentTimeMillis())
                throw new IllegalArgumentException("Um lembrete ativo precisa de data e horário futuros.");
            BoardReminder reminder = new BoardReminder();
            reminder.id = row.id();
            reminder.text = message;
            reminder.nextAt = at;
            reminder.repeat = row.repeat().getValue().code;
            reminder.enabled = row.enabled().isSelected();
            parsedReminders.add(reminder);
        }
        String html = description.getHtmlText();
        return new Draft(name, RichTextContent.plainText(html), html,
                columns.getValue(), startValue == null ? "" : startValue.toString(),
                dueValue == null ? "" : dueValue.toString(), parsedReminders);
    }

    private void addReminder(VBox host, List<ReminderFields> rows, BoardReminder reminder) {
        TextField text = field(reminder.text, "Texto da notificação");
        DatePicker date = datePicker(reminder.nextAt <= 0 ? "" :
                Instant.ofEpochMilli(reminder.nextAt).atZone(ZoneId.systemDefault()).toLocalDate().toString());
        TextField time = field(reminder.nextAt <= 0 ? "09:00" :
                Instant.ofEpochMilli(reminder.nextAt).atZone(ZoneId.systemDefault()).toLocalTime().format(TIME_FORMAT), "HH:mm");
        time.setPrefWidth(82);
        time.setMaxWidth(82);
        ComboBox<RepeatOption> repeat = new ComboBox<>();
        repeat.getItems().addAll(RepeatOption.values());
        repeat.setValue(RepeatOption.from(reminder.repeat));
        repeat.setPrefWidth(145);
        CheckBox enabled = new CheckBox("Ativo");
        enabled.setSelected(reminder.enabled);
        Button remove = button("Remover", () -> { });
        remove.getStyleClass().add("outline-button");
        HBox controls = new HBox(8, date, time, repeat, enabled, remove);
        controls.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(date, Priority.ALWAYS);
        VBox panel = new VBox(8, text, controls);
        panel.getStyleClass().add("board-reminder-row");
        ReminderFields fields = new ReminderFields(reminder.id, text, date, time, repeat, enabled);
        rows.add(fields);
        host.getChildren().add(panel);
        remove.setOnAction(event -> { rows.remove(fields); host.getChildren().remove(panel); });
    }

    private LocalDate selectedDate(DatePicker picker) {
        String typed = picker.getEditor().getText();
        if (typed == null || typed.isBlank()) return null;
        try { return LocalDate.parse(typed.strip(), DATE_FORMAT); }
        catch (DateTimeParseException invalid) {
            throw new IllegalArgumentException("Informe a data como dd/mm/aaaa.");
        }
    }

    private BoardReminder newReminder(String title) {
        BoardReminder reminder = new BoardReminder();
        reminder.text = title.isBlank() ? "Lembrete do card" : "Lembrete: " + title.strip();
        LocalDateTime next = LocalDate.now().atTime(9, 0);
        if (!next.isAfter(LocalDateTime.now())) next = next.plusDays(1);
        reminder.nextAt = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return reminder;
    }

    private DatePicker datePicker(String isoDate) {
        LocalDate selected = isoDate == null || isoDate.isBlank() ? null : LocalDate.parse(isoDate);
        DatePicker picker = new DatePicker(selected);
        picker.setConverter(new StringConverter<>() {
            @Override public String toString(LocalDate date) { return date == null ? "" : DATE_FORMAT.format(date); }
            @Override public LocalDate fromString(String text) {
                return text == null || text.isBlank() ? null : LocalDate.parse(text.strip(), DATE_FORMAT);
            }
        });
        picker.setPromptText("dd/mm/aaaa");
        picker.getEditor().setText(selected == null ? "" : DATE_FORMAT.format(selected));
        picker.setMaxWidth(Double.MAX_VALUE);
        return picker;
    }

    private VBox dateField(String title, DatePicker picker) {
        VBox field = new VBox(7, label(title, "eyebrow"), picker);
        HBox.setHgrow(field, Priority.ALWAYS);
        field.setMaxWidth(Double.MAX_VALUE);
        return field;
    }

    private TextField field(String value, String prompt) {
        TextField field = new TextField(value);
        field.setPromptText(prompt);
        field.getStyleClass().add("input-field");
        return field;
    }

    private Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private Button button(String text, Runnable action) {
        Button button = new Button(text);
        button.setOnAction(event -> action.run());
        return button;
    }

    private boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title);
        alert.initOwner(owner);
        ModalStyle.apply(alert);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    private enum RepeatOption {
        NONE("none", "Não repetir"), DAILY("daily", "Todo dia"),
        WEEKLY("weekly", "Toda semana"), MONTHLY("monthly", "Todo mês");

        private final String code;
        private final String label;

        RepeatOption(String code, String label) { this.code = code; this.label = label; }
        @Override public String toString() { return label; }
        static RepeatOption from(String code) {
            for (RepeatOption option : values()) if (option.code.equals(code)) return option;
            return NONE;
        }
    }

    private record ReminderFields(String id, TextField text, DatePicker date, TextField time,
                                  ComboBox<RepeatOption> repeat, CheckBox enabled) { }
    private record Draft(String title, String plainText, String html, BoardColumn column,
                         String startDate, String dueDate, List<BoardReminder> reminders) { }
}
