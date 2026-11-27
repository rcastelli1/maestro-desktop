package br.com.agenteslocal.files;

import javafx.scene.Group;
import javafx.scene.layout.Pane;

import java.nio.file.Path;

public final class FileKindIconCheck {
    public static void main(String[] args) {
        for (String name : new String[]{"Example.java", "component.tsx", "app.component.ts", "index.html",
                "styles.css", "readme.md", "docker-compose.yml", "image.png", "unknown.xyz"}) {
            check(name, false, false);
        }
        for (String name : new String[]{"src", "hooks", "components", "angular", "api", "unknown"}) {
            check(name, true, false);
            check(name, true, true);
        }
    }

    private static void check(String name, boolean directory, boolean expanded) {
        Pane icon = (Pane) FileKindIcon.forPath(Path.of(name), directory, expanded);
        Group paths = (Group) icon.getChildren().getFirst();
        if (paths.getChildren().isEmpty()) throw new AssertionError("Ícone vazio: " + name);
        if (icon.getPrefWidth() != 18 || icon.getPrefHeight() != 18) {
            throw new AssertionError("Tamanho inesperado: " + name);
        }
    }
}
