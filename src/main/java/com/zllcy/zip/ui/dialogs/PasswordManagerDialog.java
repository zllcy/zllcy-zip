package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.password.PasswordEntry;
import com.zllcy.zip.password.PasswordStore;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 常用解压密码库管理对话框。 */
public final class PasswordManagerDialog {
    private PasswordManagerDialog() {
    }

    public static void show(Window owner, PasswordStore store) {
        FxUtil.callAndWait(() -> {
            Dialog<Void> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("密码管理");
            dialog.setResizable(true);

            VBox content = new VBox(10);
            content.setPadding(new Insets(18, 20, 8, 20));
            content.setPrefSize(760, 480);

            Label title = new Label("常用解压密码库");
            title.getStyleClass().add("dialog-title");
            Label subtitle = new Label("解压加密压缩包时自动按最近使用顺序尝试这些密码；密码使用系统安全存储加密保存在本机。");
            subtitle.getStyleClass().add("dialog-subtitle");
            subtitle.setWrapText(true);
            content.getChildren().addAll(title, subtitle);

            ObservableList<PasswordEntry> master = FXCollections.observableArrayList(store.entries());
            FilteredList<PasswordEntry> filtered = new FilteredList<>(master, p -> true);
            TableView<PasswordEntry> table = new TableView<>(filtered);
            table.getStyleClass().add("vault-table");
            table.getSelectionModel().setSelectionMode(SelectionMode.SINGLE);
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);

            CheckBox showPwd = new CheckBox("显示密码");
            showPwd.setSelected(false);

            TableColumn<PasswordEntry, String> labelCol = new TableColumn<>("标签");
            labelCol.setCellValueFactory(new PropertyValueFactory<>("label"));
            labelCol.setPrefWidth(140);
            labelCol.setMinWidth(90);

            TableColumn<PasswordEntry, String> pwdCol = new TableColumn<>("密码");
            pwdCol.setCellValueFactory(new PropertyValueFactory<>("password"));
            pwdCol.setPrefWidth(150);
            pwdCol.setMinWidth(100);
            pwdCol.setCellFactory(col -> new TableCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null) {
                        setText(null);
                        setGraphic(null);
                    } else {
                        setText(showPwd.isSelected() ? item : "••••••••");
                        getStyleClass().remove("mono");
                        if (showPwd.isSelected()) getStyleClass().add("mono");
                    }
                }
            });

            TableColumn<PasswordEntry, String> noteCol = new TableColumn<>("备注");
            noteCol.setCellValueFactory(new PropertyValueFactory<>("note"));
            noteCol.setPrefWidth(210);

            TableColumn<PasswordEntry, String> lastUsedCol = new TableColumn<>("最近使用");
            lastUsedCol.setCellValueFactory(cd -> new javafx.beans.property.ReadOnlyStringWrapper(formatTime(cd.getValue().getLastUsedAt())));
            lastUsedCol.setPrefWidth(140);
            lastUsedCol.setMinWidth(120);

            TableColumn<PasswordEntry, Integer> usedCol = new TableColumn<>("次数");
            usedCol.setCellValueFactory(cd -> new javafx.beans.property.ReadOnlyObjectWrapper<>(cd.getValue().getUseCount()));
            usedCol.setPrefWidth(60);
            usedCol.setMinWidth(50);
            usedCol.setStyle("-fx-alignment: CENTER;");

            table.getColumns().addAll(java.util.List.of(labelCol, pwdCol, noteCol, lastUsedCol, usedCol));

            Label placeholder = new Label("密码库为空。点击“新建”添加常用的解压密码。");
            placeholder.getStyleClass().add("hint-label");
            table.setPlaceholder(placeholder);

            Button addBtn = new Button("新建", Icons.of("add", 14, "icon-accent"));
            Button editBtn = new Button("编辑", Icons.of("edit", 14, "icon-accent"));
            Button deleteBtn = new Button("删除", Icons.of("delete", 14, "icon-danger"));
            Button copyBtn = new Button("复制密码", Icons.of("copy", 14, "icon-accent"));
            for (Button b : new Button[]{addBtn, editBtn, deleteBtn, copyBtn}) {
                b.getStyleClass().add("secondary-button");
            }
            editBtn.disableProperty().bind(Bindings.isNull(table.getSelectionModel().selectedItemProperty()));
            deleteBtn.disableProperty().bind(Bindings.isNull(table.getSelectionModel().selectedItemProperty()));
            copyBtn.disableProperty().bind(Bindings.isNull(table.getSelectionModel().selectedItemProperty()));

            Label status = new Label();
            status.getStyleClass().add("hint-label");

            TextField search = new TextField();
            search.setPromptText("搜索标签、备注或密码…");
            search.setPrefWidth(200);
            search.textProperty().addListener((obs, old, v) -> {
                String q = v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
                filtered.setPredicate(e -> {
                    if (q.isEmpty()) return true;
                    return e.getLabel().toLowerCase(Locale.ROOT).contains(q)
                            || e.getNote().toLowerCase(Locale.ROOT).contains(q)
                            || e.getPassword().toLowerCase(Locale.ROOT).contains(q);
                });
                table.refresh();
            });

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox toolbar = new HBox(8, addBtn, editBtn, deleteBtn, copyBtn, spacer, search);
            toolbar.setAlignment(Pos.CENTER_LEFT);
            HBox toolbar2 = new HBox(10, status, new Region(), showPwd);
            HBox.setHgrow(toolbar2.getChildren().get(1), Priority.ALWAYS);
            toolbar2.setAlignment(Pos.CENTER_LEFT);
            showPwd.selectedProperty().addListener((obs, old, v) -> table.refresh());

            VBox.setVgrow(table, Priority.ALWAYS);
            content.getChildren().addAll(toolbar, table, toolbar2);

            Runnable reload = () -> {
                String selectedId = table.getSelectionModel().getSelectedItem() == null ? null
                        : table.getSelectionModel().getSelectedItem().getId();
                master.setAll(store.entries());
                if (selectedId != null) {
                    for (PasswordEntry e : master) {
                        if (e.getId().equals(selectedId)) {
                            table.getSelectionModel().select(e);
                            break;
                        }
                    }
                }
            };

            addBtn.setOnAction(e -> {
                if (editEntry(owner, store, null)) {
                    reload.run();
                    status.setText("已添加新密码。");
                }
            });
            editBtn.setOnAction(e -> editSelected(owner, store, table, reload, status));
            deleteBtn.setOnAction(e -> {
                PasswordEntry sel = table.getSelectionModel().getSelectedItem();
                if (sel == null) return;
                if (FxUtil.confirm(owner, "删除密码", "确定要删除「" + sel.getLabel() + "」吗？", "删除")) {
                    store.delete(sel.getId());
                    reload.run();
                    status.setText("已删除密码。");
                }
            });
            copyBtn.setOnAction(e -> {
                PasswordEntry sel = table.getSelectionModel().getSelectedItem();
                if (sel == null) return;
                FxUtil.copyToClipboard(sel.getPassword());
                status.setText("已复制「" + sel.getLabel() + "」的密码到剪贴板。");
            });
            table.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && table.getSelectionModel().getSelectedItem() != null) {
                    editSelected(owner, store, table, reload, status);
                }
            });

            dialog.getDialogPane().setContent(content);
            ButtonType close = new ButtonType("关闭", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().add(close);
            FxUtil.style(dialog);
            dialog.setOnShown(e -> Platform.runLater(search::requestFocus));
            dialog.showAndWait();
            return null;
        });
    }

    private static void editSelected(Window owner, PasswordStore store, TableView<PasswordEntry> table,
                                     Runnable reload, Label status) {
        PasswordEntry sel = table.getSelectionModel().getSelectedItem();
        if (sel == null) return;
        PasswordEntry fresh = store.findById(sel.getId());
        if (fresh == null) return;
        if (editEntry(owner, store, fresh)) {
            reload.run();
            status.setText("已保存修改。");
        }
    }

    private static String formatTime(long millis) {
        if (millis <= 0) return "从未使用";
        return new SimpleDateFormat("yyyy-MM-dd HH:mm").format(new Date(millis));
    }

    /** 新建或编辑一条密码。返回是否发生了变更。 */
    private static boolean editEntry(Window owner, PasswordStore store, PasswordEntry existing) {
        return FxUtil.callAndWait(() -> {
            Dialog<Boolean> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle(existing == null ? "新建密码" : "编辑密码");

            VBox content = new VBox(10);
            content.setPadding(new Insets(18, 20, 6, 20));
            content.setPrefWidth(420);

            Label title = new Label(existing == null ? "新建常用密码" : "编辑密码");
            title.getStyleClass().add("dialog-title");

            TextField labelField = new TextField(existing == null ? "" : existing.getLabel());
            labelField.setPromptText("例如：工作资料 / 某网站下载的压缩包");
            PasswordField pwdField = new PasswordField();
            pwdField.setText(existing == null ? "" : existing.getPassword());
            TextField pwdVisible = new TextField();
            pwdVisible.textProperty().bindBidirectional(pwdField.textProperty());
            pwdVisible.managedProperty().bind(pwdVisible.visibleProperty());
            pwdField.managedProperty().bind(pwdField.visibleProperty());
            pwdVisible.setVisible(false);
            HBox.setHgrow(pwdField, Priority.ALWAYS);
            HBox.setHgrow(pwdVisible, Priority.ALWAYS);
            CheckBox show = new CheckBox("显示");
            show.selectedProperty().addListener((obs, old, v) -> {
                pwdField.setVisible(!v);
                pwdVisible.setVisible(v);
            });
            HBox pwdRow = new HBox(8, pwdField, pwdVisible, show);
            pwdRow.setAlignment(Pos.CENTER_LEFT);
            TextField noteField = new TextField(existing == null ? "" : existing.getNote());
            noteField.setPromptText("可选备注");

            Label error = new Label();
            error.getStyleClass().add("error-text");
            error.setMinHeight(18);

            content.getChildren().addAll(title, fieldLabel("标签"), labelField, fieldLabel("密码"), pwdRow,
                    fieldLabel("备注"), noteField, error);
            dialog.getDialogPane().setContent(content);
            ButtonType ok = new ButtonType("保存", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);
            Node okButton = dialog.getDialogPane().lookupButton(ok);
            okButton.addEventFilter(ActionEvent.ACTION, ev -> {
                if (pwdField.getText().isEmpty()) {
                    error.setText("密码不能为空。");
                    ev.consume();
                }
            });
            dialog.setResultConverter(bt -> {
                if (bt != ok) return null;
                String label = labelField.getText().trim();
                if (label.isEmpty()) label = "未命名";
                String pwd = pwdField.getText();
                String note = noteField.getText().trim();
                if (existing == null) {
                    store.add(label, pwd, note);
                } else {
                    store.update(existing.getId(), label, pwd, note);
                }
                return Boolean.TRUE;
            });
            FxUtil.style(dialog);
            dialog.setOnShown(e -> Platform.runLater(labelField::requestFocus));
            return dialog.showAndWait().orElse(Boolean.FALSE);
        });
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("field-label");
        return l;
    }
}
