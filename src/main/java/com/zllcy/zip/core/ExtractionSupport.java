package com.zllcy.zip.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 解压目标路径解析与冲突处理。供各后端复用。
 */
final class ExtractionSupport {
    private final Path destDir;
    private final ExtractionOptions options;
    private final CancellationToken token;
    private final ConflictResolver resolver;

    private final Set<String> reservedKeys = new HashSet<>();
    private final Set<String> handledDirs = new HashSet<>();
    private final List<String[]> dirRemaps = new ArrayList<>();
    private final List<String> skipPrefixes = new ArrayList<>();
    private final List<String> overwritePrefixes = new ArrayList<>();

    int filesExtracted;
    int directoriesCreated;
    int filesSkipped;
    long bytesWritten;
    final List<String> warnings = new ArrayList<>();

    ExtractionSupport(ExtractionOptions options, CancellationToken token) {
        this.options = options == null ? new ExtractionOptions(Path.of(".")) : options;
        this.destDir = this.options.destination().toAbsolutePath().normalize();
        this.token = token == null ? new CancellationToken() : token;
        this.resolver = this.options.conflictResolver();
    }

    Path destination() {
        return destDir;
    }

    void ensureDestination() throws ArchiveException {
        try {
            if (Files.exists(destDir) && !Files.isDirectory(destDir)) {
                throw new ArchiveException(ArchiveException.Kind.IO, "解压目标不是文件夹：" + destDir);
            }
            Files.createDirectories(destDir);
        } catch (IOException e) {
            throw wrapIo("无法创建解压目标文件夹：" + destDir, e);
        }
    }

    /**
     * 解析一个条目的最终输出路径并处理冲突。返回 null 表示应跳过该项。
     * 会逐级解析父目录，因此压缩包内没有显式目录条目时也能处理文件夹冲突（如整体重命名）。
     */
    Path resolve(String rawRelPath, boolean incomingDirectory) throws ArchiveException {
        token.throwIfCancelled();
        String rel = PathUtil.safeRelPath(rawRelPath);
        if (rel.isEmpty()) {
            warnings.add("跳过路径无效的条目：" + rawRelPath);
            return null;
        }
        String[] segments = rel.split("/");
        StringBuilder rawPrefix = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0) rawPrefix.append('/');
            rawPrefix.append(segments[i]);
            boolean last = i == segments.length - 1;
            String mappedRel = remap(rawPrefix.toString());
            if (matchesAny(mappedRel, skipPrefixes)) {
                if (incomingDirectory) filesSkipped++;
                return null;
            }
            // 注意：rel 已去掉 ..，仍用 resolveSafe 做最终边界校验
            Path target = PathUtil.resolveSafe(destDir, mappedRel);
            if (target == null) {
                warnings.add("跳过不安全的条目路径：" + rawRelPath);
                return null;
            }
            if (!last || incomingDirectory) {
                Path dir = resolveDirectory(mappedRel, target);
                if (dir == null) return null;
                if (last) return dir;
            } else {
                return resolveFile(mappedRel, target);
            }
        }
        return null;
    }

    private Path resolveDirectory(String rel, Path target) throws ArchiveException {
        String key = PathUtil.key(target);
        if (handledDirs.contains(key)) {
            // 本批次已经创建或已处理过的目录（含同包内重复目录条目）
            return target;
        }
        boolean onDisk = Files.exists(target);
        boolean exists = onDisk || reservedKeys.contains(key);
        if (!exists) {
            createDir(target);
            reserve(target);
            handledDirs.add(key);
            return target;
        }

        boolean targetIsDir = onDisk && Files.isDirectory(target);
        // “跳过已存在的文件”策略下，已存在文件夹仍然合并，只跳过其中冲突的文件
        if (targetIsDir && options.overwriteMode() == OverwriteMode.SKIP) {
            reserve(target);
            handledDirs.add(key);
            return target;
        }
        ConflictChoice choice = matchesAny(rel, overwritePrefixes)
                ? ConflictChoice.OVERWRITE
                : decide(target, targetIsDir, true);
        switch (choice) {
            case SKIP -> {
                filesSkipped++;
                skipPrefixes.add(rel);
                return null;
            }
            case OVERWRITE -> {
                if (onDisk && !Files.isDirectory(target)) {
                    try {
                        Files.delete(target);
                    } catch (IOException e) {
                        throw wrapIo("无法替换文件：" + target, e);
                    }
                }
                createDir(target);
                reserve(target);
                handledDirs.add(key);
                if (targetIsDir) overwritePrefixes.add(rel);
                return target;
            }
            case RENAME -> {
                return renameDirectory(rel, target);
            }
            default -> throw new IllegalStateException();
        }
    }

    private Path renameDirectory(String rel, Path target) throws ArchiveException {
        Path renamed = PathUtil.uniquePath(target, true, reservedKeys);
        String newRel = toRel(renamed);
        dirRemaps.add(new String[]{rel, newRel});
        createDir(renamed);
        reserve(renamed);
        handledDirs.add(PathUtil.key(renamed));
        return renamed;
    }

    private Path resolveFile(String rel, Path target) throws ArchiveException {
        boolean exists = Files.exists(target) || reservedKeys.contains(PathUtil.key(target));
        if (!exists) {
            reserve(target);
            return target;
        }
        ConflictChoice choice = matchesAny(rel, overwritePrefixes)
                ? ConflictChoice.OVERWRITE
                : decide(target, Files.isDirectory(target), false);
        switch (choice) {
            case SKIP -> {
                filesSkipped++;
                return null;
            }
            case OVERWRITE -> {
                if (Files.exists(target)) {
                    try {
                        PathUtil.deleteRecursively(target);
                    } catch (IOException e) {
                        throw wrapIo("无法替换已存在的文件：" + target, e);
                    }
                }
                reserve(target);
                return target;
            }
            case RENAME -> {
                Path renamed = PathUtil.uniquePath(target, false, reservedKeys);
                reserve(renamed);
                return renamed;
            }
            default -> throw new IllegalStateException();
        }
    }

    private static boolean matchesAny(String rel, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (rel.equals(prefix) || rel.startsWith(prefix + "/")) return true;
        }
        return false;
    }

    private ConflictChoice decide(Path target, boolean targetIsDir, boolean incomingDir) throws ArchiveException {
        OverwriteMode mode = options.overwriteMode();
        if (mode == OverwriteMode.OVERWRITE) return ConflictChoice.OVERWRITE;
        if (mode == OverwriteMode.SKIP) return ConflictChoice.SKIP;
        if (mode == OverwriteMode.RENAME) return ConflictChoice.RENAME;
        // ASK
        ConflictChoice choice = resolver == null ? ConflictChoice.RENAME
                : resolver.resolve(target, targetIsDir, incomingDir);
        token.throwIfCancelled();
        return choice == null ? ConflictChoice.RENAME : choice;
    }

    private void createDir(Path dir) throws ArchiveException {
        try {
            if (!Files.isDirectory(dir)) {
                Files.createDirectories(dir);
                directoriesCreated++;
            }
        } catch (IOException e) {
            throw wrapIo("无法创建文件夹：" + dir, e);
        }
    }

    void ensureParent(Path target) throws ArchiveException {
        try {
            Path parent = target.getParent();
            if (parent != null) Files.createDirectories(parent);
        } catch (IOException e) {
            throw wrapIo("无法创建文件夹：" + (target.getParent() == null ? target : target.getParent()), e);
        }
    }

    void reserve(Path target) {
        reservedKeys.add(PathUtil.key(target));
    }

    void countExtractedFile(long bytes) {
        filesExtracted++;
        bytesWritten += bytes;
    }

    private String remap(String rel) {
        String cur = rel;
        for (int round = 0; round < 8; round++) {
            boolean changed = false;
            for (String[] remap : dirRemaps) {
                String oldP = remap[0];
                String newP = remap[1];
                if (cur.equals(oldP)) {
                    cur = newP;
                    changed = true;
                } else if (cur.startsWith(oldP + "/")) {
                    cur = newP + cur.substring(oldP.length());
                    changed = true;
                }
            }
            if (!changed) break;
        }
        return cur;
    }

    private String toRel(Path target) {
        return destDir.relativize(target.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    ExtractResult toResult() {
        return new ExtractResult(filesExtracted, directoriesCreated, filesSkipped, bytesWritten, List.copyOf(warnings));
    }

    static ArchiveException wrapIo(String message, IOException e) {
        if (e instanceof java.nio.file.AccessDeniedException) {
            return new ArchiveException(ArchiveException.Kind.ACCESS_DENIED, message + "（没有权限）", e);
        }
        if (e instanceof java.nio.file.FileAlreadyExistsException) {
            return new ArchiveException(ArchiveException.Kind.IO, message + "（同名文件已存在）", e);
        }
        String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        return new ArchiveException(ArchiveException.Kind.IO, message + "（" + detail + "）", e);
    }
}
