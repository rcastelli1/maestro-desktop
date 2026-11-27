package br.com.agenteslocal;

import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

final class ChatHistory extends ScrollPane {
    private record Anchor(String id, double offset) { }
    private record Position(double offset, List<Anchor> anchors, boolean end) { }

    private final VBox timeline;
    private final Runnable afterLayout = this::restoreAfterPulse;
    private Position pending;
    private int remainingPulses;

    ChatHistory(VBox timeline) {
        super(timeline);
        this.timeline = timeline;
        setFitToWidth(true);
        setMinHeight(0);
        getStyleClass().addAll("main-scroll", "chat-history");
        sceneProperty().addListener((observable, previous, current) -> {
            if (previous != null) previous.removePostLayoutPulseListener(afterLayout);
            if (current != null) current.addPostLayoutPulseListener(afterLayout);
            if (current == null) cancelRestore();
        });
        addEventFilter(ScrollEvent.SCROLL, event -> cancelRestore());
        addEventFilter(KeyEvent.KEY_PRESSED, event -> cancelRestore());
        addEventFilter(MouseEvent.MOUSE_PRESSED, this::onScrollbarInteraction);
        addEventFilter(MouseEvent.MOUSE_DRAGGED, this::onScrollbarInteraction);
    }

    void preservePosition() {
        if (pending == null) {
            double offset = visibleOffset();
            double bottom = offset + getViewportBounds().getHeight();
            List<Anchor> anchors = new ArrayList<>();
            for (Node row : timeline.getChildren()) {
                if (!(row.getUserData() instanceof String id)) continue;
                double top = rowTop(row);
                if (top + row.getLayoutBounds().getHeight() <= offset) continue;
                if (top >= bottom) break;
                anchors.add(new Anchor(id, top - offset));
            }
            pending = new Position(offset, anchors, false);
        }
        scheduleRestore();
    }

    boolean isAtEnd() {
        return scrollableHeight() - visibleOffset() <= 12;
    }

    void goToEnd() {
        pending = new Position(0, List.of(), true);
        restorePosition();
        scheduleRestore();
    }

    void cancelRestore() {
        pending = null;
        remainingPulses = 0;
    }

    private void onScrollbarInteraction(MouseEvent event) {
        if (!(event.getTarget() instanceof Node target)) return;
        for (Node node = target; node != null && node != this; node = node.getParent()) {
            if (node instanceof ScrollBar) {
                cancelRestore();
                return;
            }
        }
    }

    private void scheduleRestore() {
        // A size change measured during layout can request another layout on the next pulse.
        remainingPulses = 2;
        Platform.requestNextPulse();
    }

    private void restoreAfterPulse() {
        if (pending == null) return;
        restorePosition();
        if (--remainingPulses <= 0) cancelRestore();
        else Platform.requestNextPulse();
    }

    void restorePosition() {
        if (pending == null) return;
        if (pending.end()) {
            setVvalue(getVmax());
            return;
        }
        double offset = pending.offset();
        for (Anchor anchor : pending.anchors()) {
            Node row = timeline.getChildren().stream()
                    .filter(node -> anchor.id().equals(node.getUserData())).findFirst().orElse(null);
            if (row == null) continue;
            offset = rowTop(row) - anchor.offset();
            break;
        }
        double height = scrollableHeight();
        if (height > 0) {
            double fraction = Math.clamp(offset / height, 0, 1);
            setVvalue(getVmin() + fraction * (getVmax() - getVmin()));
        }
    }

    private double visibleOffset() {
        Node viewport = lookup(".viewport");
        if (viewport != null && getScene() != null) {
            Bounds visible = timeline.sceneToLocal(viewport.localToScene(viewport.getLayoutBounds()));
            return Math.max(0, visible.getMinY() - timeline.getLayoutBounds().getMinY());
        }
        return 0;
    }

    private double scrollableHeight() {
        return Math.max(0, timeline.getLayoutBounds().getHeight() - getViewportBounds().getHeight());
    }

    private static double rowTop(Node row) {
        return row.getLayoutY() + row.getLayoutBounds().getMinY();
    }
}
