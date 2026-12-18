package com.zllcy.zip.core;

/** 压缩/解压相关错误，带便于界面处理的分类。 */
public class ArchiveException extends Exception {
    public enum Kind {
        PASSWORD_REQUIRED, WRONG_PASSWORD, CANCELLED, CORRUPT, UNSUPPORTED, NOT_FOUND, ACCESS_DENIED, IO, OTHER
    }

    private final Kind kind;

    public ArchiveException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    public ArchiveException(Kind kind, String message, Throwable cause) {
        super(message, cause);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }

    public boolean isPasswordProblem() {
        return kind == Kind.PASSWORD_REQUIRED || kind == Kind.WRONG_PASSWORD;
    }
}
