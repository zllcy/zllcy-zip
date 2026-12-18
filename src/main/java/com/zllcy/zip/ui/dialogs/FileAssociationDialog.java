package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.ui.FileAssociations;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 文件关联设置对话框：勾选需要关联到 ZLLCY ZIP 的压缩文件后缀。 */
public final class FileAssociationDialog {
    private FileAssociationDialog() {
    }

    public static void show(Window owner) {
        if (!FileAssociations.isSupported()) {
            FxUtil.showInfo(owner, "文件关联", "仅 Windows 支持文件关联设置。");
            return;
        }
        FxUtil.callAndWait(() -> {
            Dialog<Void> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("文件关联");

            VBox content = new VBox(10);
            content.setPadding(new Insets(20, 22, 6, 22));
            content.setPrefWidth(560);

            Label title = new Label("文件关联");
            title.getStyleClass().add("dialog-title");
            Label subtitle = new Label("勾选要关联的后缀（仅影响当前用户）");
            subtitle.getStyleClass().add("dialog-subtitle");
            subtitle.setWrapText(true);

            Map<String, CheckBox> boxes = new LinkedHashMap<>();
            GridPane grid = new GridPane();
            grid.setHgap(8);
            grid.setVgap(8);
            grid.getStyleClass().add("assoc-card");
            int columns = 4;
            for (int c = 0; c < columns; c++) {
                ColumnConstraints cc = new ColumnConstraints();
                cc.setPercentWidth(100.0 / columns);
                grid.getColumnConstraints().add(cc);
            }
            Set<String> associated = FileAssociations.associatedExtensions();
            boolean noneAssociated = associated.isEmpty();
            List<String> exts = FileAssociations.extensions();
            for (int i = 0; i < exts.size(); i++) {
                String ext = exts.get(i);
                CheckBox cb = new CheckBox("." + ext);
                cb.getStyleClass().add("assoc-check");
                cb.setMaxWidth(Double.MAX_VALUE);
                cb.setSelected(noneAssociated || associated.contains(ext));
                boxes.put(ext, cb);
                grid.add(cb, i % columns, i / columns);
            }

            CheckBox selectAll = new CheckBox("全选");
            Label countLabel = new Label();
            countLabel.getStyleClass().add("hint-label");
            Region topSpacer = new Region();
            HBox.setHgrow(topSpacer, Priority.ALWAYS);
            HBox topRow = new HBox(8, selectAll, topSpacer, countLabel);
            topRow.setAlignment(Pos.CENTER_LEFT);

            boolean[] syncing = {false};
            Runnable updateSummary = () -> {
                int selected = 0;
                for (CheckBox cb : boxes.values()) {
                    if (cb.isSelected()) selected++;
                }
                int total = boxes.size();
                syncing[0] = true;
                selectAll.setIndeterminate(selected > 0 && selected < total);
                selectAll.setSelected(selected == total);
                syncing[0] = false;
                countLabel.setText("已选 " + selected + " 项 · 当前已关联 " + FileAssociations.associatedCount() + " 项");
            };
            for (CheckBox cb : boxes.values()) {
                cb.selectedProperty().addListener((obs, old, v) -> {
                    if (!syncing[0]) updateSummary.run();
                });
            }
            selectAll.selectedProperty().addListener((obs, old, v) -> {
                if (syncing[0]) return;
                syncing[0] = true;
                for (CheckBox cb : boxes.values()) cb.setSelected(v);
                syncing[0] = false;
                updateSummary.run();
            });
            updateSummary.run();

            Label hint = new Label("关联后设为默认打开程序，使用 ZLLCY ZIP 的文件图标；右键压缩包可快捷解压，右键任意文件/文件夹可快捷压缩。");
            hint.getStyleClass().add("hint-label");
            hint.setWrapText(true);

            Label status = new Label("");
            status.getStyleClass().add("hint-label");
            status.setWrapText(true);
            status.setMinHeight(18);

            Button linkBtn = new Button("关联所选", Icons.of("check", 14));
            linkBtn.getStyleClass().addAll("tool-button", "primary-tool");
            Button unlinkBtn = new Button("取消所选关联", Icons.of("close", 14, "icon-muted"));
            unlinkBtn.getStyleClass().add("secondary-button");
            HBox actions = new HBox(10, linkBtn, unlinkBtn);
            actions.setAlignment(Pos.CENTER_LEFT);

            Runnable syncToRegistry = () -> {
                Set<String> current = FileAssociations.associatedExtensions();
                syncing[0] = true;
                for (Map.Entry<String, CheckBox> e : boxes.entrySet()) {
                    e.getValue().setSelected(current.contains(e.getKey()));
                }
                syncing[0] = false;
                updateSummary.run();
            };

            linkBtn.setOnAction(e -> {
                List<String> selected = boxes.entrySet().stream()
                        .filter(en -> en.getValue().isSelected())
                        .map(Map.Entry::getKey)
                        .toList();
                if (selected.isEmpty()) {
                    status.setText("请先勾选后缀。");
                    return;
                }
                try {
                    int n = FileAssociations.register(selected);
                    syncToRegistry.run();
                    status.setText("已关联 " + n + " 个后缀，并设为默认打开程序。");
                } catch (Exception ex) {
                    status.setText("关联失败：" + ex.getMessage());
                }
            });
            unlinkBtn.setOnAction(e -> {
                List<String> selected = boxes.entrySet().stream()
                        .filter(en -> en.getValue().isSelected())
                        .map(Map.Entry::getKey)
                        .toList();
                if (selected.isEmpty()) {
                    status.setText("请先勾选后缀。");
                    return;
                }
                try {
                    int n = FileAssociations.unregister(selected);
                    syncToRegistry.run();
                    status.setText(n > 0 ? "已取消 " + n + " 个后缀关联，并恢复原默认程序。"
                            : "所选后缀未关联到 ZLLCY ZIP。");
                } catch (Exception ex) {
                    status.setText("取消关联失败：" + ex.getMessage());
                }
            });

            content.getChildren().addAll(title, subtitle, topRow, grid, hint, status, actions);
            dialog.getDialogPane().setContent(content);
            ButtonType close = new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().add(close);
            FxUtil.style(dialog);
            dialog.showAndWait();
            return null;
        });
    }
}
