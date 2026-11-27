package br.com.agenteslocal.files;

import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.fxmisc.richtext.CodeArea;

/** Small navigable overview of the currently open source file. */
final class FileMiniMap extends StackPane {
    private final Canvas canvas = new Canvas(92, 300);
    private final CodeArea editor;
    private String source = "";
    private int lineCount = 1;

    FileMiniMap(CodeArea editor) {
        this.editor = editor;
        getStyleClass().add("files-minimap");
        setMinWidth(92);
        setPrefWidth(92);
        setMaxWidth(92);
        getChildren().add(canvas);
        canvas.heightProperty().bind(heightProperty());
        heightProperty().addListener((ignored, oldValue, newValue) -> render());
        editor.currentParagraphProperty().addListener((ignored, oldValue, newValue) -> render());
        setOnMouseClicked(event -> {
            if (lineCount < 2) return;
            double usableHeight = Math.max(1, canvas.getHeight() - 16);
            int paragraph = (int) Math.round(Math.max(0, event.getY() - 8) / usableHeight * (lineCount - 1));
            editor.showParagraphAtTop(Math.max(0, Math.min(lineCount - 1, paragraph)));
            editor.requestFocus();
        });
    }

    void update(String text) {
        source = text == null ? "" : text;
        lineCount = Math.max(1, editor.getParagraphs().size());
        render();
    }

    private void render() {
        double width = canvas.getWidth();
        double height = canvas.getHeight();
        if (height < 20) return;
        GraphicsContext graphics = canvas.getGraphicsContext2D();
        graphics.clearRect(0, 0, width, height);
        graphics.setFill(Color.web("#181818"));
        graphics.fillRect(0, 0, width, height);
        String[] lines = source.split("\n", -1);
        double rowHeight = Math.min(3.2, Math.max(.8, (height - 16) / Math.max(1, lines.length)));
        int stride = Math.max(1, (int) Math.ceil(lines.length / Math.max(1, (height - 16) / 2)));
        for (int index = 0; index < lines.length; index += stride) {
            String line = lines[index];
            if (line.isBlank()) continue;
            int indentation = 0;
            while (indentation < line.length() && Character.isWhitespace(line.charAt(indentation))) indentation++;
            double x = 6 + Math.min(30, indentation * 1.15);
            double y = 8 + (height - 16) * index / Math.max(1, lines.length);
            double barWidth = Math.min(width - x - 5, Math.max(4, (line.length() - indentation) * .85));
            graphics.setFill(line.stripLeading().startsWith("//") ? Color.web("#697d70") : Color.web("#777c86"));
            graphics.fillRoundRect(x, y, barWidth, rowHeight, 1, 1);
        }
        int current = Math.max(0, Math.min(editor.getCurrentParagraph(), lineCount - 1));
        double markerY = 8 + (height - 16) * current / Math.max(1, lineCount);
        graphics.setFill(Color.web("#759fc6", .15));
        graphics.fillRect(0, Math.max(0, markerY - 5), width, 16);
        graphics.setStroke(Color.web("#759fc6", .6));
        graphics.strokeLine(0, markerY, width, markerY);
    }
}
