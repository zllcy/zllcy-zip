package com.zllcy.zip.core;

import java.nio.file.Path;

/** 解压选项。 */
public final class ExtractionOptions {
    private Path destination;
    private OverwriteMode overwriteMode = OverwriteMode.ASK;
    private ConflictResolver conflictResolver;
    private boolean preserveTimestamps = true;
    /** 已知的解压总字节数（用于无法自行得知总量的流式格式），未知为 -1。 */
    private long totalSizeHint = -1;

    public ExtractionOptions(Path destination) {
        this.destination = destination;
    }

    public Path destination() {
        return destination;
    }

    public ExtractionOptions destination(Path destination) {
        this.destination = destination;
        return this;
    }

    public OverwriteMode overwriteMode() {
        return overwriteMode;
    }

    public ExtractionOptions overwriteMode(OverwriteMode overwriteMode) {
        this.overwriteMode = overwriteMode == null ? OverwriteMode.ASK : overwriteMode;
        return this;
    }

    public ConflictResolver conflictResolver() {
        return conflictResolver;
    }

    public ExtractionOptions conflictResolver(ConflictResolver conflictResolver) {
        this.conflictResolver = conflictResolver;
        return this;
    }

    public boolean preserveTimestamps() {
        return preserveTimestamps;
    }

    public ExtractionOptions preserveTimestamps(boolean preserveTimestamps) {
        this.preserveTimestamps = preserveTimestamps;
        return this;
    }

    public long totalSizeHint() {
        return totalSizeHint;
    }

    public ExtractionOptions totalSizeHint(long totalSizeHint) {
        this.totalSizeHint = totalSizeHint;
        return this;
    }
}
