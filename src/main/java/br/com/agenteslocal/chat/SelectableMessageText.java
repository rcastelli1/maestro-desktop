package br.com.agenteslocal.chat;

import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.paint.Color;
import javafx.scene.shape.Path;
import javafx.scene.text.TextFlow;
import java.util.List;

/** Rich chat text with mouse selection and native clipboard shortcuts. */
public final class SelectableMessageText extends TextFlow {
    private final String sourceText;
    private final String visibleText;
    private final MarkdownMessage.Result rendered;
    private final Path annotations = new Path();
    private final Path selection = new Path();
    private List<int[]> annotationRanges = List.of();
    private int anchor;
    private int selectionStart;
    private int selectionEnd;

    public SelectableMessageText(String plainText) {
        this(plainText, MarkdownMessage.parse(plainText));
    }

    public SelectableMessageText(String sourceText, MarkdownMessage.Result rendered) {
        this.sourceText = sourceText == null ? "" : sourceText;
        this.rendered = rendered;
        this.visibleText = rendered.text();
        annotations.setManaged(false);
        annotations.setMouseTransparent(true);
        annotations.setFill(Color.rgb(216, 171, 87, .27));
        annotations.setStroke(null);
        getChildren().add(annotations);
        selection.setManaged(false);
        selection.setMouseTransparent(true);
        selection.setFill(Color.rgb(108, 158, 214, .43));
        selection.setStroke(null);
        getChildren().add(selection);
        setFocusTraversable(true);
        setCursor(Cursor.TEXT);
        widthProperty().addListener((observable, before, after) -> updateHighlights());
        sceneProperty().addListener((observable, before, after) -> updateHighlights());

        setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            requestFocus();
            int index = indexAt(event.getX(), event.getY());
            if (event.getClickCount() >= 3) {
                select(0, this.visibleText.length());
            } else if (event.getClickCount() == 2) {
                selectWord(index);
            } else {
                anchor = index;
                select(index, index);
            }
            event.consume();
        });
        setOnMouseDragged(event -> {
            if (!event.isPrimaryButtonDown()) return;
            select(anchor, indexAt(event.getX(), event.getY()));
            event.consume();
        });
        setOnKeyPressed(event -> {
            if (!event.isShortcutDown()) return;
            if (event.getCode() == KeyCode.C) {
                copySelectionOrAll();
                event.consume();
            } else if (event.getCode() == KeyCode.A) {
                select(0, this.visibleText.length());
                event.consume();
            }
        });
    }

    public String selectedText() {
        int first = selectionStart();
        int last = selectionEnd();
        return sourceText.substring(first, Math.max(first, last));
    }

    public int selectionStart() {
        return Math.min(sourceText.length(), rendered.sourceStart(selectionStart));
    }

    public int selectionEnd() {
        return Math.min(sourceText.length(), rendered.sourceEnd(selectionEnd));
    }

    public void highlightAnnotations(List<int[]> ranges) {
        annotationRanges = ranges == null ? List.of() : List.copyOf(ranges);
        updateHighlights();
    }

    private void updateHighlights() {
        annotations.getElements().clear();
        if (getScene() != null) for (int[] range : annotationRanges) {
            if (range == null || range.length < 2 || range[0] < 0 || range[1] > sourceText.length()
                    || range[0] >= range[1]) continue;
            int[] visible = rendered.visibleRange(range[0], range[1]);
            if (visible[0] < visible[1]) annotations.getElements().addAll(rangeShape(visible[0], visible[1]));
        }
        updateSelection();
    }

    public void copySelectionOrAll() {
        copy(selectionStart == selectionEnd ? visibleText
                : visibleText.substring(selectionStart, selectionEnd));
    }

    public static void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }

    private int indexAt(double x, double y) {
        int index = hitTest(new Point2D(x, y)).getInsertionIndex();
        return Math.max(0, Math.min(visibleText.length(), index));
    }

    private void select(int first, int last) {
        selectionStart = Math.max(0, Math.min(first, last));
        selectionEnd = Math.min(visibleText.length(), Math.max(first, last));
        updateSelection();
    }

    private void selectWord(int index) {
        int start = Math.max(0, Math.min(index, visibleText.length()));
        int end = start;
        while (start > 0 && Character.isLetterOrDigit(visibleText.charAt(start - 1))) start--;
        while (end < visibleText.length() && Character.isLetterOrDigit(visibleText.charAt(end))) end++;
        anchor = start;
        select(start, end);
    }

    private void updateSelection() {
        if (selectionStart >= selectionEnd || getScene() == null) {
            selection.getElements().clear();
            return;
        }
        selection.getElements().setAll(rangeShape(selectionStart, selectionEnd));
    }

}
