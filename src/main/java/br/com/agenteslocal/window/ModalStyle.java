package br.com.agenteslocal.window;

import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.StageStyle;
import javafx.stage.Window;

/** Gives Maestro dialogs the same dark window chrome as the application. */
public final class ModalStyle {
    private ModalStyle() { }

    public static void apply(Dialog<?> dialog) {
        DialogPane pane = dialog.getDialogPane();
        pane.getStylesheets().add(ModalStyle.class.getResource("/app.css").toExternalForm());
        pane.getStyleClass().add("dark-dialog");
        dialog.initStyle(StageStyle.TRANSPARENT);

        String originalHeader = pane.getHeaderText();
        pane.setHeaderText(null);
        pane.setGraphic(null);

        Label title = new Label();
        title.textProperty().bind(dialog.titleProperty());
        title.getStyleClass().add("modal-title");

        Button close = new Button();
        close.setGraphic(UiIcons.icon("x", 17));
        close.setAccessibleText("Fechar janela");
        close.setFocusTraversable(false);
        close.getStyleClass().add("modal-close");
        close.setOnAction(event -> dialog.close());

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(12, title, spacer, close);
        bar.getStyleClass().add("modal-titlebar");

        VBox header = new VBox(bar);
        if (originalHeader != null && !originalHeader.isBlank()
                && !originalHeader.equals(dialog.getTitle())) {
            Label heading = new Label(originalHeader);
            heading.setWrapText(true);
            heading.getStyleClass().add("modal-heading");
            header.getChildren().add(heading);
        }
        pane.setHeader(header);

        double[] dragOffset = new double[2];
        bar.setOnMousePressed(event -> {
            dragOffset[0] = event.getSceneX();
            dragOffset[1] = event.getSceneY();
        });
        bar.setOnMouseDragged(event -> {
            Scene scene = pane.getScene();
            if (scene == null) return;
            Window window = scene.getWindow();
            if (window == null) return;
            window.setX(event.getScreenX() - dragOffset[0]);
            window.setY(event.getScreenY() - dragOffset[1]);
        });

        dialog.setOnShowing(event -> {
            Scene scene = pane.getScene();
            if (scene != null) scene.setFill(Color.TRANSPARENT);
        });
    }
}
