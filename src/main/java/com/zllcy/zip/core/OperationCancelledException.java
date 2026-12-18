package com.zllcy.zip.core;

/** 用户取消了操作。非受检异常，便于从回调（例如冲突处理回调）中直接中断流程。 */
public final class OperationCancelledException extends RuntimeException {
    public OperationCancelledException() {
        super("操作已取消");
    }
}
