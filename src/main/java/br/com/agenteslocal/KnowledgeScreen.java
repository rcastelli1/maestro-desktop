package br.com.agenteslocal;

import br.com.agenteslocal.knowledge.KnowledgeService;
import br.com.agenteslocal.model.WorkspaceData.Agent;
import br.com.agenteslocal.model.WorkspaceData.KnowledgeFile;
import br.com.agenteslocal.model.WorkspaceData.Project;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Project knowledge base and indexing interface. */
abstract class KnowledgeScreen extends FilesScreen {
    Node knowledge() {
        Project project = project();
        VBox page = page();
        page.getChildren().add(row(16,
                heading("Base de conhecimento", "Os agentes consultam estas fontes ao responder. O índice fica neste computador."),
                grow(), button("Reindexar tudo", "outline-button", () -> reindexKnowledge(project)),
                button("+ Adicionar fonte", "primary-button", () -> addKnowledge(project))));
        long indexed = project.knowledge.stream().filter(file -> file.status.equals("Indexado")).count();
        int chunks = project.knowledge.stream().mapToInt(file -> file.chunkCount).sum();
        long bytes = 0;
        for (KnowledgeFile file : project.knowledge) {
            if (file.indexedPath != null && !file.indexedPath.isBlank()) {
                try { bytes += Files.size(Path.of(file.indexedPath)); } catch (IOException ignored) { }
            }
        }
        long errors = project.knowledge.stream().filter(file -> file.status.equals("Erro")).count();
        HBox metrics = row(16,
                metric("Itens indexados", String.valueOf(indexed), project.knowledge.size() + " fontes", "green"),
                metric("Trechos", String.valueOf(chunks), "pesquisáveis", ""),
                metric("Tamanho do índice", bytes < 1_000_000
                        ? Math.max(1, bytes / 1024) + " KB"
                        : String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0), "armazenado localmente", ""),
                metric("Precisam de atenção", String.valueOf(errors), "fontes com erro", errors > 0 ? "amber" : "green"));
        page.getChildren().add(metrics);

        HBox columns = row(18);
        VBox left = new VBox(14);
        VBox right = new VBox(14);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);
        left.setPrefWidth(640);
        right.setPrefWidth(440);

        VBox drop = new VBox(6);
        drop.getStyleClass().add("drop-zone");
        drop.getChildren().addAll(label("Arraste arquivos ou pastas para cá", "row-title"),
                label("PDF com texto, DOCX, Markdown, CSV, código e arquivos de texto · até 25 MB por arquivo", "tiny-muted"),
                row(8, button("Escolher arquivos", "outline-button", () -> addKnowledge(project)),
                        button("Escolher pasta", "outline-button", () -> addKnowledgeFolder(project))));
        drop.setOnDragOver(event -> {
            if (event.getDragboard().hasFiles()) event.acceptTransferModes(TransferMode.COPY);
            event.consume();
        });
        drop.setOnDragDropped(event -> {
            if (event.getDragboard().hasFiles()) {
                importKnowledgePaths(project, event.getDragboard().getFiles().stream().map(java.io.File::toPath).toList());
                event.setDropCompleted(true);
            }
            event.consume();
        });
        left.getChildren().add(drop);

        VBox files = card();
        files.getChildren().add(label("Fontes", "section-title"));
        if (project.knowledge.isEmpty()) files.getChildren().add(emptyText("Nenhuma fonte ainda. Adicione arquivos ou uma pasta."));
        for (KnowledgeFile file : project.knowledge) {
            String kind = file.name.contains(".") ? file.name.substring(file.name.lastIndexOf('.') + 1).toUpperCase(Locale.ROOT) : "TXT";
            HBox line = row(10, label(kind, "source-kind"),
                    new VBox(2, label(file.name, "row-title"),
                            label(file.chunkCount + " trechos · " + Math.max(1, file.size / 1024) + " KB", "tiny-muted")),
                    grow(), label(file.status, file.status.equals("Erro") ? "red-text" : "green-text"),
                    button("Reindexar", "outline-button", () -> reindexKnowledge(project, file)),
                    button("Remover", "outline-button", () -> {
                        if (!confirm("Remover fonte", "Remover " + file.name + " da base de conhecimento?")) return;
                        project.knowledge.remove(file);
                        deleteKnowledgeCopy(file);
                        save();
                        show("knowledge");
                    }));
            line.getStyleClass().add("list-row");
            files.getChildren().add(line);
            if (file.status.equals("Erro") && !file.error.isBlank())
                files.getChildren().add(label(file.error, "red-text tiny-muted"));
        }
        left.getChildren().add(files);

        VBox preview = card();
        preview.getChildren().addAll(label("Testar busca", "section-title"),
                label("Veja os trechos que um agente receberia para esta pergunta.", "tiny-muted"));
        TextField query = field("", "Pergunte algo sobre as fontes");
        VBox results = new VBox(9);
        Button search = button("Buscar", "primary-button", () -> {
            results.getChildren().clear();
            List<KnowledgeService.Hit> hits = knowledgeService.search(project, query.getText(), "");
            if (hits.isEmpty()) {
                results.getChildren().add(emptyText("Nenhum trecho encontrado para esta pergunta."));
                return;
            }
            int number = 0;
            for (KnowledgeService.Hit hit : hits) {
                number++;
                VBox result = new VBox(6,
                        row(7, badge(String.valueOf(number)), label(hit.name(), "row-title"), grow(),
                                label(hit.score() + " ocorrências", "green-text")),
                        label(shorten(hit.text(), 310), "message-text"));
                result.getStyleClass().add("search-hit");
                results.getChildren().add(result);
            }
        });
        query.setOnAction(event -> search.fire());
        HBox queryLine = row(8, query, search);
        HBox.setHgrow(query, Priority.ALWAYS);
        preview.getChildren().addAll(queryLine, results);
        right.getChildren().add(preview);

        VBox access = card();
        access.getChildren().addAll(label("Quem pode consultar", "section-title"),
                label("Desligar um agente impede que trechos desta base sejam enviados às suas próximas tarefas.", "tiny-muted"));
        for (Agent agent : project.agents) {
            CheckBox allowed = new CheckBox();
            allowed.setSelected(agent.canUseKnowledge);
            allowed.selectedProperty().addListener((o, before, after) -> { agent.canUseKnowledge = after; save(); });
            access.getChildren().add(row(9, smallAvatar(agent, 12), label(agent.name, "row-title"), grow(), allowed));
        }
        right.getChildren().add(access);
        columns.getChildren().addAll(left, right);
        page.getChildren().add(columns);
        return scroll(page);
    }

    void addKnowledge(Project project) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Adicionar fontes à base de conhecimento");
        List<java.io.File> selected = chooser.showOpenMultipleDialog(stage);
        if (selected != null) importKnowledgePaths(project, selected.stream().map(java.io.File::toPath).toList());
    }

    void addKnowledgeFolder(Project project) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Adicionar pasta à base de conhecimento");
        java.io.File selected = chooser.showDialog(stage);
        if (selected != null) importKnowledgePaths(project, List.of(selected.toPath()));
    }

    void importKnowledgePaths(Project project, List<Path> selected) {
        submitKnowledgeJob(project, () -> {
            List<Path> files = new ArrayList<>();
            for (Path path : selected) {
                if (Files.isDirectory(path)) {
                    try (var walk = Files.walk(path, 5)) {
                        walk.filter(Files::isRegularFile).filter(knowledgeService::canIndex)
                                .limit(Math.max(0, 120 - files.size())).forEach(files::add);
                    } catch (IOException ignored) { }
                } else if (knowledgeService.canIndex(path)) files.add(path);
                if (files.size() >= 120) break;
            }
            List<KnowledgeFile> entries = new ArrayList<>();
            for (Path source : files) {
                KnowledgeFile entry = new KnowledgeFile();
                entry.name = source.getFileName().toString();
                try {
                    Path stored = repository.storeKnowledge(project.id, source);
                    entry.storedPath = stored.toString();
                    entry.size = Files.size(stored);
                    try { knowledgeService.index(entry); }
                    catch (IOException e) { entry.status = "Erro"; entry.error = e.getMessage(); }
                    entries.add(entry);
                } catch (IOException ignored) { }
            }
            Platform.runLater(() -> {
                project.knowledge.addAll(entries);
                save();
                if (project() != null && project().id.equals(project.id)) show("knowledge");
                if (entries.isEmpty()) alert("Conhecimento", "Nenhum arquivo compatível foi encontrado.");
            });
        });
    }

    void reindexKnowledge(Project project) {
        reindexKnowledgeFiles(project, new ArrayList<>(project.knowledge));
    }

    void reindexKnowledge(Project project, KnowledgeFile file) {
        reindexKnowledgeFiles(project, List.of(file));
    }

    void reindexKnowledgeFiles(Project project, List<KnowledgeFile> files) {
        submitKnowledgeJob(project, () -> {
            for (KnowledgeFile file : files) {
                try { knowledgeService.index(file); }
                catch (IOException e) { file.status = "Erro"; file.error = e.getMessage(); }
            }
            Platform.runLater(() -> {
                save();
                if (project() != null && project().id.equals(project.id)) show("knowledge");
            });
        });
    }

    void submitKnowledgeJob(Project project, Runnable work) {
        knowledgeJobs.merge(project.id, 1, Integer::sum);
        workers.submit(() -> {
            try {
                work.run();
            } finally {
                Platform.runLater(() -> finishKnowledgeJob(project.id));
            }
        });
    }

    void finishKnowledgeJob(String projectId) {
        knowledgeJobs.computeIfPresent(projectId, (id, count) -> count <= 1 ? null : count - 1);
    }

    void deleteKnowledgeCopy(KnowledgeFile file) {
        Path home = repository.home().toAbsolutePath().normalize();
        for (String path : List.of(file.storedPath, file.indexedPath == null ? "" : file.indexedPath)) {
            if (path.isBlank()) continue;
            try {
                Path target = Path.of(path).toAbsolutePath().normalize();
                if (target.startsWith(home)) Files.deleteIfExists(target);
            } catch (IOException | RuntimeException ignored) { }
        }
    }

}
