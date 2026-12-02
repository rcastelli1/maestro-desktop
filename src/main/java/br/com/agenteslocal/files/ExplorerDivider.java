package br.com.agenteslocal.files;

import javafx.scene.Cursor;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.Region;

import java.util.function.DoubleConsumer;
import java.util.function.DoubleSupplier;

public final class ExplorerDivider extends Region {
    private double pressX;
    private double pressWidth;

    public ExplorerDivider(DoubleSupplier width, DoubleConsumer resize, Runnable save, double defaultWidth) {
        setMinWidth(8);
        setPrefWidth(8);
        setMaxWidth(8);
        setCursor(Cursor.H_RESIZE);
        setFocusTraversable(true);
        setAccessibleText("Redimensionar explorador");
        getStyleClass().add("files-explorer-divider");
        Tooltip.install(this, new Tooltip("Arraste para redimensionar o explorador. Clique duas vezes para restaurar."));
        setOnMousePressed(event -> {
            if (event.getButton() != MouseButton.PRIMARY) return;
            pressX = event.getScreenX();
            pressWidth = width.getAsDouble();
            requestFocus();
            event.consume();
        });
        setOnMouseDragged(event -> {
            if (!event.isPrimaryButtonDown()) return;
            resize.accept(pressWidth + event.getScreenX() - pressX);
            event.consume();
        });
        setOnMouseReleased(event -> {
            if (event.getButton() == MouseButton.PRIMARY && width.getAsDouble() != pressWidth) save.run();
        });
        setOnMouseClicked(event -> {
            if (event.getButton() != MouseButton.PRIMARY || event.getClickCount() != 2) return;
            resize.accept(defaultWidth);
            save.run();
        });
        setOnKeyPressed(event -> {
            KeyCode key = event.getCode();
            if (key != KeyCode.LEFT && key != KeyCode.RIGHT && key != KeyCode.HOME) return;
            double next = key == KeyCode.HOME ? defaultWidth : width.getAsDouble() + (key == KeyCode.LEFT ? -16 : 16);
            resize.accept(next);
            save.run();
            event.consume();
        });
    }
}
