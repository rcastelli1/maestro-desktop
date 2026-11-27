package br.com.agenteslocal.git;

import br.com.agenteslocal.window.UiIcons;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.shape.CubicCurve;
import javafx.scene.shape.Line;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/** Git history screen with a visual branch graph, a compact mode, and worktree navigation. */
public final class GitWorkspaceView {
    private static final String[] LANE_COLORS = {"#f4a72a", "#aa83e9", "#6aa9f4", "#5bd69d", "#e579b2", "#84c8c4"};
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy 'às' HH:mm", Locale.forLanguageTag("pt-BR"));
    private final GitHistoryService service = new GitHistoryService();
    private final ExecutorService executor;
    private final Runnable onFiles;
    private final Runnable onSelectFolder;
    private final BorderPane root = new BorderPane();
    private final Label summary = label("Lendo histórico...", "git-summary");
    private final TextField search = new TextField();
    private final ComboBox<String> branch = new ComboBox<>();
    private final VBox historyRows = new VBox(4);
    private final VBox details = new VBox(14);
    private final ScrollPane historyScroll = new ScrollPane(historyRows);
    private final ScrollPane detailScroll = new ScrollPane(details);
    private final Button detailedButton = button("Detalhado");
    private final Button compactButton = button("Compacto");
    private final HBox columns = new HBox(18);
    private Path projectFolder;
    private Path currentFolder;
    private GitHistoryService.Snapshot snapshot;
    private GitHistoryGraph.Layout graph;
    private GitHistoryService.Commit selected;
    private GitHistoryService.Detail selectedDetail;
    private boolean compact;
    private boolean updatingBranch;
    private int loadNumber;
    private int detailNumber;
    private int visibleCount = 70;
    private String error = "";
    private boolean loading;
    private Future<?> historyTask;
    private Future<?> detailTask;

    public GitWorkspaceView(ExecutorService executor, Runnable onFiles, Runnable onSelectFolder) {
        this.executor = executor;
        this.onFiles = onFiles;
        this.onSelectFolder = onSelectFolder;
        build();
    }

    public Node render(Path folder) {
        Path normalized = folder.toAbsolutePath().normalize();
        if (!normalized.equals(projectFolder)) {
            projectFolder = normalized;
            currentFolder = normalized;
            selected = null;
            selectedDetail = null;
            updatingBranch = true;
            branch.getSelectionModel().selectFirst();
            updatingBranch = false;
            load("");
        }
        return root;
    }

    private void build() {
        root.getStyleClass().add("git-page");
        Label eyebrow = label("GIT", "git-eyebrow");
        Label title = label("Histórico e branches", "git-title");
        VBox intro = new VBox(2, eyebrow, title, summary);
        HBox.setHgrow(intro, Priority.ALWAYS);
        detailedButton.setOnAction(event -> setCompact(false));
        compactButton.setOnAction(event -> setCompact(true));
        Button refresh = button("Atualizar");
        refresh.setGraphic(UiIcons.icon("refresh-cw", 14));
        refresh.setOnAction(event -> load(selectedFilter()));
        Button chooseFolder = button("Pasta Git");
        chooseFolder.setOnAction(event -> onSelectFolder.run());
        HBox modes = new HBox(7, detailedButton, compactButton, refresh, chooseFolder);
        modes.setAlignment(Pos.CENTER_RIGHT);
        HBox headline = new HBox(12, intro, modes);
        headline.setAlignment(Pos.CENTER_LEFT);

        search.setPromptText("Buscar por mensagem, autor ou hash");
        search.getStyleClass().add("git-search");
        search.textProperty().addListener((observable, oldValue, newValue) -> renderRows());
        HBox.setHgrow(search, Priority.ALWAYS);
        branch.getItems().add("Todas as branches");
        branch.getSelectionModel().selectFirst();
        branch.getStyleClass().add("git-branch-filter");
        branch.setPrefWidth(230);
        branch.setOnAction(event -> {
            if (!updatingBranch && projectFolder != null) load(selectedFilter());
        });
        HBox filters = new HBox(10, search, branch);
        VBox top = new VBox(17, headline, filters);
        top.getStyleClass().add("git-header");
        root.setTop(top);

        historyRows.getStyleClass().add("git-rows");
        historyScroll.setFitToWidth(true);
        historyScroll.getStyleClass().add("git-history-scroll");
        HBox.setHgrow(historyScroll, Priority.ALWAYS);
        details.getStyleClass().add("git-details");
        detailScroll.setFitToWidth(true);
        detailScroll.setPrefWidth(350);
        detailScroll.setMinWidth(290);
        detailScroll.setMaxWidth(390);
        detailScroll.getStyleClass().add("git-detail-scroll");
        columns.getChildren().addAll(historyScroll, detailScroll);
        HBox.setHgrow(columns, Priority.ALWAYS);
        root.setCenter(columns);
        setCompact(false);
    }

    private void setCompact(boolean value) {
        compact = value;
        detailedButton.getStyleClass().setAll("git-mode");
        compactButton.getStyleClass().setAll("git-mode");
        if (value) compactButton.getStyleClass().add("selected");
        else detailedButton.getStyleClass().add("selected");
        if (value) {
            detailScroll.setPrefWidth(310);
            detailScroll.setMinWidth(260);
        } else {
            detailScroll.setPrefWidth(350);
            detailScroll.setMinWidth(290);
        }
        renderRows();
        renderDetail();
    }

    private String selectedFilter() {
        String value = branch.getValue();
        return value == null || value.equals("Todas as branches") ? "" : value;
    }

    private void load(String filter) {
        if (currentFolder == null) return;
        if (historyTask != null) historyTask.cancel(true);
        if (detailTask != null) detailTask.cancel(true);
        detailNumber++;
        Path folder = currentFolder;
        int request = ++loadNumber;
        error = "";
        loading = true;
        snapshot = null;
        graph = null;
        summary.setText("Lendo histórico e worktrees...");
        historyRows.getChildren().setAll(label("Carregando commits...", "git-empty"));
        details.getChildren().setAll(label("Carregando detalhes...", "git-empty"));
        historyTask = executor.submit(() -> {
            try {
                GitHistoryService.Snapshot result = service.load(folder, filter);
                GitHistoryGraph.Layout layout = GitHistoryGraph.layout(result.commits());
                Platform.runLater(() -> {
                    if (request != loadNumber) return;
                    snapshot = result;
                    graph = layout;
                    loading = false;
                    visibleCount = 70;
                    updateBranchChoices(result, filter);
                    if (selected == null || result.commits().stream().noneMatch(item -> item.hash().equals(selected.hash()))) {
                        selected = result.commits().isEmpty() ? null : result.commits().getFirst();
                        selectedDetail = null;
                    }
                    long authors = result.commits().stream().map(GitHistoryService.Commit::author).distinct().count();
                    long merges = result.commits().stream().filter(GitHistoryService.Commit::merge).count();
                    String count = filter.isBlank() && result.totalCommits() > GitHistoryService.HISTORY_LIMIT
                            ? "últimos " + result.commits().size() + " de " + result.totalCommits()
                            : !filter.isBlank() && result.commits().size() == GitHistoryService.HISTORY_LIMIT
                            ? "últimos " + result.commits().size() + " da branch"
                            : Integer.toString(result.commits().size());
                    summary.setText(count + " commits · " + result.branches().size() + " branches · "
                            + result.tags() + " tags · " + authors + " autores · " + merges + " merges");
                    renderRows();
                    renderDetail();
                    if (selected != null && selectedDetail == null) loadDetail(selected);
                });
            } catch (IOException failure) {
                Platform.runLater(() -> {
                    if (request != loadNumber) return;
                    snapshot = null;
                    graph = null;
                    loading = false;
                    error = failure.getMessage();
                    summary.setText("Histórico indisponível");
                    renderRows();
                    renderDetail();
                });
            }
        });
    }

    private void updateBranchChoices(GitHistoryService.Snapshot loaded, String filter) {
        updatingBranch = true;
        List<String> values = new ArrayList<>();
        values.add("Todas as branches");
        values.addAll(loaded.branches());
        branch.setItems(FXCollections.observableArrayList(values));
        branch.getSelectionModel().select(filter.isBlank() ? "Todas as branches" : filter);
        updatingBranch = false;
    }

    private void renderRows() {
        historyRows.getChildren().clear();
        if (snapshot == null || graph == null) {
            if (loading) historyRows.getChildren().add(label("Carregando commits...", "git-empty"));
            if (!error.isBlank()) {
                historyRows.getChildren().add(label(error, "git-empty"));
                Button files = button("Abrir arquivos");
                files.setOnAction(event -> onFiles.run());
                historyRows.getChildren().add(files);
            }
            return;
        }
        String query = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        List<GitHistoryGraph.Row> matching = graph.rows().stream().filter(row -> {
            GitHistoryService.Commit commit = row.commit();
            return query.isBlank() || commit.subject().toLowerCase(Locale.ROOT).contains(query)
                    || commit.author().toLowerCase(Locale.ROOT).contains(query)
                    || commit.hash().contains(query)
                    || commit.refs().stream().anyMatch(ref -> ref.toLowerCase(Locale.ROOT).contains(query));
        }).toList();
        if (matching.isEmpty()) {
            historyRows.getChildren().add(label(snapshot.commits().isEmpty()
                    ? "Este repositório ainda não tem commits." : "Nenhum commit encontrado.", "git-empty"));
            return;
        }
        int count = Math.min(visibleCount, matching.size());
        for (int i = 0; i < count; i++) historyRows.getChildren().add(commitRow(matching.get(i)));
        if (count < matching.size()) {
            Button more = button("Mostrar mais " + Math.min(70, matching.size() - count) + " commits");
            more.getStyleClass().add("git-more");
            more.setMaxWidth(Double.MAX_VALUE);
            more.setOnAction(event -> {
                visibleCount += 70;
                double position = historyScroll.getVvalue();
                renderRows();
                historyScroll.setVvalue(position);
            });
            historyRows.getChildren().add(more);
        }
    }

    private Node commitRow(GitHistoryGraph.Row row) {
        GitHistoryService.Commit commit = row.commit();
        boolean chosen = selected != null && selected.hash().equals(commit.hash());
        double height = compact ? 51 : 76;
        Pane graphNode = graphNode(row, height, chosen);
        VBox content = new VBox(compact ? 2 : 5);
        Label subject = label(commit.subject(), "git-commit-subject");
        subject.setWrapText(!compact);
        subject.setMaxWidth(Double.MAX_VALUE);
        content.getChildren().add(subject);
        FlowPane meta = new FlowPane(7, 3);
        meta.setAlignment(Pos.CENTER_LEFT);
        for (String ref : commit.refs().stream().limit(compact ? 2 : 4).toList())
            meta.getChildren().add(refBadge(ref));
        if (commit.refs().size() > (compact ? 2 : 4))
            meta.getChildren().add(label("+" + (commit.refs().size() - (compact ? 2 : 4)), "git-commit-meta"));
        meta.getChildren().add(label(commit.shortHash() + " · " + commit.author()
                + (compact ? "" : " · " + formattedDate(commit)), "git-commit-meta"));
        content.getChildren().add(meta);
        HBox.setHgrow(content, Priority.ALWAYS);
        HBox line = compact
                ? new HBox(6, graphNode, content)
                : new HBox(11, graphNode, avatar(commit.author()), content);
        line.setAlignment(Pos.CENTER_LEFT);
        line.setMinHeight(height);
        line.setPrefHeight(height);
        line.getStyleClass().add("git-commit-row");
        if (chosen) line.getStyleClass().add("selected");
        line.setOnMouseClicked(event -> {
            if (event.getClickCount() != 1) return;
            selected = commit;
            selectedDetail = null;
            renderRows();
            renderDetail();
            loadDetail(commit);
        });
        return line;
    }

    private Pane graphNode(GitHistoryGraph.Row row, double height, boolean chosen) {
        int lanes = Math.min(graph.lanes(), 16);
        Pane pane = new Pane();
        double width = Math.max(52, lanes * 20 + 15);
        pane.setMinWidth(width);
        pane.setPrefWidth(width);
        pane.setMaxWidth(width);
        pane.setMinHeight(height);
        double middle = height / 2;
        for (int lane : row.through()) {
            if (lane >= 16) continue;
            Line line = new Line(x(lane), 0, x(lane), height);
            styleLine(line, lane);
            pane.getChildren().add(line);
        }
        if (row.incoming() && row.lane() < 16) {
            Line incoming = new Line(x(row.lane()), 0, x(row.lane()), middle);
            styleLine(incoming, row.lane());
            pane.getChildren().add(incoming);
        }
        for (GitHistoryGraph.Edge edge : row.parents()) {
            if (edge.from() >= 16 || edge.to() >= 16) continue;
            CubicCurve curve = new CubicCurve(x(edge.from()), middle,
                    x(edge.from()), middle + height * .22,
                    x(edge.to()), height - height * .22,
                    x(edge.to()), height);
            curve.setFill(Color.TRANSPARENT);
            curve.setStroke(Color.web(laneColor(edge.to())));
            curve.setStrokeWidth(2.1);
            pane.getChildren().add(curve);
        }
        if (row.lane() < 16) {
            Circle dot = new Circle(x(row.lane()), middle, chosen ? 7 : 6);
            dot.setFill(row.commit().merge() ? Color.web("#191919") : Color.web(laneColor(row.lane())));
            dot.setStroke(Color.web(chosen ? "#ffffff" : laneColor(row.lane())));
            dot.setStrokeWidth(chosen ? 2 : 1.5);
            pane.getChildren().add(dot);
        }
        return pane;
    }

    private void loadDetail(GitHistoryService.Commit commit) {
        if (snapshot == null) return;
        if (detailTask != null) detailTask.cancel(true);
        int request = ++detailNumber;
        Path repository = snapshot.repository();
        detailTask = executor.submit(() -> {
            try {
                GitHistoryService.Detail result = service.detail(repository, commit);
                Platform.runLater(() -> {
                    if (request != detailNumber || selected == null || !selected.hash().equals(commit.hash())) return;
                    selectedDetail = result;
                    renderDetail();
                });
            } catch (IOException error) {
                Platform.runLater(() -> {
                    if (request != detailNumber || selected == null || !selected.hash().equals(commit.hash())) return;
                    details.getChildren().add(label("Arquivos indisponíveis: " + error.getMessage(), "git-empty"));
                });
            }
        });
    }

    private void renderDetail() {
        details.getChildren().clear();
        if (snapshot == null) {
            if (loading) details.getChildren().add(label("Carregando detalhes...", "git-empty"));
            if (!error.isBlank()) details.getChildren().add(label("Verifique se a pasta do projeto é um repositório Git.", "git-empty"));
            return;
        }
        VBox card = new VBox(11);
        card.getStyleClass().add("git-detail-card");
        card.getChildren().add(label("COMMIT SELECIONADO", "git-eyebrow"));
        if (selected == null) card.getChildren().add(label("Selecione um commit.", "git-empty"));
        else {
            Label subject = label(selected.subject(), "git-detail-title");
            subject.setWrapText(true);
            card.getChildren().add(subject);
            FlowPane refs = new FlowPane(5, 5);
            for (String ref : selected.refs()) refs.getChildren().add(refBadge(ref));
            card.getChildren().add(refs);
            card.getChildren().add(new HBox(10, avatar(selected.author()), new VBox(2,
                    label(selected.author(), "git-detail-author"),
                    label(formattedDate(selected), "git-commit-meta"))));
            card.getChildren().add(label("HASH", "git-eyebrow"));
            Label hash = label(selected.hash(), "git-hash");
            hash.setWrapText(true);
            card.getChildren().add(hash);
            if (!selected.parents().isEmpty()) {
                card.getChildren().add(label(selected.merge() ? "PAIS DO MERGE" : "COMMIT PAI", "git-eyebrow"));
                for (String parent : selected.parents()) {
                    Button openParent = button(parent.substring(0, Math.min(8, parent.length())));
                    openParent.setDisable(snapshot.commits().stream().noneMatch(item -> item.hash().equals(parent)));
                    if (openParent.isDisabled()) openParent.setTooltip(new Tooltip("Commit fora dos últimos "
                            + GitHistoryService.HISTORY_LIMIT + " carregados"));
                    openParent.setOnAction(event -> snapshot.commits().stream()
                            .filter(item -> item.hash().equals(parent)).findFirst().ifPresent(item -> {
                                selected = item;
                                selectedDetail = null;
                                renderRows();
                                renderDetail();
                                loadDetail(item);
                            }));
                    card.getChildren().add(openParent);
                }
            }
            if (selectedDetail == null) card.getChildren().add(label("Carregando arquivos alterados...", "git-empty"));
            else {
                card.getChildren().add(label("ARQUIVOS ALTERADOS · " + selectedDetail.files().size(), "git-eyebrow"));
                card.getChildren().add(label("+" + selectedDetail.additions() + "  −" + selectedDetail.deletions(), "git-detail-stats"));
                for (GitHistoryService.FileChange file : selectedDetail.files()) {
                    Label path = label(file.path(), "git-file-path");
                    path.setWrapText(true);
                    HBox.setHgrow(path, Priority.ALWAYS);
                    Label counts = label("+" + file.additions() + "  −" + file.deletions(), "git-file-counts");
                    HBox line = new HBox(5, path, counts);
                    line.getStyleClass().add("git-file-row");
                    card.getChildren().add(line);
                }
            }
        }
        details.getChildren().add(card);
        VBox trees = new VBox(9);
        trees.getStyleClass().add("git-detail-card");
        trees.getChildren().add(label("WORKTREES · " + snapshot.worktrees().size(), "git-eyebrow"));
        for (GitHistoryService.Worktree tree : snapshot.worktrees()) {
            String name = Path.of(tree.path()).getFileName().toString();
            boolean current = Path.of(tree.path()).toAbsolutePath().normalize().equals(currentFolder);
            String label = name + (current ? " · atual" : "");
            Button open = button(label);
            open.getStyleClass().add("git-worktree");
            open.setMaxWidth(Double.MAX_VALUE);
            open.setTooltip(new Tooltip(tree.path()));
            open.setOnAction(event -> {
                currentFolder = Path.of(tree.path()).toAbsolutePath().normalize();
                selected = null;
                selectedDetail = null;
                load(tree.branch().equals("HEAD destacado") ? "" : tree.branch());
            });
            trees.getChildren().add(open);
            trees.getChildren().add(label(tree.branch().isBlank() ? "HEAD destacado" : tree.branch(), "git-commit-meta"));
            if (tree.locked() || tree.prunable()) trees.getChildren().add(label(
                    tree.locked() ? "Worktree bloqueado" : "Worktree removível", "git-commit-meta"));
        }
        details.getChildren().add(trees);
    }

    private Label refBadge(String reference) {
        String value = reference.startsWith("HEAD -> ") ? reference.substring(8) : reference;
        if (value.startsWith("tag: ")) value = value.substring(5);
        Label badge = label(value, "git-ref");
        if (reference.startsWith("tag: ")) badge.getStyleClass().add("tag");
        else if (reference.contains("/")) badge.getStyleClass().add("remote");
        else if (reference.startsWith("HEAD -> ")) badge.getStyleClass().add("head");
        return badge;
    }

    private static StackPane avatar(String author) {
        String letter = author.isBlank() ? "?" : author.substring(0, 1).toUpperCase(Locale.ROOT);
        Label text = label(letter, "git-avatar-letter");
        StackPane badge = new StackPane(text);
        badge.getStyleClass().add("git-avatar");
        badge.setStyle("-fx-background-color: " + laneColor(Math.abs(author.hashCode() % LANE_COLORS.length)) + ";");
        return badge;
    }

    private static String formattedDate(GitHistoryService.Commit commit) {
        return DATE.format(commit.committedAt().atZone(ZoneId.systemDefault()));
    }

    private static void styleLine(Line line, int lane) {
        line.setStroke(Color.web(laneColor(lane)));
        line.setStrokeWidth(2.1);
    }

    private static double x(int lane) { return 16 + lane * 20.0; }
    private static String laneColor(int lane) { return LANE_COLORS[lane % LANE_COLORS.length]; }

    private static Label label(String text, String style) {
        Label label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static Button button(String text) {
        Button button = new Button(text);
        button.getStyleClass().add("git-button");
        return button;
    }
}
