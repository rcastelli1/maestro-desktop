package br.com.agenteslocal;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextArea;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;
import javafx.stage.Stage;
import org.fxmisc.richtext.CodeArea;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class FileWorkspaceCheck {
    public static void main(String[] args) throws Exception {
        Path home = Path.of(System.getenv("AGENTES_LOCAL_HOME"));
        Files.createDirectories(home);
        Files.writeString(home.resolve("sample.ts"), "export function total() { return 42; }");
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> Platform.runLater(() -> {
            Stage stage = new Stage();
            try {
                check(stage, home, finished, failure);
            } catch (Throwable error) {
                finish(stage, finished, failure, error);
            }
        }));
        if (!finished.await(25, TimeUnit.SECONDS)) throw new AssertionError("File workspace check timed out");
        if (failure.get() != null) throw new AssertionError("File workspace regression", failure.get());
        System.out.println("File workspace: OK");
    }

    private static void check(Stage stage, Path home, CountDownLatch finished,
                              AtomicReference<Throwable> failure) throws IOException {
        AgentManagerApp app = new AgentManagerApp();
        app.stage = stage;
        app.data = new WorkspaceData();
        app.data.sidebarCollapsed = true;
        app.usageLoading = true;
        app.codexService.setConfiguredExecutable(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString());
        Project project = Project.create("Projeto", "", home.toString());
        app.data.projects.add(project);
        app.data.activeProjectId = project.id;
        String mainChat = project.activeChat().id;
        ChatThread codex = new ChatThread();
        codex.name = "Revisão";
        codex.codexChat = true;
        codex.codexCanEditFiles = true;
        project.chats.add(codex);
        app.root = new BorderPane();
        Scene scene = new Scene(app.root, 1250, 750);
        scene.getStylesheets().add(FileWorkspaceCheck.class.getResource("/app.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
        app.show("files");
        app.openFile("sample.ts");
        layout(app.root);
        CodeArea editor = (CodeArea) app.root.lookup(".files-code-editor");
        require(editor != null, "editor is visible");
        editor.appendText("\n// Unsaved draft");
        editor.moveTo(7);

        MenuButton fonts = (MenuButton) app.root.lookup(".files-font-menu");
        var courier = fonts.getItems().stream().filter(item -> "Courier New".equals(item.getText())).findFirst();
        var selected = courier.orElseGet(() -> fonts.getItems().get(1));
        selected.fire();
        layout(app.root);
        require(editor.lookupAll(".text").stream().anyMatch(node -> node instanceof Text text
                && text.getFont().getFamily().equals(selected.getText())), "font reached a rendered code token");
        require(selected.getText().equals(app.repository.load().fileEditorFont), "font saved");

        Region explorer = (Region) app.root.lookup(".files-sidebar");
        Node divider = app.root.lookup(".files-explorer-divider");
        double initialWidth = explorer.getWidth();
        divider.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.LEFT, false, false, false, false));
        layout(app.root);
        require(Math.abs(initialWidth - explorer.getWidth() - 16) < 2, "explorer resized without replacing it");
        require(app.repository.load().fileExplorerWidth < initialWidth, "explorer width saved");
        double beforeDrag = explorer.getWidth();
        divider.fireEvent(mouse(MouseEvent.MOUSE_PRESSED, 420, true));
        divider.fireEvent(mouse(MouseEvent.MOUSE_DRAGGED, 470, true));
        layout(app.root);
        divider.fireEvent(mouse(MouseEvent.MOUSE_RELEASED, 470, false));
        require(Math.abs(explorer.getWidth() - beforeDrag - 50) < 2, "mouse drag resized the explorer");

        Button toggle = (Button) app.root.lookup(".files-chat-toggle");
        toggle.fire();
        layout(app.root);
        FileChatPane dock = (FileChatPane) app.root.lookup(".file-chat-pane");
        require(dock != null && dock.getWidth() > 200, "dock is visible");
        @SuppressWarnings("unchecked")
        ComboBox<ChatThread> choices = (ComboBox<ChatThread>) dock.lookup(".file-chat-chooser");
        choices.getSelectionModel().select(codex);
        layout(app.root);
        TextArea input = (TextArea) dock.lookup(".file-chat-input");
        input.setText("Revisar o código por favor.");
        input.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
        require("files".equals(app.screen) && mainChat.equals(project.activeChatId), "send kept the editor and main chat");
        require(codex.messages.stream().anyMatch(message -> message.text.equals("Revisar o código por favor.")),
                "send used the selected chat");
        require(project.approvals.size() == 1 && input.getText().isEmpty(), "send kept the real approval flow");
        input.setText("Rascunho lateral");
        toggle.fire();
        require(app.root.lookup(".file-chat-pane") == null, "close removes the dock");
        toggle.fire();
        require(app.root.lookup(".file-chat-input") == input && "Rascunho lateral".equals(input.getText()), "draft survives reopen");

        codex.messages.add(ChatMessage.of("agent", ChatThread.CODEX_ID, "Codex", "Mensagem de teste"));
        app.refreshVisibleChat();
        Platform.runLater(() -> {
            try {
                layout(app.root);
                require(app.root.lookup(".files-code-editor") == editor && editor.getCaretPosition() == 7
                        && editor.getText().endsWith("Unsaved draft"), "background activity preserved the editor");
                require(dock.lookupAll(".message-bubble").size() >= 2, "incoming message reached the dock");
                require(app.repository.load().activeProject().fileChatId.equals(codex.id), "selected chat saved");
                app.root.setCenter(app.fileDiffViewer(project, home, null));
                layout(app.root);
                require(app.root.lookupAll(".files-code-token").stream().anyMatch(node -> node instanceof Text text
                        && text.getFont().getFamily().equals(selected.getText())), "diff uses the same font");
                finish(stage, finished, failure, null);
            } catch (Throwable error) {
                finish(stage, finished, failure, error);
            }
        });
    }

    private static void layout(BorderPane root) {
        root.applyCss();
        root.layout();
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type, double screenX, boolean pressed) {
        return new MouseEvent(type, 4, 20, screenX, 100, MouseButton.PRIMARY, 1,
                false, false, false, false, pressed, false, false, false, false, false, null);
    }

    private static void require(boolean passed, String check) {
        if (!passed) throw new AssertionError(check);
    }

    private static void finish(Stage stage, CountDownLatch finished, AtomicReference<Throwable> failure, Throwable error) {
        failure.set(error);
        stage.close();
        finished.countDown();
        Platform.exit();
    }
}
