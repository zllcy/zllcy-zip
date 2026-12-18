package com.zllcy.zip.ui;

import com.zllcy.zip.core.CancellationToken;
import com.zllcy.zip.core.OperationCancelledException;
import com.zllcy.zip.core.ProgressListener;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/** 后台任务与任务中心面板：每个任务显示进度、当前文件、取消按钮。 */
public final class TaskManager {
    public interface TaskContext {
        CancellationToken token();

        void progress(long completed, long total, String current);

        ProgressListener listener();
    }

    public interface TaskBody<T> {
        T run(TaskContext ctx) throws Exception;
    }

    /** 任务进度快照（供快捷操作进度窗等外部观察者使用）。 */
    public record TaskSnapshot(String title, double progress, String detail) {
    }

    private final VBox panel = new VBox();
    private final ExecutorService pool;
    private final Window owner;
    private final Consumer<String> toast;
    private final BiConsumer<String, String> errorReporter;
    private final List<TaskRow> rows = new ArrayList<>();
    private final AtomicBoolean shuttingDown = new AtomicBoolean();
    private volatile Consumer<List<TaskSnapshot>> observer;

    public void setObserver(Consumer<List<TaskSnapshot>> observer) {
        this.observer = observer;
        notifyObserver();
    }

    private void notifyObserver() {
        Consumer<List<TaskSnapshot>> obs = observer;
        if (obs == null) return;
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::notifyObserver);
            return;
        }
        List<TaskSnapshot> list = new ArrayList<>();
        for (TaskRow row : rows) {
            list.add(new TaskSnapshot(row.title, row.progress, row.detail));
        }
        obs.accept(list);
    }

    public TaskManager(Window owner, Consumer<String> toast, BiConsumer<String, String> errorReporter) {
        this.owner = owner;
        this.toast = toast;
        this.errorReporter = errorReporter;
        this.pool = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "zllcy-task");
            t.setDaemon(true);
            return t;
        });
        panel.getStyleClass().add("task-panel");
        panel.setVisible(false);
        panel.setManaged(false);
    }

    public VBox node() {
        return panel;
    }

    public <T> void submit(String title, TaskBody<T> body, Consumer<T> onSuccess) {
        submit(title, body, onSuccess, false);
    }

    /**
     * @param quietSuccess 为 true 时成功不自动弹提示（由 onSuccess 自行处理）
     */
    public <T> void submit(String title, TaskBody<T> body, Consumer<T> onSuccess, boolean quietSuccess) {
        if (shuttingDown.get()) return;
        CancellationToken token = new CancellationToken();
        TaskRow row = new TaskRow(title, token);
        rows.add(row);
        panel.getChildren().add(row.node);
        panel.setVisible(true);
        panel.setManaged(true);
        if (Platform.isFxApplicationThread()) row.attach();
        else Platform.runLater(row::attach);
        notifyObserver();

        TaskContext ctx = new TaskContext() {
            private final ProgressListener listener = (completed, total, current) ->
                    row.update(completed, total, current);

            @Override
            public CancellationToken token() {
                return token;
            }

            @Override
            public void progress(long completed, long total, String current) {
                row.update(completed, total, current);
            }

            @Override
            public ProgressListener listener() {
                return listener;
            }
        };

        pool.submit(() -> {
            T result = null;
            Throwable failure = null;
            try {
                result = body.run(ctx);
            } catch (Throwable t) {
                failure = t;
            }
            final T res = result;
            final Throwable err = failure;
            Platform.runLater(() -> {
                rows.remove(row);
                panel.getChildren().remove(row.node);
                if (rows.isEmpty()) {
                    panel.setVisible(false);
                    panel.setManaged(false);
                }
                notifyObserver();
                boolean cancelled = err instanceof OperationCancelledException
                        || (err != null && err.getCause() instanceof OperationCancelledException)
                        || (err != null && token.isCancelled());
                if (cancelled) {
                    toast.accept("已取消：" + title);
                    return;
                }
                if (err != null) {
                    String msg = describe(err);
                    errorReporter.accept("操作失败 - " + title, msg);
                    return;
                }
                if (!quietSuccess) {
                    if (res instanceof String s && !s.isBlank()) toast.accept(s);
                    else toast.accept("已完成：" + title);
                }
                if (onSuccess != null) {
                    try {
                        onSuccess.accept(res);
                    } catch (Throwable t) {
                        errorReporter.accept("操作失败 - " + title, describe(t));
                    }
                }
            });
        });
    }

    public static String describe(Throwable err) {
        if (err instanceof com.zllcy.zip.core.ArchiveException ae) {
            return ae.getMessage();
        }
        String m = err.getMessage();
        return m == null || m.isBlank() ? err.getClass().getSimpleName() : m;
    }

    public void shutdown() {
        shuttingDown.set(true);
        for (TaskRow row : new ArrayList<>(rows)) {
            row.token.cancel();
        }
        pool.shutdownNow();
    }

    /** 主动取消全部任务（不关闭线程池）。 */
    public void cancelAll() {
        for (TaskRow row : new ArrayList<>(rows)) {
            row.cancel();
        }
    }

    public boolean hasActiveTasks() {
        return !rows.isEmpty();
    }

    private final class TaskRow {
        final String title;
        final CancellationToken token;
        final Label titleLabel = new Label();
        final Label detailLabel = new Label();
        final ProgressBar bar = new ProgressBar();
        final Label percentLabel = new Label();
        final Button cancelButton = new Button();
        final HBox node;
        private long lastUiUpdate;
        private boolean cancelRequested;
        volatile double progress = -1;
        volatile String detail = "准备中…";

        TaskRow(String title, CancellationToken token) {
            this.title = title;
            this.token = token;
            node = new HBox(12);
            node.getStyleClass().add("task-row");
            node.setAlignment(Pos.CENTER_LEFT);
            node.setPadding(new Insets(8, 12, 8, 12));
            titleLabel.setText(title);
            titleLabel.getStyleClass().add("task-title");
            titleLabel.setMaxWidth(230);
            detailLabel.getStyleClass().add("task-detail");
            detailLabel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(detailLabel, Priority.ALWAYS);
            bar.setPrefWidth(220);
            bar.getStyleClass().add("task-progress");
            bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
            percentLabel.getStyleClass().add("task-percent");
            percentLabel.setMinWidth(46);
            percentLabel.setAlignment(Pos.CENTER_RIGHT);
            cancelButton.setGraphic(Icons.of("close", 14, "icon-muted"));
            cancelButton.getStyleClass().addAll("flat-button", "task-cancel");
            cancelButton.setTooltip(new javafx.scene.control.Tooltip("取消任务"));
            cancelButton.setOnAction(e -> cancel());
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.NEVER);
            node.getChildren().addAll(titleLabel, bar, percentLabel, detailLabel, cancelButton);
            bar.setMinWidth(160);
        }

        void attach() {
            // 节点已在面板中；这里只负责让细节标签立即显示
            detailLabel.setText("准备中…");
        }

        void cancel() {
            if (cancelRequested) return;
            cancelRequested = true;
            token.cancel();
            detailLabel.setText("正在取消…");
            cancelButton.setDisable(true);
        }

        void update(long completed, long total, String current) {
            long now = System.currentTimeMillis();
            boolean finish = total > 0 && completed >= total;
            if (!finish && now - lastUiUpdate < 60) return;
            lastUiUpdate = now;
            final double progress = total > 0 ? Math.max(0, Math.min(1.0, (double) completed / total)) : -1;
            final String detail = current == null ? "" : current;
            this.progress = progress;
            this.detail = detail;
            final String pct = total > 0 ? (int) Math.round(progress * 100) + "%" : "";
            Runnable apply = () -> {
                if (cancelRequested) return;
                if (progress < 0) {
                    bar.setProgress(ProgressBar.INDETERMINATE_PROGRESS);
                    percentLabel.setText("");
                } else {
                    bar.setProgress(progress);
                    percentLabel.setText(pct);
                }
                detailLabel.setText(detail);
                notifyObserver();
            };
            if (Platform.isFxApplicationThread()) apply.run();
            else Platform.runLater(apply);
        }
    }
}
