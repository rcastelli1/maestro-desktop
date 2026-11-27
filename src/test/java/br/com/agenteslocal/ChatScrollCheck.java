package br.com.agenteslocal;

import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.Project;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class ChatScrollCheck {
    public static void main(String[] args) throws Exception {
        CountDownLatch finished = new CountDownLatch(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Platform.startup(() -> Platform.runLater(() -> {
            Stage stage = new Stage();
            try {
                run(stage, finished, failure);
            } catch (Throwable error) {
                finish(stage, finished, failure, error);
            }
        }));
        if (!finished.await(20, TimeUnit.SECONDS)) throw new AssertionError("JavaFX check timed out");
        if (failure.get() != null) throw new AssertionError("Chat scroll regression", failure.get());
        System.out.println("Chat scroll: OK");
    }

    private static void run(Stage stage, CountDownLatch finished, AtomicReference<Throwable> failure) {
        AgentManagerApp app = new AgentManagerApp();
        app.stage = stage;
        app.data = new WorkspaceData();
        app.usageLoading = true;
        Project project = Project.create("Chat de teste", "", "");
        app.data.projects.add(project);
        app.data.activeProjectId = project.id;
        var chat = project.activeChat();
        var agent = project.agents.getFirst();
        for (int index = 0; index < 40; index++) {
            chat.messages.add(ChatMessage.of("agent", agent.id, agent.name, "Mensagem " + index
                    + "\n" + "Trecho da resposta com quebra de linha e texto longo.\n".repeat(index % 9)));
        }
        app.root = new BorderPane();
        Scene scene = new Scene(app.root, 1280, 780);
        scene.getStylesheets().add(ChatScrollCheck.class.getResource("/app.css").toExternalForm());
        stage.setScene(scene);
        stage.show();
        app.show("chat");
        PauseTransition settle = new PauseTransition(Duration.millis(300));
        settle.setOnFinished(event -> {
            try {
                checkUpdates(stage, finished, failure, app, project);
            } catch (Throwable error) {
                finish(stage, finished, failure, error);
            }
        });
        settle.play();
    }

    private static void checkUpdates(Stage stage, CountDownLatch finished, AtomicReference<Throwable> failure,
                                     AgentManagerApp app, Project project) {
        var chat = project.activeChat();
        var agent = project.agents.getFirst();
        if (!app.chatHistory.isAtEnd()) throw new AssertionError("Newly opened chat did not start at the end");
        TextArea composer = (TextArea) app.root.lookup(".chat-input");
        composer.setText("Rascunho em edição");
        composer.requestFocus();
        composer.positionCaret(5);
        app.root.layout();
        app.chatHistory.setVvalue(.56);
        Node viewport = app.chatHistory.lookup(".viewport");
        Node anchor = app.chatTimeline.getChildren().stream()
                .filter(node -> relativeY(node, viewport) >= 0).findFirst().orElseThrow();
        String anchorId = (String) anchor.getUserData();
        double expected = relativeY(anchor, viewport);
        var originalHistory = app.chatHistory;

        for (int index = 0; index < 8; index++) {
            int step = index;
            PauseTransition update = new PauseTransition(Duration.millis(35 + 55 * index));
            update.setOnFinished(event -> {
                if (finished.getCount() == 0) return;
                try {
                    ChatMessage note = ChatMessage.of("progress", agent.id, agent.name,
                            "Atualização " + step + "\n" + "Texto de progresso da tarefa.\n".repeat(25));
                    note.progressType = "note";
                    note.taskId = "in-progress";
                    chat.messages.add(note);
                    if (step == 3) chat.messages.removeFirst();
                    app.show("chat");
                    PauseTransition verify = new PauseTransition(Duration.millis(34));
                    verify.setOnFinished(ignored -> {
                        if (finished.getCount() == 0) return;
                        try {
                            if (app.chatHistory != originalHistory) throw new AssertionError("Viewport replaced");
                            Node current = app.chatTimeline.getChildren().stream()
                                    .filter(node -> anchorId.equals(node.getUserData())).findFirst().orElseThrow();
                            double actual = relativeY(current, app.chatHistory.lookup(".viewport"));
                            if (Math.abs(expected - actual) > 2)
                                throw new AssertionError("Step " + step + ": expected " + expected + ", found " + actual);
                            if (step == 7) {
                                TextArea currentComposer = (TextArea) app.root.lookup(".chat-input");
                                if (!currentComposer.isFocused() || currentComposer.getCaretPosition() != 5
                                        || !"Rascunho em edição".equals(currentComposer.getText())) {
                                    throw new AssertionError("Refresh changed the composer draft, focus, or caret");
                                }
                                checkReplyAtEnd(stage, finished, failure, app, project);
                            }
                        } catch (Throwable error) {
                            finish(stage, finished, failure, error);
                        }
                    });
                    verify.play();
                } catch (Throwable error) {
                    finish(stage, finished, failure, error);
                }
            });
            update.play();
        }
    }

    private static void checkReplyAtEnd(Stage stage, CountDownLatch finished, AtomicReference<Throwable> failure,
                                        AgentManagerApp app, Project project) {
        app.chatHistory.goToEnd();
        PauseTransition settle = new PauseTransition(Duration.millis(100));
        settle.setOnFinished(event -> {
            try {
                var chat = project.activeChat();
                var agent = project.agents.getFirst();
                chat.messages.add(ChatMessage.of("agent", agent.id, agent.name, "Resposta final do agente"));
                app.show("chat");
                PauseTransition verify = new PauseTransition(Duration.millis(100));
                verify.setOnFinished(ignored -> finish(stage, finished, failure, app.chatHistory.isAtEnd()
                        ? new AssertionError("An incoming reply moved the reader down") : null));
                verify.play();
            } catch (Throwable error) {
                finish(stage, finished, failure, error);
            }
        });
        settle.play();
    }

    private static double relativeY(Node row, Node viewport) {
        return row.localToScene(0, 0).getY() - viewport.localToScene(0, 0).getY();
    }

    private static void finish(Stage stage, CountDownLatch finished, AtomicReference<Throwable> failure, Throwable error) {
        failure.set(error);
        stage.close();
        finished.countDown();
        Platform.exit();
    }
}
