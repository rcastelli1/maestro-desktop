package br.com.agenteslocal.git;

import br.com.agenteslocal.model.WorkspaceData.Project;
import java.io.IOException;
import java.nio.file.Path;

/** Resolves the repository selected for a project without changing its workspace folder. */
public final class GitFolderSelection {
    private GitFolderSelection() { }

    public static Path repository(Project project, GitService git) {
        if (project.folder == null || project.folder.isBlank()) return null;
        try {
            Path workspace = canonical(Path.of(project.folder));
            Path selected = project.gitFolder == null || project.gitFolder.isBlank()
                    ? workspace : canonical(Path.of(project.gitFolder));
            if (!selected.startsWith(workspace)) return null;
            Path root = git.repositoryRoot(selected);
            return root == null ? null : canonical(root);
        } catch (RuntimeException error) {
            return null;
        }
    }

    public static String workspacePath(Path workspace, Path repository, String gitPath) {
        Path resolvedWorkspace = canonical(workspace);
        Path file = canonical(repository).resolve(gitPath).normalize();
        if (!file.startsWith(resolvedWorkspace)) return null;
        return resolvedWorkspace.relativize(file).toString().replace('\\', '/');
    }

    public static Path canonical(Path path) {
        try { return path.toRealPath(); }
        catch (IOException error) { return path.toAbsolutePath().normalize(); }
    }

    public static String statusClass(GitService.Change change) {
        if (change.untracked()) return "files-tree-untracked";
        if (change.status().indexOf('A') >= 0 || change.status().indexOf('R') >= 0
                || change.status().indexOf('C') >= 0) return "files-tree-added";
        if (change.status().indexOf('D') >= 0) return "files-tree-deleted";
        return "files-tree-changed";
    }

    public static String badge(GitService.Change change) {
        if (change.untracked()) return "U";
        if (change.status().indexOf('A') >= 0) return "A";
        if (change.status().indexOf('R') >= 0) return "R";
        if (change.status().indexOf('D') >= 0) return "D";
        return "M";
    }
}
