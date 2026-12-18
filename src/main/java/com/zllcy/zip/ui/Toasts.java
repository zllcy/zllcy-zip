package com.zllcy.zip.ui;

import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/** 屏幕底部的轻量提示条。 */
public final class Toasts {
    private static final int MAX_VISIBLE = 4;
    private final VBox box = new VBox(8);

    public Toasts() {
        box.setAlignment(Pos.BOTTOM_CENTER);
        box.setPadding(new Insets(0, 0, 64, 0));
        box.setMouseTransparent(true);
        box.setPickOnBounds(false);
    }

    public VBox node() {
        return box;
    }

    public void show(String message) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> show(message));
            return;
        }
        if (message == null || message.isBlank()) return;
        while (box.getChildren().size() >= MAX_VISIBLE) {
            box.getChildren().remove(0);
        }
        Label label = new Label(message);
        label.getStyleClass().add("toast");
        label.setWrapText(true);
        label.setMaxWidth(640);
        StackPane wrapper = new StackPane(label);
        wrapper.setPickOnBounds(false);
        wrapper.setMouseTransparent(true);
        box.getChildren().add(wrapper);

        PauseTransition pause = new PauseTransition(Duration.millis(2800));
        FadeTransition fadeOut = new FadeTransition(Duration.millis(320), wrapper);
        fadeOut.setFromValue(1.0);
        fadeOut.setToValue(0.0);
        SequentialTransition seq = new SequentialTransition(pause, fadeOut);
        seq.setOnFinished(e -> box.getChildren().remove(wrapper));
        seq.play();
    }
}
