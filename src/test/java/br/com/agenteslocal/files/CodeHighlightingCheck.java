package br.com.agenteslocal.files;

import java.util.List;

public final class CodeHighlightingCheck {
    public static void main(String[] args) {
        String source = "import { Component } from '@angular/core'; // dependência";
        List<CodeHighlighting.Segment> imports = CodeHighlighting.segments(source);
        assertRebuilt(source, imports);
        assertToken(imports, "import", "code-keyword");
        assertToken(imports, "Component", "code-type");
        assertToken(imports, "'@angular/core'", "code-string");
        assertToken(imports, "// dependência", "code-comment");

        String call = "const result: Response = useSuppliesApi(42);";
        List<CodeHighlighting.Segment> calls = CodeHighlighting.segments(call);
        assertRebuilt(call, calls);
        assertToken(calls, "const", "code-keyword");
        assertToken(calls, "result", "code-property");
        assertToken(calls, "Response", "code-type");
        assertToken(calls, "useSuppliesApi", "code-function");
        assertToken(calls, "42", "code-number");

        String condition = "const active = enabled ?? false;";
        List<CodeHighlighting.Segment> conditions = CodeHighlighting.segments(condition);
        assertRebuilt(condition, conditions);
        assertToken(conditions, "??", "code-operator");
        assertToken(conditions, "false", "code-constant");
    }

    private static void assertRebuilt(String expected, List<CodeHighlighting.Segment> segments) {
        String actual = segments.stream().map(CodeHighlighting.Segment::text).reduce("", String::concat);
        if (!expected.equals(actual)) throw new AssertionError("A coloração alterou o texto: " + actual);
        if (CodeHighlighting.styles(expected).length() != expected.length()) {
            throw new AssertionError("O editor perdeu posições ao aplicar os estilos.");
        }
    }

    private static void assertToken(List<CodeHighlighting.Segment> segments, String text, String style) {
        if (segments.stream().noneMatch(token -> token.text().equals(text) && token.style().equals(style))) {
            throw new AssertionError("Token sem estilo " + style + ": " + text + " em " + segments);
        }
    }
}
