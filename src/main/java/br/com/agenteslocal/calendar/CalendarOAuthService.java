package br.com.agenteslocal.calendar;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import java.awt.Desktop;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** Browser authorization-code flow with PKCE and a loopback callback. */
public final class CalendarOAuthService {
    public record Token(String accessToken, String refreshToken, Instant expiresAt) { }
    private static final String GOOGLE_SCOPE = "https://www.googleapis.com/auth/calendar.events https://www.googleapis.com/auth/calendar.calendarlist.readonly";
    private static final String MICROSOFT_SCOPE = "offline_access Calendars.Read";
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(12)).build();
    private final SecureRandom random = new SecureRandom();

    public Token connect(String provider, String clientId) throws Exception {
        return connect(provider, clientId, "");
    }

    public Token connect(String provider, String clientId, String clientSecret) throws Exception {
        if (clientId == null || clientId.isBlank()) throw new IllegalArgumentException("Informe o ID do aplicativo OAuth.");
        if (!provider.equals("google") && !provider.equals("microsoft")) throw new IllegalArgumentException("Provedor desconhecido.");
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        CompletableFuture<String> authorization = new CompletableFuture<>();
        String state = randomUrl(24);
        String verifier = randomUrl(64);
        String redirect = "http://localhost:" + server.getAddress().getPort() + "/maestro-calendar-auth";
        server.createContext("/maestro-calendar-auth", exchange -> {
            Map<String, String> query = parseQuery(exchange.getRequestURI().getRawQuery());
            boolean valid = state.equals(query.get("state"));
            String html = valid && query.containsKey("code")
                    ? "<html><body><h2>Autorização recebida.</h2><p>Volte ao Maestro para confirmar a conexão. Pode fechar esta aba.</p></body></html>"
                    : "<html><body><h2>Não foi possível conectar a agenda.</h2><p>Volte ao Maestro.</p></body></html>";
            byte[] response = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(valid ? 200 : 400, response.length);
            try (var output = exchange.getResponseBody()) { output.write(response); }
            if (!valid) authorization.completeExceptionally(new IOException("Estado OAuth inválido."));
            else if (query.containsKey("error")) authorization.completeExceptionally(new IOException("Autorização recusada."));
            else authorization.complete(query.getOrDefault("code", ""));
        });
        server.start();
        try {
            String scope = provider.equals("google") ? GOOGLE_SCOPE : MICROSOFT_SCOPE;
            String auth = provider.equals("google")
                    ? "https://accounts.google.com/o/oauth2/v2/auth"
                    : "https://login.microsoftonline.com/common/oauth2/v2.0/authorize";
            String url = auth + "?response_type=code&client_id=" + encode(clientId.strip())
                    + "&redirect_uri=" + encode(redirect) + "&scope=" + encode(scope)
                    + "&state=" + encode(state) + "&code_challenge_method=S256&code_challenge=" + encode(challenge(verifier));
            if (provider.equals("google")) url += "&access_type=offline&prompt=" + encode("select_account consent");
            if (!Desktop.isDesktopSupported() || !Desktop.getDesktop().isSupported(Desktop.Action.BROWSE))
                throw new IOException("Este computador não conseguiu abrir o navegador.");
            Desktop.getDesktop().browse(URI.create(url));
            String code = authorization.get(180, TimeUnit.SECONDS);
            if (code.isBlank()) throw new IOException("A conta não retornou um código de autorização.");
            Map<String, String> form = new HashMap<>(Map.of("grant_type", "authorization_code", "code", code,
                    "client_id", clientId.strip(), "redirect_uri", redirect, "code_verifier", verifier));
            if (provider.equals("google") && clientSecret != null && !clientSecret.isBlank())
                form.put("client_secret", clientSecret.strip());
            return requestToken(provider, form);
        } finally {
            server.stop(0);
        }
    }

    public Token refresh(String provider, String clientId, String refreshToken) throws IOException, InterruptedException {
        return refresh(provider, clientId, "", refreshToken);
    }

    public Token refresh(String provider, String clientId, String clientSecret, String refreshToken)
            throws IOException, InterruptedException {
        if (refreshToken == null || refreshToken.isBlank()) throw new IOException("Conecte a agenda novamente.");
        Map<String, String> form = new HashMap<>();
        form.put("grant_type", "refresh_token");
        form.put("client_id", clientId);
        form.put("refresh_token", refreshToken);
        if (provider.equals("google") && clientSecret != null && !clientSecret.isBlank())
            form.put("client_secret", clientSecret.strip());
        if (provider.equals("microsoft")) form.put("scope", MICROSOFT_SCOPE);
        Token updated = requestToken(provider, form);
        return new Token(updated.accessToken(), updated.refreshToken().isBlank() ? refreshToken : updated.refreshToken(),
                updated.expiresAt());
    }

    private Token requestToken(String provider, Map<String, String> form) throws IOException, InterruptedException {
        String endpoint = provider.equals("google") ? "https://oauth2.googleapis.com/token"
                : "https://login.microsoftonline.com/common/oauth2/v2.0/token";
        StringBuilder body = new StringBuilder();
        form.forEach((key, value) -> {
            if (!body.isEmpty()) body.append('&');
            body.append(encode(key)).append('=').append(encode(value));
        });
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(25))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200)
            throw new IOException(tokenError(provider, response.statusCode(), response.body()));
        JsonObject value = JsonParser.parseString(response.body()).getAsJsonObject();
        String access = string(value, "access_token");
        if (access.isBlank()) throw new IOException("O provedor não retornou acesso à agenda.");
        long seconds = value.has("expires_in") ? value.get("expires_in").getAsLong() : 3600;
        return new Token(access, string(value, "refresh_token"), Instant.now().plusSeconds(Math.max(60, seconds - 90)));
    }

    private String randomUrl(int length) {
        byte[] bytes = new byte[length];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String tokenError(String provider, int status, String body) {
        String prefix = provider.equals("google") ? "O Google" : "A Microsoft";
        String code = "";
        String description = "";
        try {
            JsonObject error = JsonParser.parseString(body).getAsJsonObject();
            code = string(error, "error");
            description = string(error, "error_description");
        } catch (RuntimeException ignored) {
            // Do not include untrusted response bodies or authorization codes in the UI.
        }
        if (description.toLowerCase(java.util.Locale.ROOT).contains("client_secret")
                && description.toLowerCase(java.util.Locale.ROOT).contains("missing"))
            return prefix + " exige o segredo deste cliente OAuth. Cole-o no campo 'Segredo do cliente' e tente novamente.";
        if ("invalid_grant".equals(code))
            return prefix + " recusou o código de autorização (HTTP " + status
                    + "). Tente conectar novamente e conclua o login sem demora.";
        if ("invalid_client".equals(code))
            return prefix + " não reconheceu o cliente OAuth (HTTP " + status
                    + "). Confira o ID e o segredo do cliente.";
        if ("admin_policy_enforced".equals(code))
            return "A política da organização bloqueou esta autorização. Peça a liberação do aplicativo ao administrador.";
        return prefix + " recusou a conexão (HTTP " + status + (code.isBlank() ? "" : ", " + code)
                + "). Confira as credenciais OAuth e tente novamente.";
    }

    private static String challenge(String verifier) throws Exception {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII)));
    }

    static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new HashMap<>();
        if (query == null) return result;
        for (String item : query.split("&")) {
            String[] pair = item.split("=", 2);
            if (pair.length == 2) result.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return result;
    }

    private static String string(JsonObject object, String key) {
        return object.has(key) && !object.get(key).isJsonNull() ? object.get(key).getAsString() : "";
    }

    private static String encode(String text) { return URLEncoder.encode(text, StandardCharsets.UTF_8); }
}
