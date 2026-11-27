package br.com.agenteslocal.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** Converts chat Markdown into styled text runs while retaining source offsets for quotes. */
public final class MarkdownMessage {
    public static final int BOLD = 1;
    public static final int ITALIC = 2;
    public static final int CODE = 4;
    public static final int BLOCK_CODE = 8;
    public static final int HEADING = 16;
    public static final int QUOTE = 32;
    public static final int STRIKE = 64;
    public static final int LINK = 128;
    public static final int TABLE = 256;
    public static final int SPOILER = 512;

    private static final Pattern ORDERED = Pattern.compile("\\d+[.)] ");
    private static final Pattern TABLE_DIVIDER = Pattern.compile(":?-{3,}:?");
    private static final String[] DELIMITERS = {"***", "___", "**", "__", "~~", "||", "*", "_"};

    public record Run(String text, int flags, String url) { }
    public record Result(String text, List<Run> runs, int[] sourceOffsets) {
        public int sourceStart(int visibleIndex) {
            if (visibleIndex >= sourceOffsets.length) return sourceOffsets.length == 0 ? 0 : sourceOffsets[sourceOffsets.length - 1] + 1;
            return sourceOffsets[Math.max(0, visibleIndex)];
        }

        public int sourceEnd(int visibleEnd) {
            if (visibleEnd <= 0 || sourceOffsets.length == 0) return 0;
            return sourceOffsets[Math.min(visibleEnd, sourceOffsets.length) - 1] + 1;
        }

        public int[] visibleRange(int sourceStart, int sourceEnd) {
            int first = -1;
            int last = -1;
            for (int i = 0; i < sourceOffsets.length; i++) {
                if (sourceOffsets[i] >= sourceStart && sourceOffsets[i] < sourceEnd) {
                    if (first < 0) first = i;
                    last = i + 1;
                }
            }
            return first < 0 ? new int[]{0, 0} : new int[]{first, last};
        }
    }

    private record Line(String value, int offset, boolean newline) { }
    private record Cell(String value, int offset) { }

    private MarkdownMessage() { }

    public static Result parse(String source) {
        String raw = source == null ? "" : source;
        Builder output = new Builder();
        List<Line> lines = lines(raw);
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            String trimmed = line.value.stripLeading();
            if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
                String fence = trimmed.substring(0, 3);
                while (++i < lines.size()) {
                    Line code = lines.get(i);
                    if (code.value.stripLeading().startsWith(fence)) break;
                    output.raw(code.value, code.offset, BLOCK_CODE);
                    if (code.newline && i + 1 < lines.size()
                            && !lines.get(i + 1).value.stripLeading().startsWith(fence)) {
                        output.generated("\n", code.offset + code.value.length(), BLOCK_CODE);
                    }
                }
                if (i < lines.size() && lines.get(i).newline && i + 1 < lines.size())
                    output.generated("\n", lines.get(i).offset + lines.get(i).value.length(), 0);
                continue;
            }
            if (i + 1 < lines.size() && tableDivider(lines.get(i + 1).value)
                    && cells(line).size() > 1) {
                int end = i + 2;
                while (end < lines.size() && cells(lines.get(end)).size() > 1 && !lines.get(end).value.isBlank()) end++;
                table(output, lines.subList(i, end));
                i = end - 1;
                if (i < lines.size() - 1) output.generated("\n", lines.get(i).offset + lines.get(i).value.length(), 0);
                continue;
            }
            int start = 0;
            int flags = 0;
            while (start < line.value.length() && line.value.charAt(start) == ' ') start++;
            if (start < line.value.length() && line.value.charAt(start) == '>') {
                flags |= QUOTE;
                start++;
                if (start < line.value.length() && line.value.charAt(start) == ' ') start++;
                output.generated("▏ ", line.offset, flags);
            } else {
                int headingStart = start;
                while (start < line.value.length() && line.value.charAt(start) == '#' && start - headingStart < 6) start++;
                if (start > headingStart && start < line.value.length() && line.value.charAt(start) == ' ') {
                    flags |= HEADING | BOLD;
                    start++;
                } else {
                    start = headingStart;
                }
                if (flags == 0 && start + 1 < line.value.length()
                        && "-*+".indexOf(line.value.charAt(start)) >= 0
                        && line.value.charAt(start + 1) == ' ') {
                    output.generated("• ", line.offset + start, 0);
                    start += 2;
                } else if (flags == 0) {
                    var matcher = ORDERED.matcher(line.value.substring(start));
                    if (matcher.lookingAt()) {
                        output.raw(line.value.substring(start, start + matcher.end()), line.offset + start, 0);
                        start += matcher.end();
                    }
                }
            }
            inline(output, line.value, start, line.value.length(), line.offset, flags, null);
            if (line.newline) output.generated("\n", line.offset + line.value.length(), 0);
        }
        return output.result();
    }

    private static List<Line> lines(String source) {
        List<Line> lines = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < source.length(); i++) {
            if (source.charAt(i) == '\n') {
                int end = i > start && source.charAt(i - 1) == '\r' ? i - 1 : i;
                lines.add(new Line(source.substring(start, end), start, true));
                start = i + 1;
            }
        }
        if (start < source.length()) lines.add(new Line(source.substring(start), start, false));
        return lines;
    }

    private static boolean tableDivider(String value) {
        List<Cell> cells = cells(new Line(value, 0, false));
        return cells.size() > 1 && cells.stream().allMatch(cell -> TABLE_DIVIDER.matcher(cell.value.strip()).matches());
    }

    private static List<Cell> cells(Line line) {
        String value = line.value;
        if (!value.contains("|")) return List.of();
        int from = value.startsWith("|") ? 1 : 0;
        int limit = value.endsWith("|") ? value.length() - 1 : value.length();
        List<Cell> cells = new ArrayList<>();
        for (int i = from; i <= limit; i++) {
            if (i < limit && value.charAt(i) != '|') continue;
            int first = from;
            while (first < i && Character.isWhitespace(value.charAt(first))) first++;
            int last = i;
            while (last > first && Character.isWhitespace(value.charAt(last - 1))) last--;
            cells.add(new Cell(value.substring(first, last), line.offset + first));
            from = i + 1;
        }
        return cells;
    }

    private static void table(Builder output, List<Line> lines) {
        List<List<Result>> rows = new ArrayList<>();
        int columns = cells(lines.get(0)).size();
        int[] widths = new int[columns];
        for (int row = 0; row < lines.size(); row++) {
            if (row == 1) continue;
            List<Cell> cells = cells(lines.get(row));
            List<Result> rendered = new ArrayList<>();
            for (int col = 0; col < columns; col++) {
                Cell cell = col < cells.size() ? cells.get(col) : new Cell("", lines.get(row).offset);
                Builder temporary = new Builder();
                inline(temporary, cell.value, 0, cell.value.length(), cell.offset, TABLE, null);
                Result result = temporary.result();
                rendered.add(result);
                int maximum = Math.max(8, (72 - columns * 3 - 1) / columns);
                widths[col] = Math.max(widths[col], Math.min(maximum, result.text.length()));
            }
            rows.add(rendered);
        }
        for (int row = 0; row < rows.size(); row++) {
            int lineOffset = lines.get(row == 0 ? 0 : row + 1).offset;
            List<List<int[]>> chunks = new ArrayList<>();
            int height = 1;
            for (int col = 0; col < columns; col++) {
                List<int[]> parts = splitCell(rows.get(row).get(col).text, Math.max(1, widths[col]));
                chunks.add(parts);
                height = Math.max(height, parts.size());
            }
            for (int part = 0; part < height; part++) {
                output.generated("│ ", lineOffset, TABLE);
                for (int col = 0; col < columns; col++) {
                    Result cell = rows.get(row).get(col);
                    int[] section = part < chunks.get(col).size() ? chunks.get(col).get(part) : new int[]{0, 0};
                    output.resultSlice(cell, section[0], section[1], TABLE | (row == 0 ? BOLD : 0));
                    output.generated(" ".repeat(Math.max(0, widths[col] - (section[1] - section[0]))) + " │",
                            lineOffset, TABLE);
                    if (col < columns - 1) output.generated(" ", lineOffset, TABLE);
                }
                output.generated("\n", lineOffset, TABLE);
            }
            if (row == 0) {
                output.generated("├" + "─".repeat(widths[0] + 2), lineOffset, TABLE);
                for (int col = 1; col < columns; col++)
                    output.generated("┼" + "─".repeat(widths[col] + 2), lineOffset, TABLE);
                output.generated("┤\n", lineOffset, TABLE);
            }
        }
    }

    private static List<int[]> splitCell(String text, int width) {
        if (text.isEmpty()) return List.of(new int[]{0, 0});
        List<int[]> parts = new ArrayList<>();
        for (int start = 0; start < text.length();) {
            while (start < text.length() && text.charAt(start) == ' ') start++;
            if (start >= text.length()) break;
            int end = Math.min(text.length(), start + width);
            if (end < text.length()) {
                int space = text.lastIndexOf(' ', end);
                if (space > start + width / 2) end = space;
            }
            int trimmed = end;
            while (trimmed > start && text.charAt(trimmed - 1) == ' ') trimmed--;
            parts.add(new int[]{start, trimmed});
            start = end;
        }
        return parts;
    }

    private static void inline(Builder output, String text, int start, int end, int offset,
                               int flags, String url) {
        for (int i = start; i < end;) {
            if (text.charAt(i) == '\\' && i + 1 < end) {
                output.raw(text.substring(i + 1, i + 2), offset + i + 1, flags, url);
                i += 2;
                continue;
            }
            if (text.charAt(i) == '`') {
                int count = 1;
                while (i + count < end && text.charAt(i + count) == '`') count++;
                String delimiter = "`".repeat(count);
                int close = text.indexOf(delimiter, i + count);
                if (close >= 0 && close < end) {
                    output.raw(text.substring(i + count, close), offset + i + count, flags | CODE, url);
                    i = close + count;
                    continue;
                }
            }
            if (text.charAt(i) == '[') {
                int labelEnd = text.indexOf("](", i + 1);
                int urlEnd = labelEnd < 0 ? -1 : text.indexOf(')', labelEnd + 2);
                if (labelEnd > i && urlEnd > labelEnd && urlEnd < end) {
                    String target = text.substring(labelEnd + 2, urlEnd);
                    boolean webLink = target.startsWith("https://") || target.startsWith("http://");
                    inline(output, text, i + 1, labelEnd, offset,
                            webLink ? flags | LINK : flags, webLink ? target : null);
                    i = urlEnd + 1;
                    continue;
                }
            }
            boolean matched = false;
            for (String delimiter : DELIMITERS) {
                if (!text.startsWith(delimiter, i)) continue;
                if (delimiter.startsWith("_") && i > start && Character.isLetterOrDigit(text.charAt(i - 1))) continue;
                int close = text.indexOf(delimiter, i + delimiter.length());
                if (delimiter.startsWith("_")) {
                    while (close >= 0 && close + delimiter.length() < end
                            && Character.isLetterOrDigit(text.charAt(close + delimiter.length())))
                        close = text.indexOf(delimiter, close + delimiter.length());
                }
                if (close <= i + delimiter.length() || close >= end) continue;
                if (text.substring(i + delimiter.length(), close).contains("\n")) continue;
                int nextFlags = flags;
                if (delimiter.length() == 3) nextFlags |= BOLD | ITALIC;
                else if (delimiter.equals("**") || delimiter.equals("__")) nextFlags |= BOLD;
                else if (delimiter.equals("~~")) nextFlags |= STRIKE;
                else if (delimiter.equals("||")) nextFlags |= SPOILER;
                else nextFlags |= ITALIC;
                inline(output, text, i + delimiter.length(), close, offset, nextFlags, url);
                i = close + delimiter.length();
                matched = true;
                break;
            }
            if (matched) continue;
            output.raw(text.substring(i, i + 1), offset + i, flags, url);
            i++;
        }
    }

    private static final class Builder {
        private final StringBuilder text = new StringBuilder();
        private final List<Integer> offsets = new ArrayList<>();
        private final List<MutableRun> runs = new ArrayList<>();

        void raw(String value, int source, int flags) { raw(value, source, flags, null); }

        void raw(String value, int source, int flags, String url) {
            add(value, flags, url);
            for (int i = 0; i < value.length(); i++) offsets.add(source + i);
        }

        void generated(String value, int source, int flags) {
            add(value, flags, null);
            for (int i = 0; i < value.length(); i++) offsets.add(source);
        }

        void resultSlice(Result value, int first, int last, int extraFlags) {
            int position = 0;
            for (Run run : value.runs) {
                int start = Math.max(0, first - position);
                int end = Math.min(run.text.length(), last - position);
                if (start < end) add(run.text.substring(start, end), run.flags | extraFlags, run.url);
                position += run.text.length();
            }
            for (int i = first; i < last; i++) offsets.add(value.sourceOffsets[i]);
        }

        private void add(String value, int flags, String url) {
            if (value.isEmpty()) return;
            text.append(value);
            if (!runs.isEmpty()) {
                MutableRun previous = runs.get(runs.size() - 1);
                if (previous.flags == flags && java.util.Objects.equals(previous.url, url)) {
                    previous.text.append(value);
                    return;
                }
            }
            runs.add(new MutableRun(value, flags, url));
        }

        Result result() {
            int[] mapped = new int[offsets.size()];
            for (int i = 0; i < mapped.length; i++) mapped[i] = offsets.get(i);
            List<Run> immutableRuns = new ArrayList<>(runs.size());
            for (MutableRun run : runs) immutableRuns.add(new Run(run.text.toString(), run.flags, run.url));
            return new Result(text.toString(), List.copyOf(immutableRuns), mapped);
        }
    }

    private static final class MutableRun {
        private final StringBuilder text;
        private final int flags;
        private final String url;

        MutableRun(String text, int flags, String url) {
            this.text = new StringBuilder(text);
            this.flags = flags;
            this.url = url;
        }
    }
}
