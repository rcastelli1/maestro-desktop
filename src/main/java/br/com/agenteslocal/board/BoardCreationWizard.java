package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.BoardColumn;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.window.UiIcons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Screen;

import java.util.ArrayList;
import java.util.List;

/** Two-step board creation flow, with the connected Jira selector as the next step. */
public final class BoardCreationWizard {
    private final Project project;
    private final Stage owner;
    private final Runnable changed;
    private final Runnable connectJira;
    private final boolean jiraConnected;
    private final Stage window = new Stage(StageStyle.TRANSPARENT);
    private final VBox surface = new VBox();
    private String source = "maestro";
    private Template template = Template.SIMPLE;
    private String draftName = "";
    private boolean agentsCanMoveCards = true;

    public BoardCreationWizard(Project project, Stage owner, Runnable changed,
                               Runnable connectJira, boolean jiraConnected) {
        this.project = project;
        this.owner = owner;
        this.changed = changed;
        this.connectJira = connectJira;
        this.jiraConnected = jiraConnected;
        window.initOwner(owner);
        window.initModality(Modality.WINDOW_MODAL);
        surface.getStyleClass().add("board-wizard-shell");
        surface.setMinWidth(560);
        surface.setPrefWidth(560);
        surface.setMaxWidth(560);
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
    }

    public void show() {
        showOrigin();
        window.show();
    }

    private void showOrigin() {
        TextField name = new TextField(draftName);
        name.setPromptText("Ex.: Lançamento do app");
        name.getStyleClass().addAll("input-field", "board-wizard-input");
        name.textProperty().addListener((ignored, previous, value) -> draftName = value);
        Label error = label("", "board-error");
        VBox nameSection = new VBox(8, label("NOME DO QUADRO", "eyebrow"), name, error);

        List<Button> options = new ArrayList<>();
        Button maestro = sourceOption("maestro", "Maestro",
                "Quadro pessoal e local. Os agentes consultam e podem mover cards pelo chat.",
                "Local · sem conta", true, options);
        Button jira = sourceOption("jira", "Jira", "Traga os quadros da sua conta Atlassian.",
                jiraConnected ? "Conta conectada" : "Conectar com Atlassian", true, options);
        Button trello = sourceOption("trello", "Trello", "Quadros, listas e cards.",
                "Integração em breve", false, options);
        Button linear = sourceOption("linear", "Linear", "Times, ciclos e issues.",
                "Integração em breve", false, options);
        Button clickup = sourceOption("clickup", "ClickUp", "Espaços, listas e tarefas.",
                "Integração em breve", false, options);

        nameSection.setManaged("maestro".equals(source));
        nameSection.setVisible("maestro".equals(source));
        for (Button option : List.of(maestro, jira, trello, linear, clickup))
            option.setOnAction(event -> {
                source = (String) option.getUserData();
                options.forEach(button -> button.getStyleClass().remove("selected"));
                option.getStyleClass().add("selected");
                boolean local = "maestro".equals(source);
                nameSection.setManaged(local);
                nameSection.setVisible(local);
            });
        VBox body = new VBox(10, nameSection, label("ONDE CRIAR", "eyebrow"),
                maestro, jira, trello, linear, clickup);
        body.getStyleClass().add("board-wizard-body");
        render("Novo quadro", "Escolha onde o quadro vai viver. Você pode criar quantos quiser, de qualquer origem.",
                body, "Cancelar", window::close, "Passo 1 de 2", "Continuar", () -> {
                    if ("maestro".equals(source)) {
                        if (draftName.trim().isBlank() || draftName.trim().length() > 100) {
                            error.setText("Informe um nome de até 100 caracteres.");
                            name.requestFocus();
                            return;
                        }
                        showMaestro();
                    } else showJira();
                });
    }

    private Button sourceOption(String id, String name, String description, String status,
                                boolean available, List<Button> options) {
        Label title = label(name, "board-wizard-option-title");
        Label summary = label(description, "board-wizard-muted");
        Label state = label(status, available ? "board-wizard-status" : "board-wizard-muted");
        VBox text = new VBox(4, title, summary, state);
        text.setPrefWidth(390);
        text.setMaxWidth(390);
        HBox contents = new HBox(12, BoardProviderIcon.create(id, 36), text);
        contents.setAlignment(Pos.CENTER_LEFT);
        Button option = new Button();
        option.setGraphic(contents);
        option.setUserData(id);
        option.getStyleClass().add("board-wizard-option");
        option.setMaxWidth(Double.MAX_VALUE);
        int height = id.equals("maestro") ? 94 : 76;
        option.setMinHeight(height);
        option.setPrefHeight(height);
        option.setMaxHeight(height);
        option.setDisable(!available);
        if (id.equals(source)) option.getStyleClass().add("selected");
        options.add(option);
        return option;
    }

    private void showMaestro() {
        TextField name = new TextField(draftName);
        name.setPromptText("Nome do quadro");
        name.setMaxWidth(Double.MAX_VALUE);
        name.getStyleClass().addAll("input-field", "board-wizard-input");
        name.textProperty().addListener((ignored, previous, value) -> draftName = value);
        Label error = label("", "board-error");

        List<Button> templates = new ArrayList<>();
        Button simple = templateOption(Template.SIMPLE, "Kanban simples", "O básico para começar.",
                List.of("A fazer", "Em andamento", "Concluído"), templates);
        Button sprint = templateOption(Template.SPRINT, "Sprint", "Para ciclos semanais.",
                List.of("Backlog", "Esta semana", "Em revisão", "Entregue"), templates);
        Button blank = templateOption(Template.BLANK, "Em branco", "Crie as colunas depois.",
                List.of("Sem colunas"), templates);
        HBox templateRow = new HBox(10, simple, sprint, blank);
        for (Button choice : templates) HBox.setHgrow(choice, Priority.ALWAYS);

        ToggleButton move = new ToggleButton("●");
        move.getStyleClass().add("board-wizard-switch");
        move.setSelected(agentsCanMoveCards);
        move.setAlignment(agentsCanMoveCards ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        move.selectedProperty().addListener((ignored, previous, selected) -> {
            agentsCanMoveCards = selected;
            move.setAlignment(selected ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        });
        HBox permission = new HBox(12,
                new VBox(4, label("Agentes podem mover cards", "board-wizard-option-title"),
                        label("Permite consultar e mover cards pelo chat.", "board-wizard-muted")),
                grow(), move);
        permission.setAlignment(Pos.CENTER_LEFT);
        permission.getStyleClass().add("board-wizard-permission");

        VBox body = new VBox(12, label("Nome do quadro", "board-wizard-field-label"), name, error,
                label("Modelo de colunas", "board-wizard-field-label"), templateRow, permission);
        body.getStyleClass().add("board-wizard-body");
        render("Novo quadro Maestro", "Um quadro pessoal. Escolha um nome e um modelo de colunas.",
                body, "Voltar", this::showOrigin, "Passo 2 de 2", "Criar quadro", () -> {
                    String title = draftName.trim();
                    if (title.isBlank() || title.length() > 100) {
                        error.setText("Informe um nome de até 100 caracteres.");
                        name.requestFocus();
                        return;
                    }
                    BoardSpace board = new BoardSpace();
                    board.name = title;
                    board.agentsCanMoveCards = agentsCanMoveCards;
                    board.allowEmptyColumns = template == Template.BLANK;
                    for (String columnName : template.columns) {
                        BoardColumn column = new BoardColumn();
                        column.title = columnName;
                        board.columns.add(column);
                    }
                    board.normalize();
                    project.boards.add(board);
                    project.activeBoardId = board.id;
                    window.close();
                    changed.run();
                });
    }

    private Button templateOption(Template value, String title, String description,
                                  List<String> columns, List<Button> options) {
        FlowPane tags = new FlowPane(4, 4);
        for (String column : columns) tags.getChildren().add(label(column, "board-wizard-tag"));
        VBox content = new VBox(7, label(title, "board-wizard-option-title"),
                label(description, "board-wizard-muted"), tags);
        content.setPrefWidth(130);
        content.setMaxWidth(130);
        Button option = new Button();
        option.setGraphic(content);
        option.setMaxWidth(Double.MAX_VALUE);
        option.setMinHeight(125);
        option.setPrefHeight(125);
        option.setMaxHeight(125);
        option.getStyleClass().add("board-wizard-template");
        if (template == value) option.getStyleClass().add("selected");
        option.setOnAction(event -> {
            template = value;
            options.forEach(button -> button.getStyleClass().remove("selected"));
            option.getStyleClass().add("selected");
        });
        options.add(option);
        return option;
    }

    private void showJira() {
        VBox account = new VBox(9,
                label("Conta Atlassian", "board-wizard-field-label"),
                label("O Maestro abre a autorização da Atlassian no navegador. Confira o nome Maestro e selecione apenas o site Jira desejado.",
                        "board-wizard-muted"),
                label("O conector solicita leitura do Jira. Edição e movimentação no Jira ainda não estão disponíveis nesta integração.",
                        "board-wizard-muted"));
        account.getStyleClass().add("board-wizard-account");
        VBox body = new VBox(account);
        body.getStyleClass().add("board-wizard-body");
        render("Conectar ao Jira", "Entre com sua conta para selecionar os quadros disponíveis.",
                body, "Voltar", this::showOrigin, "Passo 2 de 3", "Conectar e continuar", () -> {
                    window.close();
                    javafx.application.Platform.runLater(connectJira);
                });
    }

    private void render(String title, String subtitle, Node body,
                        String backText, Runnable back, String step, String actionText, Runnable action) {
        Label titleLabel = label(title, "board-wizard-title");
        Label subtitleLabel = label(subtitle, "board-wizard-subtitle");
        Button close = new Button();
        close.setGraphic(UiIcons.icon("x", 17));
        close.setAccessibleText("Fechar janela");
        close.getStyleClass().add("board-wizard-close");
        close.setOnAction(event -> window.close());
        HBox heading = new HBox(12, new VBox(5, titleLabel, subtitleLabel), grow(), close);
        heading.setAlignment(Pos.TOP_LEFT);
        heading.getStyleClass().add("board-wizard-header");
        double[] dragOffset = new double[2];
        heading.setOnMousePressed(event -> {
            dragOffset[0] = event.getSceneX();
            dragOffset[1] = event.getSceneY();
        });
        heading.setOnMouseDragged(event -> {
            window.setX(event.getScreenX() - dragOffset[0]);
            window.setY(event.getScreenY() - dragOffset[1]);
        });
        Button backButton = button(backText, "board-wizard-back", back);
        Button nextButton = button(actionText, "board-wizard-primary", action);
        HBox footer = new HBox(12, backButton, grow(), label(step, "board-wizard-step"), grow(), nextButton);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("board-wizard-footer");
        ScrollPane bodyScroll = new ScrollPane(body);
        bodyScroll.setFitToWidth(true);
        bodyScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        bodyScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        bodyScroll.setMaxHeight(Math.max(240,
                Screen.getPrimary().getVisualBounds().getHeight() - 250));
        bodyScroll.getStyleClass().add("board-wizard-body-scroll");
        surface.getChildren().setAll(heading, bodyScroll, footer);
        if (window.isShowing()) window.sizeToScene();
    }

    private Button button(String text, String style, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add(style);
        button.setOnAction(event -> action.run());
        return button;
    }

    private Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        label.setWrapText(true);
        return label;
    }

    private Region grow() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    private enum Template {
        SIMPLE(List.of("A fazer", "Em andamento", "Concluído")),
        SPRINT(List.of("Backlog", "Esta semana", "Em revisão", "Entregue")),
        BLANK(List.of());

        private final List<String> columns;

        Template(List<String> columns) { this.columns = columns; }
    }
}
