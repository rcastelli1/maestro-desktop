package br.com.agenteslocal.files;

import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.util.List;

public final class EditorFonts {
    private EditorFonts() { }

    public static List<String> available() {
        return Font.getFamilies().stream().filter(EditorFonts::monospaced).toList();
    }

    public static String style(String family) {
        String resolved = family;
        if (!Font.getFamilies().contains(resolved)) {
            resolved = Font.getFamilies().contains("Consolas") ? "Consolas" : "Monospaced";
        }
        return "-fx-font-family: \"" + resolved.replace("\\", "\\\\").replace("\"", "\\\"") + "\";";
    }

    private static boolean monospaced(String family) {
        Font font = Font.font(family, 14);
        Text narrow = new Text("iiiiiiii");
        Text wide = new Text("WWWWWWWW");
        narrow.setFont(font);
        wide.setFont(font);
        return Math.abs(narrow.getLayoutBounds().getWidth() - wide.getLayoutBounds().getWidth()) < 0.01;
    }
}
