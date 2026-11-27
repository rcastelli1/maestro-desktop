package br.com.agenteslocal.chat;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;

/** Identifies pasted text stored as a chat attachment. */
public final class LongTextAttachment {
    public static final int MIN_CHARACTERS = 4_000;
    public static final int MAX_CHARACTERS = 60_000;
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final Pattern STORED_NAME = Pattern.compile(
            "[0-9a-fA-F-]{36}_Texto_colado_\\d{8}_\\d{6}\\.txt");

    private LongTextAttachment() { }

    public static boolean shouldAttach(String text) {
        return text != null && text.length() >= MIN_CHARACTERS;
    }

    public static String filename() {
        return "Texto_colado_" + LocalDateTime.now().format(TIMESTAMP) + ".txt";
    }

    public static boolean isGenerated(Path path) {
        return path != null && path.getFileName() != null
                && STORED_NAME.matcher(path.getFileName().toString()).matches();
    }
}
