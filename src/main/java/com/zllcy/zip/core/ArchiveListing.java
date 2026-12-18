package com.zllcy.zip.core;

import java.nio.file.Path;
import java.util.List;

/** 打开/列出压缩包的结果。 */
public final class ArchiveListing {
    private final Path archive;
    private final ArchiveFormat format;
    private final List<ArchiveEntry> entries;
    private final boolean openedWithPassword;
    private final long archiveSize;

    public ArchiveListing(Path archive, ArchiveFormat format, List<ArchiveEntry> entries,
                          boolean openedWithPassword, long archiveSize) {
        this.archive = archive;
        this.format = format;
        this.entries = List.copyOf(entries);
        this.openedWithPassword = openedWithPassword;
        this.archiveSize = archiveSize;
    }

    public Path archive() {
        return archive;
    }

    public ArchiveFormat format() {
        return format;
    }

    public List<ArchiveEntry> entries() {
        return entries;
    }

    /** 是否必须提供密码才能打开文件列表（例如加密了文件名的 7z/RAR）。 */
    public boolean openedWithPassword() {
        return openedWithPassword;
    }

    public long archiveSize() {
        return archiveSize;
    }

    public boolean hasEncryptedEntries() {
        for (ArchiveEntry e : entries) {
            if (e.encrypted()) return true;
        }
        return false;
    }

    public boolean needsPassword() {
        return openedWithPassword || hasEncryptedEntries();
    }

    public long totalUncompressedSize() {
        long sum = 0;
        for (ArchiveEntry e : entries) {
            if (!e.directory() && e.size() > 0) sum += e.size();
        }
        return sum;
    }

    public long totalPackedSize() {
        long sum = 0;
        for (ArchiveEntry e : entries) {
            if (e.packedSize() > 0) sum += e.packedSize();
        }
        return sum;
    }

    public int fileCount() {
        int c = 0;
        for (ArchiveEntry e : entries) if (!e.directory()) c++;
        return c;
    }

    public int directoryCount() {
        return entries.size() - fileCount();
    }

    public ArchiveEntry findEntry(String path) {
        for (ArchiveEntry e : entries) {
            if (e.path().equals(path)) return e;
        }
        return null;
    }
}
