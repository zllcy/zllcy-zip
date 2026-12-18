package com.zllcy.zip.core;

import java.util.concurrent.atomic.AtomicBoolean;

/** 用于取消正在进行的压缩/解压任务。 */
public final class CancellationToken {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    public void cancel() {
        cancelled.set(true);
    }

    public boolean isCancelled() {
        return cancelled.get();
    }

    public void throwIfCancelled() throws OperationCancelledException {
        if (cancelled.get()) throw new OperationCancelledException();
    }
}
