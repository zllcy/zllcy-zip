package com.zllcy.zip.core;

/** 压缩选项。 */
public final class CompressionOptions {
    private CompressionLevel level = CompressionLevel.NORMAL;
    private char[] password;
    private boolean encryptFileNames;
    private int threadCount = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));

    public CompressionLevel level() {
        return level;
    }

    public CompressionOptions level(CompressionLevel level) {
        this.level = level == null ? CompressionLevel.NORMAL : level;
        return this;
    }

    public char[] password() {
        return password;
    }

    public CompressionOptions password(char[] password) {
        this.password = password;
        return this;
    }

    public boolean hasPassword() {
        return password != null && password.length > 0;
    }

    public boolean encryptFileNames() {
        return encryptFileNames;
    }

    public CompressionOptions encryptFileNames(boolean encryptFileNames) {
        this.encryptFileNames = encryptFileNames;
        return this;
    }

    public int threadCount() {
        return threadCount;
    }

    public CompressionOptions threadCount(int threadCount) {
        this.threadCount = threadCount;
        return this;
    }
}
