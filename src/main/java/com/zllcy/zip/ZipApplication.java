package com.zllcy.zip;

import com.zllcy.zip.password.PasswordStore;
import com.zllcy.zip.settings.AppSettings;
import com.zllcy.zip.ui.FxUtil;
import com.zllcy.zip.ui.MainWindow;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.image.Image;
import javafx.scene.image.WritableImage;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;

import java.nio.file.Path;
import java.util.List;

/** JavaFX 应用入口。 */
public final class ZipApplication extends Application {
    private MainWindow main;
    private AppSettings settings;
    private PasswordStore passwordStore;

    @Override
    public void start(Stage stage) {
        List<String> args = getParameters().getRaw();
        String action = null;
        List<String> pathArgs = new java.util.ArrayList<>();
        if (args != null) {
            for (int i = 0; i < args.size(); i++) {
                String arg = args.get(i);
                if (arg == null) continue;
                if (arg.startsWith("--extract-") || arg.startsWith("--compress-")) {
                    action = arg;
                    for (int j = i + 1; j < args.size(); j++) {
                        String rest = args.get(j);
                        if (rest != null && !rest.isBlank()) pathArgs.add(rest);
                    }
                    break;
                }
                if (pathArgs.isEmpty()) pathArgs.add(arg);
            }
        }
        boolean quickMode = action != null;
        if (quickMode) Platform.setImplicitExit(false);

        settings = AppSettings.load();
        passwordStore = new PasswordStore();
        passwordStore.load();

        main = new MainWindow(stage, settings, passwordStore);
        // 初始窗口不超过屏幕可用区域的 80%，避免小屏/高缩放下窗口过大
        Rectangle2D vb = Screen.getPrimary().getVisualBounds();
        double maxW = Math.max(900, vb.getWidth() * 0.8);
        double maxH = Math.max(580, vb.getHeight() * 0.8);
        double startW = Math.min(Math.max(900, settings.getWindowWidth()), maxW);
        double startH = Math.min(Math.max(580, settings.getWindowHeight()), maxH);
        Scene scene = new Scene(main.getRoot(), startW, startH);
        String css = FxUtil.css();
        if (!css.isEmpty()) scene.getStylesheets().add(css);
        main.installShortcuts(scene);

        stage.setScene(scene);
        stage.setTitle("ZLLCY ZIP");
        stage.setMinWidth(900);
        stage.setMinHeight(580);
        List<Image> icons = loadIcons();
        if (icons.isEmpty()) {
            Image icon = createIcon();
            if (icon != null) icons.add(icon);
        }
        stage.getIcons().addAll(icons);

        if (quickMode) {
            // 右键快捷操作：不显示首页，只显示必要的对话框，操作完成后自动退出
            main.setShellMode(true);
            main.enableShellProgress();
            if (pathArgs.isEmpty()) {
                Platform.runLater(() -> FxUtil.showError(null, "无法执行操作", "缺少文件路径。"));
            } else {
                List<Path> paths = new java.util.ArrayList<>();
                for (String s : pathArgs) {
                    try {
                        paths.add(Path.of(s));
                    } catch (Exception ignored) {
                    }
                }
                if (paths.isEmpty()) {
                    Platform.runLater(() -> FxUtil.showError(null, "无法执行操作", "文件路径无效。"));
                } else {
                    final String firstArg = pathArgs.get(0);
                    try {
                        main.handleShellAction(action, paths);
                    } catch (Exception ex) {
                        Platform.runLater(() -> FxUtil.showError(null, "无法执行操作", "无法执行操作：" + firstArg));
                    }
                }
            }
            scheduleQuickExit();
            return;
        }

        if (settings.isWindowMaximized()) stage.setMaximized(true);

        stage.setOnCloseRequest(e -> {
            if (main != null) main.shutdown();
            if (!stage.isMaximized()) {
                settings.setWindowWidth(Math.max(900, stage.getWidth()));
                settings.setWindowHeight(Math.max(580, stage.getHeight()));
            }
            settings.setWindowMaximized(stage.isMaximized());
            settings.save();
        });

        stage.setX(vb.getMinX() + (vb.getWidth() - startW) / 2);
        stage.setY(vb.getMinY() + (vb.getHeight() - startH) / 2);
        stage.show();
        main.focusTable();

        String warning = passwordStore.loadWarning();
        if (warning != null && !warning.isBlank()) main.toast(warning);

        if (!pathArgs.isEmpty()) {
            String target = pathArgs.get(0);
            try {
                main.openInitialPath(Path.of(target));
            } catch (Exception ex) {
                main.toast("无法打开命令行指定的路径：" + target);
            }
        }
    }

    /** 快捷操作模式下等待后台任务及对话框全部结束，然后自动退出。 */
    private void scheduleQuickExit() {
        PauseTransition poll = new PauseTransition(Duration.millis(250));
        poll.setOnFinished(e -> {
            if (main.isBusyOrModal()) {
                poll.playFromStart();
                return;
            }
            Platform.exit();
        });
        poll.play();
    }

    @Override
    public void stop() {
        if (main != null) main.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }

    /** 加载应用自带的多尺寸 PNG 图标（与打包脚本生成 exe 图标的资源相同）。 */
    private static List<Image> loadIcons() {
        List<Image> icons = new java.util.ArrayList<>();
        for (int size : new int[]{16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            try (java.io.InputStream in = ZipApplication.class
                    .getResourceAsStream("/com/zllcy/zip/images/app-icon-" + size + ".png")) {
                if (in != null) {
                    Image img = new Image(in);
                    if (!img.isError()) icons.add(img);
                }
            } catch (Exception ignored) {
            }
        }
        return icons;
    }

    /** 资源缺失时的回退图标：与 app-icon-*.png 同一设计（文件夹 + 拉链 + 拉头）。 */
    private static Image createIcon() {
        try {
            Canvas canvas = new Canvas(64, 64);
            GraphicsContext g = canvas.getGraphicsContext2D();
            double s = 0.25;
            g.setFill(new LinearGradient(20, 12, 236, 244, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#4f8ef7")), new Stop(1, Color.web("#1c46c9"))));
            g.fillRoundRect(8 * s, 8 * s, 240 * s, 240 * s, 56 * s, 56 * s);
            g.setFill(new LinearGradient(64, 48, 196, 204, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.WHITE), new Stop(1, Color.web("#e6eeff"))));
            g.fillRoundRect(44 * s, 48 * s, 84 * s, 56 * s, 20 * s, 20 * s);
            g.fillRoundRect(44 * s, 74 * s, 168 * s, 130 * s, 26 * s, 26 * s);
            g.setFill(Color.web("#2563eb"));
            double[] leftY = {90, 110, 130};
            for (double y : leftY) {
                g.fillRoundRect(112 * s, y * s, 15 * s, 12 * s, 5 * s, 5 * s);
                g.fillRoundRect(129 * s, (y + 10) * s, 15 * s, 12 * s, 5 * s, 5 * s);
            }
            g.setFill(new LinearGradient(101, 140, 155, 190, false, CycleMethod.NO_CYCLE,
                    new Stop(0, Color.web("#ffd95a")), new Stop(1, Color.web("#f59e0b"))));
            g.fillRoundRect(101 * s, 140 * s, 54 * s, 50 * s, 13 * s, 13 * s);
            g.setFill(Color.WHITE);
            g.fillRoundRect(120 * s, 156 * s, 16 * s, 22 * s, 8 * s, 8 * s);
            SnapshotParameters params = new SnapshotParameters();
            params.setFill(Color.TRANSPARENT);
            return canvas.snapshot(params, new WritableImage(64, 64));
        } catch (Throwable t) {
            return null;
        }
    }
}
