package com.zllcy.zip.core;

/** 压缩级别（界面无关的抽象级别）。 */
public enum CompressionLevel {
    STORE("存储（不压缩）"),
    FASTEST("最快"),
    FAST("较快"),
    NORMAL("标准"),
    STRONG("较大"),
    EXTREME("极限");

    private final String label;

    CompressionLevel(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    @Override
    public String toString() {
        return label;
    }
}
