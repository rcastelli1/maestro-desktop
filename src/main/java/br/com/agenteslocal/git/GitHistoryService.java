package br.com.agenteslocal.git;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Read-only Git history, refs, worktrees, and commit details. */
public final class GitHistoryService {
    public static final int HISTORY_LIMIT = 250;

    public record Commit(String hash, List<String> parents, String author, Instant committedAt,
                         String subject, List<String> refs) {
        public boolean merge() { return parents.size() > 1; }
        public String shortHash() { return hash.substring(0, Math.min(8, hash.length())); }
    }

    public record Worktree(String path, String branch, String head, boolean locked, boolean prunable) { }
    public record FileChange(String path, String additions, String deletions) { }
    public record Detail(Commit commit, List<FileChange> files, int additions, int deletions) { }
    public record Snapshot(Path repository, List<Commit> commits, List<String> branches,
                           List<Worktree> worktrees, int totalCommits, int tags) { }

    public Snapshot load(Path folder, String branchFilter) throws IOException {
        Path repository = Path.of(command(folder, "rev-parse", "--show-toplevel").strip()).toAbsolutePath().normalize();
        String refsText = command(repository, "for-each-ref", "--format=%(refname:short)",
                "refs/heads", "refs/remotes");
        List<String> branches = refsText.lines().filter(value -> !value.isBlank() && !value.endsWith("/HEAD"))
                .distinct().toList();
        List<String> args = new ArrayList<>(List.of("log", "--topo-order", "--date=iso-strict",
                "--encoding=UTF-8", "--no-patch", "-n", Integer.toString(HISTORY_LIMIT),
                "--format=%x1e%H%x1f%P%x1f%an%x1f%cI%x1f%s%x1f%D"));
        if (branchFilter != null && !branchFilter.isBlank() && branches.contains(branchFilter)) {
            args.add(branchFilter);
        } else {
            args.add("--all");
            args.add("HEAD");
        }
        String log;
        try { log = command(repository, args.toArray(String[]::new)); }
        catch (IOException error) {
            if (error.getMessage().contains("does not have any commits")
                    || error.getMessage().contains("your current branch")
                    || error.getMessage().contains("unknown revision")) log = "";
            else throw error;
        }
        int total = number(command(repository, "rev-list", "--count", "--all"));
        int tags = (int) command(repository, "tag", "--list").lines().filter(value -> !value.isBlank()).count();
        return new Snapshot(repository, parseLog(log), branches, parseWorktrees(
                command(repository, "worktree", "list", "--porcelain")), total, tags);
    }

    public Detail detail(Path repository, Commit commit) throws IOException {
        String[] args = commit.parents().isEmpty()
                ? new String[]{"show", "--format=", "--numstat", "--no-renames", commit.hash()}
                : new String[]{"diff", "--numstat", "--no-renames", commit.parents().getFirst(), commit.hash()};
        List<FileChange> files = new ArrayList<>();
        int additions = 0;
        int deletions = 0;
        for (String line : command(repository, args).lines().toList()) {
            String[] parts = line.split("\t", 3);
            if (parts.length < 3) continue;
            files.add(new FileChange(parts[2], parts[0], parts[1]));
            additions += number(parts[0]);
            deletions += number(parts[1]);
        }
        return new Detail(commit, List.copyOf(files), additions, deletions);
    }

    static List<Commit> parseLog(String output) {
        List<Commit> commits = new ArrayList<>();
        for (String entry : output.split("\u001e")) {
            String[] values = entry.strip().split("\u001f", -1);
            if (values.length < 6 || !values[0].matches("[a-fA-F0-9]{40,64}")) continue;
            Instant date;
            try { date = Instant.parse(values[3]); }
            catch (DateTimeParseException error) {
                try { date = java.time.OffsetDateTime.parse(values[3]).toInstant(); }
                catch (DateTimeParseException ignored) { date = Instant.EPOCH; }
            }
            String refs = values[5].strip();
            commits.add(new Commit(values[0], values[1].isBlank() ? List.of() : Arrays.asList(values[1].split(" ")),
                    values[2], date, values[4], refs.isBlank() ? List.of() : Arrays.stream(refs.split(", "))
                    .map(String::strip).toList()));
        }
        return List.copyOf(commits);
    }

    static List<Worktree> parseWorktrees(String output) {
        List<Worktree> worktrees = new ArrayList<>();
        String path = "";
        String branch = "";
        String head = "";
        boolean locked = false;
        boolean prunable = false;
        for (String line : (output + "\n\n").split("\n", -1)) {
            if (line.isBlank()) {
                if (!path.isBlank()) worktrees.add(new Worktree(path, branch, head, locked, prunable));
                path = ""; branch = ""; head = ""; locked = false; prunable = false;
            } else if (line.startsWith("worktree ")) path = line.substring(9);
            else if (line.startsWith("branch refs/heads/")) branch = line.substring(18);
            else if (line.startsWith("HEAD ")) head = line.substring(5);
            else if (line.equals("detached")) branch = "HEAD destacado";
            else if (line.startsWith("locked")) locked = true;
            else if (line.startsWith("prunable")) prunable = true;
        }
        return List.copyOf(worktrees);
    }

    private static int number(String value) {
        try { return Integer.parseInt(value.strip()); }
        catch (NumberFormatException error) { return 0; }
    }

    private String command(Path folder, String... arguments) throws IOException {
        List<String> args = new ArrayList<>(List.of("git", "-C", folder.toString()));
        args.addAll(List.of(arguments));
        Process process = new ProcessBuilder(args).redirectErrorStream(true).start();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (var input = process.getInputStream()) {
                byte[] buffer = new byte[8192];
                int count;
                while ((count = input.read(buffer)) >= 0) {
                    if (output.size() < 4_000_000)
                        output.write(buffer, 0, Math.min(count, 4_000_000 - output.size()));
                }
            } catch (IOException ignored) { }
        });
        try {
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("A leitura do Git excedeu 15 segundos.");
            }
            reader.join(1000);
        } catch (InterruptedException error) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IOException("Leitura do Git interrompida.", error);
        }
        String text = output.toString(StandardCharsets.UTF_8);
        if (process.exitValue() != 0) throw new IOException(text.strip());
        return text;
    }
}
