package br.com.agenteslocal.calendar;

import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;

import java.util.Map;

final class CalendarSourceIcon {
    private static final Map<String, Image> IMAGES = Map.of(
            "maestro", image("/brand/maestro-icon.png"),
            "google", image("/calendar-icons/google-calendar.png"),
            "outlook", image("/calendar-icons/outlook.png"),
            "teams", image("/calendar-icons/teams.png")
    );

    private CalendarSourceIcon() { }

    static Node create(String provider) {
        StackPane frame = new StackPane();
        frame.getStyleClass().add("calendar-source-icon");
        frame.setMinSize(34, 34);
        frame.setPrefSize(34, 34);
        frame.setMaxSize(34, 34);

        if ("microsoft".equals(provider)) {
            ImageView outlook = view("outlook", 28);
            ImageView teams = view("teams", 17);
            StackPane.setAlignment(outlook, Pos.TOP_LEFT);
            StackPane.setAlignment(teams, Pos.BOTTOM_RIGHT);
            frame.getChildren().addAll(outlook, teams);
        } else {
            frame.getChildren().add(view(provider, "maestro".equals(provider) ? 32 : 30));
        }
        return frame;
    }

    private static ImageView view(String provider, int size) {
        ImageView view = new ImageView(IMAGES.get(provider));
        view.setFitWidth(size);
        view.setFitHeight(size);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        return view;
    }

    private static Image image(String path) {
        return new Image(CalendarSourceIcon.class.getResource(path).toExternalForm());
    }
}
