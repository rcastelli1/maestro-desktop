package br.com.agenteslocal.board;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public final class JiraMcpTransportCheck {
    public static void main(String[] args) throws Exception {
        if (args.length > 0 && args[0].startsWith("server")) { fakeServer(args); return; }
        try (ServerSocket occupied = new ServerSocket(0, 0, InetAddress.getByName("127.0.0.1"))) {
            int first = occupied.getLocalPort();
            if (first < 65535 && JiraMcpClient.availableCallbackPort(first, first + 1) != first + 1)
                throw new AssertionError("O Jira não ignorou uma porta de autorização já ocupada.");
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        try (JiraMcpClient client = new JiraMcpClient(List.of(java, "-cp",
                System.getProperty("java.class.path"), JiraMcpTransportCheck.class.getName(), "server"))) {
            JsonObject result = client.tool("listJiraBoards", new JsonObject());
            if (!result.has("values") || result.getAsJsonArray("values").size() != 1)
                throw new AssertionError("O cliente MCP não recebeu a lista do processo local.");
        }
        Path ready = Files.createTempFile("maestro-jira-cancel-", ".ready");
        Files.delete(ready);
        try (JiraMcpClient client = new JiraMcpClient(List.of(java, "-cp",
                System.getProperty("java.class.path"), JiraMcpTransportCheck.class.getName(),
                "server-slow", ready.toString()))) {
            client.beginConnectionAttempt();
            CompletableFuture<Exception> pending = CompletableFuture.supplyAsync(() -> {
                try {
                    client.tool("listJiraBoards", new JsonObject());
                    return null;
                } catch (Exception failure) {
                    return failure;
                }
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (!Files.exists(ready) && System.nanoTime() < deadline) Thread.sleep(25);
            if (!Files.exists(ready)) throw new AssertionError("O conector lento não recebeu a chamada.");
            client.cancelPending();
            Exception failure = pending.get(3, TimeUnit.SECONDS);
            if (failure == null || !failure.getMessage().contains("cancelada"))
                throw new AssertionError("O cancelamento não interrompeu a chamada MCP.", failure);
        } finally {
            Files.deleteIfExists(ready);
        }
        System.out.println("JiraMcpTransportCheck: OK");
    }

    private static void fakeServer(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null) {
            JsonObject input = JsonParser.parseString(line).getAsJsonObject();
            if (!input.has("id")) continue;
            String method = input.get("method").getAsString();
            if (args[0].equals("server-slow") && method.equals("tools/call")) {
                Files.writeString(Path.of(args[1]), "ready");
                Thread.sleep(30_000);
                continue;
            }
            String response = method.equals("initialize")
                    ? "{\"jsonrpc\":\"2.0\",\"id\":" + input.get("id")
                            + ",\"result\":{\"protocolVersion\":\"2025-03-26\",\"capabilities\":{},\"serverInfo\":{\"name\":\"fake\",\"version\":\"1\"}}}"
                    : "{\"jsonrpc\":\"2.0\",\"id\":" + input.get("id")
                            + ",\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"values\\\":[{\\\"id\\\":42,\\\"name\\\":\\\"Produto\\\"}]}\"}]}}";
            System.out.println(response);
            System.out.flush();
        }
    }
}
