package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.core.OverwriteMode;
import com.zllcy.zip.password.PasswordStore;
import com.zllcy.zip.settings.AppConfig;
import com.zllcy.zip.ui.FileAssociations;
import com.zllcy.zip.ui.ExplorerMenu;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import com.zllcy.zip.ui.ThemePreference;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.awt.Desktop;
import java.nio.file.Files;
import java.nio.file.Path;

/** 设置对话框。返回 true 表示设置已保存。 */
public final class SettingsDialog {
    private SettingsDialog() {
    }

    public static boolean show(Window owner, AppConfig settings, Path configDir, PasswordStore store) {
        return FxUtil.callAndWait(() -> {
            Dialog<Boolean> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("设置");

            VBox content = new VBox(12);
            content.setPadding(new Insets(20, 22, 6, 22));
            content.setPrefWidth(520);

            Label title = new Label("设置");
            title.getStyleClass().add("dialog-title");
            Label sub = new Label("常规与密码库选项");
            sub.getStyleClass().add("dialog-subtitle");

            CheckBox openAfter = new CheckBox("解压完成后自动打开目标文件夹");
            openAfter.setSelected(settings.isOpenFolderAfterExtract());
            CheckBox preserve = new CheckBox("保留压缩包中记录的文件修改时间");
            preserve.setSelected(settings.isPreserveTimestamps());
            CheckBox hidden = new CheckBox("显示隐藏文件和文件夹");
            hidden.setSelected(settings.isShowHiddenFiles());
            CheckBox confirmDelete = new CheckBox("删除文件前先确认");
            confirmDelete.setSelected(settings.isConfirmBeforeDelete());
            CheckBox autoTry = new CheckBox("解压加密压缩包时，自动尝试密码库中保存的常用密码（最近使用的优先）");
            autoTry.setSelected(settings.isAutoTryPasswords());
            CheckBox autoSave = new CheckBox("验证成功的密码自动保存到常用密码库（以压缩包名作为标签）");
            autoSave.setSelected(settings.isAutoSavePasswords());

            Label themeLabel = new Label("主题：");
            themeLabel.getStyleClass().add("field-label");
            ComboBox<ThemePreference> themeBox = new ComboBox<>(FXCollections.observableArrayList(ThemePreference.values()));
            themeBox.setValue(ThemePreference.fromId(settings.getTheme()));
            themeBox.setPrefWidth(170);
            HBox themeRow = new HBox(10, themeLabel, themeBox);
            themeRow.setAlignment(Pos.CENTER_LEFT);

            Label conflictLabel = new Label("同名文件 / 文件夹冲突时：");
            conflictLabel.getStyleClass().add("field-label");
            ComboBox<OverwriteMode> conflictBox = new ComboBox<>(FXCollections.observableArrayList(OverwriteMode.values()));
            conflictBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(OverwriteMode item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            conflictBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(OverwriteMode item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            conflictBox.setValue(settings.getOverwriteMode());
            conflictBox.setPrefWidth(220);
            HBox conflictRow = new HBox(10, conflictLabel, conflictBox);
            conflictRow.setAlignment(Pos.CENTER_LEFT);
            Label conflictHint = new Label("选择“直接覆盖 / 跳过已存在的文件 / 自动重命名”后，解压遇到同名项目会自动按此方式处理，不再弹窗；"
                    + "选择“每次询问”时弹窗选择覆盖、跳过或重命名。");
            conflictHint.getStyleClass().add("hint-label");
            conflictHint.setWrapText(true);

            Label section1 = new Label("常规");
            section1.getStyleClass().add("section-title");
            Label section2 = new Label("密码");
            section2.getStyleClass().add("section-title");
            Label hint = new Label("密码库保存在本机配置目录，Windows 下使用 DPAPI 按当前用户加密。"
                    + "关闭“自动尝试”后，解压加密压缩包时仍会弹窗手动输入密码。");
            hint.getStyleClass().add("hint-label");
            hint.setWrapText(true);

            Label configLabel = new Label("配置目录：" + configDir);
            configLabel.getStyleClass().add("hint-label");
            configLabel.setWrapText(true);

            Button openConfig = new Button("打开配置文件夹", Icons.of("folder_open", 14, "icon-accent"));
            openConfig.getStyleClass().add("secondary-button");
            openConfig.setOnAction(e -> {
                try {
                    Files.createDirectories(configDir);
                    if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                        Desktop.getDesktop().open(configDir.toFile());
                    }
                } catch (Exception ex) {
                    FxUtil.showError(owner, "无法打开文件夹", ex.getMessage());
                }
            });
            Button manager = new Button("管理密码库…", Icons.of("key", 14, "icon-accent"));
            manager.getStyleClass().add("secondary-button");
            manager.setOnAction(e -> PasswordManagerDialog.show(owner, store));

            Label section3 = new Label("Windows 资源管理器");
            section3.getStyleClass().add("section-title");
            Label assocHint = new Label();
            assocHint.getStyleClass().add("hint-label");
            assocHint.setWrapText(true);
            Button assocBtn = new Button("文件关联…", Icons.of("zip", 14, "icon-accent"));
            assocBtn.getStyleClass().add("secondary-button");

            Runnable refreshAssoc = () -> {
                if (!FileAssociations.isSupported()) {
                    assocHint.setText("仅 Windows 支持文件关联设置。");
                    assocBtn.setDisable(true);
                    return;
                }
                int count = FileAssociations.associatedCount();
                assocHint.setText("默认打开 " + count + " 种格式，右键解压 " + ExplorerMenu.selectedExtensions().size() + " 种格式。");
            };
            refreshAssoc.run();

            assocBtn.setOnAction(e -> {
                FileAssociationDialog.show(owner);
                refreshAssoc.run();
            });

            content.getChildren().addAll(title, sub, section1, themeRow, conflictRow, conflictHint,
                    openAfter, preserve, hidden, confirmDelete,
                    section2, autoTry, autoSave, hint, configLabel, new HBox(8, openConfig, manager),
                    section3, assocHint, assocBtn);
            dialog.getDialogPane().setContent(content);

            ButtonType ok = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);
            dialog.setResultConverter(bt -> {
                if (bt != ok) return null;
                settings.setOpenFolderAfterExtract(openAfter.isSelected());
                settings.setPreserveTimestamps(preserve.isSelected());
                settings.setAutoTryPasswords(autoTry.isSelected());
                settings.setAutoSavePasswords(autoSave.isSelected());
                settings.setShowHiddenFiles(hidden.isSelected());
                settings.setConfirmBeforeDelete(confirmDelete.isSelected());
                settings.setOverwriteMode(conflictBox.getValue());
                settings.setTheme(themeBox.getValue() == null ? "light" : themeBox.getValue().id());
                settings.save();
                return Boolean.TRUE;
            });
            FxUtil.style(dialog);
            return dialog.showAndWait().orElse(Boolean.FALSE);
        });
    }
}
