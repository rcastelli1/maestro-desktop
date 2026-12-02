package br.com.agenteslocal;

import br.com.agenteslocal.window.ModalStyle;
import br.com.agenteslocal.chat.SelectableMessageText;
import br.com.agenteslocal.chat.MarkdownMessage;
import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.Approval;
import br.com.agenteslocal.model.WorkspaceData.ChatMessage;
import br.com.agenteslocal.model.WorkspaceData.ChatThread;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.model.WorkspaceData.Task;
import br.com.agenteslocal.window.UiIcons;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyEvent;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritablePixelFormat;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.stage.FileChooser;
import javafx.util.Duration;
import java.io.IOException;
import java.awt.Desktop;
import java.io.ByteArrayOutputStream;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Chat message rendering, replies, attachments, and activity display. */
abstract class ChatMessages extends ChatScreen {
    SelectableMessageText messageBody(Project project, ChatThread chat, ChatMessage message) {
        String body = message.text;
        String content = body == null ? "" : body;
        MarkdownMessage.Result rendered = MarkdownMessage.parse(content);
        SelectableMessageText flow = new SelectableMessageText(content, rendered);
        flow.getStyleClass().add("message-rich");
        for (MarkdownMessage.Run run : rendered.runs()) {
            if ((run.flags() & (MarkdownMessage.CODE | MarkdownMessage.BLOCK_CODE | MarkdownMessage.LINK)) != 0) {
                flow.getChildren().add(markdownText(run, null));
                continue;
            }
            java.util.regex.Matcher mention = java.util.regex.Pattern
                    .compile("(?<![\\p{L}\\p{N}_.])@[\\p{L}\\p{N}_-]+")
                    .matcher(run.text());
            int offset = 0;
            while (mention.find()) {
                if (mention.start() > offset)
                    flow.getChildren().add(markdownText(new MarkdownMessage.Run(
                            run.text().substring(offset, mention.start()), run.flags(), run.url()), null));
                String found = mention.group();
                Agent agent = project.agents.stream().filter(a -> found.equalsIgnoreCase("@" + a.name)).findFirst().orElse(null);
                flow.getChildren().add(markdownText(new MarkdownMessage.Run(found, run.flags(), run.url()),
                        agent == null || agent.color == null ? "#9fc4e8" : agent.color));
                offset = mention.end();
            }
            if (offset < run.text().length())
                flow.getChildren().add(markdownText(new MarkdownMessage.Run(
                        run.text().substring(offset), run.flags(), run.url()), null));
        }
        if (rendered.text().isEmpty()) flow.getChildren().add(messageText(" ", "#e3e3e1"));
        List<int[]> ranges = new ArrayList<>();
        for (AnnotationEntry entry : annotationsFor(chat, message.id)) {
            var annotation = entry.annotation();
            if (annotation.end > annotation.start && annotation.start >= 0
                    && annotation.end <= content.length()
                    && content.substring(annotation.start, annotation.end).equals(annotation.quote))
                ranges.add(new int[]{annotation.start, annotation.end});
        }
        flow.highlightAnnotations(ranges);
        return flow;
    }

    Text markdownText(MarkdownMessage.Run run, String mentionColor) {
        int flags = run.flags();
        String color = mentionColor;
        if (color == null) {
            if ((flags & MarkdownMessage.LINK) != 0) color = "#8fbed8";
            else if ((flags & MarkdownMessage.QUOTE) != 0) color = "#b1b6b8";
            else if ((flags & MarkdownMessage.SPOILER) != 0) color = "#c1b5d2";
            else if ((flags & (MarkdownMessage.CODE | MarkdownMessage.BLOCK_CODE | MarkdownMessage.TABLE)) != 0) color = "#c8d9e7";
            else color = "#e3e3e1";
        }
        Text text = messageText(run.text(), color);
        String family = (flags & (MarkdownMessage.CODE | MarkdownMessage.BLOCK_CODE | MarkdownMessage.TABLE)) != 0
                ? "Consolas" : "Segoe UI";
        double size = (flags & MarkdownMessage.HEADING) != 0 ? 16
                : (flags & MarkdownMessage.TABLE) != 0 ? 11.5
                : (flags & MarkdownMessage.BLOCK_CODE) != 0 ? 12.5
                : (flags & MarkdownMessage.CODE) != 0 ? 13 : 14;
        text.setStyle("-fx-font-family: '" + family + "'; -fx-font-size: " + size + "px;"
                + ((flags & MarkdownMessage.BOLD) != 0 ? " -fx-font-weight: bold;" : "")
                + ((flags & MarkdownMessage.ITALIC) != 0 ? " -fx-font-style: italic;" : ""));
        text.setStrikethrough((flags & MarkdownMessage.STRIKE) != 0);
        if ((flags & MarkdownMessage.LINK) != 0 && run.url() != null) {
            text.setUnderline(true);
            text.setCursor(javafx.scene.Cursor.HAND);
            text.setOnMouseClicked(event -> {
                if (event.getClickCount() != 1 || event.isStillSincePress() == false) return;
                try {
                    URI uri = URI.create(run.url());
                    if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) return;
                    Thread.startVirtualThread(() -> {
                        try { Desktop.getDesktop().browse(uri); }
                        catch (IOException | UnsupportedOperationException ignored) { }
                    });
                } catch (IllegalArgumentException ignored) { }
            });
        }
        return text;
    }

    Text messageText(String value, String color) {
        Text text = new Text(value);
        text.setFill(Color.web(color));
        text.setStyle("-fx-font-family: 'Segoe UI'; -fx-font-size: 14px;");
        return text;
    }

    Node approvedChatCard(Project project, Approval approval) {
        Agent agent = project.agent(approval.agentId);
        Task task = project.task(approval.taskId);
        String color = agent == null || agent.color == null ? "#79bd8d" : agent.color;
        VBox card = new VBox(7);
        card.getStyleClass().add("chat-running-card");
        card.setPrefWidth(560);
        card.setMaxWidth(560);
        Label title = label("Aprovado por você", "chat-running-title");
        title.setGraphic(UiIcons.icon("check", 15));
        String detail = task == null ? approval.title
                : agent == null ? "Tarefa em andamento: " + task.title
                : agent.name + ("Em andamento".equals(task.status) ? " está trabalhando em " : " trabalhou em ")
                        + shorten(task.title, 75);
        card.getChildren().addAll(title, label(detail, "chat-running-detail"));
        if (task != null) card.getChildren().add(activityBar(task, "#80c394"));
        HBox line = row(12, agent == null ? dot(color) : smallAvatar(agent, 16), card, grow());
        line.setAlignment(Pos.TOP_LEFT);
        return line;
    }

    Node answeredQuestionCard(Approval question) {
        VBox card = new VBox(2);
        card.getStyleClass().add("chat-answered-card");
        card.setPrefWidth(560);
        String number = "Ignorada".equals(question.status) ? "–" : String.valueOf(question.selectedChoice + 1);
        Label marker = label(number, "chat-answer-number");
        Label caption = label("Ignorada".equals(question.status) ? "Você pulou a pergunta" : "Você respondeu",
                "chat-answer-caption");
        Label answer = label(question.response, "chat-answer-text");
        VBox description = new VBox(1, caption, answer);
        HBox.setHgrow(description, Priority.ALWAYS);
        card.getChildren().add(row(9, marker, description, grow(), UiIcons.icon("check", 15)));
        return card;
    }

    Node activityBar(Task task, String color) {
        StackPane track = new StackPane();
        track.getStyleClass().add("chat-running-track");
        track.setMaxWidth(Double.MAX_VALUE);
        Region fill = new Region();
        fill.getStyleClass().add("chat-running-fill");
        fill.setStyle("-fx-background-color: " + color + ";");
        fill.setMaxWidth(Region.USE_PREF_SIZE);
        track.getChildren().add(fill);
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);

        DoubleProperty fraction = new SimpleDoubleProperty();
        fill.prefWidthProperty().bind(track.widthProperty().multiply(fraction));
        if (!"Em andamento".equals(task.status)) {
            fraction.set(1);
        } else {
            long started = chatProgressStartedAt.computeIfAbsent(task.id, ignored -> System.nanoTime());
            double elapsed = Math.max(0, (System.nanoTime() - started) / 1_000_000.0);
            double base = Math.max(0.08, Math.min(0.85, task.progress / 100.0));
            double current = base + (0.9 - base) * Math.min(1, elapsed / 15_000.0);
            fraction.set(current);
            if (!data.reduceAnimations && elapsed < 15_000) {
                Timeline timeline = new Timeline(
                        new KeyFrame(Duration.ZERO, new KeyValue(fraction, current)),
                        new KeyFrame(Duration.millis(15_000 - elapsed),
                                new KeyValue(fraction, 0.9, Interpolator.LINEAR)));
                timeline.play();
                chatAnimations.add(timeline);
            }
        }
        return track;
    }

    Node chatMessage(Project project, ChatThread chat, ChatMessage message) {
        if (message.kind.equals("approval")) {
            Approval approval = project.approvals.stream().filter(a -> a.id.equals(message.agentId))
                    .findFirst().orElse(null);
            if (approval == null) return new Region();
            if ("question".equals(approval.kind)) {
                Agent agent = project.agent(approval.agentId);
                Node question = "Pendente".equals(approval.status)
                        ? questionCard(project, approval) : answeredQuestionCard(approval);
                if (question instanceof Region region) region.setMaxWidth(560);
                return row(12, agent == null ? dot("#777777") : smallAvatar(agent, 16), question, grow());
            }
            if ("Aprovado".equals(approval.status)) return approvedChatCard(project, approval);
            VBox bubble = card();
            bubble.getStyleClass().add("chat-approval");
            bubble.setPrefWidth(560);
            bubble.setMaxWidth(560);
            bubble.getChildren().addAll(label("Pedido de aprovação", "amber-text row-title"),
                    label(approval.title, "message-text"), label(approval.detail, "muted"));
            if (approval.status.equals("Pendente")) {
                bubble.getChildren().add(row(9,
                        button("Aprovar", "primary-button", () -> approve(project, approval)),
                        button("Negar", "outline-button", () -> reject(project, approval)),
                        button("Ver detalhes", "link-button", () -> alert("Detalhes da aprovação", approval.detail))));
            } else {
                bubble.getChildren().add(badge(approval.status));
            }
            Agent requester = project.agent(approval.agentId);
            return row(12, requester == null ? dot("#777777") : smallAvatar(requester, 16), bubble, grow());
        }
        if (message.kind.equals("system")) {
            HBox info = row(9, dot("#848484"), label(shorten(message.text, 180), "muted"));
            info.getStyleClass().add("system-message");
            return info;
        }
        if (message.kind.equals("error")) {
            VBox bubble = new VBox(6, label("Falha na tarefa", "chat-error-title"),
                    collapsibleMessageBody(project, chat, message));
            bubble.getStyleClass().add("chat-error-card");
            bubble.setMaxWidth(560);
            HBox line = row(12, dot("#d77979"), bubble, grow());
            line.setAlignment(Pos.TOP_LEFT);
            return line;
        }
        if (message.kind.equals("progress")) {
            if (isProgressNote(message)) return progressBubble(project, chat, List.of(message), message);
            HBox info = row(8, dot("#777777"), label(message.text, "chat-activity-text"));
            info.getStyleClass().add("system-message");
            return info;
        }
        boolean user = message.kind.equals("user");
        Agent agent = project.agent(message.agentId);
        VBox bubble = new VBox(8);
        bubble.getStyleClass().addAll("message-bubble", user ? "user-message" : "agent-message");
        bubble.setMaxWidth(560);
        Label author = label(message.sender, user ? "message-author-user" : "message-author");
        if (!user && agent != null && agent.color != null) author.setStyle("-fx-text-fill: " + agent.color + ";");
        if (!user) bubble.getChildren().add(author);
        if (message.replyToMessageId != null && !message.replyToMessageId.isBlank())
            bubble.getChildren().add(replyQuote(message));
        if (message.annotations != null && !message.annotations.isEmpty())
            bubble.getChildren().add(sentAnnotations(message));
        if (message.text != null && !message.text.isBlank())
            bubble.getChildren().add(collapsibleMessageBody(project, chat, message));
        if (!user && !chat.isPrivate() && !chat.isCodex()) {
            Agent next = nextHandoffRecipient(project, message);
            boolean alreadySent = project.tasks.stream().anyMatch(task -> message.id.equals(task.delegatedFromMessageId));
            if (next != null && !alreadySent) {
                Button handoff = button("Encaminhar para @" + next.name, "chat-handoff-button",
                        () -> delegateAgentMessage(project, chat, message, false));
                handoff.setTooltip(new Tooltip("Criar uma tarefa para " + next.name + " nesta conversa"));
                bubble.getChildren().add(handoff);
            }
        }
        if (message.attachments != null && !message.attachments.isEmpty()) {
            FlowPane previews = new FlowPane(7, 7);
            previews.getStyleClass().add("chat-attachment-list");
            message.attachments.forEach(path -> previews.getChildren().add(attachmentPreview(project, "", path, false)));
            bubble.getChildren().add(previews);
        }
        String time = message.time == null ? "" : message.time;
        if (time.length() >= 16) time = time.substring(11, 16);
        bubble.getChildren().add(messageFooter(project, chat, message, time));
        HBox line = row(12);
        if (user) {
            line.getChildren().addAll(grow(), bubble);
        } else {
            line.getChildren().addAll(chat.isCodex() ? UiIcons.icon("terminal", 20)
                    : agent == null ? dot("#777777") : smallAvatar(agent, 16), bubble, grow());
            line.setAlignment(Pos.TOP_LEFT);
        }
        return line;
    }

    void attachFiles(Project project) {
        attachFiles(project, project.activeChat());
    }

    void attachFiles(Project project, ChatThread chat) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Anexar arquivos à mensagem");
        List<java.io.File> selected = chooser.showOpenMultipleDialog(stage);
        if (selected == null || selected.isEmpty()) return;
        String chatKey = project.id + ":" + chat.id;
        List<String> files = pendingAttachments.computeIfAbsent(chatKey, ignored -> new ArrayList<>());
        for (java.io.File source : selected) {
            try {
                files.add(repository.storeAttachment(project.id, source.toPath()).toString());
            } catch (IOException e) {
                alert("Anexo", "Não foi possível anexar " + source.getName() + ": " + e.getMessage());
            }
        }
        refreshConversationComposer(project, chat);
    }

    void pasteChatAttachment(Project project, KeyEvent event) {
        pasteChatAttachment(project, project.activeChat(), event);
    }

    void pasteChatAttachment(Project project, ChatThread chat, KeyEvent event) {
        if (event.getCode() != KeyCode.V || !event.isShortcutDown()) return;
        Clipboard clipboard = Clipboard.getSystemClipboard();
        String chatKey = project.id + ":" + chat.id;
        if (clipboard.hasImage()) {
            event.consume();
            try {
                Image image = clipboard.getImage();
                if (image == null || image.getPixelReader() == null) throw new IOException("Imagem indisponível");
                int width = (int) image.getWidth();
                int height = (int) image.getHeight();
                if (width <= 0 || height <= 0 || (long) width * height > 30_000_000)
                    throw new IOException("A imagem é grande demais para ser anexada");
                int[] pixels = new int[width * height];
                PixelReader reader = image.getPixelReader();
                reader.getPixels(0, 0, width, height, WritablePixelFormat.getIntArgbInstance(), pixels, 0, width);
                BufferedImage buffer = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
                buffer.setRGB(0, 0, width, height, pixels, 0, width);
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                if (!ImageIO.write(buffer, "png", output)) throw new IOException("Não foi possível gerar o PNG");
                String filename = "Captura_de_tela_" + LocalDateTime.now().format(
                        DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")) + ".png";
                Path stored = repository.storeAttachment(project.id, filename, output.toByteArray());
                pendingAttachments.computeIfAbsent(chatKey, ignored -> new ArrayList<>()).add(stored.toString());
                refreshConversationComposer(project, chat);
            } catch (IOException | RuntimeException error) {
                alert("Colar imagem", "Não foi possível anexar a imagem: " + error.getMessage());
            }
        } else if (clipboard.hasFiles()) {
            event.consume();
            List<String> files = pendingAttachments.computeIfAbsent(chatKey, ignored -> new ArrayList<>());
            for (java.io.File source : clipboard.getFiles()) {
                try {
                    files.add(repository.storeAttachment(project.id, source.toPath()).toString());
                } catch (IOException error) {
                    alert("Colar arquivo", "Não foi possível anexar " + source.getName() + ": " + error.getMessage());
                }
            }
            refreshConversationComposer(project, chat);
        }
    }

    boolean isImageAttachment(String path) {
        String lower = path.toLowerCase(Locale.ROOT);
        return lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".bmp");
    }

    String attachmentName(String path) {
        String name = Path.of(path).getFileName().toString();
        return name.replaceFirst("^[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}_", "").replace('_', ' ');
    }

    Node attachmentPreview(Project project, String chatKey, String path, boolean pending) {
        VBox card = new VBox(5);
        card.getStyleClass().add("chat-attachment-card");
        String filename = attachmentName(path);
        if (isImageAttachment(path) && Files.isRegularFile(Path.of(path))) {
            Image image = new Image(Path.of(path).toUri().toString(), pending ? 120 : 460,
                    pending ? 90 : 300, true, true);
            if (!image.isError()) {
                ImageView thumbnail = new ImageView(image);
                thumbnail.setFitWidth(pending ? 120 : "files".equals(screen) ? 170 : 460);
                thumbnail.setFitHeight(pending ? 90 : 300);
                thumbnail.setPreserveRatio(true);
                Button open = new Button();
                open.setGraphic(thumbnail);
                open.getStyleClass().add("chat-image-open");
                open.setTooltip(new Tooltip("Abrir imagem"));
                open.setOnAction(event -> showImage(path, filename));
                card.getChildren().add(open);
            }
        }
        Node name;
        if (path.toLowerCase(Locale.ROOT).endsWith(".txt")) {
            Button open = new Button(shorten(filename, pending ? 26 : 56));
            open.setGraphic(UiIcons.icon("file-text", 15));
            open.getStyleClass().add("chat-text-open");
            open.setTooltip(new Tooltip("Abrir " + filename));
            open.setOnAction(event -> showTextAttachment(path, filename));
            name = open;
        } else {
            Label title = label(shorten(filename, pending ? 26 : 56), "chat-attachment-name");
            title.setTooltip(new Tooltip(filename));
            name = title;
        }
        HBox footer = row(5, name);
        if (pending) {
            Button remove = new Button();
            remove.setGraphic(UiIcons.icon("x", 13));
            remove.getStyleClass().add("chat-attachment-remove");
            remove.setTooltip(new Tooltip("Remover anexo"));
            remove.setOnAction(event -> {
                List<String> files = pendingAttachments.get(chatKey);
                if (files != null) files.remove(path);
                try {
                    repository.discardAttachment(project.id, Path.of(path));
                } catch (IOException error) {
                    alert("Anexo", "Não foi possível remover o arquivo: " + error.getMessage());
                }
                ChatThread chat = project.chat(chatKey.substring(project.id.length() + 1));
                if (chat != null) refreshConversationComposer(project, chat);
            });
            footer.getChildren().addAll(grow(), remove);
        }
        card.getChildren().add(footer);
        return card;
    }

    void showTextAttachment(String path, String filename) {
        try {
            Path file = Path.of(path);
            if (!Files.isRegularFile(file)) {
                alert("Arquivo de texto", "Este arquivo não está mais disponível.");
                return;
            }
            if (Files.size(file) > 1_000_000) {
                alert("Arquivo de texto", "Este arquivo é grande demais para abrir na prévia.");
                return;
            }
            TextArea content = new TextArea(Files.readString(file, StandardCharsets.UTF_8));
            content.setEditable(false);
            content.setWrapText(true);
            content.setPrefSize(680, 460);
            content.getStyleClass().add("chat-text-viewer");
            Dialog<ButtonType> viewer = new Dialog<>();
            viewer.setTitle(filename);
            viewer.initOwner(stage);
            viewer.getDialogPane().getButtonTypes().add(new ButtonType("Fechar", ButtonBar.ButtonData.CANCEL_CLOSE));
            viewer.getDialogPane().setContent(content);
            ModalStyle.apply(viewer);
            viewer.showAndWait();
        } catch (IOException | RuntimeException error) {
            alert("Arquivo de texto", "Não foi possível abrir o arquivo: " + error.getMessage());
        }
    }

    void showImage(String path, String filename) {
        if (!Files.isRegularFile(Path.of(path))) {
            alert("Imagem", "Este arquivo não está mais disponível.");
            return;
        }
        Image image = new Image(Path.of(path).toUri().toString(), 2400, 2400, true, true);
        if (image.isError()) {
            alert("Imagem", "Não foi possível abrir esta imagem.");
            return;
        }
        ImageView view = new ImageView(image);
        view.setPreserveRatio(true);
        view.setFitWidth(900);
        view.setFitHeight(620);
        StackPane canvas = new StackPane(view);
        canvas.getStyleClass().add("chat-image-viewer");
        Dialog<ButtonType> viewer = new Dialog<>();
        viewer.setTitle(filename);
        viewer.initOwner(stage);
        viewer.getDialogPane().getButtonTypes().add(new ButtonType("Fechar", ButtonBar.ButtonData.CANCEL_CLOSE));
        viewer.getDialogPane().setContent(canvas);
        ModalStyle.apply(viewer);
        viewer.showAndWait();
    }

}
