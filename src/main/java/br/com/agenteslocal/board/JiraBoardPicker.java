package br.com.agenteslocal.board;

import br.com.agenteslocal.board.JiraBoardService.RemoteBoard;
import br.com.agenteslocal.board.JiraBoardService.Site;
import br.com.agenteslocal.window.UiIcons;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Presents the Jira boards that can be linked to the current Maestro project. */
public final class JiraBoardPicker {
    private final Stage owner;
    private final Site site;
    private final List<RemoteBoard> boards;
    private final Set<Long> linked;
    private final Runnable back;
    private final Consumer<List<RemoteBoard>> add;

    public JiraBoardPicker(Stage owner, Site site, List<RemoteBoard> boards, Set<Long> linked,
                           Runnable back, Consumer<List<RemoteBoard>> add) {
        this.owner = owner;
        this.site = site;
        this.boards = boards;
        this.linked = linked;
        this.back = back;
        this.add = add;
    }

    public void show() {
        Stage window = new Stage(StageStyle.TRANSPARENT);
        window.initOwner(owner);
        window.initModality(Modality.WINDOW_MODAL);
        VBox surface = new VBox();
        surface.getStyleClass().add("board-wizard-shell");
        surface.setMinWidth(760);
        surface.setPrefWidth(760);
        surface.setMaxWidth(760);

        Button close = new Button();
        close.setGraphic(UiIcons.icon("x", 17));
        close.setAccessibleText("Fechar janela");
        close.getStyleClass().add("board-wizard-close");
        close.setOnAction(event -> window.close());
        HBox header = new HBox(12,
                new VBox(5, label("Escolher quadros do Jira", "board-wizard-title"),
                        label("Quadros já adicionados aparecem desativados. Volte aqui quando quiser trazer mais.",
                                "board-wizard-subtitle")), grow(), close);
        header.setAlignment(Pos.TOP_LEFT);
        header.getStyleClass().add("board-wizard-header");
        double[] dragOffset = new double[2];
        header.setOnMousePressed(event -> {
            dragOffset[0] = event.getSceneX();
            dragOffset[1] = event.getSceneY();
        });
        header.setOnMouseDragged(event -> {
            window.setX(event.getScreenX() - dragOffset[0]);
            window.setY(event.getScreenY() - dragOffset[1]);
        });

        Label connected = label("● Conta Atlassian conectada · " + site.name(), "board-wizard-status");
        VBox rows = new VBox(8);
        List<CheckBox> choices = new ArrayList<>();
        for (RemoteBoard board : boards) {
            CheckBox choice = new CheckBox();
            VBox details = new VBox(4, label(board.name(), "board-wizard-option-title"),
                    label(site.name() + " · " + board.type(), "board-wizard-muted"));
            details.setPrefWidth(520);
            details.setMaxWidth(520);
            if (linked.contains(board.id()))
                choice.setGraphic(new HBox(12, details, grow(), label("Já adicionado", "board-wizard-tag")));
            else choice.setGraphic(details);
            choice.getStyleClass().add("board-wizard-board-choice");
            choice.setMaxWidth(Double.MAX_VALUE);
            choice.setMinHeight(62);
            choice.setPrefHeight(62);
            choice.setMaxHeight(62);
            choice.setDisable(linked.contains(board.id()));
            choices.add(choice);
            rows.getChildren().add(choice);
        }
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(Math.min(290, Math.max(95, boards.size() * 68)));
        scroll.setMaxHeight(290);
        scroll.getStyleClass().add("board-wizard-scroll");

        VBox readWrite = new VBox(5, label("Leitura e escrita", "board-wizard-option-title"),
                label("Movimentação de cards no Jira ainda não disponível.", "board-wizard-muted"));
        readWrite.getStyleClass().addAll("board-wizard-sync-option", "unavailable");
        VBox readOnly = new VBox(5, label("Somente leitura", "board-wizard-option-title"),
                label("Os agentes podem consultar. Nada muda no Jira.", "board-wizard-muted"));
        readOnly.getStyleClass().addAll("board-wizard-sync-option", "selected");
        HBox modes = new HBox(10, readWrite, readOnly);
        HBox.setHgrow(readWrite, Priority.ALWAYS);
        HBox.setHgrow(readOnly, Priority.ALWAYS);
        readWrite.setMaxWidth(Double.MAX_VALUE);
        readOnly.setMaxWidth(Double.MAX_VALUE);

        VBox body = new VBox(14, connected,
                label("Quadros disponíveis (marque quantos quiser)", "board-wizard-field-label"), scroll,
                label("Como sincronizar", "board-wizard-field-label"), modes);
        body.getStyleClass().add("board-wizard-body");

        Button backButton = button("Voltar", "board-wizard-back", () -> {
            window.close();
            Platform.runLater(back);
        });
        Button addButton = button("Adicionar quadros", "board-wizard-primary", () -> {
            List<RemoteBoard> selected = new ArrayList<>();
            for (int index = 0; index < boards.size(); index++)
                if (choices.get(index).isSelected()) selected.add(boards.get(index));
            if (selected.isEmpty()) return;
            window.close();
            add.accept(selected);
        });
        addButton.setDisable(true);
        for (CheckBox choice : choices) choice.selectedProperty().addListener((ignored, previous, value) -> {
            long count = choices.stream().filter(CheckBox::isSelected).count();
            addButton.setText("Adicionar " + count + (count == 1 ? " quadro" : " quadros"));
            addButton.setDisable(count == 0);
        });
        HBox footer = new HBox(12, backButton, grow(),
                label("Passo 3 de 3", "board-wizard-step"), grow(), addButton);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("board-wizard-footer");

        surface.getChildren().addAll(header, body, footer);
        StackPane frame = new StackPane(surface);
        frame.setPadding(new Insets(20));
        Scene scene = new Scene(frame);
        scene.setFill(Color.TRANSPARENT);
        scene.getStylesheets().add(getClass().getResource("/app.css").toExternalForm());
        window.setScene(scene);
        window.setOnShown(event -> {
            window.setX(owner.getX() + (owner.getWidth() - window.getWidth()) / 2);
            window.setY(owner.getY() + (owner.getHeight() - window.getHeight()) / 2);
        });
        window.show();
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

    private Region grow() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        return spacer;
    }
}
