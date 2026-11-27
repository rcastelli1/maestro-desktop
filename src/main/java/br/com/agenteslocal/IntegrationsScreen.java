package br.com.agenteslocal;

import br.com.agenteslocal.codex.PluginService;
import br.com.agenteslocal.model.WorkspaceData.McpServer;
import br.com.agenteslocal.model.WorkspaceData.Project;
import br.com.agenteslocal.window.UiIcons;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** MCP servers and plugin management interface. */
abstract class IntegrationsScreen extends KnowledgeScreen {
    Node plugins() {
        Project project = project();
        String codex = codexService.executable();
        VBox page = page();
        page.getChildren().add(row(16,
                heading("Plugins e integrações", "Instale habilidades do Codex e gerencie ferramentas conectadas ao projeto."),
                grow(), button("Atualizar", "outline-button", () -> {
                    pluginListingError = "";
                    if (codex != null && !pluginLoading) loadPlugins(codex);
                    show("plugins");
                }),
                button("Instalar de pasta ou link", "outline-button", this::addMarketplace),
                button("Gerenciar MCPs", "primary-button", () -> show("mcps"))));
        HBox columns = row(18);
        VBox left = new VBox(16);
        VBox right = new VBox(16);
        left.setPrefWidth(770);
        right.setPrefWidth(320);
        HBox.setHgrow(left, Priority.ALWAYS);
        HBox.setHgrow(right, Priority.ALWAYS);

        Label pluginStatus = label("Carregando plugins do Codex...", "muted");
        TextField search = field("", "Buscar plugin por nome ou marketplace");
        search.setPrefWidth(245);
        HBox filters = row(2);
        filters.getStyleClass().add("segments");
        for (String option : List.of("Todos", "Instalados", "Catálogo")) {
            filters.getChildren().add(button(option, pluginFilter.equals(option) ? "segment selected" : "segment", () -> {
                pluginFilter = option;
                show("plugins");
            }));
        }
        left.getChildren().add(row(10, filters, grow(), search));
        left.getChildren().add(pluginStatus);
        FlowPane pluginList = new FlowPane(13, 13);
        left.getChildren().add(pluginList);

        VBox mcpSummary = card();
        long active = project.mcps.stream().filter(mcp -> mcp.enabled).count();
        mcpSummary.getChildren().addAll(label("MCPs do projeto", "section-title"),
                label(active + " ativos de " + project.mcps.size() + " configurados", "muted"),
                label("Cada tarefa recebe os servidores ativos deste projeto.", "tiny-muted"),
                button("Abrir gerenciador", "outline-button", () -> show("mcps")));
        right.getChildren().add(mcpSummary);
        VBox pluginInfo = card();
        pluginInfo.getChildren().addAll(label("Sobre os plugins", "section-title"),
                label("Instalação feita pelo Codex CLI neste computador. Ela vale para sua configuração local, não apenas para este projeto.", "muted"),
                label("A lista inclui as integrações Gmail e Atlassian, além de recursos do Codex como Pages e Sites. Por isso pode ter mais itens que o painel de conexões do Codex.", "tiny-muted"),
                label("Alguns plugins pedem conexão ou login adicional quando usados.", "tiny-muted"));
        right.getChildren().add(pluginInfo);
        columns.getChildren().addAll(left, right);
        page.getChildren().add(columns);
        if (codex == null) {
            pluginStatus.setText("Instale ou configure o Codex CLI para gerenciar plugins.");
        } else {
            if (!codex.equals(pluginListingExecutable)) {
                pluginListing = null;
                pluginListingError = "";
            }
            if (pluginListing != null) {
                PluginService.Listing listing = pluginListing;
                pluginStatus.setText(listing.installed().size() + " instalados · "
                        + listing.available().size() + " no catálogo"
                        + (pluginListingError.isBlank() ? "" : " · Não foi possível atualizar"));
                Runnable render = () -> renderPlugins(pluginList, search.getText(), listing, codex, pluginStatus);
                search.textProperty().addListener((o, before, after) -> render.run());
                render.run();
            } else if (!pluginListingError.isBlank()) {
                pluginStatus.setText("Não foi possível carregar plugins: " + pluginListingError);
            }
            if (!pluginLoading && pluginListingError.isBlank()
                    && (pluginListing == null
                    || System.currentTimeMillis() - pluginListingUpdatedAt > 60_000))
                loadPlugins(codex);
        }
        return scroll(page);
    }

    void loadPlugins(String codex) {
        pluginLoading = true;
        pluginListingExecutable = codex;
        pluginListingError = "";
        pluginWorkers.submit(() -> {
            PluginService.Listing result = null;
            String failure = "";
            try { result = pluginService.list(codex); }
            catch (Exception error) { failure = error.getMessage() == null
                    ? error.getClass().getSimpleName() : error.getMessage(); }
            PluginService.Listing listing = result;
            String message = failure;
            Platform.runLater(() -> {
                if (!codex.equals(pluginListingExecutable)) return;
                pluginLoading = false;
                if (listing != null) {
                    pluginListing = listing;
                    pluginListingUpdatedAt = System.currentTimeMillis();
                    pluginListingError = "";
                } else pluginListingError = message;
                if (screen.equals("plugins")) show("plugins");
            });
        });
    }

    void renderPlugins(FlowPane container, String query, PluginService.Listing listing,
                               String codex, Label status) {
        container.getChildren().clear();
        String search = query.trim().toLowerCase(Locale.ROOT);
        List<PluginService.Plugin> plugins;
        if (pluginFilter.equals("Instalados")) plugins = listing.installed();
        else if (pluginFilter.equals("Catálogo")) plugins = listing.available();
        else {
            plugins = new ArrayList<>(listing.installed());
            Set<String> installedIds = new HashSet<>();
            listing.installed().forEach(plugin -> installedIds.add(plugin.id()));
            listing.available().stream().filter(plugin -> !installedIds.contains(plugin.id()))
                    .forEach(plugins::add);
        }
        List<PluginService.Plugin> matches = plugins.stream().filter(plugin -> search.isBlank()
                || pluginDisplayName(plugin).toLowerCase(Locale.ROOT).contains(search)
                || (pluginDisplayName(plugin).equalsIgnoreCase("Atlassian")
                    && "bitbucket".contains(search))
                || plugin.id().toLowerCase(Locale.ROOT).contains(search)
                || plugin.marketplace().toLowerCase(Locale.ROOT).contains(search)).toList();
        if (matches.isEmpty()) {
            container.getChildren().add(emptyText(pluginFilter.equals("Instalados")
                    ? "Nenhum plugin instalado neste Codex CLI. Veja Todos ou o Catálogo."
                    : "Nenhum plugin encontrado."));
            return;
        }
        matches.stream().limit(30).forEach(plugin -> {
            String displayName = pluginDisplayName(plugin);
            Button action = button(plugin.installed() ? "Remover" : "Instalar", "outline-button", () -> {});
            action.setOnAction(event -> {
                action.setDisable(true);
                status.setText(plugin.installed() ? "Removendo " + displayName + "..."
                        : "Instalando " + displayName + "...");
                pluginWorkers.submit(() -> {
                    try {
                        if (plugin.installed()) pluginService.remove(codex, plugin.id());
                        else pluginService.install(codex, plugin.id());
                        Platform.runLater(() -> {
                            pluginListing = null;
                            pluginListingError = "";
                            if (screen.equals("plugins")) show("plugins");
                        });
                    } catch (Exception e) {
                        Platform.runLater(() -> {
                            action.setDisable(false);
                            status.setText("Não foi possível alterar o plugin.");
                            alert("Plugins do Codex", e.getMessage());
                        });
                    }
                });
            });
            VBox tile = card();
            tile.getStyleClass().add("plugin-tile");
            tile.setPrefWidth(236);
            tile.setMinHeight(170);
            tile.getChildren().addAll(row(9, pluginIcon(plugin, displayName), label(displayName, "row-title"), grow()),
                    label(pluginDisplayName(plugin).equalsIgnoreCase("Atlassian")
                            ? "Bitbucket · " + plugin.marketplace() : plugin.marketplace(), "muted"),
                    label("versão " + plugin.version(), "tiny-muted"), growV(),
                    row(7, badge(plugin.installed() ? "Instalado" : "Disponível"), grow(), action));
            container.getChildren().add(tile);
        });
        if (matches.size() > 30) container.getChildren().add(
                label("Mostrando 30 de " + matches.size() + ". Use a busca para filtrar.", "tiny-muted"));
    }

    String pluginDisplayName(PluginService.Plugin plugin) {
        return plugin.id().startsWith("atlassian-rovo@") ? "Atlassian Rovo" : plugin.name();
    }

    Node pluginIcon(PluginService.Plugin plugin, String displayName) {
        String source = "";
        if (!plugin.iconPath().isBlank()) {
            try { source = Path.of(plugin.iconPath()).toUri().toString(); }
            catch (RuntimeException ignored) { }
        } else if (plugin.id().startsWith("app-6a83901dde988191b3f3cefdcc19acfa@")) {
            var resource = getClass().getResource("/plugin-icons/atlassian.png");
            if (resource != null) source = resource.toExternalForm();
        }
        if (!source.isBlank()) {
            Image image = new Image(source, 32, 32, true, true, false);
            if (!image.isError()) {
                ImageView view = new ImageView(image);
                view.setFitWidth(32);
                view.setFitHeight(32);
                view.setPreserveRatio(true);
                StackPane icon = new StackPane(view);
                icon.getStyleClass().add("plugin-icon");
                icon.setMinSize(35, 35);
                icon.setPrefSize(35, 35);
                icon.setMaxSize(35, 35);
                return icon;
            }
        }
        return label(displayName.isBlank() ? "?"
                : displayName.substring(0, 1).toUpperCase(Locale.ROOT), "plugin-mark");
    }

    void addMarketplace() {
        String codex = codexService.executable();
        if (codex == null) { alert("Codex", "Codex CLI não encontrado."); return; }
        Dialog<ButtonType> dialog = dialog("Adicionar fonte de plugins");
        TextField source = field("", "Pasta local, owner/repo ou URL Git");
        VBox form = new VBox(10, label("O Codex instala plugins de fontes configuradas como marketplace.", "muted"), source);
        form.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(form);
        dialog.showAndWait().ifPresent(result -> {
            if (result.getButtonData() != ButtonBar.ButtonData.OK_DONE || source.getText().isBlank()) return;
            pluginWorkers.submit(() -> {
                try {
                    pluginService.addMarketplace(codex, source.getText().trim());
                    Platform.runLater(() -> {
                        pluginListing = null;
                        pluginListingError = "";
                        pluginFilter = "Catálogo";
                        show("plugins");
                    });
                } catch (Exception e) {
                    Platform.runLater(() -> alert("Fonte de plugins", e.getMessage()));
                }
            });
        });
    }

    Node mcps() {
        Project project = project();
        VBox page = page();
        long active = project.mcps.stream().filter(mcp -> mcp.enabled).count();
        page.getChildren().add(row(12,
                heading("MCPs", "Servidores que dão ferramentas aos agentes. " + project.mcps.size()
                        + " configurados, " + active + " ativos."), grow(),
                button("Importar JSON", "outline-button", this::importMcps),
                button("+ Adicionar servidor", "primary-button", () -> editMcp(null))));
        if (selectedMcpId.isBlank() && !project.mcps.isEmpty()) selectedMcpId = project.mcps.getFirst().id;
        McpServer selected = project.mcps.stream().filter(mcp -> mcp.id.equals(selectedMcpId)).findFirst().orElse(null);

        HBox columns = row(18);
        VBox list = new VBox(9);
        VBox details = card();
        list.setPrefWidth(410);
        details.setPrefWidth(650);
        details.setMinHeight(590);
        HBox.setHgrow(details, Priority.ALWAYS);
        TextField search = field("", "Buscar servidor");
        list.getChildren().add(search);
        VBox results = new VBox(9);
        list.getChildren().add(results);
        Runnable render = () -> {
            results.getChildren().clear();
            String query = search.getText().trim().toLowerCase(Locale.ROOT);
            for (McpServer mcp : project.mcps) {
                if (!mcp.name.toLowerCase(Locale.ROOT).contains(query)) continue;
                boolean remote = mcp.url != null && !mcp.url.isBlank();
                Button tile = new Button();
                tile.getStyleClass().add("mcp-item");
                if (mcp.id.equals(selectedMcpId)) tile.getStyleClass().add("selected");
                tile.setMaxWidth(Double.MAX_VALUE);
                tile.setMinHeight(74);
                tile.setPrefHeight(74);
                tile.setMaxHeight(74);
                StackPane serverIcon = new StackPane(UiIcons.icon(remote ? "link" : "terminal", 18));
                serverIcon.getStyleClass().add("mcp-icon");
                HBox tileContent = row(10, serverIcon,
                        new VBox(3, label(mcp.name, "row-title"),
                                label(shorten(remote ? mcp.url : mcp.command + " " + mcp.arguments.replace('\n', ' '), 43), "tiny-muted")),
                        grow(), label(mcp.enabled ? "Ativo" : "Desligado", mcp.enabled ? "green-text" : "muted"));
                tileContent.setMaxHeight(48);
                tile.setGraphic(tileContent);
                tile.setOnAction(event -> { selectedMcpId = mcp.id; show("mcps"); });
                results.getChildren().add(tile);
            }
            if (results.getChildren().isEmpty()) results.getChildren().add(emptyText("Nenhum servidor encontrado."));
        };
        search.textProperty().addListener((o, before, after) -> render.run());
        render.run();

        if (selected == null) {
            details.getChildren().addAll(label("Selecione um MCP", "section-title"),
                    label("Adicione um servidor local ou remoto para disponibilizar ferramentas aos agentes.", "muted"));
        } else {
            boolean remote = selected.url != null && !selected.url.isBlank();
            CheckBox enabled = new CheckBox("Ativo neste projeto");
            enabled.setSelected(selected.enabled);
            enabled.selectedProperty().addListener((o, before, after) -> {
                selected.enabled = after;
                save();
                show("mcps");
            });
            details.getChildren().addAll(row(9, label(selected.name, "section-title"),
                            badge(remote ? "remoto" : "local"), grow(),
                            button("Testar configuração", "outline-button", () -> alert("MCP: " + selected.name, validateMcp(selected))),
                            button("Editar", "outline-button", () -> editMcp(selected))),
                    enabled,
                    label("CONFIGURAÇÃO", "eyebrow"));
            VBox config = new VBox(8);
            config.getStyleClass().add("code-panel");
            if (remote) {
                config.getChildren().addAll(label("tipo   HTTP", "code-muted"),
                        label("url    " + selected.url, "code-line"));
            } else {
                config.getChildren().addAll(label("tipo       stdio", "code-muted"),
                        label("comando    " + selected.command, "code-line"),
                        label("argumentos " + selected.arguments.replace('\n', ' '), "code-line"));
            }
            details.getChildren().addAll(config, label("ACESSO E ESTADO", "eyebrow"),
                    label(selected.enabled ? "Será passado às próximas tarefas dos agentes." : "Desligado para as próximas tarefas.", "muted"),
                    label("O teste acima valida endereço ou comando. A conexão e as ferramentas são verificadas pelo Codex quando uma tarefa começa.", "tiny-muted"));
        }
        columns.getChildren().addAll(list, details);
        page.getChildren().add(columns);
        return scroll(page);
    }

    String validateMcp(McpServer mcp) {
        if (mcp.url != null && !mcp.url.isBlank()) {
            try {
                URI url = URI.create(mcp.url);
                if (!List.of("http", "https").contains(url.getScheme()) || url.getHost() == null)
                    return "A URL deve usar http ou https e conter um endereço válido.";
                return "URL válida. A conexão real será tentada pelo Codex na próxima tarefa.";
            } catch (IllegalArgumentException e) {
                return "URL inválida: " + e.getMessage();
            }
        }
        if (mcp.command == null || mcp.command.isBlank()) return "Informe um comando para o servidor local.";
        try {
            Path command = Path.of(mcp.command);
            if (command.isAbsolute() || mcp.command.contains("\\") || mcp.command.contains("/")) {
                return Files.isRegularFile(command) ? "Comando encontrado. O Codex tentará iniciá-lo na próxima tarefa."
                        : "O arquivo do comando não foi encontrado.";
            }
        } catch (RuntimeException e) {
            return "Caminho do comando inválido.";
        }
        String path = System.getenv().getOrDefault("PATH", "");
        for (String directory : path.split(java.io.File.pathSeparator)) {
            for (String extension : List.of("", ".exe", ".cmd", ".bat")) {
                if (!directory.isBlank() && Files.isRegularFile(Path.of(directory, mcp.command + extension)))
                    return "Comando encontrado no PATH. O Codex tentará iniciá-lo na próxima tarefa.";
            }
        }
        return "Comando não encontrado no PATH deste computador.";
    }

    void importMcps() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Importar configuração MCP em JSON");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON", "*.json"));
        java.io.File selected = chooser.showOpenDialog(stage);
        if (selected == null) return;
        try (var reader = Files.newBufferedReader(selected.toPath(), StandardCharsets.UTF_8)) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            JsonObject servers = root.has("mcpServers") && root.get("mcpServers").isJsonObject()
                    ? root.getAsJsonObject("mcpServers") : root.has("mcp_servers") && root.get("mcp_servers").isJsonObject()
                    ? root.getAsJsonObject("mcp_servers") : root;
            int imported = 0;
            int skipped = 0;
            for (var item : servers.entrySet()) {
                if (!item.getKey().matches("[A-Za-z0-9_-]+") || !item.getValue().isJsonObject()
                        || project().mcps.stream().anyMatch(mcp -> mcp.name.equals(item.getKey()))) {
                    skipped++;
                    continue;
                }
                JsonObject config = item.getValue().getAsJsonObject();
                if (config.has("env")) { skipped++; continue; }
                McpServer mcp = new McpServer();
                mcp.name = item.getKey();
                mcp.command = config.has("command") ? config.get("command").getAsString() : "";
                mcp.url = config.has("url") ? config.get("url").getAsString() : "";
                if (config.has("args") && config.get("args").isJsonArray()) {
                    List<String> args = new ArrayList<>();
                    for (JsonElement arg : config.getAsJsonArray("args")) args.add(arg.getAsString());
                    mcp.arguments = String.join("\n", args);
                }
                if (mcp.command.isBlank() && mcp.url.isBlank()) { skipped++; continue; }
                project().mcps.add(mcp);
                selectedMcpId = mcp.id;
                imported++;
            }
            save();
            alert("Importação MCP", imported + " servidores importados; " + skipped
                    + " ignorados. Entradas com variáveis de ambiente precisam de configuração manual.");
            show("mcps");
        } catch (IOException | RuntimeException e) {
            alert("Importação MCP", "Não foi possível ler o JSON: " + e.getMessage());
        }
    }

    void editMcp(McpServer existing) {
        Dialog<ButtonType> dialog = dialog(existing == null ? "Novo servidor MCP" : "Editar servidor MCP");
        TextField name = field(existing == null ? "" : existing.name, "Nome sem espaços");
        ComboBox<String> transport = new ComboBox<>();
        transport.getItems().addAll("Local (stdio)", "Remoto (HTTP)");
        transport.setValue(existing != null && existing.url != null && !existing.url.isBlank()
                ? "Remoto (HTTP)" : "Local (stdio)");
        TextField command = field(existing == null ? "" : existing.command,
                "Comando ou caminho do executável");
        TextArea args = area(existing == null ? "" : existing.arguments,
                "Um argumento por linha", 4);
        TextField url = field(existing == null || existing.url == null ? "" : existing.url,
                "https://servidor.example/mcp");
        CheckBox enabled = new CheckBox("Ativo neste projeto");
        enabled.setSelected(existing == null || existing.enabled);
        VBox localFields = new VBox(10, label("Comando", "field-label"), command,
                label("Argumentos", "field-label"), args);
        VBox remoteFields = new VBox(10, label("URL", "field-label"), url);
        Runnable visibility = () -> {
            boolean remote = transport.getValue().equals("Remoto (HTTP)");
            localFields.setVisible(!remote);
            localFields.setManaged(!remote);
            remoteFields.setVisible(remote);
            remoteFields.setManaged(remote);
        };
        transport.valueProperty().addListener((o, before, after) -> visibility.run());
        visibility.run();
        VBox form = new VBox(11, label("Nome", "field-label"), name,
                label("Tipo", "field-label"), transport, localFields, remoteFields, enabled);
        form.setPadding(new Insets(8));
        dialog.getDialogPane().setContent(form);
        ButtonType delete = new ButtonType("Excluir", ButtonBar.ButtonData.LEFT);
        if (existing != null) dialog.getDialogPane().getButtonTypes().add(0, delete);
        dialog.showAndWait().ifPresent(result -> {
            if (result == delete && existing != null) {
                if (confirm("Excluir MCP", "Excluir o servidor " + existing.name + "?")) {
                    project().mcps.remove(existing);
                    if (selectedMcpId.equals(existing.id)) selectedMcpId = "";
                    save();
                    show("mcps");
                }
                return;
            }
            if (result.getButtonData() != ButtonBar.ButtonData.OK_DONE) return;
            if (!name.getText().trim().matches("[A-Za-z0-9_-]+")) {
                alert("Nome do MCP", "Use apenas letras, números, _ e -.");
                return;
            }
            boolean remote = transport.getValue().equals("Remoto (HTTP)");
            if (remote && url.getText().isBlank()) { alert("URL", "Informe a URL do servidor MCP."); return; }
            if (!remote && command.getText().isBlank()) { alert("Comando", "Informe o comando do servidor MCP."); return; }
            if (project().mcps.stream().anyMatch(mcp -> mcp != existing && mcp.name.equals(name.getText().trim()))) {
                alert("Nome do MCP", "Já existe um servidor com esse nome.");
                return;
            }
            McpServer mcp = existing == null ? new McpServer() : existing;
            mcp.name = name.getText().trim();
            mcp.command = remote ? "" : command.getText().trim();
            mcp.arguments = remote ? "" : args.getText().trim();
            mcp.url = remote ? url.getText().trim() : "";
            mcp.enabled = enabled.isSelected();
            if (existing == null) project().mcps.add(mcp);
            selectedMcpId = mcp.id;
            save();
            show("mcps");
        });
    }

}
