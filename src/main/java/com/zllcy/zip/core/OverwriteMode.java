package com.zllcy.zip.core;

/** 解压时目标文件已存在时的处理策略。 */
public enum OverwriteMode {
    ASK("每次询问"),
    OVERWRITE("直接覆盖"),
    SKIP("跳过已存在的文件"),
    RENAME("自动重命名");

    private final String label;

    OverwriteMode(String label) {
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
