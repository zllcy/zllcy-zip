package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.Optional;

/** 输入解压密码的对话框。 */
public final class PasswordPromptDialog {
    public record Result(char[] password, boolean remember) {
    }

    private PasswordPromptDialog() {
    }

    /**
     * @param errorMessage 非空时显示为红色错误提示（如“密码不正确，请重试”）
     * @param autoTried    已自动尝试的密码库条目数量
     */
    public static Optional<Result> show(Window owner, String archiveName, String errorMessage, int autoTried,
                                        boolean defaultRemember) {
        return FxUtil.callAndWait(() -> {
            Dialog<Result> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("需要密码");

            VBox content = new VBox(12);
            content.setPadding(new Insets(20, 22, 8, 22));
            content.setPrefWidth(480);

            Label title = new Label(archiveName == null || archiveName.isBlank() ? "需要密码" : archiveName);
            title.getStyleClass().add("dialog-title");
            title.setWrapText(true);
            Label message = new Label();
            message.setWrapText(true);
            if (errorMessage != null && !errorMessage.isBlank()) {
                message.setText(errorMessage);
                message.getStyleClass().add("error-text");
            } else {
                message.setText("此压缩包已加密，请输入解压密码。");
                message.getStyleClass().add("dialog-subtitle");
            }
            HBox header = new HBox(12, Icons.of("lock", 30, "icon-accent"), new VBox(2, title, message));
            header.setAlignment(Pos.CENTER_LEFT);

            Label autoLabel = new Label();
            autoLabel.getStyleClass().add("hint-label");
            autoLabel.setWrapText(true);
            if (autoTried > 0 && (errorMessage == null || errorMessage.isBlank())) {
                autoLabel.setText("已自动尝试 " + autoTried + " 个已保存的常用密码，均无法解开此压缩包。");
                autoLabel.setManaged(true);
                autoLabel.setVisible(true);
            } else {
                autoLabel.setManaged(false);
                autoLabel.setVisible(false);
            }

            PasswordField passwordField = new PasswordField();
            passwordField.setPromptText("解压密码");
            TextField visibleField = new TextField();
            visibleField.setPromptText("解压密码");
            visibleField.textProperty().bindBidirectional(passwordField.textProperty());
            visibleField.managedProperty().bind(visibleField.visibleProperty());
            passwordField.managedProperty().bind(passwordField.visibleProperty());
            visibleField.setVisible(false);
            HBox.setHgrow(passwordField, Priority.ALWAYS);
            HBox.setHgrow(visibleField, Priority.ALWAYS);
            passwordField.setMaxWidth(Double.MAX_VALUE);
            visibleField.setMaxWidth(Double.MAX_VALUE);
            CheckBox show = new CheckBox("显示");
            show.selectedProperty().addListener((obs, old, v) -> {
                passwordField.setVisible(!v);
                visibleField.setVisible(v);
                if (v) {
                    visibleField.requestFocus();
                    visibleField.positionCaret(visibleField.getText().length());
                } else {
                    passwordField.requestFocus();
                    passwordField.positionCaret(passwordField.getText().length());
                }
            });
            HBox pwdRow = new HBox(8, passwordField, visibleField, show);
            pwdRow.setAlignment(Pos.CENTER_LEFT);
            pwdRow.setMaxWidth(Double.MAX_VALUE);

            CheckBox remember = new CheckBox("记住密码（验证成功后保存到常用密码库）");
            remember.setSelected(defaultRemember);

            content.getChildren().addAll(header, autoLabel, pwdRow, remember);
            dialog.getDialogPane().setContent(content);

            ButtonType ok = new ButtonType("确定", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);
            Node okButton = dialog.getDialogPane().lookupButton(ok);
            okButton.disableProperty().bind(passwordField.textProperty().isEmpty());
            dialog.setResultConverter(bt -> {
                if (bt != ok) return null;
                String pwd = passwordField.getText();
                if (pwd.isEmpty()) return null;
                return new Result(pwd.toCharArray(), remember.isSelected());
            });
            dialog.setOnShown(e -> Platform.runLater(() -> {
                passwordField.requestFocus();
                passwordField.positionCaret(passwordField.getText().length());
            }));
            FxUtil.style(dialog);
            return dialog.showAndWait();
        });
    }
}
