package br.com.agenteslocal;

import br.com.agenteslocal.window.ModalStyle;
import br.com.agenteslocal.model.WorkspaceData;
import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.Approval;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.model.WorkspaceData.QuestionChoice;
import br.com.agenteslocal.model.WorkspaceData.Task;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Task list, approvals, and task controls interface. */
abstract class TasksScreen extends AgentsScreen {
    Node tasks() {
        Project project = project();
        VBox page = page();
        page.setSpacing(0);
        page.setPadding(new Insets(32, 30, 36, 36));
        long pending = project.approvals.stream().filter(a -> a.status.equals("Pendente")).count();
        long working = project.tasks.stream().filter(t -> t.status.equals("Em andamento")).count();
        page.getChildren().add(row(14,
                heading("Tarefas e aprovações", working + " em andamento, " + pending + " itens esperando você."),
                grow(), segmentedTasks()));

        if (!taskFilter.equals("Histórico")) {
            Label eyebrow = label("AGUARDANDO VOCÊ · " + pending, "tasks-eyebrow");
            VBox.setMargin(eyebrow, new Insets(16, 0, 10, 0));
            page.getChildren().add(eyebrow);
            List<Approval> waiting = project.approvals.stream().filter(a -> a.status.equals("Pendente")).toList();
            if (waiting.isEmpty()) {
                VBox empty = card();
                empty.getStyleClass().add("tasks-empty");
                empty.getChildren().add(label("Nenhum item aguardando sua resposta.", "muted"));
                page.getChildren().add(empty);
            } else {
                GridPane cards = new GridPane();
                cards.getStyleClass().add("tasks-approval-grid");
                cards.setHgap(18);
                cards.setVgap(18);
                double[] widths = {32.3, 32.3, 35.4};
                for (int column = 0; column < 3; column++) {
                    ColumnConstraints constraints = new ColumnConstraints();
                    constraints.setPercentWidth(widths[column]);
                    constraints.setHgrow(Priority.ALWAYS);
                    cards.getColumnConstraints().add(constraints);
                }
                for (int index = 0; index < waiting.size(); index++) {
                    VBox card = approvalCard(project, waiting.get(index));
                    card.setMaxWidth(Double.MAX_VALUE);
                    cards.add(card, index % 3, index / 3);
                }
                page.getChildren().add(cards);
            }
        }

        if (!taskFilter.equals("Aprovações")) {
            HBox columns = row(18);
            columns.getStyleClass().add("tasks-lower-grid");
            VBox.setMargin(columns, new Insets(22, 0, 0, 0));
            VBox list = card();
            VBox activity = card();
            list.setSpacing(3);
            activity.setSpacing(3);
            list.getStyleClass().add("tasks-list-card");
            activity.getStyleClass().add("tasks-activity-card");
            HBox.setHgrow(list, Priority.ALWAYS);
            HBox.setHgrow(activity, Priority.ALWAYS);
            list.setMinWidth(0);
            activity.setMinWidth(0);
            list.setPrefWidth(650);
            activity.setPrefWidth(420);
            list.getChildren().add(row(8, label("Tarefas", "section-title"), grow(),
                    label(project.tasks.size() + " no total", "tiny-muted")));
            List<Task> visibleTasks = project.tasks.stream()
                    .filter(task -> !taskFilter.equals("Histórico") || List.of("Concluída", "Falhou", "Cancelada").contains(task.status))
                    .sorted(Comparator.comparing((Task t) -> t.createdAt).reversed()).toList();
            if (visibleTasks.isEmpty()) list.getChildren().add(emptyText(taskFilter.equals("Histórico")
                    ? "Ainda não há tarefas concluídas." : "As tarefas criadas pelo chat aparecerão aqui."));
            visibleTasks.stream()
                    .forEach(task -> list.getChildren().add(taskDetailRow(project, task)));
            boolean live = working > 0;
            HBox activityHeading = row(8, label("Atividade", "section-title"), grow(),
                    dot(live ? "#76bb8b" : "#8f8f8e"),
                    label(live ? "ao vivo" : "atualizado", live ? "green-text" : "tiny-muted"));
            activity.getChildren().add(activityHeading);
            project.allMessages().stream().sorted(Comparator.comparing((ChatMessage m) -> m.time).reversed())
                    .limit(8).forEach(m -> activity.getChildren().add(taskActivityRow(project, m)));
            if (project.allMessages().isEmpty()) activity.getChildren().add(emptyText("Ainda sem atividade."));
            columns.getChildren().addAll(list, activity);
            page.getChildren().add(columns);
        }
        return scroll(page);
    }

    HBox segmentedTasks() {
        HBox segments = row(2);
        segments.getStyleClass().add("segments");
        for (String option : List.of("Tudo", "Aprovações", "Histórico")) {
            Button button = button(option, taskFilter.equals(option) ? "segment selected" : "segment", () -> {
                taskFilter = option;
                show("tasks");
            });
            segments.getChildren().add(button);
        }
        return segments;
    }

    VBox approvalCard(Project project, Approval approval) {
        if ("question".equals(approval.kind)) return questionCard(project, approval);
        Agent agent = project.agent(approval.agentId);
        VBox card = card();
        card.setSpacing(12);
        card.getStyleClass().addAll("approval-card", "task-approval-card");
        card.setMinHeight(336);
        card.setPrefHeight(336);
        String risk = approval.risk == null ? "Médio" : approval.risk;
        Label riskLabel = label("Risco " + risk.toLowerCase(Locale.ROOT), "tasks-risk",
                risk.equalsIgnoreCase("baixo") ? "risk-low" : "risk-medium");
        card.getChildren().add(row(10, agent == null ? dot("#888888") : smallAvatar(agent, 12),
                label(agent == null ? "Agente" : agent.name, "tasks-approval-agent"), grow(), riskLabel));
        card.getChildren().addAll(label(approval.title, "tasks-approval-title"),
                label(approval.detail, "tasks-approval-detail"));
        String preview = approval.actionPreview == null || approval.actionPreview.isBlank()
                ? "Pasta do projeto: " + project.folder : approval.actionPreview;
        Label code = label(shorten(preview, 95), "tasks-approval-code");
        code.setMaxWidth(Double.MAX_VALUE);
        card.getChildren().add(code);
        if (approval.status.equals("Pendente")) {
            Button allow = button("Aprovar", "primary-button", () -> approve(project, approval));
            Button deny = button("Negar", "outline-button", () -> reject(project, approval));
            allow.setMinWidth(Region.USE_PREF_SIZE);
            deny.setMinWidth(Region.USE_PREF_SIZE);
            Button always = button("Sempre\npermitir", "tasks-always-button", () -> alwaysAllow(project, approval));
            always.setMinWidth(56);
            always.setMaxWidth(64);
            card.getChildren().add(row(8,
                    allow, deny, grow(), always,
                    label(relativeTime(approval.createdAt), "tiny-muted")));
        } else {
            card.getChildren().add(badge(approval.status));
        }
        return card;
    }

    void alwaysAllow(Project project, Approval approval) {
        if (!"Pendente".equals(approval.status)) return;
        if (!confirm("Sempre permitir neste projeto",
                "Todos os agentes com permissão de edição poderão iniciar tarefas de escrita sem pedir aprovação por tarefa. Continuar?")) return;
        project.writePolicy = "permitir";
        project.agents.forEach(agent -> {
            agent.sessionId = "";
            agent.chatSessions.clear();
        });
        approve(project, approval);
    }

    VBox questionCard(Project project, Approval question) {
        Agent agent = project.agent(question.agentId);
        VBox card = card();
        card.setSpacing(6);
        card.getStyleClass().add("task-question-card");
        card.setMinHeight(336);
        card.setPrefHeight(336);
        Label agentName = label(agent == null ? "Agente" : agent.name, "tasks-approval-agent");
        if (agent != null && agent.color != null) agentName.setStyle("-fx-text-fill: " + agent.color + ";");
        Label questionTitle = label(question.title, "tasks-approval-title");
        questionTitle.setMinWidth(0);
        questionTitle.setTextOverrun(OverrunStyle.CLIP);
        questionTitle.prefWidthProperty().bind(card.widthProperty().subtract(36));
        Label questionTag = label("Pergunta", "question-tag");
        questionTag.setWrapText(false);
        questionTag.setMinWidth(Region.USE_PREF_SIZE);
        card.getChildren().addAll(row(10, agent == null ? dot("#888888") : smallAvatar(agent, 12),
                        agentName, grow(), questionTag), questionTitle);
        if (!"Pendente".equals(question.status)) {
            card.getChildren().addAll(badge(question.status), label(question.response, "tasks-approval-detail"));
            return card;
        }
        List<VBox> optionCards = new ArrayList<>();
        TextField custom = field(question.responseDraft == null ? "" : question.responseDraft,
                "Escreva sua resposta");
        custom.getStyleClass().add("question-custom-input");
        custom.textProperty().addListener((o, before, after) -> question.responseDraft = after);
        custom.setOnAction(event -> answerQuestion(project, question, false));
        for (int index = 0; index <= question.choices.size(); index++) {
            boolean freeText = index == question.choices.size();
            HBox line = row(9, label(String.valueOf(index + 1), "question-number"));
            if (freeText) {
                line.getChildren().add(label("Ou escreva o que quiser...", "question-custom-label"));
            } else {
                QuestionChoice choice = question.choices.get(index);
                Label title = label(choice.title, "question-option-title");
                title.setMinWidth(0);
                title.setTextOverrun(OverrunStyle.CLIP);
                HBox.setHgrow(title, Priority.ALWAYS);
                line.getChildren().add(title);
                if (index == question.recommendedChoice) {
                    Label recommended = label("recomendado", "question-recommended");
                    recommended.setWrapText(false);
                    recommended.setMinWidth(Region.USE_PREF_SIZE);
                    line.getChildren().add(recommended);
                }
            }
            VBox option = new VBox(4, line);
            if (!freeText && question.choices.get(index).description != null
                    && !question.choices.get(index).description.isBlank())
                option.getChildren().add(label(question.choices.get(index).description, "question-option-description"));
            if (freeText) option.getChildren().add(custom);
            option.getStyleClass().add("question-option");
            int selectedIndex = index;
            option.setOnMouseClicked(event -> {
                question.selectedChoice = selectedIndex;
                updateQuestionSelection(optionCards, question, custom);
                save();
                if (freeText) custom.requestFocus();
            });
            optionCards.add(option);
            card.getChildren().add(option);
        }
        updateQuestionSelection(optionCards, question, custom);
        card.getChildren().add(row(8, label("Enter para confirmar", "tiny-muted"), grow(),
                button("Pular", "link-button", () -> answerQuestion(project, question, true)),
                button("Enviar", "primary-button", () -> answerQuestion(project, question, false))));
        return card;
    }

    void updateQuestionSelection(List<VBox> options, Approval question, TextField custom) {
        for (int index = 0; index < options.size(); index++) {
            VBox option = options.get(index);
            option.getStyleClass().remove("selected");
            if (index == question.selectedChoice) option.getStyleClass().add("selected");
        }
        boolean showCustom = question.selectedChoice >= question.choices.size();
        custom.setVisible(showCustom);
        custom.setManaged(showCustom);
    }

    Node taskDetailRow(Project project, Task task) {
        Agent agent = project.agent(task.agentId);
        Label title = label(shorten(task.title, 57), "tasks-row-title");
        title.setTooltip(new Tooltip("Conversa: " + project.chatFor(task).name));
        title.setWrapText(false);
        title.setMinWidth(0);
        HBox.setHgrow(title, Priority.ALWAYS);
        String state = task.status.startsWith("Aguardando") ? "Aguardando" : task.status;
        Label status = label(state, "tasks-row-status");
        status.setPrefWidth(100);
        status.setMaxWidth(100);
        if (task.status.equals("Em andamento") && agent != null && agent.color != null)
            status.setStyle("-fx-text-fill: " + agent.color + ";");
        else if (task.status.startsWith("Aguardando")) status.getStyleClass().add("tasks-waiting");
        Node progress;
        if (task.status.equals("Em andamento") || task.status.equals("Concluída")) {
            ProgressBar bar = new ProgressBar(Math.max(0, Math.min(100, task.progress)) / 100.0);
            bar.getStyleClass().add("tasks-row-progress");
            bar.setPrefWidth(90);
            bar.setMaxWidth(90);
            bar.setStyle("-fx-accent: " + (task.status.equals("Concluída") ? "#5c5c5c"
                    : agent == null || agent.color == null ? "#76bb8b" : agent.color) + ";");
            progress = bar;
        } else {
            Region blank = new Region();
            blank.setPrefWidth(90);
            progress = blank;
        }
        Label time = label(task.status.equals("Na fila") ? "—" : relativeTime(task.updatedAt), "tasks-row-time");
        time.setPrefWidth(51);
        time.setAlignment(Pos.CENTER_RIGHT);
        HBox line = row(8, agent == null ? dot("#777777") : smallAvatar(agent, 11),
                title, status, progress, time);
        line.getStyleClass().add("tasks-detail-row");
        line.setOnMouseClicked(event -> showTaskDetails(project, task));
        return line;
    }

    String relativeTime(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) return "—";
        try {
            LocalDateTime time = LocalDateTime.parse(timestamp,
                    DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            long minutes = java.time.Duration.between(time, LocalDateTime.now()).toMinutes();
            if (minutes < 1) return "agora";
            if (minutes < 60) return minutes + " min";
            if (minutes < 24 * 60) return (minutes / 60) + " h";
            return timestamp.substring(11, 16);
        } catch (RuntimeException exception) {
            return timestamp.length() >= 16 ? timestamp.substring(11, 16) : timestamp;
        }
    }

    void showTaskDetails(Project project, Task task) {
        Agent agent = project.agent(task.agentId);
        Alert dialog = new Alert(Alert.AlertType.INFORMATION);
        dialog.initOwner(stage);
        dialog.setTitle("Tarefa");
        dialog.setHeaderText(task.title);
        boolean direct = project.chatFor(task).isCodex();
        long queued = project.tasks.stream().filter(candidate ->
                task.agentId.equals(candidate.agentId) && (!direct || task.chatId.equals(candidate.chatId))
                        && !task.id.equals(candidate.id)
                        && List.of("Na fila", "Pausada").contains(candidate.status)).count();
        dialog.setContentText((direct ? "Chat: Codex" : "Agente: " + (agent == null ? "—" : agent.name))
                + "\nConversa: " + project.chatFor(task).name
                + "\nStatus: " + task.status + "\n\n" + shorten(task.prompt, 450)
                + (task.status.equals("Em andamento") && queued > 0
                    ? "\n\n" + queued + " tarefa(s) na fila. Parar pausa a fila; parar e avançar inicia a próxima." : ""));
        ButtonType stop = new ButtonType("Parar", ButtonBar.ButtonData.OTHER);
        ButtonType stopAndNext = new ButtonType("Parar e iniciar próxima", ButtonBar.ButtonData.OTHER);
        ButtonType resume = new ButtonType("Retomar fila", ButtonBar.ButtonData.OTHER);
        if (task.status.equals("Em andamento")) {
            if (queued > 0) dialog.getButtonTypes().setAll(stop, stopAndNext, ButtonType.CLOSE);
            else dialog.getButtonTypes().setAll(stop, ButtonType.CLOSE);
        } else if (task.status.equals("Pausada") && (direct || agent != null && "disponível".equals(agent.status))) {
            dialog.getButtonTypes().setAll(resume, ButtonType.CLOSE);
        } else dialog.getButtonTypes().setAll(ButtonType.CLOSE);
        ModalStyle.apply(dialog);
        ButtonType choice = dialog.showAndWait().orElse(ButtonType.CLOSE);
        if (choice == stop) stopTask(project, task, false);
        else if (choice == stopAndNext) stopTask(project, task, true);
        else if (choice == resume) {
            if (direct) {
                for (Task waiting : project.tasks)
                    if (task.chatId.equals(waiting.chatId) && ChatThread.CODEX_ID.equals(waiting.agentId)
                            && "Pausada".equals(waiting.status)) waiting.status = "Na fila";
                startNextCodexTask(project, project.chatFor(task));
                save();
                show(screen);
            } else resumeAgentQueue(project, agent);
        }
    }

    void stopTask(Project project, Task task, boolean startNext) {
        if (!"Em andamento".equals(task.status)) return;
        Agent agent = project.agent(task.agentId);
        boolean direct = project.chatFor(task).isCodex();
        if (agent != null) {
            for (Task waiting : project.tasks) {
                if (!agent.id.equals(waiting.agentId) || waiting.id.equals(task.id)) continue;
                if (startNext && "Pausada".equals(waiting.status)) waiting.status = "Na fila";
                else if (!startNext && "Na fila".equals(waiting.status)) waiting.status = "Pausada";
            }
        }
        if (direct) for (Task waiting : project.tasks) {
            if (!task.chatId.equals(waiting.chatId) || !ChatThread.CODEX_ID.equals(waiting.agentId)
                    || waiting.id.equals(task.id)) continue;
            if (startNext && "Pausada".equals(waiting.status)) waiting.status = "Na fila";
            else if (!startNext && "Na fila".equals(waiting.status)) waiting.status = "Pausada";
        }
        task.status = "Interrompendo";
        task.updatedAt = WorkspaceData.now();
        ChatThread chat = project.chatFor(task);
        chat.messages.add(ChatMessage.of("system", "", "Sistema",
                "Você interrompeu a tarefa de " + (direct ? "Codex" : agent == null ? "um agente" : agent.name)
                        + (startNext ? ". A próxima tarefa da fila começará quando o processo parar."
                        : direct ? ". A fila deste chat ficou pausada." : ". A fila desse agente ficou pausada.")));
        codexService.cancel(task.id);
        CompletableFuture<Void> currentRun = taskRuns.get(task.id);
        Runnable finish = () -> {
            if (!"Interrompendo".equals(task.status)) return;
            task.status = "Cancelada";
            task.updatedAt = WorkspaceData.now();
            codexService.clearCancellation(task.id);
            if (agent != null) {
                if (!startNext) {
                    for (Task waiting : project.tasks) {
                        if (agent.id.equals(waiting.agentId) && "Na fila".equals(waiting.status))
                            waiting.status = "Pausada";
                    }
                }
                agent.status = "disponível";
                if (startNext) startNextQueuedTask(project, agent);
            }
            if (direct && startNext) startNextCodexTask(project, chat);
            save();
            if (project() != null && project().id.equals(project.id)) refreshTaskScreen();
        };
        save();
        refreshTaskScreen();
        if (currentRun == null) finish.run();
        else currentRun.whenComplete((ignored, error) -> Platform.runLater(finish));
    }

    void resumeAgentQueue(Project project, Agent agent) {
        if (agent == null || !"disponível".equals(agent.status)) return;
        for (Task task : project.tasks) {
            if (agent.id.equals(task.agentId) && "Pausada".equals(task.status))
                task.status = "Na fila";
        }
        startNextQueuedTask(project, agent);
        save();
        refreshTaskScreen();
    }

    Node taskActivityRow(Project project, ChatMessage message) {
        String timestamp = message.time == null ? "" : message.time;
        Label time = label(timestamp.length() >= 16 ? timestamp.substring(11, 16) : timestamp, "tasks-activity-time");
        time.setMinWidth(44);
        Agent agent = project.agent(message.agentId);
        String color = message.kind.equals("approval") ? "#d7a352"
                : agent != null && agent.color != null ? agent.color : "#a3a3a1";
        Circle marker = new Circle(4, Color.web(color));
        Text sender = new Text(message.sender + " ");
        sender.setFill(Color.web(color));
        sender.setStyle("-fx-font-weight: bold;");
        Text text = new Text(shorten(message.text, 125));
        text.setFill(Color.web("#cececc"));
        TextFlow description = new TextFlow(sender, text);
        description.getStyleClass().add("tasks-activity-description");
        HBox.setHgrow(description, Priority.ALWAYS);
        HBox line = row(10, time, marker, description);
        line.setAlignment(Pos.TOP_LEFT);
        line.getStyleClass().add("tasks-activity-row");
        return line;
    }

}
