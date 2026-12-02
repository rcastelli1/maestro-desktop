package br.com.agenteslocal.codex;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.regex.Pattern;

/** Extracts a readable cause from a Codex CLI JSONL failure event. */
public final class CodexFailure {
    private static final Pattern PLAN_LIMIT = Pattern.compile(
            "\\busage_limit_reached\\b|\\b(?:hit|reached|exceeded) (?:the |your |its |a )?(?:chatgpt |codex )?usage limit\\b"
                    + "|\\busage limit (?:has been |was )?(?:reached|exceeded)\\b"
                    + "|\\blimite de uso (?:do codex )?(?:foi )?(?:atingido|excedido)\\b",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern SESSION_MISSING = Pattern.compile(
            "(?:no rollout (?:found|file) for (?:thread|session)|(?:thread|session) (?:was )?not found"
                    + "|could not find (?:a |the )?(?:thread|session))", Pattern.CASE_INSENSITIVE);
    private static final Pattern RESET_TIME = Pattern.compile(
            "[\"']?(?:resets_at|resetsAt)[\"']?\\s*:\\s*[\"']?(\\d{10}|\\d{13})(?!\\d)");

    private CodexFailure() { }

    public static boolean planLimit(String value) { return PLAN_LIMIT.matcher(value).find(); }

    public static boolean missingSession(String value) { return SESSION_MISSING.matcher(value).find(); }

    public static long quotaResetMillis(String value) {
        var matcher = RESET_TIME.matcher(value);
        if (!matcher.find()) return 0;
        String timestamp = matcher.group(1);
        long numeric = Long.parseLong(timestamp);
        return timestamp.length() == 10 ? numeric * 1_000 : numeric;
    }

    public static String detail(JsonObject event) {
        String message = detail(event.get("error"), 0);
        if (message.isBlank()) message = detail(event.get("message"), 0);
        return message.length() > 1_000 ? message.substring(0, 1_000) + "…" : message;
    }

    private static String detail(JsonElement value, int depth) {
        if (value == null || value.isJsonNull() || depth > 4) return "";
        if (value.isJsonObject()) {
            JsonObject object = value.getAsJsonObject();
            String message = detail(object.get("message"), depth + 1);
            return message.isBlank() ? detail(object.get("error"), depth + 1) : message;
        }
        if (!value.isJsonPrimitive()) return "";
        String raw = value.getAsString().trim();
        if (raw.startsWith("{")) {
            try { return detail(JsonParser.parseString(raw), depth + 1); }
            catch (RuntimeException ignored) { }
        }
        return raw;
    }
}
