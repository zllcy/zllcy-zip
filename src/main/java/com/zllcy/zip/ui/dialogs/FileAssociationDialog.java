package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.ui.FileAssociations;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.ExplorerMenu;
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
import javafx.geometry.HPos;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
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
            Set<String> linked = FileAssociations.associatedExtensions();
            Set<String> initial = FileAssociations.initialSelection(linked);
            Set<String> menus = ExplorerMenu.selectedExtensions();
            Map<String, CheckBox> defaults = new LinkedHashMap<>();
            Map<String, CheckBox> extracts = new LinkedHashMap<>();
            GridPane header = columns();
            GridPane grid = columns();
            grid.getStyleClass().add("assoc-card");
            header.getStyleClass().add("assoc-card");
            header.add(new Label("文件后缀"), 0, 0);
            header.add(new Label("默认打开"), 1, 0);
            header.add(new Label("右键解压"), 2, 0);
            HBox defaultActions = selectionButtons(defaults);
            Button common = new Button("关联常用");
            common.setOnAction(e -> defaults.forEach((ext, box) ->
                    box.setSelected(FileAssociations.COMMON.contains(ext))));
            defaultActions.getChildren().add(common);
            header.add(defaultActions, 1, 1);
            header.add(selectionButtons(extracts), 2, 1);
            int row = 0;
            for (String ext : FileAssociations.extensions()) {
                grid.add(new Label("." + ext), 0, row);
                grid.add(option(defaults, ext, initial, "默认打开"), 1, row);
                grid.add(option(extracts, ext, menus, "右键解压"), 2, row++);
            }
            ScrollPane scroll = new ScrollPane(grid);
            scroll.setFitToWidth(true);
            scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            scroll.setPrefViewportHeight(300);
            CheckBox compress = new CheckBox("在任意文件和文件夹的右键菜单中显示压缩操作");
            compress.setSelected(ExplorerMenu.compressionEnabled());
            Label hint = new Label("勾选“默认打开”会更改打开方式和图标。只需快捷解压时，勾选“右键解压”即可。");
            hint.setWrapText(true);
            hint.getStyleClass().add("hint-label");
            Label status = new Label();
            status.setWrapText(true);
            VBox content = new VBox(10, hint, header, scroll, compress, status);
            content.setPadding(new Insets(16));
            content.setPrefWidth(600);
            dialog.getDialogPane().setContent(content);
            ButtonType save = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().addAll(save, new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE));
            dialog.getDialogPane().lookupButton(save).addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
                try {
                    Set<String> wanted = selected(defaults);
                    Set<String> added = new LinkedHashSet<>(wanted);
                    added.removeAll(linked);
                    Set<String> removed = new LinkedHashSet<>(linked);
                    removed.removeAll(wanted);
                    if (!added.isEmpty()) FileAssociations.register(added);
                    if (!removed.isEmpty()) FileAssociations.unregister(removed);
                    ExplorerMenu.configure(selected(extracts), compress.isSelected());
                    FileAssociations.markSelectionSaved();
                } catch (RuntimeException ex) {
                    event.consume();
                    linked.clear();
                    linked.addAll(FileAssociations.associatedExtensions());
                    status.setText("部分设置未保存：" + ex.getMessage());
                }
            });
            FxUtil.style(dialog);
            dialog.showAndWait();
            return null;
        });
    }

    private static GridPane columns() {
        GridPane pane = new GridPane();
        pane.setVgap(8);
        for (int width : new int[]{22, 39, 39}) {
            ColumnConstraints column = new ColumnConstraints();
            column.setPercentWidth(width);
            column.setHalignment(HPos.CENTER);
            pane.getColumnConstraints().add(column);
        }
        return pane;
    }

    private static CheckBox option(Map<String, CheckBox> boxes, String ext, Set<String> current, String label) {
        CheckBox box = new CheckBox();
        box.setAccessibleText("." + ext + " " + label);
        box.setSelected(current.contains(ext));
        boxes.put(ext, box);
        return box;
    }

    private static HBox selectionButtons(Map<String, CheckBox> boxes) {
        Button all = new Button("全选");
        Button none = new Button("取消全选");
        all.setOnAction(e -> boxes.values().forEach(box -> box.setSelected(true)));
        none.setOnAction(e -> boxes.values().forEach(box -> box.setSelected(false)));
        HBox buttons = new HBox(4, all, none);
        buttons.setAlignment(Pos.CENTER);
        return buttons;
    }

    private static Set<String> selected(Map<String, CheckBox> boxes) {
        Set<String> result = new LinkedHashSet<>();
        boxes.forEach((ext, box) -> {
            if (box.isSelected()) result.add(ext);
        });
        return result;
    }
}
