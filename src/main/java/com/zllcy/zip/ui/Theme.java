package com.zllcy.zip.ui;

import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.net.URL;
import java.util.Locale;

/**
 * 浅色 / 深色主题。布局样式在 app.css，配色变量在 light.css / dark.css。
 */
public enum Theme {
    LIGHT("light", "浅色", "/com/zllcy/zip/ui/light.css"),
    DARK("dark", "深色", "/com/zllcy/zip/ui/dark.css");

    private static final String APP_CSS = resource("/com/zllcy/zip/ui/app.css");

    private final String id;
    private final String displayName;
    private final String cssPath;

    Theme(String id, String displayName, String cssPath) {
        this.id = id;
        this.displayName = displayName;
        this.cssPath = cssPath;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public String cssUrl() {
        return resource(cssPath);
    }

    public static String appCssUrl() {
        return APP_CSS;
    }

    public static Theme fromId(String id) {
        if (id != null && id.toLowerCase(Locale.ROOT).equals(DARK.id)) {
            return DARK;
        }
        return LIGHT;
    }

    public static void apply(Scene scene, Theme theme) {
        if (scene == null) return;
        Theme resolved = theme == null ? LIGHT : theme;
        scene.getStylesheets().setAll(APP_CSS, resolved.cssUrl());
    }

    public static void apply(DialogPane pane, Theme theme) {
        Theme resolved = theme == null ? LIGHT : theme;
        if (!pane.getStyleClass().contains("root")) {
            pane.getStyleClass().add("root");
        }
        if (!pane.getStyleClass().contains("app-dialog")) {
            pane.getStyleClass().add("app-dialog");
        }
        pane.getStylesheets().setAll(APP_CSS, resolved.cssUrl());
        // 弹框是独立窗口，原生标题栏需要在窗口显示后单独应用主题。
        pane.sceneProperty().addListener((obs, oldScene, newScene) -> {
            if (newScene != null) {
                applyWindowAppearanceLater(newScene, resolved);
            }
        });
        if (pane.getScene() != null) {
            applyWindowAppearanceLater(pane.getScene(), resolved);
        }
    }

    private static void applyWindowAppearanceLater(Scene scene, Theme theme) {
        Platform.runLater(() -> {
            Window window = scene.getWindow();
            if (window instanceof Stage stage) {
                WindowAppearance.apply(stage, theme);
            }
        });
    }

    private static String resource(String path) {
        URL url = Theme.class.getResource(path);
        if (url == null) {
            throw new IllegalStateException("缺少样式资源：" + path);
        }
        return url.toExternalForm();
    }
}
