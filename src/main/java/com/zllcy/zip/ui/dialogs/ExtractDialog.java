package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.core.ArchiveFormat;
import com.zllcy.zip.core.ArchiveListing;
import com.zllcy.zip.core.OverwriteMode;
import com.zllcy.zip.core.PathUtil;
import com.zllcy.zip.settings.AppSettings;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.collections.FXCollections;
import javafx.event.ActionEvent;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/** “解压到…”对话框。 */
public final class ExtractDialog {
    public record Result(Path destination, OverwriteMode overwriteMode, char[] password,
                         boolean rememberPassword, boolean openAfter) {
    }

    private ExtractDialog() {
    }

    /**
     * @param passwordHint 已知道的密码（会话缓存/浏览时使用），可为 null
     */
    public static Optional<Result> show(Window owner, ArchiveListing listing, AppSettings settings, char[] passwordHint) {
        return FxUtil.callAndWait(() -> {
            Path archive = listing.archive();
            String base = ArchiveFormat.baseName(archive);
            if (base.isBlank()) base = "解压文件";
            Path parent = archive.getParent();
            Path defaultDest = parent == null ? Path.of(base).toAbsolutePath() : parent.resolve(base);

            Dialog<Result> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("解压");

            VBox content = new VBox(14);
            content.setPadding(new Insets(20, 22, 8, 22));
            content.setPrefWidth(580);

            Label title = new Label(archive.getFileName() == null ? archive.toString() : archive.getFileName().toString());
            title.getStyleClass().add("dialog-title");
            String info = listing.format().label() + " 压缩包  ·  " + listing.fileCount() + " 个文件"
                    + (listing.directoryCount() > 0 ? "，" + listing.directoryCount() + " 个文件夹" : "")
                    + "  ·  解压后 " + PathUtil.formatSize(listing.totalUncompressedSize());
            Label subtitle = new Label(info);
            subtitle.getStyleClass().add("dialog-subtitle");
            Label icon = new Label();
            HBox header = new HBox(12, Icons.of("archive", 30, "icon-accent"), new VBox(2, title, subtitle));
            header.setAlignment(Pos.CENTER_LEFT);
            content.getChildren().add(header);

            if (listing.hasEncryptedEntries() || listing.openedWithPassword()) {
                Label enc = new Label("此压缩包含有加密内容");
                enc.setGraphic(Icons.of("lock", 14, "icon-lock"));
                enc.getStyleClass().add("badge-encrypted");
                content.getChildren().add(enc);
            }

            TextField destField = new TextField(defaultDest.toString());
            Button browse = new Button("浏览…");
            browse.getStyleClass().add("secondary-button");
            HBox.setHgrow(destField, Priority.ALWAYS);
            HBox destRow = new HBox(8, destField, browse);
            destRow.setAlignment(Pos.CENTER_LEFT);

            ComboBox<OverwriteMode> overwriteBox = new ComboBox<>(FXCollections.observableArrayList(OverwriteMode.values()));
            overwriteBox.setMaxWidth(Double.MAX_VALUE);
            overwriteBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(OverwriteMode item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            overwriteBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(OverwriteMode item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            overwriteBox.setValue(settings.getOverwriteMode());

            PasswordField pwdField = new PasswordField();
            pwdField.setPromptText("留空则自动尝试密码库，找不到时再提示输入");
            TextField pwdVisible = new TextField();
            pwdVisible.textProperty().bindBidirectional(pwdField.textProperty());
            pwdVisible.managedProperty().bind(pwdVisible.visibleProperty());
            pwdField.managedProperty().bind(pwdField.visibleProperty());
            pwdVisible.setVisible(false);
            HBox.setHgrow(pwdField, Priority.ALWAYS);
            HBox.setHgrow(pwdVisible, Priority.ALWAYS);
            CheckBox showPwd = new CheckBox("显示");
            showPwd.selectedProperty().addListener((obs, old, v) -> {
                pwdField.setVisible(!v);
                pwdVisible.setVisible(v);
            });
            HBox pwdRow = new HBox(8, pwdField, pwdVisible, showPwd);
            pwdRow.setAlignment(Pos.CENTER_LEFT);
            if (passwordHint != null && passwordHint.length > 0) {
                pwdField.setText(new String(passwordHint));
            }
            boolean encrypted = listing.hasEncryptedEntries() || listing.openedWithPassword();
            pwdRow.setDisable(!encrypted);
            showPwd.setDisable(!encrypted);

            Label pwdHint = new Label();
            pwdHint.getStyleClass().add("hint-label");
            pwdHint.setWrapText(true);
            if (encrypted) {
                if (passwordHint != null && passwordHint.length > 0) {
                    pwdHint.setText("已带入本次会话中验证过的密码；如有误可修改。");
                } else {
                    pwdHint.setText("留空时将自动尝试密码库中保存的常用密码（最近使用的优先），若都无法解开再提示手动输入。");
                }
            } else {
                pwdHint.setManaged(false);
                pwdHint.setVisible(false);
            }

            CheckBox remember = new CheckBox("验证成功后记住密码（保存到常用密码库）");
            remember.setSelected(settings.isAutoSavePasswords());
            remember.setDisable(!encrypted);
            CheckBox openAfter = new CheckBox("解压完成后打开目标文件夹");
            openAfter.setSelected(settings.isOpenFolderAfterExtract());

            GridPane grid = new GridPane();
            grid.setHgap(12);
            grid.setVgap(11);
            ColumnConstraints c0 = new ColumnConstraints();
            c0.setMinWidth(72);
            c0.setHalignment(HPos.RIGHT);
            ColumnConstraints c1 = new ColumnConstraints();
            c1.setHgrow(Priority.ALWAYS);
            c1.setFillWidth(true);
            grid.getColumnConstraints().addAll(c0, c1);
            int r = 0;
            grid.add(fieldLabel("解压到"), 0, r);
            grid.add(destRow, 1, r++);
            grid.add(fieldLabel("文件冲突"), 0, r);
            grid.add(overwriteBox, 1, r++);
            grid.add(fieldLabel("密码"), 0, r);
            grid.add(pwdRow, 1, r++);
            grid.add(pwdHint, 1, r++);
            grid.add(remember, 1, r++);
            grid.add(openAfter, 1, r++);
            content.getChildren().add(grid);

            Label errorLabel = new Label();
            errorLabel.getStyleClass().add("error-text");
            errorLabel.setWrapText(true);
            errorLabel.setMinHeight(20);
            content.getChildren().add(errorLabel);

            dialog.getDialogPane().setContent(content);
            ButtonType ok = new ButtonType("解压", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);

            browse.setOnAction(e -> {
                DirectoryChooser chooser = new DirectoryChooser();
                chooser.setTitle("选择解压目标文件夹");
                try {
                    Path cur = Path.of(destField.getText().trim());
                    Path dir = Files.isDirectory(cur) ? cur : cur.getParent();
                    if (dir != null && Files.isDirectory(dir)) chooser.setInitialDirectory(dir.toFile());
                } catch (Exception ignored) {
                }
                Window dialogOwner = dialog.getDialogPane().getScene().getWindow();
                File chosen = chooser.showDialog(dialogOwner != null ? dialogOwner : owner);
                if (chosen != null) destField.setText(chosen.getAbsolutePath());
            });

            Node okButton = dialog.getDialogPane().lookupButton(ok);
            okButton.addEventFilter(ActionEvent.ACTION, ev -> {
                errorLabel.setText("");
                String text = destField.getText().trim();
                if (text.isEmpty()) {
                    errorLabel.setText("请填写解压目标文件夹。");
                    ev.consume();
                    return;
                }
                Path dest;
                try {
                    dest = Path.of(text).toAbsolutePath().normalize();
                } catch (Exception ex) {
                    errorLabel.setText("目标路径无效，请检查后重试。");
                    ev.consume();
                    return;
                }
                if (Files.exists(dest) && !Files.isDirectory(dest)) {
                    errorLabel.setText("目标路径已存在同名文件（不是文件夹），请更换位置。");
                    ev.consume();
                    return;
                }
            });

            dialog.setResultConverter(bt -> {
                if (bt != ok) return null;
                Path dest = Path.of(destField.getText().trim()).toAbsolutePath().normalize();
                String pwdText = pwdField.getText();
                char[] pwd = pwdText.isEmpty() ? null : pwdText.toCharArray();
                return new Result(dest, overwriteBox.getValue(), pwd, remember.isSelected(), openAfter.isSelected());
            });

            FxUtil.style(dialog);
            return dialog.showAndWait();
        });
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("field-label");
        return l;
    }
}
