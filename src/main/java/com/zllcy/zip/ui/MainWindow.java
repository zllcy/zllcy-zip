package com.zllcy.zip.ui;

import com.zllcy.zip.AppVersion;
import com.zllcy.zip.core.ArchiveEntry;
import com.zllcy.zip.core.ArchiveException;
import com.zllcy.zip.core.ArchiveFormat;
import com.zllcy.zip.core.ArchiveListing;
import com.zllcy.zip.core.ArchiveService;
import com.zllcy.zip.core.CompressionOptions;
import com.zllcy.zip.core.ConflictChoice;
import com.zllcy.zip.core.ConflictResolver;
import com.zllcy.zip.core.ExtractResult;
import com.zllcy.zip.core.ExtractionOptions;
import com.zllcy.zip.core.OperationCancelledException;
import com.zllcy.zip.core.OverwriteMode;
import com.zllcy.zip.core.PathUtil;
import com.zllcy.zip.core.TestResult;
import com.zllcy.zip.password.PasswordStore;
import com.zllcy.zip.settings.AppConfig;
import com.zllcy.zip.ui.dialogs.CompressDialog;
import com.zllcy.zip.ui.dialogs.ConflictDialog;
import com.zllcy.zip.ui.dialogs.ExtractDialog;
import com.zllcy.zip.ui.dialogs.FileAssociationDialog;
import com.zllcy.zip.ui.dialogs.PasswordManagerDialog;
import com.zllcy.zip.ui.dialogs.PropertiesDialog;
import com.zllcy.zip.ui.dialogs.SettingsDialog;
import com.sun.jna.platform.win32.Kernel32;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.Separator;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.ToolBar;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.Window;
import javafx.util.Duration;

import java.awt.Desktop;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/** 主窗口：文件浏览（本地文件系统 / 压缩包内部）、解压、压缩、密码库与任务中心。 */
public final class MainWindow {
    private enum Mode {FS, ARCHIVE}

    private record Location(Mode mode, Path fsDir, Path archive, String innerPath) {
    }

    private static final DecimalFormat PERCENT_FORMAT = new DecimalFormat("0.0");

    private final Stage stage;
    private final AppConfig settings;
    private final PasswordStore passwordStore;

    private final StackPane rootStack = new StackPane();
    private final Toasts toasts = new Toasts();
    private final TaskManager tasks;

    private final TableView<FileItem> table = new TableView<>();
    private final ObservableList<FileItem> displayed = FXCollections.observableArrayList();
    private final TextField addressField = new TextField();
    private final TextField searchField = new TextField();
    private final HBox breadcrumbBar = new HBox();
    private final Label statusLeft = new Label();
    private final Label statusRight = new Label();

    private Button backBtn;
    private Button forwardBtn;
    private Button upBtn;
    private Button compressBtn;
    private Button extractToBtn;
    private Button extractSmartBtn;
    private Button extractHereBtn;
    private Button testBtn;
    private Button newFolderBtn;
    private Button deleteBtn;
    private Button refreshBtn;
    private TableColumn<FileItem, Long> packedCol;
    private VBox fileView;
    private ScrollPane guidePage;
    private boolean guideVisible = true;

    private final Map<Path, Button> sidebarButtons = new LinkedHashMap<>();
    private final ContextMenu contextMenu = new ContextMenu();

    private Scene scene;
    private volatile ThemePreference themePreference;
    private volatile Theme theme;
    private final ScheduledExecutorService systemThemeWatcher = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "zllcy-system-theme");
        thread.setDaemon(true);
        return thread;
    });
    private RadioMenuItem lightThemeItem;
    private RadioMenuItem darkThemeItem;
    private RadioMenuItem systemThemeItem;
    private Button themeBtn;

    // 导航状态
    private Mode mode = Mode.FS;
    private Path currentDir;
    private Path archivePath;
    private ArchiveListing listing;
    private ArchiveTree archiveTree;
    private char[] archivePassword;
    private String innerPath = "";
    private List<FileItem> currentUnfiltered = List.of();
    private final Deque<Location> backStack = new ArrayDeque<>();
    private final Deque<Location> forwardStack = new ArrayDeque<>();
    private final Map<String, char[]> sessionPasswords = new HashMap<>();

    private final SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd HH:mm");
    private boolean shellMode;
    private Dialog<Void> shellProgressDialog;
    private PauseTransition shellProgressWatch;
    private boolean shellProgressBypassCloseRequest;

    public MainWindow(Stage stage, AppConfig settings, PasswordStore passwordStore) {
        this.stage = stage;
        this.settings = settings;
        this.passwordStore = passwordStore;
        this.tasks = new TaskManager(stage, this::toast, (title, msg) -> FxUtil.showError(stage, title, msg));
        this.themePreference = ThemePreference.fromId(settings.getTheme());
        this.theme = themePreference.resolve();
        FxUtil.setTheme(this.theme);
        buildUi();
        initLocation();
        updateThemeUi();
        systemThemeWatcher.scheduleWithFixedDelay(this::pollSystemTheme, 1, 1, TimeUnit.SECONDS);
    }

    public StackPane getRoot() {
        return rootStack;
    }

    /** 由 ZipApplication 在创建 Scene 后调用：应用主题、监听窗口显示。 */
    public void initializeScene(Scene scene) {
        this.scene = scene;
        FxUtil.setTheme(theme);
        Theme.apply(scene, theme);
        stage.showingProperty().addListener((obs, wasShowing, showing) -> {
            if (showing) {
                applyWindowAppearance();
                Platform.runLater(this::applyWindowAppearance);
            }
        });
        if (stage.isShowing()) {
            applyWindowAppearance();
            Platform.runLater(this::applyWindowAppearance);
        }
    }

    public void shutdown() {
        systemThemeWatcher.shutdownNow();
        if (shellProgressWatch != null) {
            shellProgressWatch.stop();
            shellProgressWatch = null;
        }
        if (shellProgressDialog != null) {
            hideShellProgress();
            shellProgressDialog = null;
        }
        tasks.shutdown();
        sessionPasswords.clear();
        if (archivePassword != null) PasswordFlow.clear(archivePassword);
    }

    /** 由资源管理器右键快捷操作启动时设为 true：不显示首页，错误改为弹窗提示。 */
    public void setShellMode(boolean shellMode) {
        this.shellMode = shellMode;
    }

    /** 快捷操作模式下的进度对话框：仅在后台任务进行时显示，不打开首页。 */
    public void enableShellProgress() {
        if (shellProgressDialog != null) return;
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle("ZLLCY ZIP 进度");
        dialog.initModality(Modality.NONE);
        dialog.setResizable(false);

        Label titleLabel = new Label("正在处理…");
        titleLabel.getStyleClass().add("dialog-title");
        titleLabel.setWrapText(true);
        Label detailLabel = new Label("准备中…");
        detailLabel.getStyleClass().add("dialog-subtitle");
        detailLabel.setWrapText(true);
        detailLabel.setMinHeight(18);
        HBox header = new HBox(12, Icons.of("archive", 30, "icon-accent"),
                new VBox(2, titleLabel, detailLabel));
        header.setAlignment(Pos.CENTER_LEFT);
        ProgressBar bar = new ProgressBar();
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.getStyleClass().add("task-progress");
        bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
        Label percentLabel = new Label("");
        percentLabel.getStyleClass().add("progress-percent");
        percentLabel.setMinWidth(42);
        percentLabel.setMinHeight(18);
        percentLabel.setAlignment(Pos.CENTER_RIGHT);
        HBox barRow = new HBox(10, bar, percentLabel);
        barRow.setAlignment(Pos.CENTER_LEFT);
        barRow.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(bar, Priority.ALWAYS);
        VBox content = new VBox(12, header, barRow);
        content.setPadding(new Insets(20, 22, 8, 22));
        content.setPrefWidth(460);
        dialog.getDialogPane().setContent(content);

        ButtonType cancelType = new ButtonType("取消", ButtonBar.ButtonData.CANCEL_CLOSE);
        dialog.getDialogPane().getButtonTypes().add(cancelType);
        Node cancelButton = dialog.getDialogPane().lookupButton(cancelType);
        cancelButton.addEventFilter(ActionEvent.ACTION, e -> {
            e.consume();
            tasks.cancelAll();
        });
        dialog.setOnCloseRequest(e -> {
            if (shellProgressBypassCloseRequest) return;
            e.consume();
            tasks.cancelAll();
        });
        FxUtil.style(dialog);
        shellProgressDialog = dialog;

        PauseTransition hideDelay = new PauseTransition(Duration.millis(160));
        hideDelay.setOnFinished(e -> {
            if (!tasks.hasActiveTasks()) hideShellProgress();
        });

        tasks.setObserver(list -> {
            if (list.isEmpty()) {
                hideDelay.playFromStart();
                return;
            }
            hideDelay.stop();
            TaskManager.TaskSnapshot s = list.get(list.size() - 1);
            titleLabel.setText(s.title() == null || s.title().isBlank() ? "正在处理…" : s.title());
            detailLabel.setText(s.detail() == null || s.detail().isBlank() ? "准备中…" : s.detail());
            double p = s.progress();
            if (p < 0) {
                bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
                percentLabel.setText("");
            } else {
                bar.setProgress(p);
                percentLabel.setText((int) Math.round(p * 100) + "%");
            }
            if (hasOtherShowingWindow(progressWindowOf(dialog))) {
                hideShellProgress();
                return;
            }
            showShellProgress(dialog);
        });

        // 弹出密码框等对话框时暂时隐藏进度对话框，对话框关闭后如仍有任务则重新显示
        PauseTransition watch = new PauseTransition(Duration.millis(120));
        watch.setOnFinished(e -> {
            if (shellProgressDialog == null) return;
            if (hasOtherShowingWindow(progressWindowOf(dialog))) {
                hideShellProgress();
            } else if (!dialog.isShowing() && tasks.hasActiveTasks()) {
                showShellProgress(dialog);
            }
            watch.playFromStart();
        });
        shellProgressWatch = watch;
        watch.play();
    }

    private void hideShellProgress() {
        if (shellProgressDialog == null) return;
        shellProgressBypassCloseRequest = true;
        try {
            if (shellProgressDialog.isShowing()) shellProgressDialog.hide();
        } finally {
            shellProgressBypassCloseRequest = false;
        }
    }

    private static Window progressWindowOf(Dialog<?> dialog) {
        if (dialog == null || dialog.getDialogPane().getScene() == null) return null;
        return dialog.getDialogPane().getScene().getWindow();
    }

    private boolean hasOtherShowingWindow(Window progressWindow) {
        for (Window w : Window.getWindows()) {
            if (w == progressWindow || w == stage) continue;
            if (w.isShowing()) return true;
        }
        return false;
    }

    private void showShellProgress(Dialog<Void> dialog) {
        if (!dialog.isShowing()) dialog.show();
        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        dialog.setX(vb.getMinX() + (vb.getWidth() - dialog.getWidth()) / 2);
        dialog.setY(vb.getMinY() + (vb.getHeight() - dialog.getHeight()) / 2);
    }

    /** 是否仍有后台任务或正在显示对话框（用于快捷操作完成后自动退出）。 */
    public boolean isBusyOrModal() {
        if (tasks.hasActiveTasks()) return true;
        for (Window w : Window.getWindows()) {
            if (w.isShowing()) return true;
        }
        return false;
    }

    public void toast(String message) {
        if (message == null || message.isBlank()) return;
        if (!javafx.application.Platform.isFxApplicationThread()) {
            javafx.application.Platform.runLater(() -> toast(message));
            return;
        }
        toasts.show(message);
    }

    // ================================================================ UI 构建

    private void buildUi() {
        BorderPane root = new BorderPane();
        root.getStyleClass().add("app-root");

        VBox header = new VBox(buildMenuBar(), buildToolbar());
        header.getStyleClass().add("app-header");
        VBox top = new VBox(header, buildNavBar());
        root.setTop(top);
        root.setLeft(buildSidebar());
        root.setCenter(buildCenter());
        VBox bottom = new VBox(tasks.node(), buildStatusBar());
        root.setBottom(bottom);

        rootStack.getChildren().addAll(root, toasts.node());
        rootStack.getStyleClass().addAll("app-stack", "root");
        StackPane.setAlignment(toasts.node(), Pos.BOTTOM_CENTER);

        setupDragAndDrop();
        setupShortcuts();
    }

    private MenuBar buildMenuBar() {
        MenuBar bar = new MenuBar();
        bar.getStyleClass().add("main-menu");

        Menu file = new Menu("文件(F)");
        file.setMnemonicParsing(true);
        MenuItem newArchive = new MenuItem("新建压缩包…");
        newArchive.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Shortcut+N"));
        newArchive.setOnAction(e -> compressSelected());
        MenuItem openArchive = new MenuItem("打开压缩包…");
        openArchive.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Shortcut+O"));
        openArchive.setOnAction(e -> chooseAndOpenArchive());
        MenuItem openFolder = new MenuItem("打开文件夹…");
        openFolder.setOnAction(e -> chooseAndOpenFolder());
        MenuItem test = new MenuItem("测试压缩包");
        test.setOnAction(e -> testSelectedArchives());
        MenuItem settingsItem = new MenuItem("设置…");
        settingsItem.setOnAction(e -> showSettings());
        MenuItem exit = new MenuItem("退出");
        exit.setOnAction(e -> stage.close());
        file.getItems().addAll(newArchive, openArchive, openFolder, new SeparatorMenuItem(), test,
                new SeparatorMenuItem(), settingsItem, new SeparatorMenuItem(), exit);

        Menu edit = new Menu("编辑(E)");
        edit.setMnemonicParsing(true);
        MenuItem selectAll = new MenuItem("全选 (Ctrl+A)");
        selectAll.setOnAction(e -> table.getSelectionModel().selectAll());
        MenuItem invert = new MenuItem("反向选择 (Ctrl+I)");
        invert.setOnAction(e -> {
            List<FileItem> items = new ArrayList<>(table.getItems());
            Set<FileItem> selected = new HashSet<>(table.getSelectionModel().getSelectedItems());
            table.getSelectionModel().clearSelection();
            for (FileItem it : items) {
                if (!selected.contains(it)) table.getSelectionModel().select(it);
            }
        });
        MenuItem refresh = new MenuItem("刷新 (F5)");
        refresh.setOnAction(e -> refreshCurrent());
        MenuItem newFolder = new MenuItem("新建文件夹 (Ctrl+Shift+N)");
        newFolder.setOnAction(e -> newFolder());
        MenuItem rename = new MenuItem("重命名 (F2)");
        rename.setOnAction(e -> renameSelected());
        MenuItem delete = new MenuItem("删除 (Delete)");
        delete.setOnAction(e -> deleteSelected());
        MenuItem copyPath = new MenuItem("复制路径 (Ctrl+Shift+C)");
        copyPath.setOnAction(e -> copySelectedPaths());
        edit.getItems().addAll(selectAll, invert, refresh, new SeparatorMenuItem(), newFolder, rename, delete,
                new SeparatorMenuItem(), copyPath);

        Menu pwd = new Menu("密码(P)");
        pwd.setMnemonicParsing(true);
        MenuItem manager = new MenuItem("密码管理…");
        manager.setAccelerator(javafx.scene.input.KeyCombination.keyCombination("Shortcut+M"));
        manager.setOnAction(e -> PasswordManagerDialog.show(stage, passwordStore));
        MenuItem clearSession = new MenuItem("清除本次会话记住的密码");
        clearSession.setOnAction(e -> {
            sessionPasswords.clear();
            if (archivePassword != null) {
                PasswordFlow.clear(archivePassword);
                archivePassword = null;
            }
            toast("已清除本次会话中记住的密码");
        });
        pwd.getItems().addAll(manager, clearSession);

        Menu tools = new Menu("工具(T)");
        tools.setMnemonicParsing(true);
        MenuItem taskCancel = new MenuItem("取消所有后台任务");
        taskCancel.setOnAction(e -> tasks.cancelAll());
        MenuItem settings2 = new MenuItem("设置…");
        settings2.setOnAction(e -> showSettings());
        MenuItem assocMenuItem = new MenuItem("文件关联…");
        assocMenuItem.setOnAction(e -> FileAssociationDialog.show(stage));
        tools.getItems().addAll(taskCancel, new SeparatorMenuItem(), assocMenuItem,
                new SeparatorMenuItem(), settings2);

        Menu help = new Menu("帮助(H)");
        help.setMnemonicParsing(true);
        MenuItem guide = new MenuItem("使用指南");
        guide.setOnAction(e -> showGuide());
        MenuItem shortcuts = new MenuItem("键盘快捷键");
        shortcuts.setOnAction(e -> FxUtil.showInfo(stage, "键盘快捷键",
                "F5 / Ctrl+R：刷新\n" +
                        "Enter：打开选中的文件夹或压缩包\n" +
                        "Backspace / Alt+↑：返回上一级\n" +
                        "Alt+← / Alt+→：后退 / 前进\n" +
                        "F2：重命名（本地文件）\n" +
                        "Delete：删除（本地文件）\n" +
                        "Ctrl+A：全选　Ctrl+F：搜索　Esc：清空搜索/地址栏\n" +
                        "Ctrl+Shift+C：复制路径\n" +
                        "Ctrl+N：新建压缩包　Ctrl+O：打开压缩包\n" +
                        "Ctrl+Shift+N：新建文件夹　Ctrl+M：密码管理"));
        MenuItem about = new MenuItem("关于");
        about.setOnAction(e -> FxUtil.showInfo(stage, "关于",
                "ZLLCY ZIP v" + AppVersion.get() + "\n\n" +
                        "一款简洁易用的桌面压缩 / 解压工具。\n" +
                        "支持常见压缩格式的压缩、解压与浏览，支持加密压缩与常用解压密码库。\n" +
                        "让文件打包与解压更轻松。"));
        help.getItems().addAll(guide, shortcuts, about);

        Menu view = new Menu("视图(V)");
        view.setMnemonicParsing(true);
        ToggleGroup themeGroup = new ToggleGroup();
        lightThemeItem = new RadioMenuItem("浅色");
        lightThemeItem.setToggleGroup(themeGroup);
        lightThemeItem.setOnAction(e -> selectThemePreference(ThemePreference.LIGHT, true));
        darkThemeItem = new RadioMenuItem("深色");
        darkThemeItem.setToggleGroup(themeGroup);
        darkThemeItem.setOnAction(e -> selectThemePreference(ThemePreference.DARK, true));
        systemThemeItem = new RadioMenuItem("跟随系统");
        systemThemeItem.setToggleGroup(themeGroup);
        systemThemeItem.setOnAction(e -> selectThemePreference(ThemePreference.SYSTEM, true));
        Menu themeMenu = new Menu("主题");
        themeMenu.getItems().addAll(lightThemeItem, darkThemeItem, systemThemeItem);
        view.getItems().add(themeMenu);

        bar.getMenus().addAll(file, edit, view, pwd, tools, help);
        return bar;
    }

    private void showSettings() {
        if (SettingsDialog.show(stage, settings, passwordStore.configDir(), passwordStore)) {
            ThemePreference pref = ThemePreference.fromId(settings.getTheme());
            if (pref != themePreference) selectThemePreference(pref, false);
            refreshCurrent();
            toast("设置已保存");
        }
    }

    // ================================================================ 主题

    private void toggleTheme() {
        ThemePreference next = theme == Theme.DARK ? ThemePreference.LIGHT : ThemePreference.DARK;
        selectThemePreference(next, true);
    }

    private void selectThemePreference(ThemePreference preference, boolean persist) {
        if (preference == null) return;
        themePreference = preference;
        if (persist) {
            settings.setTheme(preference.id());
            settings.save();
        }
        applyTheme(preference.resolve());
    }

    private void applyTheme(Theme newTheme) {
        theme = newTheme == null ? Theme.LIGHT : newTheme;
        FxUtil.setTheme(theme);
        if (scene != null) Theme.apply(scene, theme);
        applyWindowAppearance();
        updateThemeUi();
    }

    private void applyWindowAppearance() {
        if (stage.isShowing()) WindowAppearance.apply(stage, theme);
    }

    private void pollSystemTheme() {
        if (themePreference != ThemePreference.SYSTEM) return;
        Theme current;
        try {
            current = SystemTheme.current();
        } catch (Throwable error) {
            return;
        }
        if (current == theme) return;
        Platform.runLater(() -> {
            if (themePreference == ThemePreference.SYSTEM && current != theme) {
                applyTheme(current);
            }
        });
    }

    private void updateThemeUi() {
        boolean dark = theme == Theme.DARK;
        if (lightThemeItem != null) {
            lightThemeItem.setSelected(themePreference == ThemePreference.LIGHT);
        }
        if (darkThemeItem != null) {
            darkThemeItem.setSelected(themePreference == ThemePreference.DARK);
        }
        if (systemThemeItem != null) {
            systemThemeItem.setSelected(themePreference == ThemePreference.SYSTEM);
        }
        if (themeBtn != null) {
            themeBtn.setGraphic(Icons.of(dark ? "sun" : "moon", 17, "icon-muted"));
            String target = dark ? "浅色" : "深色";
            String tip = themePreference == ThemePreference.SYSTEM
                    ? "当前跟随系统（" + (dark ? "深色" : "浅色") + "），点击切换到" + target + "主题"
                    : "切换到" + target + "主题";
            themeBtn.setTooltip(new Tooltip(tip));
        }
    }

    private Button toolButton(String text, String icon, String iconClass, String tip, Runnable action) {
        Button b = new Button(text, Icons.of(icon, 17, iconClass));
        b.getStyleClass().add("tool-button");
        b.setTooltip(new Tooltip(tip));
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private ToolBar buildToolbar() {
        compressBtn = toolButton("新建压缩包", "archive", "icon-accent", "将选中的文件/文件夹压缩为 ZIP、7Z 等格式 (Ctrl+N)", this::compressSelected);
        extractToBtn = toolButton("解压到…", "unarchive", "icon-accent-strong", "选择目标文件夹和选项后解压选中的压缩包", this::extractDialogForSelection);
        extractToBtn.getStyleClass().add("primary-tool");
        extractHereBtn = toolButton("解压到当前文件夹", "folder_open", "icon-accent", "直接解压到压缩包所在文件夹", () -> quickExtractSelection(true));
        extractSmartBtn = toolButton("智能解压", "unarchive", "icon-accent", "单顶层文件夹或单文件格式解压到当前文件夹，否则解压到同名文件夹", this::smartExtractSelection);
        testBtn = toolButton("测试", "check", "icon-accent", "校验压缩包是否完整（加密包会先验证密码）", this::testSelectedArchives);
        newFolderBtn = toolButton("新建文件夹", "new_folder", "icon-accent", "在当前文件夹中新建文件夹 (Ctrl+Shift+N)", this::newFolder);
        deleteBtn = toolButton("删除", "delete", "icon-danger", "永久删除选中的项目 (Delete)", this::deleteSelected);
        refreshBtn = toolButton("刷新", "refresh", "icon-muted", "刷新当前视图 (F5)", this::refreshCurrent);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        spacer.setMinWidth(12);
        themeBtn = new Button(null, Icons.of("moon", 17, "icon-muted"));
        themeBtn.getStyleClass().addAll("tool-button", "theme-tool");
        themeBtn.setTooltip(new Tooltip("切换主题"));
        themeBtn.setFocusTraversable(false);
        themeBtn.setOnAction(e -> toggleTheme());
        ToolBar bar = new ToolBar(compressBtn, new Separator(), extractToBtn, extractHereBtn, extractSmartBtn,
                new Separator(), testBtn, new Separator(), newFolderBtn, deleteBtn, refreshBtn, spacer, themeBtn);
        bar.getStyleClass().add("main-toolbar");
        return bar;
    }

    private Button navButton(String icon, String tip, Runnable action) {
        Button b = new Button(null, Icons.of(icon, 18, "icon-muted"));
        b.getStyleClass().add("nav-button");
        b.setTooltip(new Tooltip(tip));
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private HBox buildNavBar() {
        backBtn = navButton("arrow_back", "后退 (Alt+←)", this::goBack);
        forwardBtn = navButton("arrow_forward", "前进 (Alt+→)", this::goForward);
        upBtn = navButton("arrow_up", "上一级 (Backspace)", this::goUp);

        addressField.getStyleClass().add("address-field");
        addressField.setPromptText("输入路径后按回车跳转");
        addressField.setOnAction(e -> onAddressEnter());
        HBox.setHgrow(addressField, Priority.ALWAYS);
        HBox addressBox = new HBox(6, Icons.of("home", 15, "icon-muted"), addressField);
        addressBox.getStyleClass().add("address-box");
        addressBox.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(addressBox, Priority.ALWAYS);
        PseudoClass focusedPc = PseudoClass.getPseudoClass("focused");
        addressField.focusedProperty().addListener((o, ov, nv) ->
                addressBox.pseudoClassStateChanged(focusedPc, nv));

        searchField.getStyleClass().add("search-field");
        searchField.setPromptText("搜索当前文件夹…");
        searchField.setPrefWidth(230);
        searchField.textProperty().addListener((obs, old, v) -> applyFilter());
        Button clearSearch = new Button(null, Icons.of("close", 12, "icon-muted"));
        clearSearch.getStyleClass().addAll("flat-button", "search-clear");
        clearSearch.setFocusTraversable(false);
        clearSearch.setTooltip(new Tooltip("清空搜索"));
        clearSearch.setOnAction(e -> searchField.clear());
        clearSearch.visibleProperty().bind(searchField.textProperty().isNotEmpty());
        clearSearch.managedProperty().bind(clearSearch.visibleProperty());
        HBox searchBox = new HBox(4, Icons.of("search", 15, "icon-muted"), searchField, clearSearch);
        searchBox.getStyleClass().add("search-box");
        searchBox.setAlignment(Pos.CENTER_LEFT);
        searchField.focusedProperty().addListener((o, ov, nv) ->
                searchBox.pseudoClassStateChanged(focusedPc, nv));

        HBox nav = new HBox(6, backBtn, forwardBtn, upBtn, addressBox, searchBox);
        nav.getStyleClass().add("nav-bar");
        nav.setAlignment(Pos.CENTER_LEFT);
        nav.setPadding(new Insets(10, 14, 6, 14));
        return nav;
    }

    private Node buildSidebar() {
        VBox content = new VBox(2);
        content.getStyleClass().add("sidebar-content");
        content.setPadding(new Insets(10, 8, 12, 8));

        content.getChildren().add(sidebarSection("快速访问"));
        Path home = Path.of(System.getProperty("user.home", "."));
        addShortcut(content, "桌面", "home", home.resolve("Desktop"));
        addShortcut(content, "下载", "download", home.resolve("Downloads"));
        addShortcut(content, "文档", "file", home.resolve("Documents"));
        addShortcut(content, "图片", "image", home.resolve("Pictures"));
        addShortcut(content, "音乐", "music", home.resolve("Music"));
        addShortcut(content, "视频", "movie", home.resolve("Videos"));
        addShortcut(content, "用户主目录", "home", home);

        content.getChildren().add(sidebarSection("此电脑"));
        for (File root : File.listRoots()) {
            Path p = root.toPath();
            String letter = root.getPath().replace("\\", "");
            if (letter.isEmpty()) letter = root.getPath();
            String driveName = driveName(p);
            Button b = sidebarButton(driveName.isEmpty() ? "磁盘 (" + letter + ")" : driveName + " (" + letter + ")",
                    "drive", "icon-muted");
            b.setTooltip(new Tooltip(p.toString()));
            b.setOnAction(e -> navigateFs(p, true));
            sidebarButtons.put(p.toAbsolutePath().normalize(), b);
            content.getChildren().add(b);
        }

        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("sidebar-scroll");
        StackPane wrap = new StackPane(scroll);
        wrap.getStyleClass().add("sidebar-wrap");
        wrap.setPrefWidth(218);
        wrap.setMinWidth(200);
        return wrap;
    }

    /** 读取磁盘卷标（如 Windows-SSD、Data）；网络盘/光驱等按驱动器类型给出通用名称，避免访问网络导致启动卡顿。 */
    private static String driveName(Path root) {
        int type;
        try {
            type = Kernel32.INSTANCE.GetDriveType(root.toString());
        } catch (Throwable t) {
            type = 0;
        }
        String fallback = switch (type) {
            case 2 -> "可移动磁盘";
            case 3 -> "本地磁盘";
            case 4 -> "网络驱动器";
            case 5 -> "光驱";
            case 6 -> "RAM 磁盘";
            default -> "";
        };
        // 只为本地/可移动磁盘读取卷标；网络驱动器若未连接，查询卷标会被系统网络超时阻塞数秒
        if (type == 2 || type == 3) {
            try {
                String label = Files.getFileStore(root).name();
                if (label != null && !label.isBlank()) {
                    String trimmed = label.trim();
                    String raw = root.toString();
                    if (!trimmed.equalsIgnoreCase(raw) && !trimmed.equalsIgnoreCase(raw.replace("\\", ""))
                            && !trimmed.equalsIgnoreCase("本地磁盘") && !trimmed.equalsIgnoreCase("Local Disk")) {
                        return trimmed;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return fallback;
    }

    private Label sidebarSection(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("sidebar-section");
        return l;
    }

    private Button sidebarButton(String text, String icon, String iconClass) {
        Button b = new Button(text, Icons.of(icon, 16, iconClass));
        b.getStyleClass().add("sidebar-item");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAlignment(Pos.CENTER_LEFT);
        b.setFocusTraversable(false);
        return b;
    }

    private void addShortcut(VBox content, String text, String icon, Path dir) {
        if (!Files.isDirectory(dir)) return;
        Path abs = dir.toAbsolutePath().normalize();
        Button b = sidebarButton(text, icon, "icon-muted");
        b.setTooltip(new Tooltip(abs.toString()));
        b.setOnAction(e -> navigateFs(abs, true));
        sidebarButtons.put(abs, b);
        content.getChildren().add(b);
    }

    private Node buildCenter() {
        breadcrumbBar.getStyleClass().add("breadcrumb-bar");
        breadcrumbBar.setAlignment(Pos.CENTER_LEFT);
        breadcrumbBar.setPadding(new Insets(8, 12, 8, 12));
        breadcrumbBar.setSpacing(2);
        breadcrumbBar.setVisible(false);
        breadcrumbBar.setManaged(false);

        setupTable();
        fileView = new VBox(breadcrumbBar, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        guidePage = buildGuidePage();
        StackPane card = new StackPane(fileView, guidePage);
        card.getStyleClass().add("content-card");
        StackPane wrap = new StackPane(card);
        wrap.getStyleClass().add("center-wrap");
        updateGuideVisibility();
        return wrap;
    }

    private ScrollPane buildGuidePage() {
        StackPane heroIcon = new StackPane(Icons.of("archive", 36, "icon-accent-strong"));
        heroIcon.getStyleClass().add("guide-hero-icon");
        heroIcon.setMinSize(72, 72);
        heroIcon.setPrefSize(72, 72);
        heroIcon.setMaxSize(72, 72);
        Label heroTitle = new Label("欢迎使用 ZLLCY ZIP");
        heroTitle.getStyleClass().add("guide-title");
        Label heroSubtitle = new Label("一款简洁易用的桌面压缩 / 解压工具。打开压缩包或选择文件夹，开始管理你的文件。");
        heroSubtitle.getStyleClass().add("guide-subtitle");
        heroSubtitle.setWrapText(true);
        heroSubtitle.setMaxWidth(Double.MAX_VALUE);
        VBox heroText = new VBox(5, heroTitle, heroSubtitle);
        HBox.setHgrow(heroText, Priority.ALWAYS);
        HBox hero = new HBox(18, heroIcon, heroText);
        hero.setAlignment(Pos.CENTER_LEFT);

        Button openArchive = guideAction("打开压缩包", "archive", true, this::chooseAndOpenArchive);
        Button openFolder = guideAction("打开文件夹", "folder_open", false, this::chooseAndOpenFolder);
        Button passwords = guideAction("密码管理", "key", false, () -> PasswordManagerDialog.show(stage, passwordStore));
        Button assoc = guideAction("文件关联", "settings", false, () -> FileAssociationDialog.show(stage));
        HBox actions = new HBox(10, openArchive, openFolder, passwords, assoc);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label section = new Label("快速上手");
        section.getStyleClass().add("guide-section-title");

        HBox row1 = new HBox(14,
                guideCard("archive", "icon-archive", "打开与浏览",
                        "点击“打开压缩包”，或将压缩包拖入窗口，即可浏览其中内容并解压。"),
                guideCard("unarchive", "icon-accent", "解压文件",
                        "选中压缩包后，可使用“解压到…”、“解压到当前文件夹”或“智能解压”。"));
        HBox row2 = new HBox(14,
                guideCard("compress", "icon-accent", "创建压缩包",
                        "在文件夹中选中文件或文件夹，点击“新建压缩包”，选择格式、压缩级别与加密选项。"),
                guideCard("key", "icon-warning", "密码与快捷操作",
                        "加密压缩包会优先尝试常用密码库；可在设置中配置文件关联与默认冲突处理方式。"));
        for (HBox row : List.of(row1, row2)) {
            row.setFillHeight(true);
            for (Node child : row.getChildren()) {
                if (child instanceof Region region) {
                    region.setMaxWidth(Double.MAX_VALUE);
                    region.setMaxHeight(Double.MAX_VALUE);
                    HBox.setHgrow(region, Priority.ALWAYS);
                }
            }
        }

        Label tipText = new Label("将文件或压缩包直接拖到窗口中：压缩包会直接打开，其他文件可快速创建压缩包。");
        tipText.getStyleClass().add("guide-tip-text");
        tipText.setWrapText(true);
        tipText.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(tipText, Priority.ALWAYS);
        HBox tip = new HBox(10, Icons.of("info", 17, "icon-accent"), tipText);
        tip.getStyleClass().add("guide-tip");
        tip.setAlignment(Pos.CENTER_LEFT);

        Label footer = new Label("从左侧选择文件夹或磁盘，或在地址栏输入路径后按回车。");
        footer.getStyleClass().add("guide-footer");

        VBox content = new VBox(20, hero, actions, section, row1, row2, tip, footer);
        content.getStyleClass().add("guide-content");
        content.setPadding(new Insets(34, 38, 30, 38));
        content.setMaxWidth(900);

        StackPane holder = new StackPane(content);
        holder.setAlignment(Pos.TOP_CENTER);
        holder.getStyleClass().add("guide-holder");
        ScrollPane scroll = new ScrollPane(holder);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("guide-scroll");
        scroll.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        return scroll;
    }

    private Button guideAction(String text, String icon, boolean primary, Runnable action) {
        Button b = new Button(text, Icons.of(icon, 16, primary ? "icon-accent-strong" : "icon-accent"));
        b.getStyleClass().add(primary ? "guide-action-primary" : "guide-action");
        b.setFocusTraversable(false);
        b.setOnAction(e -> action.run());
        return b;
    }

    private VBox guideCard(String icon, String iconClass, String title, String desc) {
        StackPane iconWrap = new StackPane(Icons.of(icon, 19, iconClass));
        iconWrap.getStyleClass().add("guide-card-icon");
        iconWrap.setMinSize(38, 38);
        iconWrap.setPrefSize(38, 38);
        iconWrap.setMaxSize(38, 38);
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("guide-card-title");
        Label descLabel = new Label(desc);
        descLabel.getStyleClass().add("guide-card-desc");
        descLabel.setWrapText(true);
        descLabel.setMaxWidth(Double.MAX_VALUE);
        VBox card = new VBox(8, iconWrap, titleLabel, descLabel);
        card.getStyleClass().add("guide-card");
        return card;
    }

    private void setupTable() {
        table.setItems(displayed);
        table.getStyleClass().add("file-table");
        table.setFixedCellSize(40);
        table.setEditable(false);
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);

        TableColumn<FileItem, FileItem> nameCol = new TableColumn<>("名称");
        nameCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(cd.getValue()));
        nameCol.setComparator((a, b) -> {
            if (a == null || b == null) return a == b ? 0 : a == null ? -1 : 1;
            if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
            return String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());
        });
        nameCol.setPrefWidth(380);
        nameCol.setMinWidth(180);
        nameCol.setSortable(false);
        nameCol.setCellFactory(col -> new TableCell<>() {
            private final HBox box = new HBox(8);
            private final Label label = new Label();

            {
                box.setAlignment(Pos.CENTER_LEFT);
                label.getStyleClass().add("name-label");
                box.getChildren().add(label);
                HBox.setHgrow(label, Priority.ALWAYS);
            }

            @Override
            protected void updateItem(FileItem item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setGraphic(null);
                    setText(null);
                    return;
                }
                label.setText(item.name());
                label.setTooltip(new Tooltip(item.name()));
                box.getChildren().setAll(item.iconNode(), label);
                HBox.setHgrow(label, Priority.ALWAYS);
                setGraphic(box);
                setText(null);
            }
        });

        TableColumn<FileItem, Long> sizeCol = new TableColumn<>("大小");
        sizeCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(
                cd.getValue().isDirectory() ? null : cd.getValue().size()));
        sizeCol.setComparator(Comparator.nullsLast(Long::compare));
        sizeCol.setPrefWidth(100);
        sizeCol.setMinWidth(80);
        sizeCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        sizeCol.setCellFactory(col -> new TableCell<>() {
            {
                setAlignment(Pos.CENTER_RIGHT);
            }

            @Override
            protected void updateItem(Long item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null || item < 0 || getTableRow() == null || getTableRow().getItem() == null
                        || getTableRow().getItem().isDirectory() ? "" : PathUtil.formatSize(item));
            }
        });

        packedCol = new TableColumn<>("压缩后大小");
        packedCol.setCellValueFactory(cd -> {
            FileItem it = cd.getValue();
            if (it.isDirectory() || it.packedSize() < 0) return new ReadOnlyObjectWrapper<>(null);
            return new ReadOnlyObjectWrapper<>(it.packedSize());
        });
        packedCol.setComparator(Comparator.nullsLast(Long::compare));
        packedCol.setPrefWidth(110);
        packedCol.setMinWidth(90);
        packedCol.setStyle("-fx-alignment: CENTER-RIGHT;");
        packedCol.setCellFactory(col -> new TableCell<>() {
            {
                setAlignment(Pos.CENTER_RIGHT);
            }

            @Override
            protected void updateItem(Long item, boolean empty) {
                super.updateItem(item, empty);
                FileItem row = getTableRow() == null ? null : getTableRow().getItem();
                setText(empty || item == null || item < 0 || row == null || row.isDirectory() ? "" : PathUtil.formatSize(item));
            }
        });

        TableColumn<FileItem, Long> modifiedCol = new TableColumn<>("修改日期");
        modifiedCol.setCellValueFactory(cd -> new ReadOnlyObjectWrapper<>(
                cd.getValue().modified() > 0 ? cd.getValue().modified() : null));
        modifiedCol.setComparator(Comparator.nullsLast(Long::compare));
        modifiedCol.setPrefWidth(150);
        modifiedCol.setMinWidth(120);
        modifiedCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(Long item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : formatDate(item));
            }
        });

        TableColumn<FileItem, String> typeCol = new TableColumn<>("类型");
        typeCol.setCellValueFactory(cd -> new ReadOnlyStringWrapper(cd.getValue().kind()));
        typeCol.setPrefWidth(160);
        typeCol.setMinWidth(100);
        typeCol.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty ? null : item);
                boolean archive = !empty && getTableRow() != null && getTableRow().getItem() != null
                        && getTableRow().getItem().isArchive();
                getStyleClass().remove("archive-kind");
                if (archive) getStyleClass().add("archive-kind");
            }
        });

        table.getColumns().addAll(List.of(nameCol, sizeCol, packedCol, modifiedCol, typeCol));

        table.setRowFactory(tv -> {
            TableRow<FileItem> row = new TableRow<>();
            row.setOnMousePressed(e -> {
                // 右键点击未选中的行时先选中它，右键菜单才能获得正确的选中项
                if (e.getButton() == MouseButton.SECONDARY && !row.isEmpty() && !row.isSelected()) {
                    table.getSelectionModel().clearSelection();
                    table.getSelectionModel().select(row.getIndex());
                }
            });
            row.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !row.isEmpty()) {
                    activate(row.getItem());
                }
            });
            return row;
        });

        // 必须在菜单弹出前重建菜单项（空菜单不会触发 onShowing，也不会显示）
        table.addEventFilter(javafx.scene.input.ContextMenuEvent.CONTEXT_MENU_REQUESTED,
                e -> rebuildContextMenu());
        table.setContextMenu(contextMenu);

        table.getSelectionModel().getSelectedItems().addListener((ListChangeListener<FileItem>) c -> {
            updateActions();
            updateStatus();
        });
    }

    private HBox buildStatusBar() {
        statusLeft.getStyleClass().add("status-text");
        statusRight.getStyleClass().add("status-text-muted");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(12, statusLeft, spacer, statusRight);
        bar.getStyleClass().add("status-bar");
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(5, 14, 5, 14));
        return bar;
    }

    // ================================================================ 初始化

    private void initLocation() {
        showGuide();
    }

    private void showGuide() {
        guideVisible = true;
        mode = Mode.FS;
        currentDir = null;
        archivePath = null;
        listing = null;
        archiveTree = null;
        if (archivePassword != null) {
            PasswordFlow.clear(archivePassword);
            archivePassword = null;
        }
        innerPath = "";
        currentUnfiltered = List.of();
        displayed.clear();
        resetSearchQuietly();
        backStack.clear();
        forwardStack.clear();
        updateAllUi();
        if (guidePage != null) guidePage.setVvalue(0);
    }

    private void updateGuideVisibility() {
        if (guidePage != null) {
            guidePage.setVisible(guideVisible);
            guidePage.setManaged(guideVisible);
        }
        if (fileView != null) {
            fileView.setVisible(!guideVisible);
            fileView.setManaged(!guideVisible);
        }
    }

    /** 应用启动时由 ZipApplication 调用，处理命令行传入的路径。 */
    public void openInitialPath(Path path) {
        if (path == null) return;
        try {
            Path abs = path.toAbsolutePath().normalize();
            if (Files.isDirectory(abs)) {
                navigateFs(abs, true);
            } else if (Files.isRegularFile(abs)) {
                if (ArchiveService.isArchiveFile(abs)) {
                    openArchiveAsync(abs, "", true, true);
                } else {
                    navigateFs(abs.getParent(), true);
                    selectByName(abs.getFileName() == null ? "" : abs.getFileName().toString());
                }
            } else {
                toast("路径不存在：" + abs);
            }
        } catch (RuntimeException e) {
            toast("无法打开路径：" + path);
        }
    }

    /** 处理资源管理器右键菜单传入的快捷操作。 */
    public void handleShellAction(String action, Path path) {
        if (path == null) {
            reportShellError("缺少文件路径");
            return;
        }
        handleShellAction(action, List.of(path));
    }

    public void handleShellAction(String action, List<Path> paths) {
        if (action == null || paths == null || paths.isEmpty()) {
            reportShellError("缺少文件路径");
            return;
        }
        try {
            if (action.startsWith("--compress-")) {
                List<Path> sources = new ArrayList<>();
                for (Path p : paths) {
                    if (p == null) continue;
                    Path abs = p.toAbsolutePath().normalize();
                    if (Files.exists(abs)) sources.add(abs);
                }
                if (sources.isEmpty()) {
                    reportShellError("路径不存在：" + paths.get(0));
                    return;
                }
                switch (action) {
                    case "--compress-zip" -> quickCompress(sources, ArchiveFormat.ZIP);
                    case "--compress-7z" -> quickCompress(sources, ArchiveFormat.SEVEN_Z);
                    case "--compress-dialog" -> openCompressDialog(sources);
                    default -> openInitialPath(sources.get(0));
                }
                return;
            }
            Path path = paths.get(0);
            if (path == null) return;
            Path abs = path.toAbsolutePath().normalize();
            if (!Files.isRegularFile(abs)) {
                reportShellError("路径不存在：" + abs);
                return;
            }
            switch (action) {
                case "--extract-files" -> extractDialogForPath(abs);
                case "--extract-here" -> quickExtractArchive(abs, parentOf(abs), true);
                case "--extract-sub" -> quickExtractArchive(abs, parentOf(abs).resolve(safeBaseName(abs)), true);
                case "--extract-to" -> chooseExtractTo(abs);
                case "--extract-smart" -> smartExtractArchive(abs);
                default -> openInitialPath(abs);
            }
        } catch (RuntimeException e) {
            reportShellError("无法执行操作：" + paths.get(0));
        }
    }

    /** 右键快捷压缩：直接按指定格式压缩到源文件所在目录。 */
    private void quickCompress(List<Path> sources, ArchiveFormat format) {
        Path out = ArchiveService.defaultOutputPath(sources, format);
        if (out == null) {
            reportShellError("没有可压缩的项目");
            return;
        }
        submitCompress(sources, out, format, new CompressionOptions());
    }

    private void reportShellError(String message) {
        if (shellMode) {
            javafx.application.Platform.runLater(() ->
                    FxUtil.showError(null, "无法执行操作", message));
        } else {
            toast(message);
        }
    }

    private static Path parentOf(Path archive) {
        Path parent = archive.getParent();
        return parent == null ? Path.of(".").toAbsolutePath() : parent;
    }

    private void extractDialogForPath(Path archive) {
        Path abs = archive.toAbsolutePath().normalize();
        String name = abs.getFileName() == null ? abs.toString() : abs.getFileName().toString();
        char[] session = sessionPasswords.get(pathKey(abs));
        tasks.submit("读取 " + name, ctx ->
                PasswordFlow.openArchive(stage, abs, session, settings, passwordStore, this::toast), oa -> {
            if (oa == null) return;
            char[] hint = oa.password() != null ? oa.password() : sessionPasswords.get(pathKey(abs));
            openExtractDialogForListing(oa.listing(), hint);
        }, true);
    }

    private void chooseExtractTo(Path archive) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("解压到");
        Path base = parentOf(archive);
        if (Files.isDirectory(base)) chooser.setInitialDirectory(base.toFile());
        File chosen = chooser.showDialog(stage.isShowing() ? stage : null);
        if (chosen == null) return;
        quickExtractArchive(archive, chosen.toPath(), true);
    }

    /** 主界面“智能解压”：按选中压缩包内容自动决定解压到当前文件夹或同名文件夹。 */
    private void smartExtractSelection() {
        if (mode == Mode.ARCHIVE) {
            if (archivePath == null || listing == null) return;
            char[] hint = archivePassword != null ? archivePassword : sessionPasswords.get(pathKey(archivePath));
            submitExtractJob(listing, smartDestination(archivePath, listing), settings.getOverwriteMode(), hint, true, true, null);
            return;
        }
        List<FileItem> sel = selectedItems();
        List<FileItem> archives = sel.stream().filter(i -> !i.isDirectory() && i.isArchive()).toList();
        if (archives.isEmpty()) {
            toast("请先选择要解压的压缩包");
            return;
        }
        for (FileItem item : archives) {
            smartExtractArchive(Path.of(item.path()).toAbsolutePath().normalize());
        }
    }

    private void smartExtractArchive(Path archive) {
        Path abs = archive.toAbsolutePath().normalize();
        String name = abs.getFileName() == null ? abs.toString() : abs.getFileName().toString();
        char[] session = sessionPasswords.get(pathKey(abs));
        tasks.submit("打开 " + name, ctx ->
                PasswordFlow.openArchive(stage, abs, session, settings, passwordStore, this::toast), oa -> {
            if (oa == null) return;
            ArchiveListing l = oa.listing();
            char[] hint = oa.password() != null ? oa.password() : sessionPasswords.get(pathKey(abs));
            submitExtractJob(l, smartDestination(abs, l), settings.getOverwriteMode(), hint, true, true, null);
        }, true);
    }

    /** 智能解压目标：单文件压缩格式或单顶层文件夹解压到当前文件夹，否则解压到同名文件夹。 */
    private static Path smartDestination(Path archive, ArchiveListing listing) {
        Path parent = parentOf(archive);
        if (listing.format() != null && listing.format().isSingleFileOnly()) return parent;
        if (singleRootFolder(listing)) return parent;
        return parent.resolve(safeBaseName(archive));
    }

    private static boolean singleRootFolder(ArchiveListing listing) {
        String root = null;
        boolean any = false;
        for (ArchiveEntry e : listing.entries()) {
            String p = e.path();
            if (p == null || p.isEmpty()) continue;
            int slash = p.indexOf('/');
            if (slash < 0 && !e.directory()) return false;
            String top = slash < 0 ? p : p.substring(0, slash);
            if (root == null) root = top;
            else if (!root.equals(top)) return false;
            any = true;
        }
        return any && root != null;
    }

    // ================================================================ 导航

    private static String normalizeInner(String s) {
        if (s == null) return "";
        String r = s.replace('\\', '/');
        while (r.startsWith("/")) r = r.substring(1);
        while (r.endsWith("/")) r = r.substring(0, r.length() - 1);
        StringBuilder sb = new StringBuilder();
        for (String part : r.split("/")) {
            if (part.isEmpty() || part.equals(".")) continue;
            if (sb.length() > 0) sb.append('/');
            sb.append(part);
        }
        return sb.toString();
    }

    private static String parentInner(String inner) {
        int idx = inner.lastIndexOf('/');
        return idx < 0 ? "" : inner.substring(0, idx);
    }

    private static String pathKey(Path p) {
        String s = p.toAbsolutePath().normalize().toString();
        return PathUtil.isWindows() ? s.toLowerCase(Locale.ROOT) : s;
    }

    private Location currentLocation() {
        if (guideVisible) return null;
        if (mode == Mode.FS) return new Location(Mode.FS, currentDir, null, "");
        return new Location(Mode.ARCHIVE, null, archivePath, innerPath);
    }

    private void navigateFs(Path dir, boolean addHistory) {
        Path abs = dir.toAbsolutePath().normalize();
        if (!Files.isDirectory(abs)) {
            toast("路径不存在或不是文件夹：" + abs);
            return;
        }
        if (addHistory && !guideVisible) {
            Location cur = currentLocation();
            Location target = new Location(Mode.FS, abs, null, "");
            if (cur != null && !cur.equals(target)) {
                backStack.push(cur);
                forwardStack.clear();
            }
        }
        guideVisible = false;
        mode = Mode.FS;
        currentDir = abs;
        archivePath = null;
        listing = null;
        archiveTree = null;
        archivePassword = null;
        innerPath = "";
        settings.setLastDirectory(abs.toString());
        resetSearchQuietly();
        loadFsItems();
        updateAllUi();
    }

    private void resetSearchQuietly() {
        if (!searchField.getText().isEmpty()) searchField.clear();
    }

    private void loadFsItems() {
        List<FileItem> items = new ArrayList<>();
        if (currentDir != null) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(currentDir)) {
                for (Path p : ds) {
                    try {
                        BasicFileAttributes attr = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                        Path fn = p.getFileName();
                        String name = fn == null ? p.toString() : fn.toString();
                        boolean hidden = name.startsWith(".") || Files.isHidden(p);
                        if (hidden && !settings.isShowHiddenFiles()) continue;
                        boolean isDir = attr.isDirectory() || (attr.isSymbolicLink() && Files.isDirectory(p));
                        long modified = attr.lastModifiedTime().toMillis();
                        if (isDir) {
                            items.add(FileItem.dir(name, p.toAbsolutePath().normalize().toString(), modified, false));
                        } else {
                            ArchiveFormat fmt = ArchiveFormat.fromName(name);
                            String kind = FileItem.kindForFileName(name, fmt);
                            items.add(new FileItem(name, p.toAbsolutePath().normalize().toString(), false, attr.size(), -1,
                                    modified, kind, fmt != null, false, fmt, false));
                        }
                    } catch (IOException ignored) {
                    }
                }
            } catch (AccessDeniedException e) {
                toast("没有权限访问文件夹：" + currentDir);
            } catch (IOException e) {
                toast("无法读取文件夹：" + currentDir + "（" + e.getMessage() + "）");
            }
        }
        items.sort(FS_ITEM_ORDER);
        currentUnfiltered = items;
        applyFilter();
    }

    private static final Comparator<FileItem> FS_ITEM_ORDER = (a, b) -> {
        if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
        return String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());
    };

    private void refreshFsView() {
        if (mode != Mode.FS) return;
        String selectedName = table.getSelectionModel().getSelectedItem() == null ? null
                : table.getSelectionModel().getSelectedItem().name();
        loadFsItems();
        if (selectedName != null) selectByName(selectedName);
        updateStatus();
        updateActions();
        updateSidebarActive();
    }

    private void refreshCurrent() {
        if (guideVisible) return;
        if (mode == Mode.FS) {
            refreshFsView();
            toast("已刷新");
        } else if (archivePath != null) {
            openArchiveAsync(archivePath, innerPath, false, true);
        }
    }

    private void openArchiveAsync(Path archive, String inner, boolean addHistory, boolean quiet) {
        Path abs = archive.toAbsolutePath().normalize();
        char[] session = sessionPasswords.get(pathKey(abs));
        String title = "打开 " + (abs.getFileName() == null ? abs.toString() : abs.getFileName().toString());
        tasks.submit(title, ctx -> PasswordFlow.openArchive(stage, abs, session, settings, passwordStore, this::toast),
                oa -> {
                    if (oa != null) applyArchiveOpen(oa, inner, addHistory);
                }, true);
    }

    private void applyArchiveOpen(PasswordFlow.OpenedArchive oa, String innerTarget, boolean addHistory) {
        ArchiveListing newListing = oa.listing();
        Path arch = newListing.archive();
        String normalizedInner = normalizeInner(innerTarget);
        if (addHistory && !guideVisible) {
            Location cur = currentLocation();
            Location target = new Location(Mode.ARCHIVE, null, arch, normalizedInner);
            if (cur != null && !cur.equals(target)) {
                backStack.push(cur);
                forwardStack.clear();
            }
        }
        guideVisible = false;
        mode = Mode.ARCHIVE;
        currentDir = null;
        archivePath = arch;
        listing = newListing;
        archivePassword = oa.password();
        archiveTree = ArchiveTree.build(newListing);
        if (archivePassword != null) sessionPasswords.put(pathKey(arch), archivePassword);
        innerPath = normalizedInner;
        if (!archiveTree.hasDirectory(innerPath)) innerPath = "";
        resetSearchQuietly();
        refreshArchiveView();
        updateAllUi();
    }

    private void refreshArchiveView() {
        if (archiveTree == null) {
            currentUnfiltered = List.of();
        } else {
            currentUnfiltered = archiveTree.children(innerPath);
        }
        applyFilter();
        buildBreadcrumbs();
    }

    private void navigateInner(String inner, boolean addHistory) {
        if (mode != Mode.ARCHIVE || archiveTree == null) return;
        String norm = normalizeInner(inner);
        if (!archiveTree.hasDirectory(norm)) return;
        if (addHistory) {
            Location cur = currentLocation();
            Location target = new Location(Mode.ARCHIVE, null, archivePath, norm);
            if (cur != null && !cur.equals(target)) {
                backStack.push(cur);
                forwardStack.clear();
            }
        }
        innerPath = norm;
        resetSearchQuietly();
        refreshArchiveView();
        updateAllUi();
    }

    private void goBack() {
        if (backStack.isEmpty()) return;
        Location cur = currentLocation();
        Location target = backStack.pop();
        forwardStack.push(cur);
        applyLocation(target);
    }

    private void goForward() {
        if (forwardStack.isEmpty()) return;
        Location cur = currentLocation();
        Location target = forwardStack.pop();
        backStack.push(cur);
        applyLocation(target);
    }

    private void applyLocation(Location loc) {
        if (loc.mode == Mode.FS) {
            navigateFs(loc.fsDir, false);
        } else if (mode == Mode.ARCHIVE && loc.archive != null && loc.archive.equals(archivePath) && archiveTree != null) {
            String norm = normalizeInner(loc.innerPath);
            if (!archiveTree.hasDirectory(norm)) norm = "";
            innerPath = norm;
            resetSearchQuietly();
            refreshArchiveView();
            updateAllUi();
        } else if (loc.archive != null) {
            openArchiveAsync(loc.archive, loc.innerPath, false, true);
        }
    }

    private void goUp() {
        if (guideVisible) return;
        if (mode == Mode.FS) {
            Path parent = currentDir == null ? null : currentDir.getParent();
            if (parent != null) navigateFs(parent, true);
            else toast("已到达根目录");
        } else {
            if (!innerPath.isEmpty()) {
                navigateInner(parentInner(innerPath), true);
            } else if (archivePath != null && archivePath.getParent() != null) {
                navigateFs(archivePath.getParent(), true);
            } else {
                toast("已到达根目录");
            }
        }
    }

    private void onAddressEnter() {
        String text = addressField.getText() == null ? "" : addressField.getText().trim();
        if (text.isEmpty()) return;
        if (mode == Mode.ARCHIVE && archivePath != null) {
            String arch = archivePath.toString();
            String normText = text.replace('/', File.separatorChar);
            if (normText.equals(arch) || normText.startsWith(arch + File.separator)) {
                String rest = normText.length() > arch.length() ? normText.substring(arch.length() + 1) : "";
                String inner = normalizeInner(rest);
                if (archiveTree != null && archiveTree.hasDirectory(inner)) {
                    navigateInner(inner, true);
                } else {
                    toast("压缩包内不存在该路径");
                }
                return;
            }
        }
        try {
            Path p = Path.of(text);
            if (Files.isDirectory(p)) {
                navigateFs(p, true);
            } else if (Files.isRegularFile(p)) {
                if (ArchiveService.isArchiveFile(p)) {
                    openArchiveAsync(p, "", true, true);
                } else {
                    navigateFs(p.getParent(), true);
                    selectByName(p.getFileName() == null ? "" : p.getFileName().toString());
                }
            } else {
                toast("路径不存在：" + text);
            }
        } catch (InvalidPathException e) {
            toast("路径格式无效：" + text);
        }
    }

    private void applyFilter() {
        String q = searchField.getText() == null ? "" : searchField.getText().trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) {
            displayed.setAll(currentUnfiltered);
        } else {
            List<FileItem> filtered = new ArrayList<>();
            for (FileItem it : currentUnfiltered) {
                if (it.name().toLowerCase(Locale.ROOT).contains(q)) filtered.add(it);
            }
            displayed.setAll(filtered);
        }
        updateStatus();
        updateActions();
    }

    private void selectByName(String name) {
        for (FileItem it : table.getItems()) {
            if (it.name().equals(name)) {
                table.getSelectionModel().clearSelection();
                table.getSelectionModel().select(it);
                table.scrollTo(it);
                return;
            }
        }
    }

    private List<FileItem> selectedItems() {
        return new ArrayList<>(table.getSelectionModel().getSelectedItems());
    }

    private List<Path> selectedPaths() {
        List<Path> paths = new ArrayList<>();
        for (FileItem it : selectedItems()) {
            if (!it.isSynthetic()) {
                try {
                    paths.add(Path.of(it.path()));
                } catch (InvalidPathException ignored) {
                }
            }
        }
        return paths;
    }

    // ================================================================ 视图更新

    private void updateAllUi() {
        updateGuideVisibility();
        updateAddress();
        updateNavButtons();
        updateActions();
        updateStatus();
        updateSidebarActive();
        updatePlaceholder();
        if (searchField != null) searchField.setDisable(guideVisible);
        if (packedCol != null) packedCol.setVisible(mode == Mode.ARCHIVE);
    }

    private void updateAddress() {
        if (guideVisible) {
            addressField.clear();
        } else if (mode == Mode.FS) {
            addressField.setText(currentDir == null ? "" : currentDir.toString());
        } else if (archivePath != null) {
            String text = archivePath.toString();
            if (!innerPath.isEmpty()) {
                text += File.separator + innerPath.replace('/', File.separatorChar);
            }
            addressField.setText(text);
        }
    }

    private void updateNavButtons() {
        if (backBtn == null) return;
        if (guideVisible) {
            backBtn.setDisable(true);
            forwardBtn.setDisable(true);
            upBtn.setDisable(true);
            return;
        }
        backBtn.setDisable(backStack.isEmpty());
        forwardBtn.setDisable(forwardStack.isEmpty());
        boolean atRoot;
        if (mode == Mode.FS) {
            atRoot = currentDir == null || currentDir.getParent() == null;
        } else {
            atRoot = innerPath.isEmpty() && (archivePath == null || archivePath.getParent() == null);
        }
        upBtn.setDisable(atRoot);
    }

    private void updateActions() {
        if (compressBtn == null) return;
        if (guideVisible) {
            compressBtn.setDisable(true);
            extractToBtn.setDisable(true);
            extractHereBtn.setDisable(true);
            extractSmartBtn.setDisable(true);
            testBtn.setDisable(true);
            newFolderBtn.setDisable(true);
            deleteBtn.setDisable(true);
            if (refreshBtn != null) refreshBtn.setDisable(true);
            return;
        }
        if (refreshBtn != null) refreshBtn.setDisable(false);
        List<FileItem> sel = selectedItems();
        boolean fs = mode == Mode.FS;
        boolean single = sel.size() == 1;
        boolean anyArchive = fs && sel.stream().anyMatch(i -> !i.isDirectory() && i.isArchive());
        compressBtn.setDisable(!fs || sel.isEmpty());
        if (fs) {
            extractToBtn.setDisable(!single || sel.get(0).isDirectory() || !sel.get(0).isArchive());
            extractHereBtn.setDisable(!anyArchive);
            extractSmartBtn.setDisable(!anyArchive);
            testBtn.setDisable(!anyArchive);
        } else {
            extractToBtn.setDisable(false);
            extractHereBtn.setDisable(false);
            extractSmartBtn.setDisable(false);
            testBtn.setDisable(false);
        }
        newFolderBtn.setDisable(!fs);
        deleteBtn.setDisable(!fs || sel.isEmpty());
    }

    private void updatePlaceholder() {
        Label ph = new Label(mode == Mode.FS ? "此文件夹为空" : "这里没有内容");
        ph.getStyleClass().add("placeholder-label");
        table.setPlaceholder(ph);
    }

    private void updateSidebarActive() {
        for (Map.Entry<Path, Button> en : sidebarButtons.entrySet()) {
            Button b = en.getValue();
            boolean active = mode == Mode.FS && currentDir != null && currentDir.equals(en.getKey());
            b.getStyleClass().remove("active");
            if (active) b.getStyleClass().add("active");
        }
    }

    private void updateStatus() {
        if (statusLeft == null) return;
        if (guideVisible) {
            statusLeft.setText("欢迎使用 ZLLCY ZIP");
            statusRight.setText("从左侧选择文件夹，或拖入压缩包开始");
            return;
        }
        int shown = displayed.size();
        int total = currentUnfiltered.size();
        List<FileItem> sel = selectedItems();
        long selBytes = 0;
        for (FileItem it : sel) {
            if (!it.isDirectory() && it.size() > 0) selBytes += it.size();
        }
        StringBuilder sb = new StringBuilder();
        if (shown != total) {
            sb.append("筛选出 ").append(shown).append(" / ").append(total).append(" 项");
        } else {
            sb.append(total).append(" 个项目");
        }
        if (!sel.isEmpty()) {
            sb.append("　·　已选择 ").append(sel.size()).append(" 项");
            if (selBytes > 0) sb.append("（").append(PathUtil.formatSize(selBytes)).append("）");
        }
        statusLeft.setText(sb.toString());

        if (mode == Mode.FS) {
            String right = "本地文件夹";
            if (currentDir != null) {
                try {
                    long free = Files.getFileStore(currentDir).getUsableSpace();
                    right += "　·　可用空间 " + PathUtil.formatSize(free);
                } catch (IOException ignored) {
                }
            }
            statusRight.setText(right);
        } else if (listing != null) {
            StringBuilder rsb = new StringBuilder();
            rsb.append(listing.format().label()).append(" 压缩包");
            if (listing.archiveSize() >= 0) rsb.append("　·　").append(PathUtil.formatSize(listing.archiveSize()));
            rsb.append("　·　解压后 ").append(PathUtil.formatSize(listing.totalUncompressedSize()));
            if (listing.hasEncryptedEntries() || listing.openedWithPassword()) rsb.append("　·　已加密");
            statusRight.setText(rsb.toString());
        }
    }

    private void buildBreadcrumbs() {
        breadcrumbBar.getChildren().clear();
        if (mode != Mode.ARCHIVE || archivePath == null) {
            breadcrumbBar.setVisible(false);
            breadcrumbBar.setManaged(false);
            return;
        }
        breadcrumbBar.setVisible(true);
        breadcrumbBar.setManaged(true);
        String rootName = archivePath.getFileName() == null ? archivePath.toString() : archivePath.getFileName().toString();
        Button rootBtn = crumbButton(rootName, "archive");
        rootBtn.setOnAction(e -> navigateInner("", true));
        breadcrumbBar.getChildren().add(rootBtn);
        String acc = "";
        if (!innerPath.isEmpty()) {
            for (String part : innerPath.split("/")) {
                if (part.isEmpty()) continue;
                acc = acc.isEmpty() ? part : acc + "/" + part;
                final String target = acc;
                Label sep = new Label();
                sep.setGraphic(Icons.of("chevron_right", 14, "icon-muted"));
                sep.getStyleClass().add("crumb-sep");
                Button b = crumbButton(part, null);
                b.setOnAction(e -> navigateInner(target, true));
                breadcrumbBar.getChildren().addAll(sep, b);
            }
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        breadcrumbBar.getChildren().add(spacer);
        if (listing != null && (listing.hasEncryptedEntries() || listing.openedWithPassword())) {
            Label enc = new Label("已加密");
            enc.setGraphic(Icons.of("lock", 12, "icon-lock"));
            enc.getStyleClass().add("badge-encrypted");
            breadcrumbBar.getChildren().add(enc);
        }
        Button backToFs = crumbButton("返回文件夹", "folder_open");
        backToFs.setOnAction(e -> {
            if (archivePath != null && archivePath.getParent() != null) navigateFs(archivePath.getParent(), true);
        });
        breadcrumbBar.getChildren().addAll(new Region(), backToFs);
    }

    private Button crumbButton(String text, String icon) {
        Button b = new Button(text);
        if (icon != null) b.setGraphic(Icons.of(icon, 14, "icon-archive"));
        b.getStyleClass().add("crumb-button");
        b.setFocusTraversable(false);
        return b;
    }

    // ================================================================ 激活/打开

    private void activate(FileItem item) {
        if (item == null) return;
        if (mode == Mode.FS) {
            try {
                Path p = Path.of(item.path());
                if (item.isDirectory()) {
                    navigateFs(p, true);
                } else if (item.isArchive() || ArchiveService.isArchiveFile(p)) {
                    openArchiveAsync(p, "", true, true);
                } else {
                    openWithDesktop(p);
                }
            } catch (InvalidPathException e) {
                toast("路径无效：" + item.path());
            }
        } else {
            if (item.isDirectory()) {
                navigateInner(item.path(), true);
            } else {
                toast("「" + item.name() + "」在压缩包内，请先解压后再打开");
            }
        }
    }

    private void openWithDesktop(Path p) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(p.toFile());
            } else {
                toast("当前系统不支持直接打开文件");
            }
        } catch (Exception e) {
            FxUtil.showError(stage, "无法打开文件", "无法用系统默认程序打开：\n" + p + "\n\n" + e.getMessage());
        }
    }

    private void openFolder(Path dir) {
        try {
            if (Files.isDirectory(dir) && Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
                Desktop.getDesktop().open(dir.toFile());
            }
        } catch (Exception e) {
            toast("无法打开文件夹：" + dir);
        }
    }

    private Path initialDialogDirectory() {
        if (mode == Mode.FS && currentDir != null && Files.isDirectory(currentDir)) return currentDir;
        if (mode == Mode.ARCHIVE && archivePath != null && archivePath.getParent() != null
                && Files.isDirectory(archivePath.getParent())) return archivePath.getParent();
        String last = settings.getLastDirectory();
        if (last != null && !last.isBlank()) {
            try {
                Path p = Path.of(last);
                if (Files.isDirectory(p)) return p;
            } catch (InvalidPathException ignored) {
            }
        }
        return null;
    }

    private void chooseAndOpenArchive() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("打开压缩包");
        Path base = initialDialogDirectory();
        if (base != null) chooser.setInitialDirectory(base.toFile());
        List<String> patterns = new ArrayList<>();
        patterns.add("*.7z.001");
        for (ArchiveFormat f : ArchiveFormat.values()) {
            for (String ext : f.extensions()) patterns.add("*." + ext);
        }
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("压缩文件", patterns));
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("所有文件", "*.*"));
        File chosen = chooser.showOpenDialog(stage);
        if (chosen != null) openArchiveAsync(chosen.toPath(), "", true, true);
    }

    private void chooseAndOpenFolder() {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("打开文件夹");
        Path base = initialDialogDirectory();
        if (base != null) chooser.setInitialDirectory(base.toFile());
        File chosen = chooser.showDialog(stage);
        if (chosen != null) navigateFs(chosen.toPath(), true);
    }

    // ================================================================ 解压

    private void extractDialogForSelection() {
        if (mode == Mode.ARCHIVE) {
            openExtractDialogForListing(listing, archivePassword != null ? archivePassword : sessionPasswords.get(pathKey(archivePath)));
            return;
        }
        List<FileItem> sel = selectedItems();
        if (sel.isEmpty()) {
            toast("请先选择要解压的压缩包");
            return;
        }
        if (sel.size() > 1) {
            toast("“解压到…”一次只能处理一个压缩包，可使用“智能解压”批量解压");
            return;
        }
        FileItem item = sel.get(0);
        if (item.isDirectory() || !item.isArchive()) {
            toast("请选择一个压缩包文件");
            return;
        }
        Path archive = Path.of(item.path());
        Path abs = archive.toAbsolutePath().normalize();
        char[] session = sessionPasswords.get(pathKey(abs));
        tasks.submit("读取 " + item.name(), ctx ->
                PasswordFlow.openArchive(stage, abs, session, settings, passwordStore, this::toast), oa -> {
            if (oa == null) return;
            char[] hint = oa.password() != null ? oa.password() : sessionPasswords.get(pathKey(abs));
            openExtractDialogForListing(oa.listing(), hint);
        }, true);
    }

    private void openExtractDialogForListing(ArchiveListing l, char[] hint) {
        if (l == null) return;
        Optional<ExtractDialog.Result> res = ExtractDialog.show(stage, l, settings, hint);
        if (res.isEmpty()) return;
        ExtractDialog.Result r = res.get();
        settings.setLastExtractDirectory(r.destination().toString());
        char[] pwdHint = r.password() != null ? r.password() : sessionPasswords.get(pathKey(l.archive()));
        submitExtractJob(l, r.destination(), r.overwriteMode(), pwdHint, r.rememberPassword(), r.openAfter(), null);
    }

    private void quickExtractSelection(boolean toCurrentFolder) {
        if (mode == Mode.ARCHIVE) {
            if (archivePath == null || listing == null) return;
            Path parent = archivePath.getParent();
            if (parent == null) parent = Path.of(".").toAbsolutePath();
            Path dest = toCurrentFolder ? parent : parent.resolve(safeBaseName(archivePath));
            char[] hint = archivePassword != null ? archivePassword : sessionPasswords.get(pathKey(archivePath));
            submitExtractJob(listing, dest, settings.getOverwriteMode(), hint, true, true, null);
            return;
        }
        List<FileItem> sel = selectedItems();
        List<FileItem> archives = sel.stream().filter(i -> !i.isDirectory() && i.isArchive()).toList();
        if (archives.isEmpty()) {
            toast("请先选择要解压的压缩包");
            return;
        }
        for (FileItem item : archives) {
            Path archive = Path.of(item.path()).toAbsolutePath().normalize();
            Path parent = archive.getParent();
            if (parent == null) parent = Path.of(".").toAbsolutePath();
            Path dest = toCurrentFolder ? parent : parent.resolve(safeBaseName(archive));
            quickExtractArchive(archive, dest, true);
        }
        if (toCurrentFolder && currentDir != null) {
            // 解压完成后刷新由任务回调处理
        }
    }

    private static String safeBaseName(Path archive) {
        String base = ArchiveFormat.baseName(archive);
        if (base == null || base.isBlank()) return "解压文件";
        return base;
    }

    /** 快速解压：先打开压缩包（处理文件头加密），再提交解压任务。 */
    private void quickExtractArchive(Path archive, Path dest, boolean openAfter) {
        Path abs = archive.toAbsolutePath().normalize();
        char[] session = sessionPasswords.get(pathKey(abs));
        tasks.submit("打开 " + (abs.getFileName() == null ? abs.toString() : abs.getFileName().toString()), ctx ->
                PasswordFlow.openArchive(stage, abs, session, settings, passwordStore, this::toast), oa -> {
            if (oa == null) return;
            ArchiveListing l = oa.listing();
            char[] hint = oa.password() != null ? oa.password() : sessionPasswords.get(pathKey(abs));
            submitExtractJob(l, dest, settings.getOverwriteMode(), hint, true, openAfter, null);
        }, true);
    }

    /**
     * 提交解压任务。passwordHolder 若不为 null，成功后会将实际使用的密码写入 [0]（用于更新会话缓存）。
     */
    private void submitExtractJob(ArchiveListing l, Path dest, OverwriteMode overwriteMode, char[] hint,
                                  boolean allowAutoSave, boolean openAfter, char[][] passwordHolder) {
        Path archive = l.archive();
        String name = archive.getFileName() == null ? archive.toString() : archive.getFileName().toString();
        tasks.submit("解压 " + name, ctx -> {
            Set<String> excluded = new HashSet<>();
            char[] pwd = PasswordFlow.ensureDataPassword(stage, l, hint, settings, passwordStore, allowAutoSave,
                    excluded, null, this::toast);
            ConflictResolver resolver = (target, targetIsDir, incomingDir) -> {
                ConflictChoice choice = ConflictDialog.show(stage, target, targetIsDir, incomingDir);
                if (choice == null) {
                    ctx.token().cancel();
                    throw new OperationCancelledException();
                }
                return choice;
            };
            ExtractionOptions opts = new ExtractionOptions(dest)
                    .overwriteMode(overwriteMode)
                    .preserveTimestamps(settings.isPreserveTimestamps())
                    .totalSizeHint(Math.max(0, l.totalUncompressedSize()))
                    .conflictResolver(resolver);
            int attempts = 0;
            while (true) {
                ctx.token().throwIfCancelled();
                try {
                    ExtractResult r = ArchiveService.extract(archive, opts, pwd, ctx.token(), ctx.listener());
                    if (passwordHolder != null && pwd != null) {
                        passwordHolder[0] = pwd;
                    }
                    return new ExtractOutcome(r, dest, pwd, archive);
                } catch (ArchiveException e) {
                    if (e.isPasswordProblem() && attempts++ < 4) {
                        if (pwd != null) excluded.add(new String(pwd));
                        pwd = PasswordFlow.ensureDataPassword(stage, l, null, settings, passwordStore, false,
                                excluded, "密码不正确，请重试。", this::toast);
                        continue;
                    }
                    throw e;
                }
            }
        }, outcome -> {
            if (outcome == null) return;
            if (outcome.password != null) {
                sessionPasswords.put(pathKey(outcome.archive), outcome.password);
                if (mode == Mode.ARCHIVE && outcome.archive.equals(archivePath)) archivePassword = outcome.password;
            }
            if (passwordHolder != null && outcome.password != null) passwordHolder[0] = outcome.password;
            ExtractResult r = outcome.result;
            StringBuilder msg = new StringBuilder("解压完成：").append(name).append(" → ").append(outcome.dest);
            msg.append("（").append(r.filesExtracted()).append(" 个文件");
            if (r.filesSkipped() > 0) msg.append("，跳过 ").append(r.filesSkipped()).append(" 项");
            msg.append("）");
            toast(msg.toString());
            if (mode == Mode.FS && currentDir != null && (currentDir.equals(outcome.dest) || PathUtil.isSameOrInside(outcome.dest, currentDir))) {
                refreshFsView();
            }
            if (openAfter && settings.isOpenFolderAfterExtract()) openFolder(outcome.dest);
        }, true);
    }

    private record ExtractOutcome(ExtractResult result, Path dest, char[] password, Path archive) {
    }

    // ================================================================ 压缩

    private void compressSelected() {
        if (mode != Mode.FS) {
            toast("请先返回本地文件夹再压缩文件");
            return;
        }
        List<Path> sources = selectedPaths();
        if (sources.isEmpty()) {
            toast("请先选择要压缩的文件或文件夹");
            return;
        }
        openCompressDialog(sources);
    }

    private void openCompressDialog(List<Path> sources) {
        if (sources.isEmpty()) {
            toast("没有可压缩的项目");
            return;
        }
        Optional<CompressDialog.Result> res = CompressDialog.show(stage, sources, settings);
        if (res.isEmpty()) return;
        CompressDialog.Result r = res.get();
        settings.setLastCompressFormat(r.format().extension());
        settings.save();
        submitCompress(sources, r.output(), r.format(), r.options());
    }

    private void submitCompress(List<Path> sources, Path output, ArchiveFormat format, CompressionOptions options) {
        Path absOut = output.toAbsolutePath().normalize();
        tasks.submit("压缩 " + absOut.getFileName(), ctx ->
                ArchiveService.compress(absOut, format, options, sources, ctx.token(), ctx.listener()), cr -> {
            if (cr == null) return;
            toast("压缩完成：" + absOut.getFileName() + "（" + PathUtil.formatSize(cr.outputBytes())
                    + "，" + cr.files() + " 个文件）");
            if (mode == Mode.FS) {
                refreshFsView();
                selectByName(absOut.getFileName() == null ? "" : absOut.getFileName().toString());
            }
        }, true);
    }

    /** 主界面右键快捷压缩：按指定格式直接压缩到源文件所在目录。 */
    private void quickCompress(ArchiveFormat format) {
        if (mode != Mode.FS) {
            toast("请先返回本地文件夹再压缩文件");
            return;
        }
        List<Path> sources = selectedPaths();
        if (sources.isEmpty()) {
            toast("请先选择要压缩的文件或文件夹");
            return;
        }
        Path out = ArchiveService.defaultOutputPath(sources, format);
        if (out == null) return;
        submitCompress(sources, out, format, new CompressionOptions());
    }

    // ================================================================ 测试

    private void testSelectedArchives() {
        if (mode == Mode.ARCHIVE) {
            if (listing == null) return;
            char[] hint = archivePassword != null ? archivePassword : sessionPasswords.get(pathKey(archivePath));
            submitTest(listing, hint);
            return;
        }
        List<FileItem> sel = selectedItems();
        List<FileItem> archives = sel.stream().filter(i -> !i.isDirectory() && i.isArchive()).toList();
        if (archives.isEmpty()) {
            toast("请先选择要测试的压缩包");
            return;
        }
        for (FileItem item : archives) {
            Path archive = Path.of(item.path()).toAbsolutePath().normalize();
            char[] session = sessionPasswords.get(pathKey(archive));
            tasks.submit("读取 " + item.name(), ctx ->
                    PasswordFlow.openArchive(stage, archive, session, settings, passwordStore, this::toast), oa -> {
                if (oa == null) return;
                char[] hint = oa.password() != null ? oa.password() : sessionPasswords.get(pathKey(archive));
                submitTest(oa.listing(), hint);
            }, true);
        }
    }

    private void submitTest(ArchiveListing l, char[] hint) {
        Path archive = l.archive();
        String name = archive.getFileName() == null ? archive.toString() : archive.getFileName().toString();
        tasks.submit("测试 " + name, ctx -> {
            char[] pwd = PasswordFlow.ensureDataPassword(stage, l, hint, settings, passwordStore, true,
                    new HashSet<>(), null, this::toast);
            TestResult tr = ArchiveService.test(archive, pwd, ctx.token(), ctx.listener());
            if (!tr.ok()) {
                throw new ArchiveException(ArchiveException.Kind.CORRUPT,
                        "测试未通过（已测试 " + tr.itemsTested() + " 个文件，发现 " + tr.errors().size() + " 个问题）：\n"
                                + String.join("\n", tr.errors()));
            }
            return "测试通过：" + name + "（" + tr.itemsTested() + " 个文件，" + PathUtil.formatSize(tr.bytesTested()) + "）";
        }, null, false);
    }

    // ================================================================ 文件操作

    private static boolean validFileName(String name) {
        if (name == null) return false;
        String n = name.trim();
        if (n.isEmpty() || n.equals(".") || n.equals("..")) return false;
        if (n.endsWith(".") || n.endsWith(" ")) return false;
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 32) return false;
            if ("\\/:*?\"<>|".indexOf(c) >= 0) return false;
        }
        String upper = n.toUpperCase(Locale.ROOT);
        int dot = upper.indexOf('.');
        String stem = dot >= 0 ? upper.substring(0, dot) : upper;
        if (stem.equals("CON") || stem.equals("PRN") || stem.equals("AUX") || stem.equals("NUL")) return false;
        if (stem.matches("(COM|LPT)[1-9]")) return false;
        return true;
    }

    private void newFolder() {
        if (mode != Mode.FS || currentDir == null) return;
        Optional<String> input = FxUtil.promptText(stage, "新建文件夹", "请输入文件夹名称：", "新建文件夹", "创建");
        if (input.isEmpty()) return;
        String name = input.get().trim();
        if (!validFileName(name)) {
            toast("名称无效：不能包含 \\ / : * ? \" < > | 等字符，也不能以空格或点结尾");
            return;
        }
        Path target = currentDir.resolve(name);
        if (Files.exists(target)) {
            toast("已存在同名项目：" + name);
            return;
        }
        try {
            Files.createDirectory(target);
            refreshFsView();
            selectByName(name);
            toast("已创建文件夹：" + name);
        } catch (IOException e) {
            FxUtil.showError(stage, "新建文件夹失败", e.getMessage());
        }
    }

    private void renameSelected() {
        if (mode != Mode.FS) return;
        List<FileItem> sel = selectedItems();
        if (sel.size() != 1) {
            if (sel.isEmpty()) toast("请先选择要重命名的项目");
            else toast("一次只能重命名一个项目");
            return;
        }
        FileItem item = sel.get(0);
        Optional<String> input = FxUtil.promptText(stage, "重命名", "请输入新名称：", item.name(), "重命名");
        if (input.isEmpty()) return;
        String newName = input.get().trim();
        if (newName.equals(item.name())) return;
        if (!validFileName(newName)) {
            toast("名称无效：不能包含 \\ / : * ? \" < > | 等字符，也不能以空格或点结尾");
            return;
        }
        Path src = Path.of(item.path());
        Path target = src.resolveSibling(newName);
        if (Files.exists(target)) {
            toast("已存在同名项目：" + newName);
            return;
        }
        try {
            Files.move(src, target);
            refreshFsView();
            selectByName(newName);
            toast("已重命名为：" + newName);
        } catch (IOException e) {
            FxUtil.showError(stage, "重命名失败", e.getMessage());
        }
    }

    private void deleteSelected() {
        if (mode != Mode.FS) return;
        List<FileItem> sel = selectedItems();
        if (sel.isEmpty()) {
            toast("请先选择要删除的项目");
            return;
        }
        if (settings.isConfirmBeforeDelete()) {
            String message = sel.size() == 1
                    ? "确定要永久删除「" + sel.get(0).name() + "」吗？\n此操作无法撤销。"
                    : "确定要永久删除选中的 " + sel.size() + " 个项目吗？\n此操作无法撤销。";
            if (!FxUtil.confirm(stage, "删除确认", message, "删除")) return;
        }
        List<Path> paths = new ArrayList<>();
        for (FileItem it : sel) {
            try {
                paths.add(Path.of(it.path()));
            } catch (InvalidPathException ignored) {
            }
        }
        if (paths.isEmpty()) return;
        tasks.submit("删除 " + (paths.size() == 1 && paths.get(0).getFileName() != null
                        ? paths.get(0).getFileName().toString() : paths.size() + " 个项目"), ctx -> {
            int done = 0;
            for (Path p : paths) {
                ctx.token().throwIfCancelled();
                PathUtil.deleteRecursively(p, "删除失败");
                done++;
                ctx.progress(done, paths.size(), p.getFileName() == null ? "" : p.getFileName().toString());
            }
            return "已删除 " + paths.size() + " 个项目";
        }, r -> refreshFsView(), false);
    }

    private void copySelectedPaths() {
        List<FileItem> sel = selectedItems();
        if (sel.isEmpty()) {
            toast("请先选择项目");
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (FileItem it : sel) {
            if (sb.length() > 0) sb.append(System.lineSeparator());
            if (mode == Mode.ARCHIVE) {
                sb.append(archivePath).append(File.separator).append(it.path().replace('/', File.separatorChar));
            } else {
                sb.append(it.path());
            }
        }
        FxUtil.copyToClipboard(sb.toString());
        toast(sel.size() == 1 ? "已复制路径" : "已复制 " + sel.size() + " 个路径");
    }

    private void showProperties() {
        List<FileItem> sel = selectedItems();
        if (sel.isEmpty()) {
            toast("请先选择要查看属性的项目");
            return;
        }
        if (sel.size() > 1) {
            toast("一次只能查看一个项目的属性");
            return;
        }
        FileItem item = sel.get(0);
        List<String[]> rows = new ArrayList<>();
        if (mode == Mode.ARCHIVE) {
            rows.add(new String[]{"名称", item.name()});
            String inner = item.isDirectory() ? item.path() : parentInner(item.path());
            String location = archivePath + File.separator + inner.replace('/', File.separatorChar);
            rows.add(new String[]{"位置", location + "（压缩包内）"});
            rows.add(new String[]{"类型", item.kind()});
            if (!item.isDirectory()) {
                rows.add(new String[]{"大小", PathUtil.formatSize(item.size()) + "（" + item.size() + " 字节）"});
                rows.add(new String[]{"压缩后大小", item.packedSize() >= 0 ? PathUtil.formatSize(item.packedSize()) : "未知"});
                if (item.size() > 0 && item.packedSize() > 0) {
                    rows.add(new String[]{"压缩率", PERCENT_FORMAT.format(item.packedSize() * 100.0 / item.size()) + "%"});
                }
            } else if (item.size() > 0) {
                rows.add(new String[]{"包含内容大小", PathUtil.formatSize(item.size())});
            }
            rows.add(new String[]{"修改时间", formatDate(item.modified())});
            if (!item.isDirectory()) rows.add(new String[]{"加密", item.isEncrypted() ? "是" : "否"});
            rows.add(new String[]{"所在压缩包", listing.archive().toString() + "（" + listing.format().description() + "）"});
            PropertiesDialog.show(stage, item.name(), item.isDirectory() ? "folder" : "archive", "icon-archive", rows);
        } else {
            try {
                Path p = Path.of(item.path());
                BasicFileAttributes attr;
                try {
                    attr = Files.readAttributes(p, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (IOException e) {
                    attr = null;
                }
                rows.add(new String[]{"名称", item.name()});
                rows.add(new String[]{"位置", p.getParent() == null ? "" : p.getParent().toString()});
                rows.add(new String[]{"类型", item.kind()});
                if (attr != null && attr.isRegularFile()) {
                    rows.add(new String[]{"大小", PathUtil.formatSize(attr.size()) + "（" + attr.size() + " 字节）"});
                }
                rows.add(new String[]{"修改时间", formatDate(attr != null ? attr.lastModifiedTime().toMillis() : item.modified())});
                rows.add(new String[]{"完整路径", p.toString()});
                rows.add(new String[]{"只读", Files.isWritable(p) ? "否" : "是"});
                if (item.isArchive()) {
                    rows.add(new String[]{"格式", item.format() == null ? "压缩包" : item.format().description()});
                }
                String iconClass = item.isDirectory() ? "icon-folder" : item.isArchive() ? "icon-archive" : "icon-file";
                PropertiesDialog.show(stage, item.name(), FileItem.iconNameFor(item), iconClass, rows);
            } catch (InvalidPathException e) {
                toast("无法读取属性");
            }
        }
    }

    private String formatDate(long millis) {
        if (millis <= 0) return "未知";
        synchronized (dateFormat) {
            return dateFormat.format(new Date(millis));
        }
    }

    // ================================================================ 右键菜单

    private MenuItem menuAction(String text, boolean enabled, Runnable action) {
        MenuItem mi = new MenuItem(text);
        mi.setDisable(!enabled);
        mi.setOnAction(e -> action.run());
        return mi;
    }

    private void rebuildContextMenu() {
        contextMenu.getItems().clear();
        List<FileItem> sel = selectedItems();
        boolean fs = mode == Mode.FS;
        if (fs) {
            List<FileItem> archives = sel.stream().filter(i -> !i.isDirectory() && i.isArchive()).toList();
            contextMenu.getItems().add(menuAction("打开", sel.size() == 1, () -> {
                if (sel.size() == 1) activate(sel.get(0));
            }));
            if (!archives.isEmpty()) {
                contextMenu.getItems().add(new SeparatorMenuItem());
                contextMenu.getItems().add(menuAction("解压到…", sel.size() == 1 && !sel.get(0).isDirectory() && sel.get(0).isArchive(),
                        this::extractDialogForSelection));
                contextMenu.getItems().add(menuAction("解压到当前文件夹", true, () -> quickExtractSelection(true)));
                contextMenu.getItems().add(menuAction("智能解压", true, this::smartExtractSelection));
                contextMenu.getItems().add(menuAction("测试压缩包", true, this::testSelectedArchives));
            }
            if (!sel.isEmpty()) {
                contextMenu.getItems().add(new SeparatorMenuItem());
                contextMenu.getItems().add(menuAction("压缩为 ZIP", true, () -> quickCompress(ArchiveFormat.ZIP)));
                contextMenu.getItems().add(menuAction("添加到压缩包…", true, () -> {
                    List<Path> paths = selectedPaths();
                    if (!paths.isEmpty()) openCompressDialog(paths);
                }));
            }
            contextMenu.getItems().add(new SeparatorMenuItem());
            contextMenu.getItems().add(menuAction("复制路径", !sel.isEmpty(), this::copySelectedPaths));
            contextMenu.getItems().add(menuAction("重命名", sel.size() == 1, this::renameSelected));
            contextMenu.getItems().add(menuAction("删除", !sel.isEmpty(), this::deleteSelected));
            contextMenu.getItems().add(new SeparatorMenuItem());
            if (sel.size() == 1) {
                contextMenu.getItems().add(menuAction("属性", true, this::showProperties));
            } else {
                contextMenu.getItems().add(menuAction("新建文件夹", true, this::newFolder));
                contextMenu.getItems().add(menuAction("刷新", true, this::refreshCurrent));
                contextMenu.getItems().add(menuAction("全选", true, () -> table.getSelectionModel().selectAll()));
            }
        } else {
            contextMenu.getItems().add(menuAction("解压全部到…", true, () -> openExtractDialogForListing(listing,
                    archivePassword != null ? archivePassword : sessionPasswords.get(pathKey(archivePath)))));
            contextMenu.getItems().add(menuAction("解压到当前文件夹", true, () -> quickExtractSelection(true)));
            contextMenu.getItems().add(menuAction("智能解压", true, this::smartExtractSelection));
            contextMenu.getItems().add(menuAction("测试压缩包", true, this::testSelectedArchives));
            contextMenu.getItems().add(new SeparatorMenuItem());
            if (sel.size() == 1 && sel.get(0).isDirectory()) {
                contextMenu.getItems().add(menuAction("打开文件夹", true, () -> activate(sel.get(0))));
            }
            contextMenu.getItems().add(menuAction("复制路径", !sel.isEmpty(), this::copySelectedPaths));
            if (sel.size() == 1) {
                contextMenu.getItems().add(menuAction("属性", true, this::showProperties));
            }
        }
    }

    // ================================================================ 快捷键 / 拖放

    private void setupShortcuts() {
        // 场景在 ZipApplication 中创建后，由那里注册过滤器回调本方法
    }

    /** 引导页隐藏了文件列表，启动时由窗口容器接收焦点。 */
    public void focusInitialView() {
        if (guideVisible) rootStack.requestFocus();
        else table.requestFocus();
    }

    /** 由 ZipApplication 在 Scene 创建后调用。 */
    public void installShortcuts(javafx.scene.Scene scene) {
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::onKeyPressed);
    }

    private void onKeyPressed(KeyEvent e) {
        Node focus = stage.getScene() == null ? null : stage.getScene().getFocusOwner();
        boolean editing = focus instanceof TextInputControl;
        if (e.isAltDown() && e.getCode() == KeyCode.LEFT) {
            goBack();
            e.consume();
            return;
        }
        if (e.isAltDown() && e.getCode() == KeyCode.RIGHT) {
            goForward();
            e.consume();
            return;
        }
        if (e.isAltDown() && e.getCode() == KeyCode.UP) {
            goUp();
            e.consume();
            return;
        }
        if (e.getCode() == KeyCode.F5) {
            refreshCurrent();
            e.consume();
            return;
        }
        if (editing) {
            if (e.getCode() == KeyCode.ESCAPE) {
                if (focus == searchField) {
                    searchField.clear();
                    table.requestFocus();
                    e.consume();
                } else if (focus == addressField) {
                    updateAddress();
                    table.requestFocus();
                    e.consume();
                }
            }
            return;
        }
        if (e.isShortcutDown()) {
            switch (e.getCode()) {
                case A -> {
                    if (!e.isShiftDown()) {
                        table.getSelectionModel().selectAll();
                        e.consume();
                        return;
                    }
                }
                case F -> {
                    searchField.requestFocus();
                    searchField.selectAll();
                    e.consume();
                    return;
                }
                case C -> {
                    if (e.isShiftDown()) {
                        copySelectedPaths();
                        e.consume();
                        return;
                    }
                }
                case N -> {
                    if (e.isShiftDown()) {
                        newFolder();
                        e.consume();
                        return;
                    }
                }
                default -> {
                }
            }
        }
        switch (e.getCode()) {
            case ENTER -> {
                FileItem sel = table.getSelectionModel().getSelectedItem();
                if (sel != null) activate(sel);
                e.consume();
            }
            case BACK_SPACE -> {
                goUp();
                e.consume();
            }
            case DELETE -> {
                deleteSelected();
                e.consume();
            }
            case F2 -> {
                renameSelected();
                e.consume();
            }
            case ESCAPE -> {
                table.getSelectionModel().clearSelection();
            }
            default -> {
            }
        }
    }

    private void setupDragAndDrop() {
        rootStack.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) {
                e.acceptTransferModes(TransferMode.COPY);
            }
            e.consume();
        });
        rootStack.setOnDragDropped(e -> {
            Dragboard db = e.getDragboard();
            boolean ok = false;
            if (db.hasFiles()) {
                ok = true;
                List<Path> paths = new ArrayList<>();
                for (File f : db.getFiles()) paths.add(f.toPath());
                if (paths.size() == 1 && Files.isRegularFile(paths.get(0)) && ArchiveService.isArchiveFile(paths.get(0))) {
                    openArchiveAsync(paths.get(0), "", true, true);
                } else if (mode == Mode.ARCHIVE) {
                    toast("当前位于压缩包内，请先返回本地文件夹再拖入文件压缩");
                } else {
                    openCompressDialog(paths);
                }
            }
            e.setDropCompleted(ok);
            e.consume();
        });
    }
}
