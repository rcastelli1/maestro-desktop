package br.com.agenteslocal.board;

import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;

import java.util.Map;

/** Provider logos shared by the board picker, board list and connection status. */
final class BoardProviderIcon {
    private static final Map<String, Image> PROVIDER_IMAGES = Map.of(
            "jira", image("/board-icons/jira.png"),
            "trello", image("/board-icons/trello.png"),
            "linear", image("/board-icons/linear.png"),
            "clickup", image("/board-icons/clickup.png")
    );

    private BoardProviderIcon() { }

    static Node create(String provider, int size) {
        StackPane frame = new StackPane();
        frame.getStyleClass().add("board-provider-icon");
        frame.setMinSize(size, size);
        frame.setPrefSize(size, size);
        frame.setMaxSize(size, size);
        if ("maestro".equals(provider)) {
            Image image = new Image(BoardProviderIcon.class.getResourceAsStream("/brand/maestro-icon.png"));
            ImageView view = new ImageView(image);
            view.setFitWidth(size);
            view.setFitHeight(size);
            view.setPreserveRatio(true);
            frame.getChildren().add(view);
            return frame;
        }
        Image providerImage = PROVIDER_IMAGES.get(provider);
        if (providerImage != null) {
            ImageView view = new ImageView(providerImage);
            view.setFitWidth(size * 0.72);
            view.setFitHeight(size * 0.72);
            view.setPreserveRatio(true);
            frame.getChildren().add(view);
        } else {
            Label mark = new Label("?");
            mark.getStyleClass().add("board-provider-letter");
            frame.getChildren().add(mark);
        }
        return frame;
    }

    private static Image image(String resource) {
        return new Image(BoardProviderIcon.class.getResource(resource).toExternalForm());
    }
}
