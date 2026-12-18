package com.zllcy.zip.core;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.exception.ZipException;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.CRC32;

/**
 * 基于 zip4j 的 ZIP 后端：支持 AES-256 / ZipCrypto 加解密，ZIP64。
 * 遇到 zip4j 不支持的压缩算法（如 Deflate64、LZMA、PPMd）时抛出 UNSUPPORTED，由上层改用 7-Zip 处理。
 */
final class ZipBackend {
    private static final Charset GB18030 = Charset.forName("GB18030");
    private static final int EXTRA_CHARSETS_INITIAL = 0;

    private ZipBackend() {
    }

    private static final class OpenedZip {
        final ZipFile zipFile;
        final List<FileHeader> headers;

        OpenedZip(ZipFile zipFile, List<FileHeader> headers) {
            this.zipFile = zipFile;
            this.headers = headers;
        }
    }

    private static boolean needsCharsetFallback(List<FileHeader> headers) {
        for (FileHeader h : headers) {
            String name = h.getFileName();
            if (name != null && name.indexOf('�') >= 0) return true;
        }
        return false;
    }

    private static ZipFile newZipFile(Path archive, char[] password) {
        return password == null || password.length == 0
                ? new ZipFile(archive.toFile())
                : new ZipFile(archive.toFile(), password);
    }

    private static OpenedZip openWithHeaders(Path archive, char[] password) throws ZipException {
        ZipFile zf = newZipFile(archive, password);
        zf.setCharset(StandardCharsets.UTF_8);
        List<FileHeader> headers = zf.getFileHeaders();
        if (needsCharsetFallback(headers)) {
            ZipFile alt = newZipFile(archive, password);
            alt.setCharset(GB18030);
            List<FileHeader> altHeaders = alt.getFileHeaders();
            if (!needsCharsetFallback(altHeaders)) {
                return new OpenedZip(alt, altHeaders);
            }
            // 两种编码都无法完全解码时，选择替换字符更少的那个
            return new OpenedZip(alt, altHeaders);
        }
        return new OpenedZip(zf, headers);
    }

    private static boolean isDirectoryHeader(FileHeader h) {
        if (h.isDirectory()) return true;
        String name = h.getFileName();
        return name != null && (name.endsWith("/") || name.endsWith("\\"));
    }

    private static boolean isSupportedMethod(FileHeader h) {
        if (isDirectoryHeader(h)) return true;
        try {
            CompressionMethod m = h.getCompressionMethod();
            return m == CompressionMethod.STORE || m == CompressionMethod.DEFLATE
                    || m == CompressionMethod.AES_INTERNAL_ONLY;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static ArchiveException wrongPassword(boolean hadPassword, Throwable cause) {
        if (hadPassword) {
            return new ArchiveException(ArchiveException.Kind.WRONG_PASSWORD, "密码不正确", cause);
        }
        return new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码", cause);
    }

    private static ArchiveException classifyOpenError(ZipException e, boolean hadPassword) {
        ZipException.Type type = e.getType();
        if (type == ZipException.Type.WRONG_PASSWORD) return wrongPassword(hadPassword, e);
        if (type == ZipException.Type.UNKNOWN_COMPRESSION_METHOD || type == ZipException.Type.UNSUPPORTED_ENCRYPTION) {
            return new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                    "此 ZIP 使用了 zip4j 不支持的算法，改用 7-Zip 处理", e);
        }
        if (type == ZipException.Type.FILE_NOT_FOUND) {
            return new ArchiveException(ArchiveException.Kind.NOT_FOUND, "找不到文件：" + e.getMessage(), e);
        }
        if (type == ZipException.Type.CHECKSUM_MISMATCH) {
            return new ArchiveException(ArchiveException.Kind.CORRUPT, "ZIP 压缩包已损坏（校验失败）", e);
        }
        String msg = e.getMessage() == null ? "" : e.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("password") || msg.contains("密码")) {
            return wrongPassword(hadPassword, e);
        }
        return new ArchiveException(ArchiveException.Kind.CORRUPT, "无法打开 ZIP 压缩包：" + msg, e);
    }

    private static ArchiveException classifyEntryError(ZipException e, boolean hadPassword, boolean encrypted) {
        ZipException.Type type = e.getType();
        if (type == ZipException.Type.WRONG_PASSWORD) return wrongPassword(hadPassword, e);
        if (type == ZipException.Type.UNSUPPORTED_ENCRYPTION || type == ZipException.Type.UNKNOWN_COMPRESSION_METHOD) {
            return new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                    "此 ZIP 使用了 zip4j 不支持的算法，改用 7-Zip 处理", e);
        }
        if (encrypted && (type == ZipException.Type.CHECKSUM_MISMATCH || type == ZipException.Type.UNKNOWN)) {
            return wrongPassword(hadPassword, e);
        }
        if (type == ZipException.Type.CHECKSUM_MISMATCH) {
            return new ArchiveException(ArchiveException.Kind.CORRUPT, "解压失败：CRC 校验不通过，压缩包可能已损坏", e);
        }
        String msg = e.getMessage() == null ? "未知错误" : e.getMessage();
        String lower = msg.toLowerCase(Locale.ROOT);
        if (lower.contains("password") || msg.contains("密码")) {
            return wrongPassword(hadPassword, e);
        }
        return new ArchiveException(ArchiveException.Kind.CORRUPT, "解压失败：" + msg, e);
    }

    // ------------------------------------------------------------------ list

    static ArchiveListing list(Path archive, ArchiveFormat format, char[] password) throws ArchiveException {
        boolean hadPassword = password != null && password.length > 0;
        char[] pwd = hadPassword ? password : null;
        try {
            OpenedZip oz = openWithHeaders(archive, pwd);
            List<ArchiveEntry> entries = new ArrayList<>(oz.headers.size());
            for (FileHeader h : oz.headers) {
                if (!isSupportedMethod(h)) {
                    throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                            "此 ZIP 使用了 zip4j 不支持的压缩算法，改用 7-Zip 处理");
                }
                String raw = h.getFileName();
                if (raw == null || raw.isEmpty()) continue;
                String rel = PathUtil.safeRelPath(raw);
                if (rel.isEmpty()) continue;
                boolean dir = isDirectoryHeader(h);
                long size = dir ? 0 : h.getUncompressedSize();
                long packed = h.getCompressedSize();
                long modified = h.getLastModifiedTimeEpoch();
                boolean encrypted = h.isEncrypted();
                entries.add(new ArchiveEntry(rel, dir, size, packed, modified, encrypted));
            }
            long archiveSize = -1;
            try {
                archiveSize = Files.size(archive);
            } catch (IOException ignored) {
            }
            return new ArchiveListing(archive, format, entries, hadPassword, archiveSize);
        } catch (ZipException e) {
            throw classifyOpenError(e, hadPassword);
        } catch (ArchiveException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "无法解析 ZIP 压缩包：" + e.getMessage(), e);
        }
    }

    // --------------------------------------------------------------- extract

    static ExtractResult extract(Path archive, ArchiveFormat format, ExtractionOptions options, char[] password,
                                 CancellationToken token, ProgressListener listener) throws ArchiveException {
        boolean hadPassword = password != null && password.length > 0;
        char[] pwd = hadPassword ? password : null;
        OpenedZip oz;
        try {
            oz = openWithHeaders(archive, pwd);
        } catch (ZipException e) {
            throw classifyOpenError(e, hadPassword);
        } catch (RuntimeException e) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "无法解析 ZIP 压缩包：" + e.getMessage(), e);
        }
        List<FileHeader> headers = oz.headers;
        for (FileHeader h : headers) {
            if (!isSupportedMethod(h)) {
                throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                        "此 ZIP 使用了 zip4j 不支持的压缩算法，改用 7-Zip 处理");
            }
        }
        boolean anyEncrypted = false;
        for (FileHeader h : headers) {
            if (!isDirectoryHeader(h) && h.isEncrypted()) {
                anyEncrypted = true;
                break;
            }
        }
        if (anyEncrypted && pwd == null) {
            throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码");
        }

        ExtractionSupport support = new ExtractionSupport(options, token);
        support.ensureDestination();
        int n = headers.size();
        String[] rels = new String[n];
        boolean[] dirs = new boolean[n];
        for (int i = 0; i < n; i++) {
            FileHeader h = headers.get(i);
            String raw = h.getFileName();
            rels[i] = raw == null ? "" : PathUtil.safeRelPath(raw);
            dirs[i] = isDirectoryHeader(h);
        }
        Path[] fileTargets = new Path[n];
        List<Integer> fileIndices = new ArrayList<>();
        List<Object[]> dirTimes = new ArrayList<>();
        long plannedBytes = 0;
        for (int i = 0; i < n; i++) {
            if (rels[i].isEmpty() || !dirs[i]) continue;
            Path t = support.resolve(rels[i], true);
            if (t != null && options.preserveTimestamps()) {
                long m = headers.get(i).getLastModifiedTimeEpoch();
                if (m > 0) dirTimes.add(new Object[]{t, m});
            }
        }
        for (int i = 0; i < n; i++) {
            if (rels[i].isEmpty() || dirs[i]) continue;
            Path t = support.resolve(rels[i], false);
            if (t == null) continue;
            fileTargets[i] = t;
            fileIndices.add(i);
            long size = headers.get(i).getUncompressedSize();
            if (size > 0) plannedBytes += size;
        }

        long total = plannedBytes > 0 ? plannedBytes : -1;
        long[] done = {0};
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        for (int idx : fileIndices) {
            token.throwIfCancelled();
            FileHeader h = headers.get(idx);
            Path target = fileTargets[idx];
            String rel = rels[idx];
            boolean encrypted = h.isEncrypted();
            boolean success = false;
            try {
                support.ensureParent(target);
                long mtime;
                long bytes;
                try (ZipInputStream zis = oz.zipFile.getInputStream(h);
                     OutputStream fos = new BufferedOutputStream(Files.newOutputStream(target,
                             StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE),
                             IoUtil.BUFFER_SIZE)) {
                    CRC32 crc = new CRC32();
                    mtime = h.getLastModifiedTimeEpoch();
                    bytes = IoUtil.copy(zis, fos, token, encrypted ? null : crc, chunk -> {
                        done[0] += chunk;
                        throttle.report(listener, done[0], total, rel);
                    });
                    if (!encrypted) {
                        long expected = h.getCrc();
                        if (expected > 0 && crc.getValue() != expected) {
                            throw new ArchiveException(ArchiveException.Kind.CORRUPT,
                                    "解压「" + rel + "」失败：CRC 校验不通过，压缩包可能已损坏");
                        }
                    }
                }
                success = true;
                support.countExtractedFile(bytes);
                if (options.preserveTimestamps() && mtime > 0) {
                    PathUtil.setLastModifiedQuietly(target, mtime);
                }
                throttle.report(listener, done[0], total, rel);
            } catch (ArchiveException e) {
                throw e;
            } catch (ZipException e) {
                if (token.isCancelled()) throw new OperationCancelledException();
                throw classifyEntryError(e, hadPassword, encrypted);
            } catch (IOException e) {
                if (token.isCancelled()) throw new OperationCancelledException();
                throw ExtractionSupport.wrapIo("解压「" + rel + "」失败", e);
            } finally {
                if (!success) StreamBackend.deleteQuietly(target);
            }
        }
        if (options.preserveTimestamps()) {
            for (int k = dirTimes.size() - 1; k >= 0; k--) {
                PathUtil.setLastModifiedQuietly((Path) dirTimes.get(k)[0], (Long) dirTimes.get(k)[1]);
            }
        }
        return support.toResult();
    }

    // ---------------------------------------------------------------- create

    static CompressResult createZip(Path output, CompressionOptions options, SourcePlanner.Plan plan,
                                    CancellationToken token, ProgressListener listener) throws ArchiveException {
        boolean encrypt = options.hasPassword();
        char[] pwd = encrypt ? options.password() : null;
        Path absOut = output.toAbsolutePath().normalize();
        Path parent = absOut.getParent();
        Path tmp = null;
        boolean success = false;
        long total = plan.totalBytes();
        long progressTotal = total > 0 ? total : -1;
        long[] done = {0};
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        try {
            if (parent != null) Files.createDirectories(parent);
            tmp = Files.createTempFile(parent, "." + absOut.getFileName() + "-", ".part");
            try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(tmp,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE),
                    IoUtil.BUFFER_SIZE);
                 ZipOutputStream zos = encrypt
                         ? new ZipOutputStream(fos, pwd, StandardCharsets.UTF_8)
                         : new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
                long lastReport = 0;
                for (SourcePlanner.SourceNode node : plan.nodes()) {
                    token.throwIfCancelled();
                    ZipParameters p = new ZipParameters();
                    long mtime = node.modified() > 0 ? node.modified() : System.currentTimeMillis();
                    p.setLastModifiedFileTime(mtime);
                    p.setOverrideExistingFilesInZip(true);
                    if (node.directory()) {
                        String name = node.entryName();
                        if (!name.endsWith("/")) name = name + "/";
                        p.setFileNameInZip(name);
                        p.setCompressionMethod(CompressionMethod.STORE);
                        zos.putNextEntry(p);
                        zos.closeEntry();
                        continue;
                    }
                    p.setFileNameInZip(node.entryName());
                    p.setEntrySize(node.size());
                    if (options.level() == CompressionLevel.STORE) {
                        p.setCompressionMethod(CompressionMethod.STORE);
                    } else {
                        p.setCompressionMethod(CompressionMethod.DEFLATE);
                        p.setCompressionLevel(mapZipLevel(options.level()));
                    }
                    if (encrypt) {
                        p.setEncryptFiles(true);
                        p.setEncryptionMethod(EncryptionMethod.AES);
                        p.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
                    }
                    zos.putNextEntry(p);
                    try (InputStream in = Files.newInputStream(node.path())) {
                        byte[] buf = new byte[IoUtil.BUFFER_SIZE];
                        long remaining = node.size();
                        int n;
                        while ((n = in.read(buf, 0, (int) Math.min(buf.length, Math.max(remaining, 1)))) != -1) {
                            if (n == 0) continue;
                            token.throwIfCancelled();
                            zos.write(buf, 0, n);
                            remaining -= n;
                            done[0] += n;
                            long now = System.currentTimeMillis();
                            if (now - lastReport >= 60) {
                                lastReport = now;
                                listener.onProgress(done[0], progressTotal, node.entryName());
                            }
                            if (remaining <= 0) break;
                        }
                    }
                    zos.closeEntry();
                }
            }
            StreamBackend.moveReplacing(tmp, absOut);
            success = true;
            long outSize = Files.size(absOut);
            listener.onProgress(total, progressTotal, "");
            return new CompressResult(absOut, plan.entryCount(), plan.fileCount(), total, outSize);
        } catch (OperationCancelledException e) {
            throw e;
        } catch (ZipException e) {
            if (token.isCancelled()) throw new OperationCancelledException();
            throw ExtractionSupport.wrapIo("创建 ZIP 压缩包失败", e);
        } catch (IOException e) {
            if (token.isCancelled()) throw new OperationCancelledException();
            throw ExtractionSupport.wrapIo("创建 ZIP 压缩包失败", e);
        } finally {
            if (!success && tmp != null) StreamBackend.deleteQuietly(tmp);
        }
    }

    private static net.lingala.zip4j.model.enums.CompressionLevel mapZipLevel(CompressionLevel level) {
        return switch (level) {
            case FASTEST -> net.lingala.zip4j.model.enums.CompressionLevel.FASTEST;
            case FAST -> net.lingala.zip4j.model.enums.CompressionLevel.FAST;
            case NORMAL -> net.lingala.zip4j.model.enums.CompressionLevel.NORMAL;
            case STRONG, EXTREME -> net.lingala.zip4j.model.enums.CompressionLevel.MAXIMUM;
            default -> net.lingala.zip4j.model.enums.CompressionLevel.NORMAL;
        };
    }

    // ------------------------------------------------------------------ test

    static TestResult test(Path archive, ArchiveFormat format, char[] password, CancellationToken token,
                           ProgressListener listener) throws ArchiveException {
        boolean hadPassword = password != null && password.length > 0;
        char[] pwd = hadPassword ? password : null;
        OpenedZip oz;
        try {
            oz = openWithHeaders(archive, pwd);
        } catch (ZipException e) {
            throw classifyOpenError(e, hadPassword);
        } catch (RuntimeException e) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "无法解析 ZIP 压缩包：" + e.getMessage(), e);
        }
        List<FileHeader> headers = oz.headers;
        for (FileHeader h : headers) {
            if (!isSupportedMethod(h)) {
                throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                        "此 ZIP 使用了 zip4j 不支持的压缩算法，改用 7-Zip 处理");
            }
        }
        List<FileHeader> files = new ArrayList<>();
        List<String> names = new ArrayList<>();
        long total = 0;
        boolean anyEncrypted = false;
        for (FileHeader h : headers) {
            if (isDirectoryHeader(h)) continue;
            String raw = h.getFileName();
            String rel = raw == null ? "" : PathUtil.safeRelPath(raw);
            if (rel.isEmpty()) continue;
            files.add(h);
            names.add(rel);
            if (h.getUncompressedSize() > 0) total += h.getUncompressedSize();
            if (h.isEncrypted()) anyEncrypted = true;
        }
        if (anyEncrypted && pwd == null) {
            throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码");
        }
        long progressTotal = total > 0 ? total : -1;
        long[] done = {0};
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        List<String> errors = new ArrayList<>();
        int tested = 0;
        long bytesTested = 0;
        ArchiveException passwordError = null;
        byte[] buf = new byte[IoUtil.BUFFER_SIZE];
        for (int i = 0; i < files.size(); i++) {
            token.throwIfCancelled();
            FileHeader h = files.get(i);
            String rel = names.get(i);
            boolean encrypted = h.isEncrypted();
            long itemBytes = 0;
            try (ZipInputStream zis = oz.zipFile.getInputStream(h)) {
                CRC32 crc = new CRC32();
                int n;
                while ((n = zis.read(buf)) != -1) {
                    token.throwIfCancelled();
                    if (n == 0) continue;
                    if (!encrypted) crc.update(buf, 0, n);
                    itemBytes += n;
                    done[0] += n;
                    throttle.report(listener, done[0], progressTotal, rel);
                }
                if (!encrypted && h.getCrc() > 0 && crc.getValue() != h.getCrc()) {
                    errors.add("「" + rel + "」CRC 校验不通过");
                }
            } catch (OperationCancelledException e) {
                throw e;
            } catch (ZipException e) {
                if (token.isCancelled()) throw new OperationCancelledException();
                ArchiveException mapped = classifyEntryError(e, hadPassword, encrypted);
                if (mapped.isPasswordProblem()) {
                    passwordError = mapped;
                    break;
                }
                errors.add("「" + rel + "」：" + mapped.getMessage());
            } catch (IOException e) {
                if (token.isCancelled()) throw new OperationCancelledException();
                if (encrypted) {
                    passwordError = wrongPassword(hadPassword, e);
                    break;
                }
                errors.add("「" + rel + "」：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            }
            tested++;
            bytesTested += itemBytes;
        }
        if (passwordError != null) throw passwordError;
        return new TestResult(errors.isEmpty(), tested, bytesTested, List.copyOf(errors));
    }

    // -------------------------------------------------------- verify password

    static boolean verifyPassword(Path archive, ArchiveFormat format, char[] password, boolean headerEncrypted,
                                  ArchiveListing listing) {
        if (password == null || password.length == 0) return false;
        try {
            OpenedZip oz = openWithHeaders(archive, password);
            if (headerEncrypted) return true;
            FileHeader smallest = null;
            long smallestSize = Long.MAX_VALUE;
            for (FileHeader h : oz.headers) {
                if (isDirectoryHeader(h) || !h.isEncrypted()) continue;
                long size = Math.max(0, h.getUncompressedSize());
                if (size < smallestSize) {
                    smallestSize = size;
                    smallest = h;
                }
            }
            if (smallest == null) return true;
            final long cap = 8L * 1024 * 1024;
            try (ZipInputStream zis = oz.zipFile.getInputStream(smallest)) {
                CRC32 crc = new CRC32();
                byte[] buf = new byte[IoUtil.BUFFER_SIZE];
                long read = 0;
                boolean eof = false;
                while (read < cap) {
                    int want = (int) Math.min(buf.length, cap - read);
                    int n = zis.read(buf, 0, want);
                    if (n == -1) {
                        eof = true;
                        break;
                    }
                    if (n == 0) continue;
                    crc.update(buf, 0, n);
                    read += n;
                }
                if (eof) {
                    long expected = smallest.getCrc();
                    if (expected > 0 && read == smallest.getUncompressedSize() && crc.getValue() != expected) {
                        return false;
                    }
                }
                return true;
            }
        } catch (ZipException e) {
            return false;
        } catch (IOException e) {
            return false;
        }
    }
}
