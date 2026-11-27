package br.com.agenteslocal.board;

import br.com.agenteslocal.window.UiIcons;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import java.awt.Desktop;
import java.net.URI;
import java.util.concurrent.CompletableFuture;

/** Feedback shown while the local Jira connector opens the browser authorization. */
final class JiraConnectionProgress {
    private final Stage window = new Stage(StageStyle.TRANSPARENT);
    private final Button openBrowser = new Button("Abrir autorização no navegador");
    private final Label browserError = new Label();
    private boolean finished;

    JiraConnectionProgress(Stage owner, Runnable cancel) {
        window.initOwner(owner);
        window.initModality(Modality.WINDOW_MODAL);
        window.setResizable(false);
        window.setOnHidden(event -> {
            if (!finished) cancel.run();
        });

        Label title = new Label("Abrindo autorização da Atlassian");
        title.getStyleClass().add("board-wizard-title");
        Button close = new Button();
        close.setGraphic(UiIcons.icon("x", 17));
        close.setAccessibleText("Cancelar conexão");
        close.getStyleClass().add("board-wizard-close");
        close.setOnAction(event -> window.close());
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox heading = new HBox(10, title, spacer, close);
        heading.setAlignment(Pos.CENTER_LEFT);

        ProgressIndicator spinner = new ProgressIndicator();
        spinner.setPrefSize(36, 36);
        spinner.setMinSize(36, 36);
        spinner.getStyleClass().add("jira-connection-spinner");
        Label instruction = new Label("A página de autorização será aberta no navegador. "
                + "Conclua o login por lá para trazer seus quadros ao Maestro.");
        instruction.setWrapText(true);
        instruction.getStyleClass().add("board-wizard-subtitle");
        HBox progress = new HBox(16, spinner, instruction);
        progress.setAlignment(Pos.CENTER_LEFT);

        openBrowser.getStyleClass().add("board-wizard-primary");
        openBrowser.setManaged(false);
        openBrowser.setVisible(false);
        browserError.getStyleClass().add("board-error");
        browserError.setManaged(false);
        browserError.setVisible(false);

        Button cancelButton = new Button("Cancelar conexão");
        cancelButton.getStyleClass().add("board-wizard-back");
        cancelButton.setOnAction(event -> window.close());
        HBox actions = new HBox(cancelButton);
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox surface = new VBox(16, heading, progress, openBrowser, browserError, actions);
        surface.setPadding(new Insets(24));
        surface.setMinWidth(480);
        surface.setPrefWidth(480);
        surface.setMaxWidth(480);
        surface.getStyleClass().add("board-wizard-shell");
        StackPane frame = new StackPane(surface);
        frame.setPadding(new Insets(20));
        Scene scene = new Scene(frame);
        scene.setFill(Color.TRANSPARENT);
        scene.getStylesheets().add(getClass().getResource("/app.css").toExternalForm());
        scene.setOnKeyPressed(event -> {
            if (event.getCode() == KeyCode.ESCAPE) window.close();
        });
        window.setScene(scene);
        window.setOnShown(event -> {
            window.setX(owner.getX() + (owner.getWidth() - window.getWidth()) / 2);
            window.setY(owner.getY() + (owner.getHeight() - window.getHeight()) / 2);
        });
    }

    void show() { window.show(); }

    void authorizationAvailable(URI url) {
        if (finished || !window.isShowing()) return;
        openBrowser.setManaged(true);
        openBrowser.setVisible(true);
        openBrowser.setOnAction(event -> CompletableFuture.runAsync(() -> {
            try {
                Desktop.getDesktop().browse(url);
            } catch (Exception failure) {
                Platform.runLater(() -> {
                    browserError.setText("Não foi possível abrir o navegador: " + failure.getMessage());
                    browserError.setManaged(true);
                    browserError.setVisible(true);
                });
            }
        }));
    }

    void finish() {
        finished = true;
        window.close();
    }
}
