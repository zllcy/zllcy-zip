package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.List;

/** 属性对话框。rows 中每项为 {名称, 值}。 */
public final class PropertiesDialog {
    private PropertiesDialog() {
    }

    public static void show(Window owner, String title, String iconName, String iconClass, List<String[]> rows) {
        FxUtil.callAndWait(() -> {
            Dialog<Void> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("属性");
            VBox content = new VBox(14);
            content.setPadding(new Insets(20, 22, 8, 22));
            content.setPrefWidth(480);

            HBox header = new HBox(10);
            header.setAlignment(Pos.CENTER_LEFT);
            Label titleLabel = new Label(title);
            titleLabel.getStyleClass().add("dialog-title");
            titleLabel.setWrapText(true);
            header.getChildren().addAll(Icons.of(iconName, 26, iconClass), titleLabel);

            GridPane grid = new GridPane();
            grid.setHgap(14);
            grid.setVgap(9);
            ColumnConstraints c0 = new ColumnConstraints();
            c0.setMinWidth(78);
            c0.setHalignment(HPos.RIGHT);
            ColumnConstraints c1 = new ColumnConstraints();
            c1.setHgrow(Priority.ALWAYS);
            c1.setFillWidth(true);
            grid.getColumnConstraints().addAll(c0, c1);
            int r = 0;
            for (String[] row : rows) {
                Label k = new Label(row[0]);
                k.getStyleClass().add("field-label");
                Label v = new Label(row[1] == null ? "" : row[1]);
                v.setWrapText(true);
                v.setMaxWidth(360);
                v.getStyleClass().add("prop-value");
                grid.add(k, 0, r);
                grid.add(v, 1, r);
                r++;
            }
            content.getChildren().addAll(header, grid);
            dialog.getDialogPane().setContent(content);
            dialog.getDialogPane().getButtonTypes().add(new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE));
            FxUtil.style(dialog);
            dialog.showAndWait();
            return null;
        });
    }
}
