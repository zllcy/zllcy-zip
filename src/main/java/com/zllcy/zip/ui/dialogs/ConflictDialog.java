package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.core.ConflictChoice;
import com.zllcy.zip.core.PathUtil;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** 解压时的同名文件 / 文件夹冲突对话框。返回 null 表示取消整个解压任务。 */
public final class ConflictDialog {
    private ConflictDialog() {
    }

    public static ConflictChoice show(Window owner, Path target, boolean targetIsDir, boolean incomingIsDir) {
        return FxUtil.callAndWait(() -> {
            boolean folderConflict = targetIsDir && incomingIsDir;
            String titleText = folderConflict ? "文件夹冲突" : "文件冲突";
            Dialog<ConflictChoice> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle(titleText);

            VBox content = new VBox(12);
            content.setPadding(new Insets(20, 22, 8, 22));
            content.setPrefWidth(620);

            Label title = new Label(titleText);
            title.getStyleClass().add("dialog-title");
            Label subtitle = new Label("已存在同名" + (incomingIsDir ? "文件夹" : "文件")
                    + "（现有：" + (targetIsDir ? "文件夹" : "文件")
                    + "　→　压缩包中：" + (incomingIsDir ? "文件夹" : "文件") + "）");
            subtitle.getStyleClass().add("dialog-subtitle");
            subtitle.setWrapText(true);
            HBox header = new HBox(12, Icons.of("folder_open", 30, "icon-warning"), new VBox(2, title, subtitle));
            header.setAlignment(Pos.CENTER_LEFT);

            Label pathLabel = new Label(PathUtil.displayPath(target));
            pathLabel.getStyleClass().add("conflict-path");
            pathLabel.setWrapText(true);
            pathLabel.setMaxWidth(Double.MAX_VALUE);

            Label hint = new Label(folderConflict
                    ? "重命名会将整个文件夹另存为“文件夹 (1)”，现有文件夹保持不变。"
                    : "重命名会将项目另存为“名称 (1)”，现有项目保持不变。");
            hint.getStyleClass().add("hint-label");
            hint.setWrapText(true);

            content.getChildren().addAll(header, pathLabel, hint);
            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getStyleClass().add("conflict-dialog");

            Map<ButtonType, ConflictChoice> mapping = new LinkedHashMap<>();
            ButtonType overwrite = new ButtonType("覆盖", ButtonBar.ButtonData.OTHER);
            ButtonType skip = new ButtonType("跳过", ButtonBar.ButtonData.OTHER);
            ButtonType rename = new ButtonType("重命名", ButtonBar.ButtonData.OTHER);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            mapping.put(overwrite, ConflictChoice.OVERWRITE);
            mapping.put(skip, ConflictChoice.SKIP);
            mapping.put(rename, ConflictChoice.RENAME);
            dialog.getDialogPane().getButtonTypes().addAll(overwrite, skip, rename, cancel);
            dialog.setResultConverter(mapping::get);
            FxUtil.style(dialog);
            dialog.getDialogPane().applyCss();
            for (ButtonType type : mapping.keySet()) {
                Button button = (Button) dialog.getDialogPane().lookupButton(type);
                ButtonBar.setButtonUniformSize(button, false);
                // 中文字体回退时测量宽度略小于实际渲染宽度，额外留出余量避免省略号
                double width = Math.ceil(button.prefWidth(-1)) + 14;
                button.setMinWidth(width);
                button.setPrefWidth(width);
            }
            Button renameButton = (Button) dialog.getDialogPane().lookupButton(rename);
            renameButton.setDefaultButton(true);
            return dialog.showAndWait().orElse(null);
        });
    }
}
