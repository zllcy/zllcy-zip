package com.zllcy.zip;

/** 非模块化启动入口，避免 JDK 21 下 JavaFX 运行时组件检查限制。 */
public final class Launcher {
    private Launcher() {
    }

    public static void main(String[] args) {
        ZipApplication.main(args);
    }
}
