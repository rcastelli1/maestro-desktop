package br.com.agenteslocal;

import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.terminal.TerminalSession;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Embedded terminal sessions for the current project. */
abstract class TerminalsScreen extends TasksScreen {
    Node terminals() {
        Project project = project();
        VBox page = new VBox(17);
        page.getStyleClass().add("terminal-page");
        Button create = button("+ Novo terminal", "primary-button", () -> openTerminal(project));
        Button external = button("Janela externa", "outline-button", () -> openSystemTerminal(project));
        external.setTooltip(new Tooltip("Abre o Windows Terminal na pasta do projeto para programas interativos"));
        page.getChildren().add(row(14,
                heading("Terminais", "Execute comandos na pasta do projeto em sessões independentes."),
                grow(), external, create));

        if (project.folder.isBlank() || !Files.isDirectory(Path.of(project.folder))) {
            terminalViewSessionId = "";
            create.setDisable(true);
            external.setDisable(true);
            VBox empty = card();
            empty.getChildren().addAll(label("Pasta do projeto não configurada", "section-title"),
                    label("Escolha uma pasta para que os terminais iniciem nela.", "muted"),
                    button("Escolher pasta", "primary-button", () -> editProject(project)));
            page.getChildren().add(empty);
            return page;
        }

        List<TerminalSession> sessions = terminalsByProject.getOrDefault(project.id, List.of());
        if (sessions.isEmpty()) {
            terminalViewSessionId = "";
            terminalTabDots.clear();
            VBox empty = card();
            empty.getStyleClass().add("terminal-empty");
            empty.getChildren().addAll(label("Nenhum terminal aberto", "section-title"),
                    label("Cada sessão abre em " + project.folder, "muted"),
                    button("Abrir primeiro terminal", "primary-button", () -> openTerminal(project)));
            page.getChildren().add(empty);
            return page;
        }

        TerminalSession selected = selectedTerminal(project.id);
        VBox workspace = new VBox();
        workspace.getStyleClass().add("terminal-workspace");
        VBox.setVgrow(workspace, Priority.ALWAYS);

        HBox tabs = row(6);
        tabs.getStyleClass().add("terminal-tabs");
        terminalTabDots.clear();
        for (TerminalSession session : sessions) {
            Button open = button(session.title(), "terminal-tab-button", () -> {
                selectedTerminalByProject.put(project.id, session.id());
                show("terminals");
            });
            Button close = button("×", "terminal-tab-close", () -> closeTerminal(project, session));
            close.setTooltip(new Tooltip("Fechar " + session.title()));
            Circle statusDot = dot(session.running() ? "#76bb8b" : "#858585");
            terminalTabDots.put(session.id(), statusDot);
            HBox tab = row(4, statusDot, open, close);
            tab.getStyleClass().add("terminal-tab");
            if (selected == session) tab.getStyleClass().add("selected");
            tabs.getChildren().add(tab);
        }
        tabs.getChildren().add(button("+", "terminal-tab-add", () -> openTerminal(project)));
        ScrollPane tabScroll = new ScrollPane(tabs);
        tabScroll.setFitToHeight(true);
        tabScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        tabScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        tabScroll.getStyleClass().add("terminal-tab-scroll");
        tabScroll.setPrefHeight(50);
        tabScroll.setMaxHeight(50);
        workspace.getChildren().add(tabScroll);

        terminalDirectoryView = label(selected.currentDirectory(), "terminal-directory");
        terminalDirectoryView.setTextOverrun(OverrunStyle.ELLIPSIS);
        terminalDirectoryView.setMaxWidth(800);
        terminalDirectoryView.setTooltip(new Tooltip(selected.currentDirectory()));
        terminalStatusView = label(selected.busy() ? "Executando..."
                : selected.running() ? "Pronto" : "Encerrado", "terminal-status");
        HBox location = row(9, label("PS", "terminal-shell-badge"), terminalDirectoryView,
                grow(), terminalStatusView);
        location.getStyleClass().add("terminal-location");
        workspace.getChildren().add(location);

        TextArea output = new TextArea(selected.output());
        terminalOutputView = output;
        output.setEditable(false);
        output.setWrapText(false);
        output.setFocusTraversable(false);
        output.getStyleClass().add("terminal-output");
        terminalViewSessionId = selected.id();
        VBox.setVgrow(output, Priority.ALWAYS);
        workspace.getChildren().add(output);

        TextField command = field("", "Digite um comando e pressione Enter");
        terminalCommandView = command;
        command.getStyleClass().add("terminal-command");
        command.setDisable(!selected.running());
        HBox.setHgrow(command, Priority.ALWAYS);
        Runnable execute = () -> sendTerminalCommand(selected, command);
        command.setOnAction(event -> execute.run());
        Button run = button("Executar ↵", "terminal-run", execute);
        terminalRunView = run;
        run.setDisable(!selected.running());
        HBox composer = row(11, label("❯", "terminal-prompt"), command, run);
        composer.getStyleClass().add("terminal-composer");
        workspace.getChildren().add(composer);
        page.getChildren().add(workspace);
        Platform.runLater(() -> {
            if (output.getScene() != null) {
                output.setScrollTop(Double.MAX_VALUE);
                command.requestFocus();
            }
        });
        return page;
    }

    TerminalSession selectedTerminal(String projectId) {
        List<TerminalSession> sessions = terminalsByProject.get(projectId);
        if (sessions == null || sessions.isEmpty()) return null;
        String selectedId = selectedTerminalByProject.get(projectId);
        TerminalSession selected = sessions.stream().filter(session -> session.id().equals(selectedId))
                .findFirst().orElse(sessions.getLast());
        selectedTerminalByProject.put(projectId, selected.id());
        return selected;
    }

    void openTerminal(Project project) {
        if (project.folder.isBlank() || !Files.isDirectory(Path.of(project.folder))) {
            alert("Pasta do projeto", "Selecione uma pasta válida para abrir o terminal.");
            return;
        }
        int number = terminalNumbers.merge(project.id, 1, Integer::sum);
        try {
            TerminalSession session = new TerminalSession(project.id, "Terminal " + number,
                    Path.of(project.folder).toAbsolutePath().normalize(), this::terminalChanged);
            terminalsByProject.computeIfAbsent(project.id, ignored -> new ArrayList<>()).add(session);
            selectedTerminalByProject.put(project.id, session.id());
            show("terminals");
        } catch (IOException exception) {
            alert("Terminal", "Não foi possível abrir o PowerShell: " + exception.getMessage());
        }
    }

    void openSystemTerminal(Project project) {
        if (project.folder.isBlank() || !Files.isDirectory(Path.of(project.folder))) {
            alert("Pasta do projeto", "Selecione uma pasta válida para abrir o terminal.");
            return;
        }
        Path folder = Path.of(project.folder).toAbsolutePath().normalize();
        try {
            new ProcessBuilder("wt.exe", "-w", "new", "new-tab", "-d", folder.toString())
                    .directory(folder.toFile())
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException exception) {
            alert("Windows Terminal", "Não foi possível abrir uma janela externa: " + exception.getMessage());
        }
    }

    void closeTerminal(Project project, TerminalSession session) {
        session.close();
        List<TerminalSession> sessions = terminalsByProject.get(project.id);
        if (sessions != null) sessions.remove(session);
        if (session.id().equals(selectedTerminalByProject.get(project.id)))
            selectedTerminalByProject.remove(project.id);
        show("terminals");
    }

    void sendTerminalCommand(TerminalSession session, TextField command) {
        String text = command.getText().trim();
        if (text.isBlank()) return;
        try {
            session.send(text);
            command.clear();
        } catch (IOException exception) {
            alert("Terminal", exception.getMessage());
        }
    }

    void terminalChanged(TerminalSession session) {
        terminalUpdateVersion.incrementAndGet();
        queueTerminalRefresh();
    }

    void queueTerminalRefresh() {
        if (!terminalRefreshQueued.compareAndSet(false, true)) return;
        try { Platform.runLater(() -> {
            long version = terminalUpdateVersion.get();
            updateTerminalView();
            terminalRefreshQueued.set(false);
            if (terminalUpdateVersion.get() != version) queueTerminalRefresh();
        }); }
        catch (IllegalStateException ignored) { terminalRefreshQueued.set(false); }
    }

    void updateTerminalView() {
            if ((!screen.equals("terminals") && !screen.equals("files")) || project() == null || terminalOutputView == null) return;
            List<TerminalSession> sessions = terminalsByProject.getOrDefault(project().id, List.of());
            for (TerminalSession session : sessions) {
                Circle dot = terminalTabDots.get(session.id());
                if (dot != null) dot.setFill(Color.web(session.running() ? "#76bb8b" : "#858585"));
            }
            TerminalSession selected = selectedTerminal(project().id);
            if (selected == null || !terminalViewSessionId.equals(selected.id())) return;
            String current = selected.output();
            String previous = terminalOutputView.getText();
            if (current.startsWith(previous)) terminalOutputView.appendText(current.substring(previous.length()));
            else terminalOutputView.setText(current);
            terminalOutputView.setScrollTop(Double.MAX_VALUE);
            terminalDirectoryView.setText(selected.currentDirectory());
            terminalDirectoryView.setTooltip(new Tooltip(selected.currentDirectory()));
            terminalStatusView.setText(selected.busy() ? "Executando..."
                    : selected.running() ? "Pronto" : "Encerrado");
            terminalCommandView.setDisable(!selected.running());
            terminalRunView.setDisable(!selected.running());
    }

}
