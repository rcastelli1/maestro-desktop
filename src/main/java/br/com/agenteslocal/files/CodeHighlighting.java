package br.com.agenteslocal.files;

import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

import java.util.Collection;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Small offline syntax palette for the source files shown in the project editor. */
public final class CodeHighlighting {
    private static final String KEYWORDS = "abstract|as|async|await|boolean|break|byte|case|catch|class|const|constructor|continue|default|do|double|else|enum|export|extends|false|final|finally|float|for|from|function|if|implements|import|in|instanceof|int|interface|let|long|new|null|package|private|protected|public|return|short|static|super|switch|synchronized|this|throw|throws|true|try|type|typeof|var|void|while|yield|def|elif|except|lambda|None|True|False|with|self|print";
    private static final Pattern TOKENS = Pattern.compile(
            "(?<COMMENT>//[^\\n]*|/\\*[\\s\\S]*?\\*/|<!--[\\s\\S]*?-->)"
            + "|(?<STRING>\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|`(?:\\\\.|[^`\\\\])*`)"
            + "|(?<ANNOTATION>@[A-Za-z_$][\\w$]*)"
            + "|(?<NUMBER>\\b\\d+(?:\\.\\d+)?\\b)"
            + "|(?<CONSTANT>\\b(?:true|false|null|undefined|NaN|Infinity|None|True|False)\\b)"
            + "|(?<KEYWORD>\\b(?:" + KEYWORDS + ")\\b)"
            + "|(?<FUNCTION>\\b[A-Za-z_$][\\w$]*(?=\\s*\\())"
            + "|(?<TYPE>\\b[A-Z][A-Za-z0-9_$]*\\b)"
            + "|(?<PROPERTY>\\b[A-Za-z_$][\\w$]*(?=\\s*:))"
            + "|(?<OPERATOR>===|!==|=>|==|!=|\\?\\?|\\?\\.|&&|\\|\\||[+*/%=<>!&|?-])");

    public record Segment(String text, String style) { }

    private CodeHighlighting() { }

    public static StyleSpans<Collection<String>> styles(String text) {
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        for (Segment segment : segments(text)) {
            spans.add(segment.style().isEmpty() ? List.of() : List.of(segment.style()), segment.text().length());
        }
        return spans.create();
    }

    public static List<Segment> segments(String text) {
        List<Segment> segments = new ArrayList<>();
        Matcher matcher = TOKENS.matcher(text);
        int last = 0;
        while (matcher.find()) {
            if (matcher.start() > last) segments.add(new Segment(text.substring(last, matcher.start()), ""));
            String style = matcher.group("COMMENT") != null ? "code-comment"
                    : matcher.group("STRING") != null ? "code-string"
                    : matcher.group("ANNOTATION") != null ? "code-annotation"
                    : matcher.group("NUMBER") != null ? "code-number"
                    : matcher.group("CONSTANT") != null ? "code-constant"
                    : matcher.group("KEYWORD") != null ? "code-keyword"
                    : matcher.group("FUNCTION") != null ? "code-function"
                    : matcher.group("TYPE") != null ? "code-type"
                    : matcher.group("PROPERTY") != null ? "code-property" : "code-operator";
            segments.add(new Segment(matcher.group(), style));
            last = matcher.end();
        }
        if (last < text.length()) segments.add(new Segment(text.substring(last), ""));
        if (segments.isEmpty()) segments.add(new Segment("", ""));
        return List.copyOf(segments);
    }
}
