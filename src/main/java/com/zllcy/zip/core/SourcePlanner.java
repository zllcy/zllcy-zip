package com.zllcy.zip.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 把待压缩的文件/文件夹展开为有序条目列表（目录在前，文件名排序），
 * 并处理顶层重名（例如同时选中 C:\a\data.txt 与 D:\b\data.txt）。
 */
public final class SourcePlanner {
    public record SourceNode(Path path, String entryName, boolean directory, long size, long modified) {
    }

    public static final class Plan {
        private final List<SourceNode> nodes;
        private final long totalBytes;
        private final int fileCount;
        private final int dirCount;
        private final List<String> warnings;

        Plan(List<SourceNode> nodes, long totalBytes, int fileCount, int dirCount, List<String> warnings) {
            this.nodes = List.copyOf(nodes);
            this.totalBytes = totalBytes;
            this.fileCount = fileCount;
            this.dirCount = dirCount;
            this.warnings = List.copyOf(warnings);
        }

        public List<SourceNode> nodes() {
            return nodes;
        }

        public long totalBytes() {
            return totalBytes;
        }

        public int fileCount() {
            return fileCount;
        }

        public int dirCount() {
            return dirCount;
        }

        public List<String> warnings() {
            return warnings;
        }

        public int entryCount() {
            return nodes.size();
        }
    }

    private SourcePlanner() {
    }

    public static Plan plan(List<Path> sources) throws ArchiveException {
        if (sources == null || sources.isEmpty()) {
            throw new ArchiveException(ArchiveException.Kind.OTHER, "没有选择要压缩的文件");
        }
        List<SourceNode> nodes = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> usedRootNames = new HashSet<>();
        long[] totals = new long[3]; // bytes, files, dirs

        for (Path source : sources) {
            Path abs = source.toAbsolutePath().normalize();
            BasicFileAttributes attr;
            try {
                attr = Files.readAttributes(abs, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (java.nio.file.NoSuchFileException e) {
                throw new ArchiveException(ArchiveException.Kind.NOT_FOUND, "找不到文件或文件夹：" + abs, e);
            } catch (IOException e) {
                throw ExtractionSupport.wrapIo("无法读取：" + abs, e);
            }
            Path fn = abs.getFileName();
            String baseName = fn == null ? abs.getRoot() != null ? "root" : abs.toString() : fn.toString();
            String rootName = uniqueRootName(baseName, attr.isDirectory(), usedRootNames);
            addTree(abs, rootName, nodes, totals, warnings, true);
        }
        return new Plan(nodes, totals[0], (int) totals[1], (int) totals[2], warnings);
    }

    private static String uniqueRootName(String base, boolean dir, Set<String> used) {
        String key = base.toLowerCase(Locale.ROOT);
        if (used.add(key)) return base;
        String stem = base;
        String ext = "";
        if (!dir) {
            int dot = base.lastIndexOf('.');
            if (dot > 0) {
                stem = base.substring(0, dot);
                ext = base.substring(dot);
            }
        }
        for (int i = 2; i < 100000; i++) {
            String candidate = stem + " (" + i + ")" + ext;
            if (used.add(candidate.toLowerCase(Locale.ROOT))) return candidate;
        }
        throw new IllegalStateException("无法生成唯一名称");
    }

    private static void addTree(Path path, String entryName, List<SourceNode> nodes, long[] totals,
                                List<String> warnings, boolean root) throws ArchiveException {
        BasicFileAttributes attr;
        try {
            attr = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (IOException e) {
            throw ExtractionSupport.wrapIo("无法读取：" + path, e);
        }
        if (attr.isSymbolicLink()) {
            warnings.add("已跳过符号链接：" + path);
            return;
        }
        long mtime = attr.lastModifiedTime().toMillis();
        if (attr.isDirectory()) {
            nodes.add(new SourceNode(path, entryName, true, 0, mtime));
            totals[2]++;
            List<Path> children = new ArrayList<>();
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(path)) {
                for (Path child : ds) children.add(child);
            } catch (java.nio.file.AccessDeniedException e) {
                throw new ArchiveException(ArchiveException.Kind.ACCESS_DENIED, "没有权限读取文件夹：" + path, e);
            } catch (IOException e) {
                throw ExtractionSupport.wrapIo("无法读取文件夹：" + path, e);
            }
            children.sort(CHILD_ORDER);
            for (Path child : children) {
                Path fn = child.getFileName();
                if (fn == null) continue;
                addTree(child, entryName + "/" + fn, nodes, totals, warnings, false);
            }
        } else if (attr.isRegularFile()) {
            nodes.add(new SourceNode(path, entryName, false, attr.size(), mtime));
            totals[1]++;
            totals[0] += attr.size();
        } else if (root) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "不支持压缩此类型的文件：" + path);
        } else {
            warnings.add("已跳过特殊文件：" + path);
        }
    }

    private static final Comparator<Path> CHILD_ORDER = (a, b) -> {
        Path na = a.getFileName();
        Path nb = b.getFileName();
        String sa = na == null ? "" : na.toString();
        String sb = nb == null ? "" : nb.toString();
        boolean da = Files.isDirectory(a, LinkOption.NOFOLLOW_LINKS);
        boolean db = Files.isDirectory(b, LinkOption.NOFOLLOW_LINKS);
        if (da != db) return da ? -1 : 1;
        return String.CASE_INSENSITIVE_ORDER.compare(sa, sb);
    };
}
