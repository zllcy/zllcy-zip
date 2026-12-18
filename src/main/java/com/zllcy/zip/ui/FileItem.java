package com.zllcy.zip.ui;

import com.zllcy.zip.core.ArchiveEntry;
import com.zllcy.zip.core.ArchiveFormat;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;

import java.util.Locale;

/** 列表中的一行：文件系统中的文件，或压缩包内的条目。 */
public final class FileItem {
    private final String name;
    private final String path;
    private final boolean directory;
    private final long size;
    private final long packedSize;
    private final long modified;
    private final String kind;
    private final boolean archive;
    private final boolean encrypted;
    private final ArchiveFormat format;
    private final boolean synthetic;

    public FileItem(String name, String path, boolean directory, long size, long packedSize, long modified,
                    String kind, boolean archive, boolean encrypted, ArchiveFormat format, boolean synthetic) {
        this.name = name;
        this.path = path;
        this.directory = directory;
        this.size = size;
        this.packedSize = packedSize;
        this.modified = modified;
        this.kind = kind;
        this.archive = archive;
        this.encrypted = encrypted;
        this.format = format;
        this.synthetic = synthetic;
    }

    public String name() {
        return name;
    }

    public String path() {
        return path;
    }

    public boolean isDirectory() {
        return directory;
    }

    public long size() {
        return size;
    }

    public long packedSize() {
        return packedSize;
    }

    public long modified() {
        return modified;
    }

    public String kind() {
        return kind;
    }

    public boolean isArchive() {
        return archive;
    }

    public boolean isEncrypted() {
        return encrypted;
    }

    public ArchiveFormat format() {
        return format;
    }

    public boolean isSynthetic() {
        return synthetic;
    }

    public static FileItem dir(String name, String path, long modified, boolean synthetic) {
        return new FileItem(name, path, true, 0, 0, modified, "文件夹", false, false, null, synthetic);
    }

    public static FileItem archiveFile(String name, String path, long size, long packedSize, long modified,
                                       ArchiveEntry entry, ArchiveFormat format, boolean synthetic) {
        boolean entryEncrypted = entry != null && entry.encrypted();
        ArchiveFormat nested = ArchiveFormat.fromName(name);
        String kind = nested != null ? nested.label() + " 压缩包" : kindForFileName(name, null);
        if (entryEncrypted) kind += "（已加密）";
        return new FileItem(name, path, false, size, packedSize, modified, kind, nested != null,
                entryEncrypted, nested != null ? nested : format, synthetic);
    }

    /** 根据文件扩展名推断显示图标与类型名称。 */
    public static String kindForFileName(String name, ArchiveFormat format) {
        if (format != null) return format.label() + " 压缩包";
        String lower = name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        String ext = dot >= 0 ? lower.substring(dot + 1) : "";
        return switch (ext) {
            case "txt", "md", "log", "ini", "cfg", "conf", "json", "xml", "yaml", "yml", "csv" -> "文本文档";
            case "png", "jpg", "jpeg", "gif", "bmp", "webp", "ico", "svg", "tif", "tiff", "heic" -> "图片";
            case "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts" -> "视频";
            case "mp3", "wav", "flac", "aac", "ogg", "wma", "m4a" -> "音频";
            case "pdf" -> "PDF 文档";
            case "doc", "docx", "wps" -> "Word 文档";
            case "xls", "xlsx", "et" -> "Excel 表格";
            case "ppt", "pptx", "dps" -> "PowerPoint 演示文稿";
            case "exe", "msi", "bat", "cmd", "com" -> "应用程序";
            case "dll", "sys" -> "系统文件";
            case "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst" -> "压缩文件";
            default -> "文件";
        };
    }

    public static String iconNameFor(FileItem item) {
        if (item.directory) return "folder";
        if (item.archive) return "archive";
        String lower = item.name.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        String ext = dot >= 0 ? lower.substring(dot + 1) : "";
        return switch (ext) {
            case "png", "jpg", "jpeg", "gif", "bmp", "webp", "ico", "svg", "tif", "tiff", "heic" -> "image";
            case "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v" -> "movie";
            case "mp3", "wav", "flac", "aac", "ogg", "wma", "m4a" -> "music";
            case "exe", "msi" -> "computer";
            default -> "file";
        };
    }

    /** 单元格中的图标 + 名称 + 加密标记。 */
    public Node iconNode() {
        String icon = iconNameFor(this);
        String cls = directory ? "icon-folder" : archive ? "icon-archive" : switch (icon) {
            case "image" -> "icon-image";
            case "movie" -> "icon-movie";
            case "music" -> "icon-music";
            default -> "icon-file";
        };
        Node main = Icons.of(icon, 18, cls);
        if (encrypted && !directory) {
            HBox box = new HBox(1, main, Icons.of("lock", 11, "icon-lock"));
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            return box;
        }
        return main;
    }

    public Label nameLabel() {
        Label l = new Label(name);
        l.getStyleClass().add("name-label");
        return l;
    }
}
