package com.zllcy.zip.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 压缩/解压引擎的统一入口，按格式分发到对应后端。
 */
public final class ArchiveService {
    private ArchiveService() {
    }

    /** 识别压缩包格式；文件不存在或格式无法识别时抛出异常。 */
    public static ArchiveFormat resolveFormat(Path archive) throws ArchiveException {
        if (archive == null) throw new ArchiveException(ArchiveException.Kind.NOT_FOUND, "未指定压缩包");
        Path abs = archive.toAbsolutePath().normalize();
        if (!Files.exists(abs)) {
            throw new ArchiveException(ArchiveException.Kind.NOT_FOUND, "找不到文件：" + abs);
        }
        if (Files.isDirectory(abs)) {
            throw new ArchiveException(ArchiveException.Kind.OTHER, "这是一个文件夹，不是压缩包：" + abs);
        }
        ArchiveFormat format = ArchiveFormat.detect(abs);
        if (format == null) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                    "无法识别的压缩格式：" + abs.getFileName());
        }
        return format;
    }

    /** 是否为可识别的压缩包文件（用于界面图标与双击行为）。 */
    public static boolean isArchiveFile(Path file) {
        if (file == null || !Files.isRegularFile(file)) return false;
        try {
            return ArchiveFormat.detect(file) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ list

    public static ArchiveListing list(Path archive) throws ArchiveException {
        return list(archive, null);
    }

    public static ArchiveListing list(Path archive, char[] password) throws ArchiveException {
        ArchiveFormat format = resolveFormat(archive);
        char[] pwd = normalizePassword(password);
        switch (format.backend()) {
            case ZIP4J -> {
                try {
                    return ZipBackend.list(archive, format, pwd);
                } catch (ArchiveException e) {
                    if (e.getKind() != ArchiveException.Kind.UNSUPPORTED) throw e;
                    return SevenZipBackend.list(archive, format, pwd);
                }
            }
            case SEVENZIP -> {
                return SevenZipBackend.list(archive, format, pwd);
            }
            default -> {
                return StreamBackend.list(archive, format);
            }
        }
    }

    // --------------------------------------------------------------- extract

    public static ExtractResult extract(Path archive, ExtractionOptions options, char[] password,
                                        CancellationToken token, ProgressListener listener) throws ArchiveException {
        ArchiveFormat format = resolveFormat(archive);
        char[] pwd = normalizePassword(password);
        ExtractionOptions opts = options == null ? new ExtractionOptions(archive.toAbsolutePath().getParent()) : options;
        CancellationToken cancel = token == null ? new CancellationToken() : token;
        ProgressListener progress = listener == null ? ProgressListener.NOOP : listener;
        switch (format.backend()) {
            case ZIP4J -> {
                try {
                    return ZipBackend.extract(archive, format, opts, pwd, cancel, progress);
                } catch (ArchiveException e) {
                    if (e.getKind() != ArchiveException.Kind.UNSUPPORTED) throw e;
                    return SevenZipBackend.extract(archive, format, opts, pwd, cancel, progress);
                }
            }
            case SEVENZIP -> {
                return SevenZipBackend.extract(archive, format, opts, pwd, cancel, progress);
            }
            default -> {
                return StreamBackend.extract(archive, format, opts, cancel, progress);
            }
        }
    }

    // ---------------------------------------------------------------- create

    public static CompressResult compress(Path output, ArchiveFormat format, CompressionOptions options,
                                          List<Path> sources, CancellationToken token,
                                          ProgressListener listener) throws ArchiveException {
        if (output == null) throw new ArchiveException(ArchiveException.Kind.OTHER, "未指定输出文件");
        if (format == null) throw new ArchiveException(ArchiveException.Kind.OTHER, "未选择压缩格式");
        if (!format.canCreate()) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "不支持创建 " + format.label() + " 格式的压缩包");
        }
        CompressionOptions opts = options == null ? new CompressionOptions() : options;
        if (opts.hasPassword() && !format.canEncrypt()) {
            throw new ArchiveException(ArchiveException.Kind.OTHER, format.label() + " 格式不支持加密");
        }
        CancellationToken cancel = token == null ? new CancellationToken() : token;
        ProgressListener progress = listener == null ? ProgressListener.NOOP : listener;
        Path absOut = output.toAbsolutePath().normalize();
        SourcePlanner.Plan plan = SourcePlanner.plan(sources);
        if (format.isSingleFileOnly()) {
            if (plan.nodes().size() != 1 || plan.nodes().get(0).directory()) {
                throw new ArchiveException(ArchiveException.Kind.OTHER,
                        format.label() + " 格式一次只能压缩一个文件");
            }
        }
        // 输出文件不能位于将被压缩的目录内部（否则会把自己打进压缩包）
        if (plan.nodes().stream().anyMatch(n -> n.directory() && PathUtil.isSameOrInside(n.path(), absOut))) {
            throw new ArchiveException(ArchiveException.Kind.OTHER, "输出文件不能放在要压缩的文件夹里面");
        }
        switch (format.backend()) {
            case ZIP4J -> {
                return ZipBackend.createZip(absOut, opts, plan, cancel, progress);
            }
            case SEVENZIP -> {
                return SevenZipBackend.create7z(absOut, opts, plan, cancel, progress);
            }
            default -> {
                return StreamBackend.create(absOut, format, opts, plan, cancel, progress);
            }
        }
    }

    /** 简化入口：直接按格式生成输出路径（自动使用源文件所在目录）。 */
    public static Path defaultOutputPath(List<Path> sources, ArchiveFormat format) {
        if (sources == null || sources.isEmpty()) return null;
        Path first = sources.get(0).toAbsolutePath().normalize();
        Path dir = first.getParent();
        Path fn = first.getFileName();
        String base = fn == null ? "archive" : fn.toString();
        if (sources.size() > 1) base = (dir == null ? "archive" : dir.getFileName() == null ? "archive" : dir.getFileName().toString());
        if (sources.size() == 1 && !Files.isDirectory(first)) {
            base = ArchiveFormat.baseName(base);
            if (base.isBlank()) base = "archive";
        }
        Path target = dir == null ? Path.of(base + ArchiveFormat.extensionWithDot(format))
                : dir.resolve(base + ArchiveFormat.extensionWithDot(format));
        if (Files.exists(target)) {
            target = PathUtil.uniquePath(target, false, java.util.Set.of());
        }
        return target;
    }

    // ------------------------------------------------------------------ test

    public static TestResult test(Path archive, char[] password, CancellationToken token,
                                  ProgressListener listener) throws ArchiveException {
        ArchiveFormat format = resolveFormat(archive);
        char[] pwd = normalizePassword(password);
        CancellationToken cancel = token == null ? new CancellationToken() : token;
        ProgressListener progress = listener == null ? ProgressListener.NOOP : listener;
        switch (format.backend()) {
            case ZIP4J -> {
                try {
                    return ZipBackend.test(archive, format, pwd, cancel, progress);
                } catch (ArchiveException e) {
                    if (e.getKind() != ArchiveException.Kind.UNSUPPORTED) throw e;
                    return SevenZipBackend.test(archive, format, pwd, cancel, progress);
                }
            }
            case SEVENZIP -> {
                return SevenZipBackend.test(archive, format, pwd, cancel, progress);
            }
            default -> {
                return StreamBackend.test(archive, format, cancel, progress);
            }
        }
    }

    // -------------------------------------------------------- verify password

    /**
     * 验证密码是否正确（用于自动尝试已保存密码 / 保存前确认）。
     *
     * @param listing 之前不带密码或带密码列出内容得到的列表，可为 null；
     *                其中 openedWithPassword() 为 true 表示压缩包的文件头已加密。
     */
    public static boolean verifyPassword(Path archive, char[] password, ArchiveListing listing) throws ArchiveException {
        char[] pwd = normalizePassword(password);
        if (pwd == null) return false;
        ArchiveFormat format = listing != null ? listing.format() : resolveFormat(archive);
        boolean headerEncrypted = listing != null && listing.openedWithPassword();
        return switch (format.backend()) {
            case ZIP4J -> ZipBackend.verifyPassword(archive, format, pwd, headerEncrypted, listing);
            case SEVENZIP -> SevenZipBackend.verifyPassword(archive, format, pwd, headerEncrypted, listing);
            default -> true; // tar/gz 等流式格式不加密
        };
    }

    private static char[] normalizePassword(char[] password) {
        return password == null || password.length == 0 ? null : password;
    }

    /** 读取文件大小，失败返回 -1。 */
    public static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return -1;
        }
    }
}
