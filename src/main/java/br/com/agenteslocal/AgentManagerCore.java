package br.com.agenteslocal;

import br.com.agenteslocal.window.ModalStyle;
import br.com.agenteslocal.application.ScheduledMessageService;
import br.com.agenteslocal.audio.AgentMessageSound;
import br.com.agenteslocal.board.BoardAgentActions;
import br.com.agenteslocal.board.BoardReminderService;
import br.com.agenteslocal.board.BoardWorkspaceView;
import br.com.agenteslocal.board.JiraBoardService;
import br.com.agenteslocal.calendar.CalendarRemoteService;
import br.com.agenteslocal.calendar.CalendarWorkspaceView;
import br.com.agenteslocal.codex.CodexService;
import br.com.agenteslocal.character.AgentCharacterView;
import br.com.agenteslocal.chat.SelectableMessageText;
import br.com.agenteslocal.codex.CodexConnectionService;
import br.com.agenteslocal.codex.CodexUsageService;
import br.com.agenteslocal.codex.PluginService;
import br.com.agenteslocal.codex.SharedProjectContext;
import br.com.agenteslocal.codex.CodexConversationContext;
import br.com.agenteslocal.data.WorkspaceRepository;
import br.com.agenteslocal.data.AgentTransferService;
import br.com.agenteslocal.git.GitService;
import br.com.agenteslocal.git.DiffParser;
import br.com.agenteslocal.knowledge.KnowledgeService;
import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.Approval;
import br.com.agenteslocal.model.WorkspaceData.ChatAnnotation;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.model.WorkspaceData.QuestionChoice;
import br.com.agenteslocal.model.WorkspaceData.Task;
import br.com.agenteslocal.mobile.MobileApi;
import br.com.agenteslocal.mobile.MobileBridgeServer;
import br.com.agenteslocal.mobile.FirebaseRemoteBridge;
import br.com.agenteslocal.mobile.PushNotificationService;
import br.com.agenteslocal.mobile.FirebaseRemoteSettings;
import br.com.agenteslocal.terminal.TerminalSession;
import br.com.agenteslocal.window.MiniPlayer;
import br.com.agenteslocal.window.DesktopReminderNotifier;
import br.com.agenteslocal.window.UiIcons;
import javafx.animation.Animation;
import javafx.animation.Timeline;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.stage.Stage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Shared desktop state, UI helpers, and contracts used by the screen sections. */
abstract class AgentManagerCore extends Application {
    static final int MAX_AUTOMATIC_HANDOFFS = 6;
    final WorkspaceRepository repository = new WorkspaceRepository();
    final AgentTransferService agentTransfer = new AgentTransferService();
    final KnowledgeService knowledgeService = new KnowledgeService();
    final CodexService codexService = new CodexService();
    final SharedProjectContext sharedProjectContext = new SharedProjectContext();
    final CodexConversationContext codexConversationContext = new CodexConversationContext();
    final BoardAgentActions boardAgentActions = new BoardAgentActions();
    final BoardReminderService boardReminderService = new BoardReminderService();
    final JiraBoardService jiraBoardService = new JiraBoardService();
    CalendarRemoteService calendarRemoteService;
    CalendarWorkspaceView calendarWorkspaceView;
    String calendarSetupError = "";
    BoardWorkspaceView boardWorkspaceView;
    final CodexConnectionService connectionService = new CodexConnectionService();
    final CodexUsageService usageService = new CodexUsageService();
    final PluginService pluginService = new PluginService();
    final GitService gitService = new GitService();
    final DiffParser diffParser = new DiffParser();
    final ExecutorService workers = Executors.newFixedThreadPool(3);
    final ExecutorService gitWorkers = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "maestro-git-history");
        thread.setDaemon(true);
        return thread;
    });
    final ExecutorService calendarWorkers = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "maestro-calendar");
        thread.setDaemon(true);
        return thread;
    });
    final ExecutorService scheduleWorker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "maestro-scheduled-usage");
        thread.setDaemon(true);
        return thread;
    });
    final ExecutorService pluginWorkers = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "maestro-plugin-worker");
        thread.setDaemon(true);
        return thread;
    });
    final Map<String, CompletableFuture<Void>> taskRuns = new HashMap<>();
    final Map<String, Integer> knowledgeJobs = new HashMap<>();
    final Map<String, String> drafts = new HashMap<>();
    final Map<String, ChatMessage> replyDrafts = new HashMap<>();
    final Map<String, QuoteSelection> quoteDrafts = new HashMap<>();
    final Map<String, List<ChatAnnotation>> annotationDrafts = new HashMap<>();
    final Map<String, List<String>> pendingAttachments = new HashMap<>();
    final Map<String, List<TerminalSession>> terminalsByProject = new HashMap<>();
    final Map<String, String> selectedTerminalByProject = new HashMap<>();
    final Map<String, Integer> terminalNumbers = new HashMap<>();
    final AtomicBoolean terminalRefreshQueued = new AtomicBoolean();
    final AtomicLong terminalUpdateVersion = new AtomicLong();
    final Map<String, Circle> terminalTabDots = new HashMap<>();
    WorkspaceData data;
    final ScheduledMessageService scheduledMessages = new ScheduledMessageService(repository, () -> data);
    Stage stage;
    MiniPlayer miniPlayer;
    DesktopReminderNotifier desktopReminderNotifier;
    MobileBridgeServer mobileBridge;
    String mobileBridgeError = "";
    MobileApi mobileApi;
    PushNotificationService pushNotifications;
    final AgentMessageSound agentMessageSound = new AgentMessageSound();
    FirebaseRemoteSettings remoteSettings;
    FirebaseRemoteBridge remoteBridge;
    String remoteBridgeError = "";
    boolean remoteLoginBusy;
    BorderPane root;
    String screen = "projects";
    String selectedAgentId = "";
    String selectedFile = "";
    String filesProjectId = "";
    String fileDiffMode = "Unificado";
    double fileChangesScrollPosition = 0;
    final List<String> openFiles = new ArrayList<>();
    final Set<String> expandedFileFolders = new HashSet<>();
    final Set<String> shownChatMessages = new HashSet<>();
    final List<Animation> chatAnimations = new ArrayList<>();

    record QuoteSelection(String messageId, int start, int end, String text) { }
    record AnnotationEntry(ChatMessage response, ChatAnnotation annotation) { }
    record QuestionPayload(String preface, String question, List<QuestionChoice> choices, int recommended) { }
    final Map<String, Long> chatProgressStartedAt = new HashMap<>();
    String lastChatId = "";
    String lastChatProjectId = "";
    VBox chatTimeline;
    VBox chatUsageHost;
    ChatHistory chatHistory;
    TextArea terminalOutputView;
    Label terminalDirectoryView;
    Label terminalStatusView;
    TextField terminalCommandView;
    Button terminalRunView;
    String terminalViewSessionId = "";
    String agentFilter = "Todos";
    String taskFilter = "Tudo";
    String pluginFilter = "Todos";
    PluginService.Listing pluginListing;
    String pluginListingExecutable = "";
    String pluginListingError = "";
    long pluginListingUpdatedAt;
    boolean pluginLoading;
    String settingsSection = "Segurança e permissões";
    String selectedMcpId = "";
    CodexUsageService.UsageSnapshot usageSnapshot;
    String usageError = "";
    String usageExecutable = "";
    long usageLastFetchedAt;
    boolean usageLoading;
    boolean resetApplying;
    Timeline scheduledTimer;
    boolean scheduledUsageLoading;
    long scheduledUsageLastAttemptAt;

    VBox page() {
        VBox page = new VBox(22);
        page.getStyleClass().add("page");
        return page;
    }

    VBox card() {
        VBox card = new VBox(15);
        card.getStyleClass().add("card");
        return card;
    }

    VBox heading(String title, String subtitle) {
        return new VBox(6, label(title, "page-title"), label(subtitle, "subtitle"));
    }

    ScrollPane scroll(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.getStyleClass().add("main-scroll");
        return pane;
    }

    Label label(String text, String... classes) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().addAll(classes);
        return label;
    }

    Label badge(String text) {
        return label(text, "badge");
    }

    HBox miniPlayerSetting() {
        VBox description = new VBox(4,
                label("Mini player flutuante", "row-title"),
                label("Aparece ao minimizar o Maestro ou abrir outra janela.", "tiny-muted"));
        description.setMinWidth(0);
        HBox.setHgrow(description, Priority.ALWAYS);
        ToggleButton enabled = new ToggleButton("●");
        enabled.getStyleClass().add("setting-switch");
        enabled.setSelected(data.miniPlayerEnabled);
        enabled.setAccessibleText("Ativar mini player flutuante");
        enabled.setTooltip(new Tooltip("Mostrar o mini player quando o Maestro perder o foco"));
        enabled.selectedProperty().addListener((ignored, before, after) -> setMiniPlayerEnabled(after));
        return row(12, description, enabled);
    }

    Label emptyText(String text) {
        Label label = label(text, "muted");
        label.setPadding(new Insets(12, 0, 0, 0));
        return label;
    }

    Button button(String text, String style, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().addAll(style.split(" "));
        String iconName = switch (text) {
            case "+" -> "plus";
            case "✎" -> "pencil";
            case "✕", "×" -> "x";
            case "↩" -> "reply";
            case "→" -> "send-horizontal";
            case "↺" -> "refresh-cw";
            case "Buscar" -> "search";
            case "Escolher pasta" -> "folder-open";
            case "Escolher arquivos" -> "files";
            case "Reindexar", "Reindexar tudo", "Atualizar" -> "refresh-cw";
            case "Reverter" -> "rotate-ccw";
            case "Aprovar", "Preparar" -> "check";
            case "Negar" -> "x";
            case "Enviar" -> "send-horizontal";
            case "Pular" -> "skip-forward";
            case "Editar", "Pedir ajuste" -> "pencil";
            case "Conversar", "Abrir chat" -> "message-circle";
            case "Parar" -> "square";
            default -> text.startsWith("+ ") ? "plus" : null;
        };
        if (iconName != null) {
            button.setGraphic(UiIcons.icon(iconName, style.contains("chat-send") ? 19 : 16));
            if (text.startsWith("+ ")) button.setText(text.substring(2));
            else if (text.length() == 1) button.setText("");
        }
        if (text.equals("Executar ↵")) {
            button.setText("Executar");
            button.setGraphic(UiIcons.icon("terminal", 16));
        }
        button.setOnAction(event -> action.run());
        return button;
    }

    Button link(String text, Runnable action) {
        return button(text, "link-button", action);
    }

    HBox row(double gap, Node... children) {
        HBox row = new HBox(gap, children);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    Region grow() {
        Region region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    Region growV() {
        Region region = new Region();
        VBox.setVgrow(region, Priority.ALWAYS);
        return region;
    }

    Region spacer(double height) {
        Region region = new Region();
        region.setMinHeight(height);
        return region;
    }

    Circle dot(String color) {
        Circle dot = new Circle(5, Color.web(color));
        dot.getStyleClass().add("status-dot");
        return dot;
    }

    StackPane avatar(Agent agent) {
        return new AgentCharacterView(agent.visualId, 48, !data.reduceAnimations, false,
                agent.color, agent.eyeColor, agentWorking(agent), agent.animations);
    }

    boolean agentWorking(Agent agent) {
        return "trabalhando".equals(agent.status) || "lendo".equals(agent.status);
    }

    TextField field(String value, String prompt) {
        TextField field = new TextField(value);
        field.setPromptText(prompt);
        field.getStyleClass().add("input-field");
        return field;
    }

    TextArea area(String value, String prompt, int rows) {
        TextArea area = new TextArea(value);
        area.setPromptText(prompt);
        area.setPrefRowCount(rows);
        area.setWrapText(true);
        area.getStyleClass().add("input-area");
        return area;
    }

    Dialog<ButtonType> dialog(String title) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(title);
        dialog.initOwner(stage);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL,
                new ButtonType("Salvar", ButtonBar.ButtonData.OK_DONE));
        ModalStyle.apply(dialog);
        dialog.getDialogPane().setPrefWidth(520);
        return dialog;
    }

    void alert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, message, ButtonType.OK);
        alert.setTitle(title);
        alert.setHeaderText(title);
        if (stage != null) alert.initOwner(stage);
        ModalStyle.apply(alert);
        alert.showAndWait();
    }

    boolean confirm(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle(title);
        alert.setHeaderText(title);
        alert.initOwner(stage);
        ModalStyle.apply(alert);
        return alert.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    String shorten(String text, int max) {
        if (text == null) return "";
        String single = text.replace('\n', ' ').replace('\r', ' ');
        return single.length() <= max ? single : single.substring(0, max - 1) + "…";
    }


    abstract Node projects();
    abstract Node overview();
    abstract Node chat();
    abstract StackPane smallAvatar(Agent agent, double radius);
    abstract void stopChatAnimations();
    abstract SelectableMessageText messageBody(Project project, ChatThread chat, ChatMessage message);
    abstract Node activityBar(Task task, String color);
    abstract Node chatMessage(Project project, ChatThread chat, ChatMessage message);
    abstract void attachFiles(Project project);
    abstract void pasteChatAttachment(Project project, KeyEvent event);
    abstract boolean isImageAttachment(String path);
    abstract String attachmentName(String path);
    abstract Node attachmentPreview(Project project, String chatKey, String path, boolean pending);
    abstract void sendChat(Project project, Agent selected, String rawText);
    abstract boolean editQueuedMessage(Project project, Task task, String text);
    abstract boolean deleteQueuedMessage(Project project, Task task);
    abstract boolean moveQueuedMessage(Project project, Task task, String direction);
    abstract void editQueuedDialog(Project project, Task task);
    abstract void showScheduledDialog(Project project, ChatThread chat, String draft);
    abstract void processScheduledMessages();
    abstract void resumeQueuedTasks();
    abstract void sendChat(Project project, ChatThread chat, Agent selected, String rawText);
    abstract void sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments, boolean fixedRecipient);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments, boolean fixedRecipient, QuoteSelection quoteOverride);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments, boolean fixedRecipient, QuoteSelection quoteOverride, boolean preserveComposer);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments, boolean fixedRecipient, QuoteSelection quoteOverride, boolean preserveComposer, List<ChatAnnotation> annotations);
    abstract boolean sendChat(Project project, ChatThread chat, Agent selected, String rawText, ChatMessage replyTo, boolean mobile, List<String> mobileAttachments, boolean fixedRecipient, QuoteSelection quoteOverride, boolean preserveComposer, List<ChatAnnotation> annotations, boolean docked);
    abstract void delegateAgentMessage(Project project, ChatThread chat, ChatMessage source, boolean automatic);
    abstract Agent nextHandoffRecipient(Project project, ChatMessage source);
    abstract void approve(Project project, Approval approval);
    abstract void reject(Project project, Approval approval);
    abstract void answerQuestion(Project project, Approval question, boolean skip);
    abstract void answerQuestion(Project project, Approval question, boolean skip, boolean mobile);
    abstract Node agents();
    abstract void editAgent(Agent existing);
    abstract Node tasks();
    abstract VBox questionCard(Project project, Approval question);
    abstract void showTaskDetails(Project project, Task task);
    abstract void stopTask(Project project, Task task, boolean startNext);
    abstract void resumeAgentQueue(Project project, Agent agent);
    abstract Node terminals();
    abstract Node files();
    abstract boolean canCloseWithFiles();
    abstract Node knowledge();
    abstract Node plugins();
    abstract Node mcps();
    abstract Node models();
    abstract VBox planUsageCard(String executable);
    abstract void refreshUsage(String executable, boolean force);
    abstract void refreshVisibleChat();
    abstract Node settings();
    abstract void restoreRemoteBridge();
    abstract void setMiniPlayerEnabled(boolean enabled);
}
