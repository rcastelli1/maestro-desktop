package br.com.agenteslocal.board;

import br.com.agenteslocal.window.ModalStyle;
import br.com.agenteslocal.model.WorkspaceData.BoardSpace;
import br.com.agenteslocal.model.WorkspaceData.JiraBoardLink;
import br.com.agenteslocal.model.WorkspaceData.Project;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.AccessibleRole;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.awt.Desktop;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Combines any number of Maestro boards and linked Jira boards in one project. */
public final class BoardWorkspaceView {
    private final Project project;
    private final Stage owner;
    private final JiraBoardService jira;
    private final Runnable changed;
    private final Map<String, JiraBoardService.Snapshot> snapshots = new HashMap<>();
    private final Map<String, Instant> synchronizedAt = new HashMap<>();
    private final Map<String, String> loadErrors = new HashMap<>();
    private final Set<String> loading = new HashSet<>();
    private String status = "";
    private boolean connected;
    private boolean connecting;
    private boolean cancelingConnection;
    private String searchQuery = "";
    private String providerFilter = "todos";
    private boolean gallery = true;

    public BoardWorkspaceView(Project project, Stage owner, JiraBoardService jira, Runnable changed) {
        this.project = project;
        this.owner = owner;
        this.jira = jira;
        this.changed = changed;
    }

    public Project project() { return project; }

    public Node render() {
        if (!gallery) return detailPage();
        return galleryPage();
    }

    private Node galleryPage() {
        VBox page = new VBox(20);
        page.getStyleClass().addAll("page", "board-workspace", "board-gallery");

        Label introduction = label("Crie quantos quadros quiser: pessoais do Maestro ou sincronizados com Jira. "
                + "Trello, Linear e ClickUp estão planejados.", "subtitle");
        introduction.setWrapText(true);
        introduction.setMaxWidth(630);
        VBox heading = new VBox(5, label("Quadros", "page-title"), introduction);
        HBox header = new HBox(12, heading, grow(), newBoardButton());
        header.setAlignment(Pos.CENTER_LEFT);
        page.getChildren().add(header);

        VBox boardGrid = navigator();
        HBox workspace = new HBox(20, boardGrid, connections());
        workspace.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(boardGrid, Priority.ALWAYS);
        page.getChildren().add(workspace);

        ScrollPane scroll = new ScrollPane(page);
        scroll.getStyleClass().add("board-gallery-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        return scroll;
    }

    private Node detailPage() {
        VBox page = new VBox(20);
        page.getStyleClass().addAll("page", "board-workspace", "board-detail-page");
        Button back = button("‹  Quadros", "board-back-button", () -> {
            gallery = true;
            changed.run();
        });
        page.getChildren().add(back);
        VBox detail = selectedBoard();
        VBox.setVgrow(detail, Priority.ALWAYS);
        page.getChildren().add(detail);
        return page;
    }

    private Button newBoardButton() {
        Button button = new Button("+ Novo quadro");
        button.getStyleClass().add("primary-button");
        button.setOnAction(event -> new BoardCreationWizard(project, owner, () -> {
            gallery = false;
            changed.run();
        },
                this::connectJira, connected).show());
        return button;
    }

    private VBox navigator() {
        VBox panel = new VBox(14);
        panel.getStyleClass().add("board-gallery-main");
        panel.setMinWidth(0);

        TextField search = new TextField(searchQuery);
        search.setPromptText("Buscar quadros");
        search.getStyleClass().addAll("input-field", "board-gallery-search");
        panel.getChildren().add(search);

        FlowPane boardList = new FlowPane(12, 12);
        boardList.getStyleClass().add("board-gallery-grid");
        boardList.setMaxWidth(Double.MAX_VALUE);
        boardList.prefWrapLengthProperty().bind(panel.widthProperty());
        Map<String, Button> filterButtons = new HashMap<>();
        FlowPane filters = new FlowPane(6, 6);
        filters.getChildren().addAll(
                filterButton("todos", "Todos " + (project.boards.size() + project.jiraBoards.size()), boardList, filterButtons),
                filterButton("maestro", "Maestro " + project.boards.size(), boardList, filterButtons),
                filterButton("jira", "Jira " + project.jiraBoards.size(), boardList, filterButtons),
                filterButton("trello", "Trello 0", boardList, filterButtons),
                filterButton("linear", "Linear 0", boardList, filterButtons),
                filterButton("clickup", "ClickUp 0", boardList, filterButtons));
        panel.getChildren().add(filters);

        search.textProperty().addListener((ignored, oldValue, newValue) -> {
            searchQuery = newValue;
            refreshBoardList(boardList);
        });
        refreshBoardList(boardList);
        panel.getChildren().add(boardList);
        return panel;
    }

    private Button filterButton(String provider, String title, FlowPane boardList, Map<String, Button> buttons) {
        Button filter = button(title, "board-filter-chip", () -> {
            providerFilter = provider;
            buttons.forEach((key, value) -> value.getStyleClass().remove("selected"));
            buttons.get(provider).getStyleClass().add("selected");
            refreshBoardList(boardList);
        });
        if (provider.equals(providerFilter)) filter.getStyleClass().add("selected");
        buttons.put(provider, filter);
        return filter;
    }

    private void refreshBoardList(FlowPane list) {
        list.getChildren().clear();
        String query = searchQuery.strip().toLowerCase(java.util.Locale.ROOT);
        int visible = 0;
        if (providerFilter.equals("todos") || providerFilter.equals("maestro")) {
            for (BoardSpace space : project.boards) {
                if (!space.name.toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
                VBox tile = boardTile(space.id, "maestro", space.name, "Pessoal",
                        space.cards.size(), space.columns.size(), "Somente neste computador");
                sizeGalleryTile(tile, list);
                list.getChildren().add(tile);
                visible++;
            }
        }
        if (providerFilter.equals("todos") || providerFilter.equals("jira")) {
            for (JiraBoardLink link : project.jiraBoards) {
                if (!(boardName(link) + " " + link.siteName).toLowerCase(java.util.Locale.ROOT).contains(query)) continue;
                JiraBoardService.Snapshot snapshot = snapshots.get(link.id);
                int count = snapshot == null ? -1 : snapshot.issues().size();
                int columns = snapshot == null ? -1 : JiraBoardService.group(snapshot).size();
                String sync = synchronizedAt.containsKey(link.id)
                        ? synchronizedLabel(synchronizedAt.get(link.id)) : "Abra para carregar os cards";
                VBox tile = boardTile(link.id, "jira", boardName(link), link.boardType,
                        count, columns, sync + " · Somente leitura");
                sizeGalleryTile(tile, list);
                list.getChildren().add(tile);
                visible++;
            }
        }
        if (visible == 0) list.getChildren().add(label(
                providerFilter.equals("todos") || providerFilter.equals("maestro") || providerFilter.equals("jira")
                        ? "Nenhum quadro encontrado." : "Integração ainda não disponível.", "board-empty"));
        if (providerFilter.equals("todos") || providerFilter.equals("maestro")) {
            Button add = newBoardButton();
            add.setText("+\nNovo quadro");
            add.getStyleClass().remove("primary-button");
            add.getStyleClass().add("board-gallery-add");
            sizeGalleryTile(add, list);
            list.getChildren().add(add);
        }
    }

    private void sizeGalleryTile(Region tile, FlowPane grid) {
        tile.setMinWidth(240);
        tile.setMaxWidth(440);
        tile.prefWidthProperty().bind(Bindings.createDoubleBinding(
                () -> Math.min(440, Math.max(240, (grid.getWidth() - 24) / 2)), grid.widthProperty()));
    }

    private VBox boardTile(String id, String provider, String name, String detail,
                           int cardCount, int columnCount, String footer) {
        Label nameLabel = label(name, "board-nav-title");
        nameLabel.setWrapText(false);
        nameLabel.setMinWidth(0);
        nameLabel.setMaxWidth(Double.MAX_VALUE);
        nameLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        Label detailLabel = label(detail, "board-nav-detail");
        detailLabel.setWrapText(false);
        detailLabel.setMinWidth(0);
        detailLabel.setMaxWidth(Double.MAX_VALUE);
        detailLabel.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        VBox text = new VBox(3, nameLabel, detailLabel);
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(0);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        Label badge = label(providerName(provider), "board-provider-badge");
        HBox top = new HBox(10, BoardProviderIcon.create(provider, 38), text, badge);
        top.setAlignment(Pos.CENTER_LEFT);
        HBox bar = new HBox(2);
        bar.getStyleClass().add("board-gallery-progress");
        for (int index = 0; index < Math.max(3, Math.min(columnCount, 5)); index++) {
            Region segment = new Region();
            segment.getStyleClass().addAll("board-gallery-segment", "tone-" + index);
            HBox.setHgrow(segment, Priority.ALWAYS);
            segment.setMaxWidth(Double.MAX_VALUE);
            bar.getChildren().add(segment);
        }
        Label count = label(cardCount < 0 ? "Cards ao abrir" : cardCount + (cardCount == 1 ? " card" : " cards"),
                "board-gallery-count");
        Label columns = label(columnCount < 0 ? "Jira" : columnCount + " colunas", "board-gallery-count");
        HBox metrics = new HBox(count, grow(), columns);
        Label source = label("● " + footer, "board-gallery-footer");
        if (!provider.equals("maestro")) source.getStyleClass().add("remote");
        VBox tile = new VBox(10, top, bar, metrics, source);
        tile.getStyleClass().add("board-gallery-tile");
        tile.setAccessibleRole(AccessibleRole.BUTTON);
        tile.setAccessibleText("Abrir quadro " + name);
        tile.setFocusTraversable(true);
        Runnable select = () -> {
            project.activeBoardId = id;
            gallery = false;
            changed.run();
        };
        tile.setOnMouseClicked(event -> select.run());
        tile.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) select.run();
        });
        return tile;
    }

    private VBox connections() {
        VBox card = new VBox(12);
        card.getStyleClass().add("board-connections");
        card.setMinWidth(220);
        card.setPrefWidth(238);
        card.setMaxWidth(250);
        card.getChildren().add(label("CONEXÕES", "eyebrow"));
        card.getChildren().add(connectionRow("jira", "Jira",
                project.jiraBoards.isEmpty() ? (connected ? "Conectado" : "Não conectado")
                        : project.jiraBoards.size() + (project.jiraBoards.size() == 1 ? " quadro" : " quadros"),
                connected));
        for (String provider : List.of("trello", "linear", "clickup"))
            card.getChildren().add(connectionRow(provider, providerName(provider), "Em breve", false));
        card.getChildren().add(label("Quadros conectados sincronizam com a ferramenta de origem. "
                + "Os agentes podem consultar os cards pelo chat.", "board-connections-note"));
        return card;
    }

    private HBox connectionRow(String provider, String name, String statusText, boolean active) {
        Label statusLabel = label((active ? "● " : "○ ") + statusText,
                active ? "board-connection-active" : "board-nav-detail");
        HBox row = new HBox(8, BoardProviderIcon.create(provider, 26),
                label(name, "board-connection-name"), grow(), statusLabel);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private String providerName(String provider) {
        return switch (provider) {
            case "maestro" -> "Maestro";
            case "trello" -> "Trello";
            case "linear" -> "Linear";
            case "clickup" -> "ClickUp";
            default -> provider;
        };
    }

    private String boardName(JiraBoardLink link) {
        return link.displayName == null || link.displayName.isBlank() ? link.boardName : link.displayName;
    }

    private Label boardTitle(String name) {
        Label title = label(name, "board-detail-title");
        title.setWrapText(false);
        title.setMinWidth(0);
        title.setMaxWidth(430);
        title.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        title.setTooltip(new Tooltip(name));
        return title;
    }

    private VBox selectedBoard() {
        VBox detail = new VBox(18);
        detail.getStyleClass().add("board-selected");
        HBox.setHgrow(detail, Priority.ALWAYS);
        BoardSpace local = project.board(project.activeBoardId);
        if (local != null) {
            BoardView board = new BoardView(local, changed, owner);
            HBox actions = new HBox(8,
                    button("Renomear", "outline-button", () -> renameLocal(local)),
                    button("Excluir quadro", "outline-button", () -> deleteLocal(local)),
                    button("+ Novo card", "outline-button", board::createCard),
                    button("+ Nova coluna", "primary-button", board::createNewColumn));
            actions.setAlignment(Pos.CENTER_RIGHT);
            String subtitle = "Pessoal · " + local.cards.size() + (local.cards.size() == 1 ? " card" : " cards")
                    + " · Somente neste computador";
            detail.getChildren().add(detailHeader("maestro", local.name, subtitle, actions));
            Node columns = board.renderColumns();
            VBox.setVgrow(columns, Priority.ALWAYS);
            detail.getChildren().add(columns);
            return detail;
        }

        JiraBoardLink link = project.jiraBoards.stream()
                .filter(item -> item.id.equals(project.activeBoardId)).findFirst().orElse(null);
        if (link == null) return detail;
        JiraBoardService.Snapshot snapshot = snapshots.get(link.id);
        Button addCard = button("+ Novo card", "outline-button", () -> { });
        Button addColumn = button("+ Nova coluna", "outline-button", () -> { });
        addCard.setDisable(true);
        addColumn.setDisable(true);
        addCard.setTooltip(new Tooltip("A criação de cards no Jira ainda não está disponível."));
        addColumn.setTooltip(new Tooltip("As colunas deste quadro são gerenciadas no Jira."));
        HBox actions = new HBox(8,
                button("Sincronizar agora", "outline-button", () -> refresh(link)),
                button("Renomear", "outline-button", () -> renameJira(link)),
                button("Excluir quadro", "outline-button", () -> removeJira(link)), addCard, addColumn);
        actions.setAlignment(Pos.CENTER_RIGHT);
        String type = link.boardType == null || link.boardType.isBlank() ? "Quadro Jira"
                : Character.toUpperCase(link.boardType.charAt(0)) + link.boardType.substring(1);
        String sync = synchronizedAt.containsKey(link.id) ? synchronizedLabel(synchronizedAt.get(link.id))
                : "Ainda não sincronizado";
        String subtitle = type + " · " + (snapshot == null ? "Cards ainda não carregados"
                : snapshot.issues().size() + " cards") + " · " + sync + " · Somente leitura";
        detail.getChildren().add(detailHeader("jira", boardName(link), subtitle, actions));
        if (!status.isBlank()) detail.getChildren().add(label(status, "board-status"));
        String loadError = loadErrors.get(link.id);
        if (loadError != null) {
            Label error = label("Não foi possível carregar este quadro: " + loadError, "board-status");
            error.setWrapText(true);
            detail.getChildren().add(error);
            detail.getChildren().add(new HBox(8,
                    button("Tentar novamente", "outline-button", () -> refresh(link)),
                    button("Entrar no Jira", "outline-button", this::connectJira)));
        }
        CheckBox mine = new CheckBox("Só atribuídos a mim");
        mine.setSelected(link.onlyMine);
        mine.setOnAction(event -> {
            link.onlyMine = mine.isSelected();
            snapshots.remove(link.id);
            loadErrors.remove(link.id);
            changed.run();
        });
        detail.getChildren().add(mine);
        if (snapshot == null) {
            if (loadError == null) {
                detail.getChildren().add(label("Carregando cards do Jira...", "subtitle"));
                if (!loading.contains(link.id)) load(link);
            }
        } else {
            if (loading.contains(link.id)) detail.getChildren().add(label("Sincronizando Jira...", "subtitle"));
            if (snapshot.moreAvailable()) detail.getChildren().add(label("Há mais cards disponíveis no Jira.", "subtitle"));
            Node columns = jiraBoard(link, snapshot);
            VBox.setVgrow(columns, Priority.ALWAYS);
            detail.getChildren().add(columns);
        }
        return detail;
    }

    private VBox detailHeader(String provider, String name, String subtitle, HBox actions) {
        HBox title = new HBox(10, boardTitle(name), label(providerName(provider), "board-provider-badge"));
        title.setAlignment(Pos.CENTER_LEFT);
        VBox text = new VBox(5, title, label(subtitle, "board-detail-subtitle"));
        text.setAlignment(Pos.CENTER_LEFT);
        text.setMinWidth(0);
        HBox identity = new HBox(14, BoardProviderIcon.create(provider, 48), text);
        identity.setAlignment(Pos.CENTER_LEFT);
        HBox headerRow = new HBox(14, identity, grow(), actions);
        headerRow.setAlignment(Pos.CENTER_LEFT);
        VBox header = new VBox(12, headerRow);
        header.getStyleClass().add("board-detail-header");
        header.widthProperty().addListener((ignored, previous, width) -> {
            boolean compact = width.doubleValue() < 980;
            if (compact && actions.getParent() == headerRow) {
                headerRow.getChildren().remove(actions);
                header.getChildren().add(actions);
            } else if (!compact && actions.getParent() == header) {
                header.getChildren().remove(actions);
                headerRow.getChildren().add(actions);
            }
        });
        return header;
    }
    private void renameLocal(BoardSpace space) {
        String name = askName("Renomear quadro", "Nome do quadro", space.name);
        if (name == null) return;
        space.name = name;
        changed.run();
    }

    private void renameJira(JiraBoardLink link) {
        String name = askName("Renomear no Maestro", "Nome exibido no Maestro", boardName(link));
        if (name == null) return;
        link.displayName = name;
        changed.run();
    }

    private String synchronizedLabel(Instant time) {
        long minutes = Math.max(0, Duration.between(time, Instant.now()).toMinutes());
        if (minutes < 1) return "Sincronizado agora";
        if (minutes < 60) return "Sincronizado há " + minutes + " min";
        long hours = minutes / 60;
        if (hours < 24) return "Sincronizado há " + hours + (hours == 1 ? " hora" : " horas");
        long days = hours / 24;
        return "Sincronizado há " + days + (days == 1 ? " dia" : " dias");
    }

    private void deleteLocal(BoardSpace space) {
        if (project.boards.size() <= 1) {
            info("Mantenha ao menos um quadro do Maestro no projeto.");
            return;
        }
        if (!confirm("Excluir quadro", "Excluir '" + space.name + "' e todos os seus cards?")) return;
        project.boards.remove(space);
        project.activeBoardId = project.boards.getFirst().id;
        gallery = true;
        changed.run();
    }

    private void removeJira(JiraBoardLink link) {
        if (!confirm("Excluir quadro", "Remover '" + boardName(link) + "' do Maestro? Os cards continuam no Jira.")) return;
        project.jiraBoards.remove(link);
        snapshots.remove(link.id);
        synchronizedAt.remove(link.id);
        loadErrors.remove(link.id);
        project.activeBoardId = project.boards.getFirst().id;
        gallery = true;
        changed.run();
    }

    private void connectJira() {
        if (connecting) return;
        connecting = true;
        cancelingConnection = false;
        jira.beginConnectionAttempt();
        JiraConnectionProgress progress = new JiraConnectionProgress(owner, this::cancelJiraConnection);
        jira.onAuthorizationUrl(url -> Platform.runLater(() -> {
            if (connecting && !cancelingConnection) progress.authorizationAvailable(url);
        }));
        status = "Abrindo autorização da Atlassian...";
        progress.show();
        CompletableFuture.supplyAsync(() -> {
            try { return jira.sites(); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }).whenComplete((sites, error) -> Platform.runLater(() -> {
            jira.onAuthorizationUrl(null);
            connecting = false;
            if (cancelingConnection) return;
            progress.finish();
            if (error != null) {
                status = "Falha na conexão com Jira: " + cause(error);
                changed.run();
                return;
            }
            connected = true;
            loadErrors.clear();
            status = "Conta Atlassian conectada.";
            changed.run();
            if (sites.isEmpty()) {
                info("Nenhum site Jira acessível foi encontrado para esta conta.");
                return;
            }
            chooseSite(sites);
        }));
    }

    private void cancelJiraConnection() {
        if (!connecting || cancelingConnection) return;
        cancelingConnection = true;
        jira.cancelPending();
        status = "Conexão com Jira cancelada.";
        changed.run();
    }

    private void chooseSite(List<JiraBoardService.Site> sites) {
        ComboBox<JiraBoardService.Site> site = new ComboBox<>();
        site.getItems().addAll(sites);
        site.getSelectionModel().selectFirst();
        site.setMaxWidth(Double.MAX_VALUE);
        Dialog<ButtonType> dialog = dialog("Escolher site Jira");
        dialog.getDialogPane().setContent(new VBox(10, label("SITE ATLASSIAN", "eyebrow"), site));
        if (!accepted(dialog)) return;
        JiraBoardService.Site chosenSite = site.getValue();
        status = "Buscando quadros do Jira...";
        changed.run();
        CompletableFuture.supplyAsync(() -> {
            try { return jira.boards(chosenSite); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }).whenComplete((boards, error) -> Platform.runLater(() -> {
            if (error != null) {
                status = "Falha ao listar quadros: " + cause(error);
                changed.run();
                return;
            }
            status = "";
            changed.run();
            chooseBoards(sites, chosenSite, boards);
        }));
    }

    private void chooseBoards(List<JiraBoardService.Site> sites, JiraBoardService.Site site,
                              List<JiraBoardService.RemoteBoard> boards) {
        if (boards.isEmpty()) { info("Nenhum quadro Jira visível para sua conta."); return; }
        Set<Long> linked = new HashSet<>();
        for (JiraBoardLink link : project.jiraBoards)
            if (link.cloudId.equals(site.id())) linked.add(link.boardId);
        new JiraBoardPicker(owner, site, boards, linked, () -> chooseSite(sites), selected -> {
            JiraBoardLink last = null;
            for (JiraBoardService.RemoteBoard board : selected) {
                if (linked.contains(board.id())) continue;
                JiraBoardLink link = new JiraBoardLink();
                link.cloudId = site.id();
                link.siteName = site.name();
                link.siteUrl = site.url();
                link.boardId = board.id();
                link.boardName = board.name();
                link.boardType = board.type();
                project.jiraBoards.add(link);
                last = link;
            }
            if (last != null) {
                project.activeBoardId = last.id;
                gallery = false;
            }
            changed.run();
        }).show();
    }

    private void refresh(JiraBoardLink link) {
        loadErrors.remove(link.id);
        load(link);
        changed.run();
    }

    private void load(JiraBoardLink link) {
        if (!loading.add(link.id)) return;
        boolean mineAtStart = link.onlyMine;
        CompletableFuture.supplyAsync(() -> {
            try { return jira.load(link); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }).whenComplete((snapshot, error) -> Platform.runLater(() -> {
            loading.remove(link.id);
            if (!project.jiraBoards.contains(link)) return;
            if (mineAtStart != link.onlyMine) {
                load(link);
                changed.run();
                return;
            }
            if (error != null) loadErrors.put(link.id, cause(error));
            else {
                snapshots.put(link.id, snapshot);
                synchronizedAt.put(link.id, Instant.now());
                loadErrors.remove(link.id);
                connected = true;
                status = "";
            }
            changed.run();
        }));
    }

    private Node jiraBoard(JiraBoardLink link, JiraBoardService.Snapshot snapshot) {
        HBox lanes = new HBox(14);
        lanes.getStyleClass().add("board-lanes");
        int columnIndex = 0;
        for (var entry : JiraBoardService.group(snapshot).entrySet()) {
            String tone = BoardView.tone(entry.getKey(), columnIndex++);
            VBox lane = new VBox(10);
            lane.getStyleClass().addAll("board-lane", tone);
            lane.setPrefWidth(320);
            lane.setMinWidth(320);
            lane.setMaxWidth(320);
            Region dot = new Region();
            dot.getStyleClass().add("board-lane-dot");
            HBox columnHeader = new HBox(8, dot, label(entry.getKey(), "board-column-title"),
                    label(String.valueOf(entry.getValue().size()), "board-count"));
            columnHeader.setAlignment(Pos.CENTER_LEFT);
            lane.getChildren().add(columnHeader);
            for (JiraBoardService.Issue issue : entry.getValue()) {
                VBox card = new VBox(7);
                card.getStyleClass().addAll("board-card", tone);
                card.getChildren().add(label(issue.summary(), "board-card-title"));
                if (!issue.type().isBlank() || !issue.priority().isBlank())
                    card.getChildren().add(label(issue.type() + " · " + issue.priority(), "board-card-description"));
                if (!issue.dueDate().isBlank()) card.getChildren().add(label("Prazo: " + issue.dueDate(), "board-card-description"));
                HBox metadata = new HBox(8, label(issue.key(), "board-card-key"), grow());
                if (!issue.assignee().isBlank()) metadata.getChildren().add(label(issue.assignee(), "board-assignee"));
                metadata.setAlignment(Pos.CENTER_LEFT);
                card.getChildren().add(metadata);
                card.setOnMouseClicked(event -> details(link, issue));
                lane.getChildren().add(card);
            }
            lanes.getChildren().add(lane);
        }
        ScrollPane scroll = new ScrollPane(lanes);
        scroll.getStyleClass().add("board-scroll");
        scroll.setPannable(true);
        scroll.setFitToHeight(false);
        return scroll;
    }

    private void details(JiraBoardLink link, JiraBoardService.Issue issue) {
        status = "Carregando detalhes de " + issue.key() + "...";
        changed.run();
        CompletableFuture.supplyAsync(() -> {
            try { return jira.issueDetails(link, issue.key()); }
            catch (Exception failure) { throw new RuntimeException(failure); }
        }).whenComplete((data, error) -> Platform.runLater(() -> {
            status = "";
            changed.run();
            if (error != null) { info("Falha ao carregar card: " + cause(error)); return; }
            showDetails(issue, data);
        }));
    }

    private void showDetails(JiraBoardService.Issue issue, JsonObject data) {
        Dialog<ButtonType> dialog = dialog(issue.key() + " · " + issue.summary());
        dialog.getDialogPane().setPrefWidth(720);
        TextArea body = new TextArea(new GsonBuilder().setPrettyPrinting().create().toJson(data));
        body.setEditable(false);
        body.setWrapText(true);
        body.setPrefRowCount(24);
        body.getStyleClass().add("input-area");
        VBox content = new VBox(9, label(issue.summary(), "board-card-title"),
                label("Status: " + issue.status() + " · Responsável: " + issue.assignee(), "subtitle"),
                label("Tipo: " + issue.type() + " · Prioridade: " + issue.priority()
                        + " · Prazo: " + issue.dueDate(), "subtitle"),
                label("Todos os dados retornados pelo Jira", "eyebrow"), body);
        if (issue.url().startsWith("https://"))
            content.getChildren().add(button("Abrir no Jira", "outline-button", () -> open(issue.url())));
        dialog.getDialogPane().setContent(content);
        dialog.showAndWait();
    }

    private String askName(String title, String prompt, String initial) {
        Dialog<ButtonType> dialog = dialog(title);
        TextField field = new TextField(initial);
        field.setPromptText(prompt);
        field.getStyleClass().add("input-field");
        dialog.getDialogPane().setContent(field);
        if (!accepted(dialog)) return null;
        String name = field.getText().trim();
        if (name.isBlank() || name.length() > 100) { info("Informe um nome de até 100 caracteres."); return null; }
        return name;
    }

    private Dialog<ButtonType> dialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(owner);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Confirmar", ButtonBar.ButtonData.OK_DONE));
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(490);
        return dialog;
    }

    private boolean accepted(Dialog<ButtonType> dialog) {
        return dialog.showAndWait().filter(type -> type.getButtonData() == ButtonBar.ButtonData.OK_DONE).isPresent();
    }

    private boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title);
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

    private String cause(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null) current = current.getCause();
        return current.getMessage() == null ? "Erro desconhecido" : current.getMessage();
    }

    private void open(String url) {
        try { Desktop.getDesktop().browse(URI.create(url)); }
        catch (Exception failure) { info("Não foi possível abrir o navegador: " + failure.getMessage()); }
    }

    private Label label(String text, String style) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add(style);
        return label;
    }

    private Button button(String text, String style, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add(style);
        button.setOnAction(event -> action.run());
        return button;
    }

    private Region grow() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }
}
