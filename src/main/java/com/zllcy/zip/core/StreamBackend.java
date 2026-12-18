package com.zllcy.zip.core;

import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipParameters;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorOutputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorOutputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.zip.CRC32;

/**
 * 基于 Apache Commons Compress 的流式格式后端：TAR / TAR.GZ / TAR.BZ2 / TAR.XZ / TAR.ZST
 * 以及单文件 GZ / BZ2 / XZ / ZST。
 */
final class StreamBackend {
    private static final String TAR_ENCODING = "UTF-8";

    private StreamBackend() {
    }

    // ------------------------------------------------------------------ list

    static ArchiveListing list(Path archive, ArchiveFormat format) throws ArchiveException {
        List<ArchiveEntry> entries = new ArrayList<>();
        try {
            if (format.isTarFamily()) {
                try (InputStream in = openTarInput(archive, format)) {
                    TarArchiveInputStream tar = new TarArchiveInputStream(in, TAR_ENCODING);
                    TarArchiveEntry e;
                    while ((e = tar.getNextEntry()) != null) {
                        String rel = PathUtil.safeRelPath(e.getName());
                        if (rel.isEmpty()) continue;
                        boolean dir = e.isDirectory();
                        if (!dir && !e.isFile()) {
                            // 符号链接、硬链接、设备文件不列出，避免解压时产生歧义
                            continue;
                        }
                        long size = dir ? 0 : Math.max(0, e.getSize());
                        long modified = e.getLastModifiedDate() == null ? -1 : e.getLastModifiedDate().getTime();
                        entries.add(new ArchiveEntry(rel, dir, size, -1, modified, false));
                    }
                }
            } else {
                entries.add(singleEntry(archive, format));
            }
        } catch (IOException e) {
            throw new ArchiveException(ArchiveException.Kind.CORRUPT, "无法读取压缩包（文件可能已损坏）：" + e.getMessage(), e);
        } catch (RuntimeException e) {
            throw new ArchiveException(ArchiveException.Kind.CORRUPT, "无法解析压缩包：" + e.getMessage(), e);
        }
        return new ArchiveListing(archive, format, entries, false, safeSize(archive));
    }

    private static ArchiveEntry singleEntry(Path archive, ArchiveFormat format) {
        String name = singleEntryName(archive, format);
        long size = -1;
        long modified = safeMtime(archive);
        if (format == ArchiveFormat.GZ) {
            size = gzipISize(archive);
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive));
                 GzipCompressorInputStream gz = new GzipCompressorInputStream(raw, true)) {
                GzipParameters meta = gz.getMetaData();
                if (meta != null) {
                    if (meta.getModificationTime() > 0) {
                        // 头部的 MTIME 为秒；getModificationInstant 在较新版本中更准确
                        long t = meta.getModificationInstant() != null ? meta.getModificationInstant().toEpochMilli() : meta.getModificationTime() * 1000L;
                        if (t > 0) modified = t;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        return new ArchiveEntry(name, false, size, safeSize(archive), modified, false);
    }

    static String singleEntryName(Path archive, ArchiveFormat format) {
        String fileName = archive.getFileName() == null ? "output" : archive.getFileName().toString();
        if (format == ArchiveFormat.GZ) {
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive));
                 GzipCompressorInputStream gz = new GzipCompressorInputStream(raw, true)) {
                GzipParameters meta = gz.getMetaData();
                String stored = meta == null ? null : meta.getFileName();
                if (stored != null && !stored.isBlank()) {
                    String safe = PathUtil.safeRelPath(stored);
                    if (!safe.isEmpty()) {
                        int idx = safe.lastIndexOf('/');
                        return idx < 0 ? safe : safe.substring(idx + 1);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        for (String ext : format.extensions()) {
            String suffix = "." + ext;
            if (lower.endsWith(suffix) && fileName.length() > suffix.length()) {
                return fileName.substring(0, fileName.length() - suffix.length());
            }
        }
        return "output." + format.extension();
    }

    private static long gzipISize(Path archive) {
        try (java.nio.channels.FileChannel ch = java.nio.channels.FileChannel.open(archive, java.nio.file.StandardOpenOption.READ)) {
            long size = ch.size();
            if (size < 18) return -1;
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.allocate(4);
            ch.read(bb, size - 4);
            bb.flip();
            return Integer.toUnsignedLong(bb.order(java.nio.ByteOrder.LITTLE_ENDIAN).getInt());
        } catch (IOException e) {
            return -1;
        }
    }

    // --------------------------------------------------------------- extract

    static ExtractResult extract(Path archive, ArchiveFormat format, ExtractionOptions options,
                                 CancellationToken token, ProgressListener listener) throws ArchiveException {
        ExtractionSupport support = new ExtractionSupport(options, token);
        support.ensureDestination();
        if (format.isTarFamily()) {
            extractTar(archive, format, support, options, token, listener);
        } else {
            extractSingle(archive, format, support, options, token, listener);
        }
        return support.toResult();
    }

    private static void extractTar(Path archive, ArchiveFormat format, ExtractionSupport support,
                                   ExtractionOptions options, CancellationToken token,
                                   ProgressListener listener) throws ArchiveException {
        long hint = options.totalSizeHint();
        long total = hint > 0 ? hint : -1;
        long[] completed = {0};
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        List<Object[]> dirTimes = new ArrayList<>();
        try (InputStream in = openTarInput(archive, format)) {
            TarArchiveInputStream tar = new TarArchiveInputStream(in, TAR_ENCODING);
            TarArchiveEntry e;
            while ((e = tar.getNextEntry()) != null) {
                token.throwIfCancelled();
                String rel = PathUtil.safeRelPath(e.getName());
                if (rel.isEmpty()) continue;
                boolean dir = e.isDirectory();
                if (!dir && !e.isFile()) {
                    support.warnings.add("已跳过链接或特殊文件：" + rel);
                    continue;
                }
                long modified = e.getLastModifiedDate() == null ? -1 : e.getLastModifiedDate().getTime();
                Path target = support.resolve(rel, dir);
                if (target == null) continue;
                listener.onProgress(completed[0], total, rel);
                if (dir) {
                    if (modified > 0 && options.preserveTimestamps()) dirTimes.add(new Object[]{target, modified});
                    continue;
                }
                support.ensureParent(target);
                long written = 0;
                boolean success = false;
                try {
                    try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), IoUtil.BUFFER_SIZE)) {
                        written = IoUtil.copy(tar, out, token, null, n -> {
                            completed[0] += n;
                            throttle.report(listener, completed[0], total, rel);
                        });
                    }
                    success = true;
                } finally {
                    if (!success) deleteQuietly(target);
                }
                support.countExtractedFile(written);
                listener.onProgress(completed[0], total, rel);
                if (options.preserveTimestamps()) PathUtil.setLastModifiedQuietly(target, modified);
            }
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            throw new ArchiveException(ArchiveException.Kind.CORRUPT, "解压失败（压缩包可能已损坏）：" + e.getMessage(), e);
        }
        if (options.preserveTimestamps()) {
            for (int i = dirTimes.size() - 1; i >= 0; i--) {
                PathUtil.setLastModifiedQuietly((Path) dirTimes.get(i)[0], (Long) dirTimes.get(i)[1]);
            }
        }
    }

    private static void extractSingle(Path archive, ArchiveFormat format, ExtractionSupport support,
                                      ExtractionOptions options, CancellationToken token,
                                      ProgressListener listener) throws ArchiveException {
        ArchiveEntry entry = singleEntry(archive, format);
        Path target = support.resolve(entry.path(), false);
        if (target == null) return;
        support.ensureParent(target);
        long hint = options.totalSizeHint();
        long total = hint > 0 ? hint : -1;
        long[] completed = {0};
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        listener.onProgress(0, total, entry.path());
        long written;
        boolean success = false;
        try {
            try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive), IoUtil.BUFFER_SIZE);
                 InputStream in = ArchiveFormat.openDecompressor(format, raw);
                 OutputStream out = new BufferedOutputStream(Files.newOutputStream(target), IoUtil.BUFFER_SIZE)) {
                written = IoUtil.copy(in, out, token, null, n -> {
                    completed[0] += n;
                    throttle.report(listener, completed[0], total, entry.path());
                });
            }
            success = true;
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            throw new ArchiveException(ArchiveException.Kind.CORRUPT, "解压失败（压缩文件可能已损坏）：" + e.getMessage(), e);
        } finally {
            if (!success) deleteQuietly(target);
        }
        support.countExtractedFile(written);
        listener.onProgress(completed[0], Math.max(total, completed[0]), entry.path());
        if (options.preserveTimestamps()) PathUtil.setLastModifiedQuietly(target, entry.modified());
    }

    // ---------------------------------------------------------------- create

    static CompressResult create(Path output, ArchiveFormat format, CompressionOptions options,
                                 SourcePlanner.Plan plan, CancellationToken token,
                                 ProgressListener listener) throws ArchiveException {
        if (format.isSingleFileOnly()) {
            if (plan.nodes().size() != 1 || plan.nodes().get(0).directory()) {
                throw new ArchiveException(ArchiveException.Kind.OTHER, format.label() + " 格式一次只能压缩一个文件");
            }
        }
        Path parent = output.toAbsolutePath().getParent();
        Path tmp = null;
        boolean success = false;
        long total = plan.totalBytes();
        long[] completed = {0};
        listener.onProgress(0, total > 0 ? total : -1, "");
        try {
            if (parent != null) Files.createDirectories(parent);
            tmp = Files.createTempFile(parent, "." + output.getFileName() + "-", ".part");
            try (OutputStream fos = new BufferedOutputStream(Files.newOutputStream(tmp), IoUtil.BUFFER_SIZE)) {
                if (format.isTarFamily()) {
                    writeTar(fos, format, options, plan, token, listener, total, completed);
                } else {
                    writeSingle(fos, format, options, plan, token, listener, total, completed);
                }
            }
            moveReplacing(tmp, output);
            success = true;
            long outSize = Files.size(output);
            listener.onProgress(total, Math.max(total, 1), "");
            return new CompressResult(output, plan.entryCount(), plan.fileCount(), total, outSize);
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            throw ExtractionSupport.wrapIo("压缩失败", e);
        } finally {
            if (!success && tmp != null) deleteQuietly(tmp);
        }
    }

    private static void writeTar(OutputStream fos, ArchiveFormat format, CompressionOptions options,
                                 SourcePlanner.Plan plan, CancellationToken token, ProgressListener listener,
                                 long total, long[] completed) throws IOException, OperationCancelledException {
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        long progressTotal = total > 0 ? total : -1;
        try (OutputStream compressed = wrapCompressor(fos, ArchiveFormat.outerOfTar(format), options.level(), null, 0);
             TarArchiveOutputStream tar = new TarArchiveOutputStream(compressed, TAR_ENCODING)) {
            tar.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            tar.setBigNumberMode(TarArchiveOutputStream.BIGNUMBER_POSIX);
            tar.setAddPaxHeadersForNonAsciiNames(true);
            for (SourcePlanner.SourceNode node : plan.nodes()) {
                token.throwIfCancelled();
                String name = node.directory() ? node.entryName() + "/" : node.entryName();
                TarArchiveEntry te = new TarArchiveEntry(name);
                te.setModTime(node.modified() > 0 ? node.modified() : System.currentTimeMillis());
                if (node.directory()) {
                    te.setMode(040755);
                    te.setSize(0);
                } else {
                    te.setMode(0100644);
                    te.setSize(node.size());
                }
                listener.onProgress(completed[0], progressTotal, node.entryName());
                tar.putArchiveEntry(te);
                if (!node.directory()) {
                    long written = 0;
                    try (InputStream in = new BufferedInputStream(Files.newInputStream(node.path()), IoUtil.BUFFER_SIZE)) {
                        byte[] buf = new byte[IoUtil.BUFFER_SIZE];
                        int n;
                        String entryName = node.entryName();
                        while ((n = in.read(buf)) != -1) {
                            if (n == 0) continue;
                            token.throwIfCancelled();
                            tar.write(buf, 0, n);
                            written += n;
                            completed[0] += n;
                            throttle.report(listener, completed[0], progressTotal, entryName);
                        }
                    }
                    // 若文件在扫描后被截断，补齐到声明大小，避免生成损坏的 TAR
                    if (written < node.size()) {
                        byte[] zeros = new byte[(int) Math.min(8192, node.size() - written)];
                        long remaining = node.size() - written;
                        while (remaining > 0) {
                            int chunk = (int) Math.min(zeros.length, remaining);
                            tar.write(zeros, 0, chunk);
                            remaining -= chunk;
                            completed[0] += chunk;
                        }
                    }
                }
                tar.closeArchiveEntry();
            }
            tar.finish();
        }
    }

    private static void writeSingle(OutputStream fos, ArchiveFormat format, CompressionOptions options,
                                    SourcePlanner.Plan plan, CancellationToken token, ProgressListener listener,
                                    long total, long[] completed) throws IOException, OperationCancelledException {
        SourcePlanner.SourceNode node = plan.nodes().get(0);
        IoUtil.Throttle throttle = new IoUtil.Throttle();
        long progressTotal = total > 0 ? total : -1;
        try (OutputStream compressed = wrapCompressor(fos, format, options.level(), node.entryName(), node.modified());
             InputStream in = new BufferedInputStream(Files.newInputStream(node.path()), IoUtil.BUFFER_SIZE)) {
            IoUtil.copy(in, compressed, token, null, n -> {
                completed[0] += n;
                throttle.report(listener, completed[0], progressTotal, node.entryName());
            });
        }
    }

    private static OutputStream wrapCompressor(OutputStream out, ArchiveFormat outer, CompressionLevel level,
                                               String gzipFileName, long mtime) throws IOException {
        if (outer == null) return out;
        return switch (outer) {
            case GZ -> {
                GzipParameters p = new GzipParameters();
                p.setCompressionLevel(mapGzipLevel(level));
                if (gzipFileName != null) {
                    p.setFileName(gzipFileName);
                    p.setFileNameCharset(StandardCharsets.UTF_8);
                }
                if (mtime > 0) p.setModificationInstant(Instant.ofEpochMilli(mtime));
                yield new GzipCompressorOutputStream(out, p);
            }
            case BZ2 -> new BZip2CompressorOutputStream(out, mapBzip2Block(level));
            case XZ -> new XZCompressorOutputStream(out, mapXzPreset(level));
            case ZST -> new ZstdCompressorOutputStream(out, mapZstdLevel(level));
            default -> throw new IOException("不支持的压缩格式: " + outer);
        };
    }

    static int mapGzipLevel(CompressionLevel level) {
        return switch (level) {
            case STORE, FASTEST -> 1;
            case FAST -> 3;
            case NORMAL -> 6;
            case STRONG -> 8;
            case EXTREME -> 9;
        };
    }

    private static int mapBzip2Block(CompressionLevel level) {
        return switch (level) {
            case STORE, FASTEST -> 1;
            case FAST -> 3;
            case NORMAL -> 6;
            case STRONG -> 8;
            case EXTREME -> 9;
        };
    }

    private static int mapXzPreset(CompressionLevel level) {
        return switch (level) {
            case STORE, FASTEST -> 0;
            case FAST -> 2;
            case NORMAL -> 6;
            case STRONG -> 7;
            case EXTREME -> 9;
        };
    }

    private static int mapZstdLevel(CompressionLevel level) {
        return switch (level) {
            case STORE, FASTEST -> 1;
            case FAST -> 3;
            case NORMAL -> 6;
            case STRONG -> 12;
            case EXTREME -> 19;
        };
    }

    // ------------------------------------------------------------------ test

    static TestResult test(Path archive, ArchiveFormat format, CancellationToken token,
                           ProgressListener listener) throws ArchiveException {
        long[] bytes = {0};
        int[] items = {0};
        try {
            if (format.isTarFamily()) {
                try (InputStream in = openTarInput(archive, format)) {
                    TarArchiveInputStream tar = new TarArchiveInputStream(in, TAR_ENCODING);
                    TarArchiveEntry e;
                    byte[] buf = new byte[IoUtil.BUFFER_SIZE];
                    while ((e = tar.getNextEntry()) != null) {
                        token.throwIfCancelled();
                        if (!e.isFile()) continue;
                        String rel = PathUtil.safeRelPath(e.getName());
                        listener.onProgress(bytes[0], -1, rel);
                        int n;
                        while ((n = tar.read(buf)) != -1) {
                            if (n == 0) continue;
                            token.throwIfCancelled();
                            bytes[0] += n;
                            if ((bytes[0] & 0xFFFFF) < n) listener.onProgress(bytes[0], -1, rel);
                        }
                        items[0]++;
                    }
                }
            } else {
                ArchiveEntry entry = singleEntry(archive, format);
                listener.onProgress(0, -1, entry.path());
                try (InputStream raw = new BufferedInputStream(Files.newInputStream(archive));
                     InputStream in = ArchiveFormat.openDecompressor(format, raw)) {
                    byte[] buf = new byte[IoUtil.BUFFER_SIZE];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        if (n == 0) continue;
                        token.throwIfCancelled();
                        bytes[0] += n;
                        if ((bytes[0] & 0xFFFFF) < n) listener.onProgress(bytes[0], -1, entry.path());
                    }
                }
                items[0] = 1;
            }
            listener.onProgress(bytes[0], bytes[0], "");
            return new TestResult(true, items[0], bytes[0], List.of());
        } catch (OperationCancelledException e) {
            throw e;
        } catch (IOException e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            return new TestResult(false, items[0], bytes[0], List.of(msg));
        }
    }

    // --------------------------------------------------------------- helpers

    private static InputStream openTarInput(Path archive, ArchiveFormat format) throws IOException {
        ArchiveFormat outer = ArchiveFormat.outerOfTar(format);
        if (outer == null) {
            return new BufferedInputStream(Files.newInputStream(archive), IoUtil.BUFFER_SIZE);
        }
        return ArchiveFormat.openDecompressor(outer, new BufferedInputStream(Files.newInputStream(archive), IoUtil.BUFFER_SIZE));
    }

    static void moveReplacing(Path tmp, Path output) throws IOException {
        try {
            Files.move(tmp, output, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, output, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static void deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
        }
    }

    private static long safeSize(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return -1;
        }
    }

    private static long safeMtime(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return -1;
        }
    }
}
