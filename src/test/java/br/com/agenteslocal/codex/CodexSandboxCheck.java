package br.com.agenteslocal.codex;

import java.util.List;

public final class CodexSandboxCheck {
    public static void main(String[] args) {
        String folder = "C:\\projetos\\passagens-onibus";
        List<String> writable = List.of("codex", "exec", "--sandbox", "workspace-write", "-C", folder);
        check(CodexService.commandPrefix("codex", folder, true, false).equals(writable),
                "Sessão nova não recebeu escrita na pasta do projeto");
        check(CodexService.commandPrefix("codex", folder, true, true).equals(appendResume(writable)),
                "Sessão retomada perdeu a permissão de escrita");
        List<String> readOnly = List.of("codex", "exec", "--sandbox", "read-only", "-C", folder, "resume");
        check(CodexService.commandPrefix("codex", folder, false, true).equals(readOnly),
                "Sessão de leitura recebeu permissão de escrita");
        check(!CodexService.shouldResume("sessao-antiga", true, "Windows 11"),
                "Sessão de escrita no Windows foi retomada em modo de leitura");
        check(CodexService.shouldResume("sessao-antiga", false, "Windows 11"),
                "Sessão de leitura não pôde ser retomada");
        check(CodexService.shouldResume("sessao-antiga", true, "Linux"),
                "Sessão de escrita fora do Windows foi descartada");
        System.out.println("CodexSandboxCheck: OK");
    }

    private static List<String> appendResume(List<String> prefix) {
        java.util.ArrayList<String> result = new java.util.ArrayList<>(prefix);
        result.add("resume");
        return result;
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
