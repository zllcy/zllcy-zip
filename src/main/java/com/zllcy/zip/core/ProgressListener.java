package com.zllcy.zip.core;

/** 进度回调。可能在任意后台线程被调用。total &lt;= 0 表示总量未知。 */
@FunctionalInterface
public interface ProgressListener {
    void onProgress(long completed, long total, String currentEntry);

    ProgressListener NOOP = (completed, total, currentEntry) -> {
    };
}
