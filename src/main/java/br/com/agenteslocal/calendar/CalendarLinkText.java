package br.com.agenteslocal.calendar;

import javafx.scene.Cursor;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Text in calendar details with links that open only after a user action. */
final class CalendarLinkText extends TextFlow {
    record Part(String value, boolean link) { }

    private static final Pattern URL = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"']+");
    private static final Color TEXT_COLOR = Color.web("#e4e4e2");
    private static final Color LINK_COLOR = Color.web("#8dbbff");

    CalendarLinkText(String value, Consumer<String> openLink) {
        getStyleClass().add("calendar-detail-text");
        setLineSpacing(3);
        for (Part part : parse(value)) {
            Text text = new Text(part.value());
            text.setFill(part.link() ? LINK_COLOR : TEXT_COLOR);
            if (part.link()) {
                text.setUnderline(true);
                text.setCursor(Cursor.HAND);
                text.setFocusTraversable(true);
                text.setOnMouseClicked(event -> {
                    if (event.isStillSincePress()) openLink.accept(part.value());
                });
                text.setOnKeyPressed(event -> {
                    if (event.getCode() == KeyCode.ENTER || event.getCode() == KeyCode.SPACE) {
                        openLink.accept(part.value());
                        event.consume();
                    }
                });
            }
            getChildren().add(text);
        }
    }

    static List<Part> parse(String value) {
        String content = value == null ? "" : value;
        List<Part> parts = new ArrayList<>();
        Matcher matcher = URL.matcher(content);
        int cursor = 0;
        while (matcher.find()) {
            int start = matcher.start();
            int end = trimTrailingPunctuation(content, start, matcher.end());
            if (start > cursor) parts.add(new Part(content.substring(cursor, start), false));
            String candidate = content.substring(start, end);
            parts.add(new Part(candidate, isWebLink(candidate)));
            cursor = end;
        }
        if (cursor < content.length()) parts.add(new Part(content.substring(cursor), false));
        return List.copyOf(parts);
    }

    static boolean isWebLink(String value) {
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("https") || scheme.equals("http"))
                    && uri.getHost() != null && !uri.getHost().isBlank();
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static int trimTrailingPunctuation(String value, int start, int end) {
        while (end > start) {
            char last = value.charAt(end - 1);
            if (".,;:!?".indexOf(last) >= 0 || (last == ')' && unmatchedClosing(value, start, end, '(', ')'))
                    || (last == ']' && unmatchedClosing(value, start, end, '[', ']')))
                end--;
            else break;
        }
        return end;
    }

    private static boolean unmatchedClosing(String value, int start, int end, char opening, char closing) {
        int balance = 0;
        for (int index = start; index < end; index++) {
            char current = value.charAt(index);
            if (current == opening) balance++;
            if (current == closing) balance--;
        }
        return balance < 0;
    }
}
