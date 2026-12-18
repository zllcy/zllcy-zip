package com.zllcy.zip.ui;

import com.zllcy.zip.core.OperationCancelledException;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.image.Image;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.io.InputStream;
import java.net.URL;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;

/** JavaFX 线程与对话框辅助方法。 */
public final class FxUtil {
    private static final String CSS_URL;

    static {
        URL url = FxUtil.class.getResource("/com/zllcy/zip/ui/app.css");
        CSS_URL = url == null ? "" : url.toExternalForm();
    }

    private FxUtil() {
    }

    public static String css() {
        return CSS_URL;
    }

    public static void style(Dialog<?> dialog) {
        DialogPane pane = dialog.getDialogPane();
        if (!CSS_URL.isEmpty() && !pane.getStylesheets().contains(CSS_URL)) {
            pane.getStylesheets().add(CSS_URL);
        }
        if (!pane.getStyleClass().contains("app-dialog")) pane.getStyleClass().add("app-dialog");
        applyAppIcons(dialog);
    }

    private static void applyAppIcons(Dialog<?> dialog) {
        try {
            DialogPane pane = dialog.getDialogPane();
            if (pane.getScene() == null) return;
            Window window = pane.getScene().getWindow();
            if (!(window instanceof Stage stage) || !stage.getIcons().isEmpty()) return;
            for (int size : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) {
                try (InputStream in = FxUtil.class.getResourceAsStream("/com/zllcy/zip/images/app-icon-" + size + ".png")) {
                    if (in != null) {
                        Image image = new Image(in);
                        if (!image.isError()) stage.getIcons().add(image);
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception ignored) {
        }
    }

    public static void fixOwner(Dialog<?> dialog, Window owner) {
        if (owner != null && owner.isShowing()) {
            try {
                dialog.initOwner(owner);
            } catch (IllegalStateException ignored) {
            }
        }
    }

    /** 若当前不在 JavaFX 线程，则在 JavaFX 线程执行并等待结果（阻塞调用线程）。 */
    public static <T> T callAndWait(Supplier<T> supplier) {
        if (Platform.isFxApplicationThread()) return supplier.get();
        CompletableFuture<T> future = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                future.complete(supplier.get());
            } catch (Throwable t) {
                future.completeExceptionally(t);
            }
        });
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException(new OperationCancelledException());
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException re) throw re;
            if (cause instanceof Error err) throw err;
            throw new RuntimeException(cause);
        }
    }

    public static void runFx(Runnable runnable) {
        if (Platform.isFxApplicationThread()) runnable.run();
        else Platform.runLater(runnable);
    }

    public static void showError(Window owner, String title, String message) {
        callAndWait(() -> {
            showMessageDialog(owner, title, message == null || message.isBlank() ? "发生未知错误" : message,
                    "error", "dialog-badge-error", "icon-danger", 480);
            return null;
        });
    }

    public static void showInfo(Window owner, String title, String message) {
        callAndWait(() -> {
            showMessageDialog(owner, title, message == null ? "" : message,
                    "info", "dialog-badge-info", "icon-accent", 560);
            return null;
        });
    }

    public static boolean confirm(Window owner, String title, String message, String okText) {
        return callAndWait(() -> {
            Dialog<Boolean> dialog = new Dialog<>();
            fixOwner(dialog, owner);
            dialog.setTitle(title);
            VBox content = messageContent(message, "help", "dialog-badge-question", "icon-warning", 480);
            dialog.getDialogPane().setContent(content);
            ButtonType ok = new ButtonType(okText == null ? "确定" : okText, ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);
            dialog.setResultConverter(bt -> bt == ok ? Boolean.TRUE : null);
            style(dialog);
            return dialog.showAndWait().orElse(Boolean.FALSE);
        });
    }

    private static void showMessageDialog(Window owner, String title, String message, String iconName,
                                          String badgeStyleClass, String glyphStyleClass, double width) {
        Dialog<Void> dialog = new Dialog<>();
        fixOwner(dialog, owner);
        dialog.setTitle(title);
        VBox content = messageContent(message, iconName, badgeStyleClass, glyphStyleClass, width);
        dialog.getDialogPane().setContent(content);
        ButtonType ok = new ButtonType("确定", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().add(ok);
        dialog.setResultConverter(bt -> null);
        style(dialog);
        dialog.showAndWait();
    }

    private static VBox messageContent(String message, String iconName,
                                       String badgeStyleClass, String glyphStyleClass, double width) {
        VBox content = new VBox(12);
        content.setPadding(new Insets(20, 22, 8, 22));
        content.setPrefWidth(width);

        Label messageLabel = new Label(message == null ? "" : message);
        messageLabel.getStyleClass().add("dialog-message");
        messageLabel.setWrapText(true);
        messageLabel.setLineSpacing(5);
        messageLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(messageLabel, Priority.ALWAYS);

        HBox header = new HBox(14, Icons.badge(iconName, 40, badgeStyleClass, glyphStyleClass), messageLabel);
        header.setAlignment(Pos.TOP_LEFT);
        content.getChildren().add(header);
        return content;
    }

    public static Optional<String> promptText(Window owner, String title, String prompt, String initial, String okText) {
        return callAndWait(() -> {
            TextInputDialog dialog = new TextInputDialog(initial == null ? "" : initial);
            fixOwner(dialog, owner);
            dialog.setTitle(title);
            dialog.setHeaderText(null);
            dialog.setContentText(null);
            Label label = new Label(prompt);
            label.getStyleClass().add("field-label");
            TextField editor = dialog.getEditor();
            editor.setPrefColumnCount(28);
            dialog.getDialogPane().setContent(new javafx.scene.layout.VBox(8, label, editor));
            ButtonType ok = new ButtonType(okText == null ? "确定" : okText, ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().setAll(ok, cancel);
            dialog.setResultConverter(bt -> bt == ok ? editor.getText() : null);
            style(dialog);
            dialog.setOnShown(e -> {
                Platform.runLater(() -> {
                    editor.requestFocus();
                    editor.selectAll();
                });
            });
            return dialog.showAndWait();
        });
    }

    public static void copyToClipboard(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text == null ? "" : text);
        Clipboard.getSystemClipboard().setContent(content);
    }
}
