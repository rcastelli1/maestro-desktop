package br.com.agenteslocal.chat;

public final class MarkdownMessageCheck {
    public static void main(String[] args) {
        var emphasis = MarkdownMessage.parse("**Forte** e *itálico*, ~~riscado~~ e `código`");
        equal("Forte e itálico, riscado e código", emphasis.text());
        check(emphasis.runs().stream().anyMatch(run -> run.text().equals("Forte")
                && (run.flags() & MarkdownMessage.BOLD) != 0));
        check(emphasis.runs().stream().anyMatch(run -> run.text().equals("código")
                && (run.flags() & MarkdownMessage.CODE) != 0));

        var blocks = MarkdownMessage.parse("## Resumo\n- Primeiro\n- Segundo\n> Observação\n||oculto||");
        check(blocks.text().contains("Resumo\n• Primeiro\n• Segundo\n▏ Observação\noculto"));
        check(blocks.runs().stream().anyMatch(run -> run.text().equals("Resumo")
                && (run.flags() & MarkdownMessage.HEADING) != 0));
        check(blocks.runs().stream().anyMatch(run -> run.text().equals("oculto")
                && (run.flags() & MarkdownMessage.SPOILER) != 0));

        var variables = MarkdownMessage.parse("NEXT_PUBLIC_SUPABASE_URL e DB_USER");
        equal("NEXT_PUBLIC_SUPABASE_URL e DB_USER", variables.text());

        var fence = MarkdownMessage.parse("Antes\n```dotenv\nDB_URL=jdbc:postgresql://localhost/db\nDB_USER=postgres\n```\nDepois");
        check(!fence.text().contains("```"));
        check(!fence.text().contains("dotenv"));
        check(fence.text().contains("DB_USER=postgres"));
        check(fence.runs().stream().anyMatch(run -> (run.flags() & MarkdownMessage.BLOCK_CODE) != 0));

        var table = MarkdownMessage.parse("| Nome | Estado |\n|---|---|\n| Um | Pronto |\n| Dois | A fazer |");
        check(table.text().contains("│ Nome"));
        check(table.text().contains("├"));
        check(table.text().contains("Dois"));
        check(!table.text().contains("|---|"));

        var wideTable = MarkdownMessage.parse("| Quem usa | Variável | O que colocar |\n"
                + "|---|---|---|\n"
                + "| Frontend | NEXT_PUBLIC_SUPABASE_URL | A Project URL da conta pessoal do Supabase |\n");
        check(wideTable.text().contains("NEXT_PUBLIC_SUPABASE"));
        check(wideTable.text().contains("_URL"));
        for (String line : wideTable.text().split("\n")) check(line.length() <= 72);

        var link = MarkdownMessage.parse("Leia [a documentação](https://example.com) e [arquivo](<C:/tmp/a.md>)");
        equal("Leia a documentação e arquivo", link.text());
        check(link.runs().stream().anyMatch(run -> "https://example.com".equals(run.url())));

        var quote = MarkdownMessage.parse("Texto **importante** aqui");
        int[] range = quote.visibleRange(8, 18);
        equal("importante", quote.text().substring(range[0], range[1]));
        equal(8, quote.sourceStart(range[0]));
        equal(18, quote.sourceEnd(range[1]));
    }

    private static void equal(Object expected, Object actual) {
        if (!expected.equals(actual)) throw new AssertionError("Esperado: " + expected + "; recebido: " + actual);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Verificação de Markdown falhou");
    }
}
