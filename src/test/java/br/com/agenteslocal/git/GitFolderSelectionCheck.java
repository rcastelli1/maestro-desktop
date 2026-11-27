package br.com.agenteslocal.git;

import br.com.agenteslocal.model.WorkspaceData.Project;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class GitFolderSelectionCheck {
    public static void main(String[] args) throws Exception {
        Path workspace = Files.createTempDirectory("maestro-git-folder-").toAbsolutePath().normalize();
        Path repository = Files.createDirectory(workspace.resolve("web"));
        try {
            runGit("init", "-q", repository.toString());
            Files.writeString(repository.resolve("novo.tsx"), "export default 1;\n");
            GitService git = new GitService();
            Project project = new Project();
            project.folder = workspace.toString();
            check(GitFolderSelection.repository(project, git) == null, "pasta pai não é repositório");
            project.gitFolder = repository.toString();
            check(repository.toRealPath().equals(GitFolderSelection.repository(project, git)), "seleção da subpasta");
            List<GitService.Change> changes = git.changes(repository);
            check(changes.size() == 1 && changes.getFirst().untracked(), "arquivo novo");
            check("web/novo.tsx".equals(GitFolderSelection.workspacePath(workspace, repository,
                    changes.getFirst().path())), "caminho no explorador");
            check("files-tree-untracked".equals(GitFolderSelection.statusClass(changes.getFirst())), "cor verde");
            runGit("-C", repository.toString(), "add", "novo.tsx");
            runGit("-C", repository.toString(), "-c", "user.name=Maestro", "-c",
                    "user.email=maestro@example.test", "commit", "-qm", "inicial");
            Files.writeString(repository.resolve("novo.tsx"), "export default 2;\n");
            Files.writeString(repository.resolve("adicionado.tsx"), "export default 3;\n");
            runGit("-C", repository.toString(), "add", "adicionado.tsx");
            List<GitService.Change> updated = git.changes(repository);
            check(updated.stream().anyMatch(change -> change.path().equals("novo.tsx")
                    && GitFolderSelection.statusClass(change).equals("files-tree-changed")), "cor amarela");
            check(updated.stream().anyMatch(change -> change.path().equals("adicionado.tsx")
                    && GitFolderSelection.statusClass(change).equals("files-tree-added")), "cor azul");
            project.gitFolder = workspace.resolve("outro").toString();
            check(GitFolderSelection.repository(project, git) == null, "pasta inválida");
        } finally {
            try (var files = Files.walk(workspace)) {
                for (Path file : files.sorted((left, right) -> right.getNameCount() - left.getNameCount()).toList()) {
                    if (!file.toAbsolutePath().normalize().startsWith(workspace))
                        throw new AssertionError("Caminho fora da pasta temporária");
                    if (Files.isRegularFile(file)) Files.setAttribute(file, "dos:readonly", false);
                    Files.deleteIfExists(file);
                }
            }
        }
        System.out.println("GitFolderSelectionCheck: OK");
    }

    private static void check(boolean condition, String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static void runGit(String... args) throws Exception {
        java.util.ArrayList<String> command = new java.util.ArrayList<>(List.of("git"));
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes());
        if (process.waitFor() != 0) throw new AssertionError("git falhou: " + output);
    }
}
