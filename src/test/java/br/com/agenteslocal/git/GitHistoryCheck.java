package br.com.agenteslocal.git;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

public final class GitHistoryCheck {
    public static void main(String[] args) throws Exception {
        String a = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa";
        String b = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb";
        String c = "cccccccccccccccccccccccccccccccccccccccc";
        String d = "dddddddddddddddddddddddddddddddddddddddd";
        var commits = List.of(
                commit(a, List.of(b, c)),
                commit(b, List.of(d)),
                commit(c, List.of(d)),
                commit(d, List.of()));
        var layout = GitHistoryGraph.layout(commits);
        check(layout.rows().size() == 4);
        check(layout.rows().getFirst().parents().size() == 2);
        check(layout.lanes() >= 2);
        check(layout.rows().getLast().commit().hash().equals(d));

        String log = "\u001e" + a + "\u001f" + b + " " + c
                + "\u001fAna Souza\u001f2026-11-23T10:15:00-03:00\u001fMerge branch 'tema'"
                + "\u001fHEAD -> main, origin/main, tag: v1.0";
        var parsed = GitHistoryService.parseLog(log);
        check(parsed.size() == 1);
        check(parsed.getFirst().merge());
        check(parsed.getFirst().refs().size() == 3);
        var trees = GitHistoryService.parseWorktrees("worktree C:/Projetos/app\nHEAD " + a
                + "\nbranch refs/heads/main\n\nworktree C:/Projetos/tema\nHEAD " + b + "\ndetached\n");
        check(trees.size() == 2);
        check(trees.getFirst().branch().equals("main"));
        check(trees.get(1).branch().equals("HEAD destacado"));

        var service = new GitHistoryService();
        var snapshot = service.load(Path.of("."), "");
        check(!snapshot.commits().isEmpty());
        check(!snapshot.worktrees().isEmpty());
        check(snapshot.totalCommits() >= snapshot.commits().size());
        var detail = service.detail(snapshot.repository(), snapshot.commits().getFirst());
        check(detail.commit().hash().equals(snapshot.commits().getFirst().hash()));
        System.out.println("GitHistoryCheck: " + snapshot.commits().size() + " commits lidos");
    }

    private static GitHistoryService.Commit commit(String hash, List<String> parents) {
        return new GitHistoryService.Commit(hash, parents, "Teste", Instant.EPOCH, "Mensagem", List.of());
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError("Falha ao ler o histórico Git");
    }
}
