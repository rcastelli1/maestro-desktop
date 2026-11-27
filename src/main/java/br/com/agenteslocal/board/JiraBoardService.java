package br.com.agenteslocal.board;

import br.com.agenteslocal.model.WorkspaceData.JiraBoardLink;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Read-only Jira board adapter. Board links store identifiers, never OAuth credentials. */
public final class JiraBoardService implements AutoCloseable {
    private final JiraMcpClient client;

    public JiraBoardService() { this(new JiraMcpClient()); }
    public JiraBoardService(JiraMcpClient client) { this.client = client; }

    public void beginConnectionAttempt() { client.beginConnectionAttempt(); }

    public void onAuthorizationUrl(Consumer<URI> listener) { client.onAuthorizationUrl(listener); }

    public void cancelPending() { client.cancelPending(); }

    public List<Site> sites() throws IOException {
        JsonObject response = client.tool("getAccessibleAtlassianResources", new JsonObject());
        JsonArray resources = array(response, "resources", "sites", "items", "values");
        List<Site> sites = new ArrayList<>();
        for (JsonElement element : resources) {
            if (!element.isJsonObject()) continue;
            JsonObject site = element.getAsJsonObject();
            JsonArray products = array(site, "products");
            if (!products.isEmpty()) {
                boolean hasJira = false;
                for (JsonElement product : products)
                    if (product.isJsonObject() && "jira".equalsIgnoreCase(first(product.getAsJsonObject(), "id")))
                        hasJira = true;
                if (!hasJira) continue;
            }
            String id = first(site, "id", "cloudId");
            String url = first(site, "url", "siteUrl");
            if (id.isBlank() && url.isBlank()) continue;
            sites.add(new Site(id.isBlank() ? url : id, first(site, "name", "displayName"), url));
        }
        return sites;
    }

    public List<RemoteBoard> boards(Site site) throws IOException {
        List<RemoteBoard> boards = new ArrayList<>();
        for (int start = 0; start < 500; start += 50) {
            JsonObject args = args(site.id());
            args.addProperty("startAt", start);
            args.addProperty("maxResults", 50);
            JsonObject response = client.tool("listJiraBoards", args);
            JsonArray values = array(response, "values", "boards", "items");
            for (JsonElement element : values) {
                if (!element.isJsonObject()) continue;
                JsonObject board = element.getAsJsonObject();
                long id = number(board, "id");
                if (id <= 0) continue;
                boards.add(new RemoteBoard(id, first(board, "name", "boardName"),
                        first(board, "type"), site));
            }
            if (values.size() < 50 || Boolean.TRUE.equals(bool(response, "isLast"))) break;
        }
        return boards;
    }

    public Snapshot load(JiraBoardLink link) throws IOException {
        JsonObject id = args(link.cloudId);
        id.addProperty("boardId", link.boardId);
        JsonObject configuration = client.tool("getJiraBoardConfig", id);
        List<Column> columns = columns(configuration);
        List<Issue> issues = new ArrayList<>();
        String nextPageToken = "";
        for (int page = 0; page < 5; page++) {
            JsonObject params = args(link.cloudId);
            params.addProperty("boardId", link.boardId);
            params.addProperty("dataset", "all");
            params.addProperty("searchResultMode", "issues");
            params.addProperty("maxResults", 100);
            params.addProperty("view", "evidence");
            if (link.onlyMine) params.addProperty("jql", "assignee = currentUser()");
            if (!nextPageToken.isBlank()) params.addProperty("nextPageToken", nextPageToken);
            JsonObject response = client.tool("getJiraBoardIssueData", params);
            JsonArray pageIssues = array(response, "issues", "values", "items");
            for (JsonElement element : pageIssues)
                if (element.isJsonObject()) issues.add(issue(element.getAsJsonObject(), link.siteUrl));
            nextPageToken = firstDeep(response, "nextPageToken");
            if (pageIssues.isEmpty() || nextPageToken.isBlank()) break;
        }
        if (columns.isEmpty()) {
            Set<String> statuses = new LinkedHashSet<>();
            for (Issue issue : issues) statuses.add(issue.status());
            for (String status : statuses) columns.add(new Column(status, Set.of(status)));
        }
        return new Snapshot(columns, issues, !nextPageToken.isBlank());
    }

    public JsonObject issueDetails(JiraBoardLink link, String key) throws IOException {
        JsonObject params = args(link.cloudId);
        params.addProperty("issueIdOrKey", key);
        params.addProperty("view", "full");
        return client.tool("getJiraIssue", params);
    }

    static List<Column> columns(JsonObject configuration) {
        JsonArray source = array(configuration, "columns");
        List<Column> columns = new ArrayList<>();
        for (JsonElement element : source) {
            if (!element.isJsonObject()) continue;
            JsonObject column = element.getAsJsonObject();
            String name = first(column, "name", "title");
            if (name.isBlank()) continue;
            Set<String> statuses = new LinkedHashSet<>();
            JsonArray mapped = array(column, "statuses", "statusIds");
            for (JsonElement status : mapped) {
                if (status.isJsonObject()) {
                    String statusName = first(status.getAsJsonObject(), "name", "id");
                    if (!statusName.isBlank()) statuses.add(statusName);
                } else if (status.isJsonPrimitive()) statuses.add(status.getAsString());
            }
            columns.add(new Column(name, statuses));
        }
        return columns;
    }

    static Issue issue(JsonObject source, String siteUrl) {
        JsonObject fields = object(source, "fields");
        JsonObject status = object(fields, "status");
        JsonObject assignee = object(fields, "assignee");
        JsonObject priority = object(fields, "priority");
        JsonObject type = object(fields, "issuetype");
        String key = first(source, "key", "issueKey");
        String url = first(source, "webUrl", "url");
        if (url.isBlank() && siteUrl.startsWith("https://") && !key.isBlank())
            url = siteUrl.replaceAll("/+$", "") + "/browse/" + key;
        return new Issue(key, first(source, "summary", "title", "name", first(fields, "summary")),
                first(status, "name", first(source, "status")),
                first(assignee, "displayName", "name"), first(priority, "name"),
                first(type, "name"), first(fields, "duedate", "dueDate"), url, source);
    }

    public static Map<String, List<Issue>> group(Snapshot snapshot) {
        Map<String, List<Issue>> grouped = new LinkedHashMap<>();
        for (Column column : snapshot.columns()) grouped.put(column.name(), new ArrayList<>());
        for (Issue issue : snapshot.issues()) {
            String target = "Outros";
            for (Column column : snapshot.columns())
                if (column.name().equalsIgnoreCase(issue.status()) || column.statuses().stream()
                        .anyMatch(status -> status.equalsIgnoreCase(issue.status()))) {
                    target = column.name();
                    break;
                }
            grouped.computeIfAbsent(target, ignored -> new ArrayList<>()).add(issue);
        }
        grouped.entrySet().removeIf(entry -> entry.getKey().equals("Outros") && entry.getValue().isEmpty());
        return grouped;
    }

    static JsonArray array(JsonObject source, String... names) {
        for (String name : names) {
            JsonElement found = source.get(name);
            if (found != null && found.isJsonArray()) return found.getAsJsonArray();
            if (found != null && found.isJsonObject()) {
                JsonArray nested = array(found.getAsJsonObject(), names);
                if (!nested.isEmpty()) return nested;
            }
        }
        for (String wrapper : List.of("data", "result", "board", "columnConfig", "configuration")) {
            JsonElement nested = source.get(wrapper);
            if (nested != null && nested.isJsonObject()) {
                JsonArray found = array(nested.getAsJsonObject(), names);
                if (!found.isEmpty()) return found;
            }
        }
        return new JsonArray();
    }

    private static JsonObject object(JsonObject source, String key) {
        JsonElement value = source.get(key);
        return value != null && value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
    }

    private static String first(JsonObject source, String... keys) {
        for (String key : keys) {
            JsonElement value = source.get(key);
            if (value != null && value.isJsonPrimitive() && !value.getAsString().isBlank()) return value.getAsString();
        }
        return "";
    }

    private static String firstDeep(JsonObject source, String key) {
        String value = first(source, key);
        if (!value.isBlank()) return value;
        for (String wrapper : List.of("data", "result")) {
            JsonElement nested = source.get(wrapper);
            if (nested != null && nested.isJsonObject()) {
                value = firstDeep(nested.getAsJsonObject(), key);
                if (!value.isBlank()) return value;
            }
        }
        return "";
    }

    private static String first(JsonObject source, String first, String second, String fallback) {
        String result = first(source, first, second);
        return result.isBlank() ? fallback : result;
    }

    private static long number(JsonObject source, String key) {
        try { return source.get(key).getAsLong(); } catch (RuntimeException exception) { return 0; }
    }

    private static Boolean bool(JsonObject source, String key) {
        try { return source.get(key).getAsBoolean(); } catch (RuntimeException exception) { return null; }
    }

    private static JsonObject args(String cloudId) {
        JsonObject args = new JsonObject();
        args.addProperty("cloudId", cloudId);
        return args;
    }

    @Override public void close() { client.close(); }

    public record Site(String id, String name, String url) {
        @Override public String toString() { return name.isBlank() ? url : name + " · " + url; }
    }
    public record RemoteBoard(long id, String name, String type, Site site) {
        @Override public String toString() { return name + " (" + type + ")"; }
    }
    public record Column(String name, Set<String> statuses) { }
    public record Issue(String key, String summary, String status, String assignee, String priority,
                        String type, String dueDate, String url, JsonObject raw) { }
    public record Snapshot(List<Column> columns, List<Issue> issues, boolean moreAvailable) { }
}
