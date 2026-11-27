package br.com.agenteslocal.board;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/** Local MCP transport. OAuth is handled by Atlassian's browser flow in mcp-remote. */
public final class JiraMcpClient implements AutoCloseable {
    private static final String ENDPOINT = "https://mcp.atlassian.com/v2/mcp?tools=all";
    private static final String OAUTH_CLIENT_METADATA = """
            {"client_name":"Maestro","scope":"read:me read:account read:jira:agent-interface"}
            """.trim();
    private final BlockingQueue<JsonObject> replies = new LinkedBlockingQueue<>();
    private final List<String> customCommand;
    private volatile Process process;
    private volatile boolean cancelled;
    private volatile boolean authorizationLinkAvailable;
    private volatile Consumer<URI> authorizationUrlListener;
    private BufferedWriter writer;
    private int sequence;

    public JiraMcpClient() { this.customCommand = null; }
    JiraMcpClient(List<String> customCommand) { this.customCommand = List.copyOf(customCommand); }

    public void beginConnectionAttempt() { cancelled = false; }

    public void onAuthorizationUrl(Consumer<URI> listener) { authorizationUrlListener = listener; }

    public void cancelPending() {
        cancelled = true;
        Process active = process;
        if (active != null) active.destroyForcibly();
    }

    public synchronized void connect() throws IOException {
        if (cancelled) throw new IOException("Conexão com Jira cancelada.");
        if (process != null && process.isAlive()) return;
        authorizationLinkAvailable = false;
        List<String> command = new ArrayList<>();
        Path authDirectory = null;
        if (customCommand != null) command.addAll(customCommand);
        else {
            authDirectory = oauthDirectory();
            Files.createDirectories(authDirectory);
            Path metadata = authDirectory.resolve("client-metadata.json");
            Files.writeString(metadata, OAUTH_CLIENT_METADATA, StandardCharsets.UTF_8);
            if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                command.add("cmd.exe");
                command.add("/d");
                command.add("/c");
                command.add(npx());
            } else command.add("npx");
            command.addAll(List.of("-y", "mcp-remote@0.16.6", ENDPOINT,
                    Integer.toString(availableCallbackPort(38225, 38250)),
                    "--static-oauth-client-metadata", "@" + metadata));
        }
        ProcessBuilder builder = new ProcessBuilder(command);
        if (authDirectory != null)
            builder.environment().put("MCP_REMOTE_CONFIG_DIR", authDirectory.toString());
        Process started = builder.start();
        process = started;
        if (cancelled) {
            started.destroyForcibly();
            throw new IOException("Conexão com Jira cancelada.");
        }
        writer = new BufferedWriter(new OutputStreamWriter(started.getOutputStream(), StandardCharsets.UTF_8));
        Thread reader = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(started.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = input.readLine()) != null) {
                    try {
                        JsonElement parsed = JsonParser.parseString(line);
                        if (parsed.isJsonObject()) replies.offer(parsed.getAsJsonObject());
                    } catch (RuntimeException ignored) { }
                }
            } catch (IOException ignored) { }
        }, "maestro-jira-mcp-reader");
        reader.setDaemon(true);
        reader.start();
        Thread errors = new Thread(() -> {
            try (BufferedReader input = new BufferedReader(new InputStreamReader(started.getErrorStream(), StandardCharsets.UTF_8))) {
                boolean nextLineIsAuthorizationUrl = false;
                String line;
                while ((line = input.readLine()) != null) {
                    if (nextLineIsAuthorizationUrl) {
                        nextLineIsAuthorizationUrl = false;
                        URI url = authorizationUrl(line);
                        if (url != null) {
                            authorizationLinkAvailable = true;
                            Consumer<URI> listener = authorizationUrlListener;
                            if (listener != null) listener.accept(url);
                        }
                    }
                    if (line.contains("Please authorize this client by visiting:"))
                        nextLineIsAuthorizationUrl = true;
                }
            } catch (IOException ignored) { }
        }, "maestro-jira-mcp-stderr");
        errors.setDaemon(true);
        errors.start();
        JsonObject init = new JsonObject();
        init.addProperty("protocolVersion", "2025-03-26");
        JsonObject capabilities = new JsonObject();
        init.add("capabilities", capabilities);
        JsonObject clientInfo = new JsonObject();
        clientInfo.addProperty("name", "maestro-desktop");
        clientInfo.addProperty("version", "0.1.0");
        init.add("clientInfo", clientInfo);
        try {
            request("initialize", init, Duration.ofMinutes(4));
            JsonObject ready = new JsonObject();
            ready.addProperty("jsonrpc", "2.0");
            ready.addProperty("method", "notifications/initialized");
            send(ready);
        } catch (IOException failure) {
            close();
            throw failure;
        }
    }

    public synchronized JsonObject tool(String name, JsonObject arguments) throws IOException {
        connect();
        JsonObject params = new JsonObject();
        params.addProperty("name", name);
        params.add("arguments", arguments);
        JsonObject envelope = request("tools/call", params, Duration.ofSeconds(70));
        JsonObject result = envelope.getAsJsonObject("result");
        if (result == null) throw new IOException("O Jira não retornou dados para " + name + ".");
        if (result.has("isError") && result.get("isError").getAsBoolean())
            throw new IOException("Jira: " + readableResult(result));
        if (result.has("structuredContent") && result.get("structuredContent").isJsonObject())
            return result.getAsJsonObject("structuredContent");
        JsonArray content = result.has("content") && result.get("content").isJsonArray()
                ? result.getAsJsonArray("content") : new JsonArray();
        for (JsonElement block : content) {
            if (!block.isJsonObject() || !block.getAsJsonObject().has("text")) continue;
            String value = block.getAsJsonObject().get("text").getAsString().trim();
            if (value.startsWith("```")) value = value.replaceFirst("^```(?:json)?\\s*", "").replaceFirst("\\s*```$", "");
            try {
                JsonElement parsed = JsonParser.parseString(value);
                if (parsed.isJsonObject()) return parsed.getAsJsonObject();
                JsonObject wrapper = new JsonObject();
                wrapper.add("items", parsed);
                return wrapper;
            } catch (RuntimeException ignored) { }
        }
        throw new IOException("O Jira retornou uma resposta que o Maestro não conseguiu interpretar.");
    }

    private JsonObject request(String method, JsonObject params, Duration timeout) throws IOException {
        if (cancelled) throw new IOException("Conexão com Jira cancelada.");
        int id = ++sequence;
        JsonObject request = new JsonObject();
        request.addProperty("jsonrpc", "2.0");
        request.addProperty("id", id);
        request.addProperty("method", method);
        request.add("params", params);
        send(request);
        long deadline = System.nanoTime() + timeout.toNanos();
        long openingDeadline = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        while (System.nanoTime() < deadline) {
            if (cancelled) throw new IOException("Conexão com Jira cancelada.");
            if (method.equals("initialize") && !authorizationLinkAvailable
                    && System.nanoTime() >= openingDeadline)
                throw new IOException("O conector Jira não abriu a autorização nem respondeu em 30 segundos. Tente novamente.");
            JsonObject response;
            try { response = replies.poll(500, TimeUnit.MILLISECONDS); }
            catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IOException("Conexão com Jira interrompida.", interrupted);
            }
            if (response == null) {
                if (cancelled) throw new IOException("Conexão com Jira cancelada.");
                if (!process.isAlive()) throw new IOException("O conector Jira terminou antes de responder. Verifique Node.js e sua conexão.");
                continue;
            }
            if (!response.has("id") || !Integer.toString(id).equals(response.get("id").getAsString())) continue;
            if (response.has("error")) throw new IOException("Jira: " + response.get("error"));
            return response;
        }
        throw new IOException("Tempo esgotado ao conectar ao Jira. Confira a janela de autorização no navegador.");
    }

    private void send(JsonObject message) throws IOException {
        writer.write(message.toString());
        writer.newLine();
        writer.flush();
    }

    static int availableCallbackPort(int first, int last) throws IOException {
        for (int port = first; port <= last; port++) {
            try (ServerSocket probe = new ServerSocket()) {
                probe.setReuseAddress(false);
                probe.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port));
                return port;
            } catch (IOException occupied) { }
        }
        throw new IOException("Não há porta local livre para a autorização do Jira. Feche conexões antigas e tente novamente.");
    }

    private static URI authorizationUrl(String line) {
        int start = line.indexOf("https://");
        if (start < 0) return null;
        try {
            URI url = URI.create(line.substring(start).trim());
            String host = url.getHost();
            if (host == null || !host.toLowerCase().endsWith(".atlassian.com")) return null;
            return url;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private String readableResult(JsonObject result) {
        JsonArray blocks = result.has("content") && result.get("content").isJsonArray()
                ? result.getAsJsonArray("content") : new JsonArray();
        for (JsonElement block : blocks)
            if (block.isJsonObject() && block.getAsJsonObject().has("text"))
                return block.getAsJsonObject().get("text").getAsString();
        return "A operação não foi permitida.";
    }

    private String npx() throws IOException {
        String path = System.getenv("PATH");
        if (path != null) for (String directory : path.split(java.io.File.pathSeparator)) {
            if (directory.isBlank() || !Path.of(directory).isAbsolute()) continue;
            Path candidate = Path.of(directory, "npx.cmd");
            if (Files.isRegularFile(candidate)) return candidate.toString();
        }
        for (String location : List.of("C:\\nvm4w\\nodejs\\npx.cmd", "C:\\Program Files\\nodejs\\npx.cmd"))
            if (Files.isRegularFile(Path.of(location))) return location;
        throw new IOException("Node.js/npx não foi encontrado. Instale o Node.js e abra o Maestro novamente.");
    }

    private static Path oauthDirectory() {
        String override = System.getenv("AGENTES_LOCAL_HOME");
        Path home = override == null || override.isBlank()
                ? Path.of(System.getProperty("user.home"), ".agentes-local")
                : Path.of(override);
        return home.resolve("oauth").resolve("atlassian-mcp");
    }

    @Override public synchronized void close() {
        if (process != null) process.destroy();
        process = null;
        writer = null;
        replies.clear();
    }
}
