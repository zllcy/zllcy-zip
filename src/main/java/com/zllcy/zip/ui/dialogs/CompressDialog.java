package com.zllcy.zip.ui.dialogs;

import com.zllcy.zip.core.ArchiveFormat;
import com.zllcy.zip.core.ArchiveService;
import com.zllcy.zip.core.CompressionLevel;
import com.zllcy.zip.core.CompressionOptions;
import com.zllcy.zip.settings.AppSettings;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.Icons;
import javafx.application.Platform;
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
import javafx.stage.FileChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** “新建压缩包”对话框。 */
public final class CompressDialog {
    public record Result(Path output, ArchiveFormat format, CompressionOptions options) {
    }

    private CompressDialog() {
    }

    public static Optional<Result> show(Window owner, List<Path> sources, AppSettings settings) {
        return FxUtil.callAndWait(() -> {
            boolean singleRegular = sources.size() == 1 && Files.isRegularFile(sources.get(0));
            List<ArchiveFormat> formats = ArchiveFormat.creatableFormats(singleRegular);
            ArchiveFormat initial = ArchiveFormat.fromName("archive." + settings.getLastCompressFormat().toLowerCase(Locale.ROOT));
            if (initial == null || !formats.contains(initial)) initial = ArchiveFormat.ZIP;

            Dialog<Result> dialog = new Dialog<>();
            FxUtil.fixOwner(dialog, owner);
            dialog.setTitle("新建压缩包");

            VBox content = new VBox(14);
            content.setPadding(new Insets(20, 22, 8, 22));
            content.setPrefWidth(580);

            Label title = new Label("新建压缩包");
            title.getStyleClass().add("dialog-title");
            Label subtitle = new Label("选择压缩格式与选项，将选中的项目打包。");
            subtitle.getStyleClass().add("dialog-subtitle");
            HBox header = new HBox(12, Icons.of("archive", 30, "icon-accent"), new VBox(2, title, subtitle));
            header.setAlignment(Pos.CENTER_LEFT);
            content.getChildren().add(header);

            ComboBox<ArchiveFormat> formatBox = new ComboBox<>(FXCollections.observableArrayList(formats));
            formatBox.setMaxWidth(Double.MAX_VALUE);
            formatBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(ArchiveFormat item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label() + " (" + ArchiveFormat.extensionWithDot(item) + ")  —  " + item.description());
                }
            });
            formatBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(ArchiveFormat item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label() + " (" + ArchiveFormat.extensionWithDot(item) + ")");
                }
            });
            formatBox.setValue(initial);

            ComboBox<CompressionLevel> levelBox = new ComboBox<>();
            levelBox.setMaxWidth(Double.MAX_VALUE);
            levelBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(CompressionLevel item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });
            levelBox.setButtonCell(new ListCell<>() {
                @Override
                protected void updateItem(CompressionLevel item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.label());
                }
            });

            TextField outputField = new TextField();
            Button browseButton = new Button("浏览…");
            browseButton.getStyleClass().add("secondary-button");
            HBox.setHgrow(outputField, Priority.ALWAYS);
            HBox outputRow = new HBox(8, outputField, browseButton);
            outputRow.setAlignment(Pos.CENTER_LEFT);

            PasswordField pwdField = new PasswordField();
            pwdField.setPromptText("留空表示不加密");
            TextField pwdVisible = new TextField();
            pwdVisible.setPromptText("留空表示不加密");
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

            PasswordField confirmField = new PasswordField();
            confirmField.setPromptText("再次输入密码");

            CheckBox encryptNames = new CheckBox("同时加密文件名（隐藏压缩包内的文件列表，仅 7Z 支持）");
            Label encNote = new Label("当前格式不支持加密。只有 ZIP（AES-256）与 7Z 支持设置密码。");
            encNote.getStyleClass().add("hint-label");
            encNote.setWrapText(true);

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

            int row = 0;
            grid.add(fieldLabel("压缩格式"), 0, row);
            grid.add(formatBox, 1, row++);
            grid.add(fieldLabel("压缩级别"), 0, row);
            grid.add(levelBox, 1, row++);
            grid.add(fieldLabel("输出文件"), 0, row);
            grid.add(outputRow, 1, row++);
            grid.add(fieldLabel("加密密码"), 0, row);
            grid.add(pwdRow, 1, row++);
            grid.add(fieldLabel("确认密码"), 0, row);
            grid.add(confirmField, 1, row++);
            GridPane.setColumnSpan(encNote, 2);
            grid.add(encNote, 0, row++);
            grid.add(encryptNames, 1, row++);

            Label sourceLabel = new Label(summarizeSources(sources));
            sourceLabel.getStyleClass().add("hint-label");
            sourceLabel.setWrapText(true);
            content.getChildren().addAll(grid, new Label("源文件"), sourceLabel);

            Label errorLabel = new Label();
            errorLabel.getStyleClass().add("error-text");
            errorLabel.setWrapText(true);
            errorLabel.setMinHeight(20);
            content.getChildren().add(errorLabel);

            dialog.getDialogPane().setContent(content);
            ButtonType ok = new ButtonType("压缩", ButtonBar.ButtonData.OK_DONE);
            ButtonType cancel = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
            dialog.getDialogPane().getButtonTypes().addAll(ok, cancel);

            Runnable refreshLevels = () -> {
                ArchiveFormat f = formatBox.getValue();
                CompressionLevel prev = levelBox.getValue();
                List<CompressionLevel> levels = new ArrayList<>();
                for (CompressionLevel l : CompressionLevel.values()) {
                    if (l != CompressionLevel.STORE || f.supportsStore()) levels.add(l);
                }
                levelBox.setItems(FXCollections.observableArrayList(levels));
                if (f == ArchiveFormat.TAR) {
                    levelBox.setValue(CompressionLevel.NORMAL);
                    levelBox.setDisable(true);
                } else {
                    levelBox.setDisable(false);
                    levelBox.setValue(prev != null && levels.contains(prev) ? prev : CompressionLevel.NORMAL);
                }
            };

            Runnable refreshEncryptState = () -> {
                ArchiveFormat f = formatBox.getValue();
                boolean canEnc = f.canEncrypt();
                pwdField.setDisable(!canEnc);
                pwdVisible.setDisable(!canEnc);
                confirmField.setDisable(!canEnc);
                showPwd.setDisable(!canEnc);
                encryptNames.setVisible(f.canEncryptFileNames());
                encryptNames.setManaged(f.canEncryptFileNames());
                encNote.setVisible(!canEnc);
                encNote.setManaged(!canEnc);
            };

            outputField.setText(ArchiveService.defaultOutputPath(sources, initial).toString());
            refreshLevels.run();
            refreshEncryptState.run();

            formatBox.valueProperty().addListener((obs, old, nf) -> {
                if (nf == null) return;
                String cur = outputField.getText().trim();
                if (!cur.isEmpty()) {
                    try {
                        Path p = Path.of(cur);
                        Path fn = p.getFileName();
                        String base = fn == null ? "archive" : ArchiveFormat.baseName(fn.toString());
                        if (base.isBlank()) base = "archive";
                        String newName = base + ArchiveFormat.extensionWithDot(nf);
                        Path parent = p.getParent();
                        outputField.setText((parent == null ? Path.of(newName) : parent.resolve(newName)).toString());
                    } catch (Exception ignored) {
                    }
                }
                refreshLevels.run();
                refreshEncryptState.run();
            });

            browseButton.setOnAction(e -> {
                ArchiveFormat f = formatBox.getValue();
                FileChooser chooser = new FileChooser();
                chooser.setTitle("选择输出文件");
                Path current = null;
                try {
                    current = Path.of(outputField.getText().trim()).toAbsolutePath();
                } catch (Exception ignored) {
                }
                if (current != null) {
                    Path dir = Files.isDirectory(current) ? current : current.getParent();
                    if (dir != null && Files.isDirectory(dir)) chooser.setInitialDirectory(dir.toFile());
                    if (current.getFileName() != null) chooser.setInitialFileName(current.getFileName().toString());
                }
                String ext = f.extension();
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(f.label() + " (*." + ext + ")", "*." + ext));
                chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("所有文件", "*.*"));
                File chosen = chooser.showSaveDialog(owner);
                if (chosen != null) {
                    String path = chosen.getPath();
                    if (!path.toLowerCase(Locale.ROOT).endsWith("." + ext)) path = path + "." + ext;
                    outputField.setText(path);
                }
            });

            Node okButton = dialog.getDialogPane().lookupButton(ok);
            okButton.addEventFilter(ActionEvent.ACTION, ev -> {
                errorLabel.setText("");
                String outText = outputField.getText().trim();
                if (outText.isEmpty()) {
                    errorLabel.setText("请填写输出文件路径。");
                    ev.consume();
                    return;
                }
                Path out;
                try {
                    out = Path.of(outText).toAbsolutePath().normalize();
                } catch (Exception ex) {
                    errorLabel.setText("输出路径无效，请检查文件名。");
                    ev.consume();
                    return;
                }
                if (out.getFileName() == null || Files.isDirectory(out)) {
                    errorLabel.setText("输出路径无效：请填写完整的文件名。");
                    ev.consume();
                    return;
                }
                for (Path s : sources) {
                    Path abs = s.toAbsolutePath().normalize();
                    if (abs.equals(out)) {
                        errorLabel.setText("输出文件不能与源文件相同。");
                        ev.consume();
                        return;
                    }
                    if (Files.isDirectory(abs) && out.startsWith(abs)) {
                        errorLabel.setText("输出文件不能放在要压缩的文件夹里面，请选择其他位置。");
                        ev.consume();
                        return;
                    }
                }
                ArchiveFormat nf = formatBox.getValue();
                String pwd = pwdField.getText();
                if (nf.canEncrypt() && pwd.isEmpty() && !confirmField.getText().isEmpty()) {
                    errorLabel.setText("请先在“加密密码”中填写密码。");
                    ev.consume();
                    return;
                }
                if (nf.canEncrypt() && !pwd.isEmpty() && !pwd.equals(confirmField.getText())) {
                    errorLabel.setText("两次输入的密码不一致。");
                    ev.consume();
                    return;
                }
                if (Files.exists(out)) {
                    if (!FxUtil.confirm(owner, "覆盖确认", "文件已存在：\n" + out + "\n\n是否覆盖？", "覆盖")) {
                        ev.consume();
                    }
                }
            });

            dialog.setResultConverter(bt -> {
                if (bt != ok) return null;
                ArchiveFormat nf = formatBox.getValue();
                Path out = Path.of(outputField.getText().trim()).toAbsolutePath().normalize();
                CompressionOptions opts = new CompressionOptions();
                CompressionLevel lvl = levelBox.getValue();
                if (nf == ArchiveFormat.TAR || lvl == null) lvl = CompressionLevel.NORMAL;
                opts.level(lvl);
                if (nf.canEncrypt()) {
                    String pwd = pwdField.getText();
                    if (!pwd.isEmpty()) {
                        opts.password(pwd.toCharArray());
                        if (nf.canEncryptFileNames() && encryptNames.isSelected()) opts.encryptFileNames(true);
                    }
                }
                return new Result(out, nf, opts);
            });

            FxUtil.style(dialog);
            dialog.setOnShown(e -> Platform.runLater(() -> {
                outputField.requestFocus();
                String fn = outputField.getText();
                int dot = fn.lastIndexOf('.');
                outputField.selectRange(dot > 0 ? dot : fn.length(), fn.length());
            }));
            return dialog.showAndWait();
        });
    }

    private static Label fieldLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("field-label");
        return l;
    }

    private static String summarizeSources(List<Path> sources) {
        StringBuilder sb = new StringBuilder("共 ").append(sources.size()).append(" 项：");
        int shown = Math.min(sources.size(), 3);
        for (int i = 0; i < shown; i++) {
            if (i > 0) sb.append("、");
            Path p = sources.get(i);
            Path fn = p.getFileName();
            sb.append(fn == null ? p.toString() : fn.toString());
        }
        if (sources.size() > shown) sb.append(" 等");
        return sb.toString();
    }
}
