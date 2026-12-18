package com.zllcy.zip.core;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Set;

/** 路径安全处理与文件工具。 */
public final class PathUtil {
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    private static final String ILLEGAL_WINDOWS = "<>:\"|?*";
    private static final Set<String> RESERVED_WINDOWS = Set.of(
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9");

    private PathUtil() {
    }

    public static boolean isWindows() {
        return WINDOWS;
    }

    /**
     * 将压缩包内的原始条目路径规范化为安全的相对路径（'/' 分隔，无首尾斜杠，无 "." / ".."）。
     * 任何试图逃逸到根目录之上的 ".." 都会被丢弃。返回空串表示条目路径无效。
     */
    public static String safeRelPath(String raw) {
        if (raw == null) return "";
        String s = raw.replace('\\', '/');
        // 去掉 Windows 盘符，如 C: 或 C:/...
        if (s.length() >= 2 && s.charAt(1) == ':' && Character.isLetter(s.charAt(0))) {
            s = s.substring(2);
        }
        Deque<String> stack = new ArrayDeque<>();
        for (String seg : s.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) {
                if (!stack.isEmpty()) stack.removeLast();
                continue;
            }
            // 去除控制字符
            StringBuilder clean = new StringBuilder(seg.length());
            for (int i = 0; i < seg.length(); i++) {
                char c = seg.charAt(i);
                if (c >= 0x20 && c != 0x7F) clean.append(c);
            }
            String c = clean.toString();
            if (!c.isEmpty() && !c.equals(".") && !c.equals("..")) stack.addLast(c);
        }
        return String.join("/", stack);
    }

    /** 将相对路径解析到目标目录下，并确保不会逃逸出目标目录。 */
    public static Path resolveSafe(Path destDir, String relPath) {
        String rel = safeRelPath(relPath);
        if (rel.isEmpty()) return null;
        Path base = destDir.toAbsolutePath().normalize();
        Path target = base;
        for (String seg : rel.split("/")) {
            String safe = platformSafeSegment(seg);
            if (safe.isEmpty()) continue;
            target = target.resolve(safe);
        }
        target = target.normalize();
        if (!target.startsWith(base) || target.equals(base)) return null;
        return target;
    }

    /** 让单个路径片段在 Windows 上合法（替换非法字符、保留设备名等）。 */
    public static String platformSafeSegment(String seg) {
        if (!WINDOWS) return seg;
        String s = seg;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append(c < 0x20 || ILLEGAL_WINDOWS.indexOf(c) >= 0 ? '_' : c);
        }
        s = sb.toString();
        // Windows 不允许文件名以空格或点结尾
        int end = s.length();
        while (end > 0 && (s.charAt(end - 1) == ' ' || s.charAt(end - 1) == '.')) end--;
        s = s.substring(0, end);
        if (s.isEmpty()) return "_";
        int dot = s.indexOf('.');
        String stem = (dot < 0 ? s : s.substring(0, dot)).toUpperCase(Locale.ROOT);
        if (RESERVED_WINDOWS.contains(stem)) s = "_" + s;
        return s;
    }

    /** 对文件系统路径做完整性校验，保证 target 是 base 的后代。 */
    public static boolean isInside(Path base, Path target) {
        Path b = base.toAbsolutePath().normalize();
        Path t = target.toAbsolutePath().normalize();
        return t.startsWith(b) && !t.equals(b);
    }

    /** 判断某个文件系统路径是否位于某个目录（或等于该目录）之内。 */
    public static boolean isSameOrInside(Path dir, Path candidate) {
        Path d = dir.toAbsolutePath().normalize();
        Path c = candidate.toAbsolutePath().normalize();
        return c.startsWith(d);
    }

    /**
     * 生成不冲突的路径："name.txt" -> "name (1).txt"；目录 "dir" -> "dir (1)"。
     * reservedKeys 中的路径（不区分大小写）也视为已占用。
     */
    public static Path uniquePath(Path target, boolean directory, Set<String> reservedKeys) {
        if (!existsOrReserved(target, reservedKeys)) return target;
        Path parent = target.getParent();
        String name = target.getFileName().toString();
        String stem = name;
        String ext = "";
        if (!directory) {
            int dot = name.lastIndexOf('.');
            if (dot > 0) {
                stem = name.substring(0, dot);
                ext = name.substring(dot);
            }
        }
        for (int i = 1; i < 100000; i++) {
            Path candidate = parent.resolve(stem + " (" + i + ")" + ext);
            if (!existsOrReserved(candidate, reservedKeys)) return candidate;
        }
        return parent.resolve(stem + " (" + System.nanoTime() + ")" + ext);
    }

    public static boolean existsOrReserved(Path target, Set<String> reservedKeys) {
        if (reservedKeys != null && reservedKeys.contains(key(target))) return true;
        return Files.exists(target);
    }

    public static String key(Path path) {
        String s = path.toAbsolutePath().normalize().toString();
        return WINDOWS ? s.toLowerCase(Locale.ROOT) : s;
    }

    /** 递归删除文件或目录（不跟随符号链接）。不存在时直接返回。 */
    public static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return;
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) {
            deleteFile(path);
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                deleteFile(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) throw exc;
                deleteFile(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static void deleteFile(Path file) throws IOException {
        try {
            Files.deleteIfExists(file);
        } catch (AccessDeniedException e) {
            // 只读文件：去掉只读属性后重试一次
            if (file.toFile().setWritable(true)) {
                Files.deleteIfExists(file);
            } else {
                throw e;
            }
        }
    }

    /** 删除文件/目录并把底层 IOException 转换为友好的 ArchiveException。 */
    public static void deleteRecursively(Path path, String what) throws ArchiveException {
        try {
            deleteRecursively(path);
        } catch (NoSuchFileException ignored) {
        } catch (AccessDeniedException e) {
            throw new ArchiveException(ArchiveException.Kind.ACCESS_DENIED, "没有权限删除" + what + "：" + path, e);
        } catch (IOException e) {
            throw new ArchiveException(ArchiveException.Kind.IO, "删除" + what + "失败：" + path + "（" + e.getMessage() + "）", e);
        }
    }

    public static void setLastModifiedQuietly(Path path, long millis) {
        if (millis <= 0) return;
        try {
            Files.setLastModifiedTime(path, FileTime.fromMillis(millis));
        } catch (Exception ignored) {
        }
    }

    /** 将路径转为显示用的反斜杠形式（仅在 Windows 上转换）。 */
    public static String displayPath(Path path) {
        String s = path.toAbsolutePath().normalize().toString();
        return WINDOWS ? s : s;
    }

    /** 清理路径中的 "." 与 ".."，返回绝对规范路径（不要求文件存在）。 */
    public static Path normalizeAbsolute(Path path) {
        return path.toAbsolutePath().normalize();
    }

    public static String formatSize(long bytes) {
        if (bytes < 0) return "—";
        if (bytes < 1024) return bytes + " B";
        double v = bytes;
        String[] units = {"KB", "MB", "GB", "TB"};
        int idx = -1;
        do {
            v /= 1024.0;
            idx++;
        } while (v >= 1024 && idx < units.length - 1);
        if (v >= 100) return String.format(Locale.ROOT, "%.0f %s", v, units[idx]);
        if (v >= 10) return String.format(Locale.ROOT, "%.1f %s", v, units[idx]);
        return String.format(Locale.ROOT, "%.2f %s", v, units[idx]);
    }
}
