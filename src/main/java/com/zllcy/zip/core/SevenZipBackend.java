package com.zllcy.zip.core;

import net.sf.sevenzipjbinding.ExtractAskMode;
import net.sf.sevenzipjbinding.ExtractOperationResult;
import net.sf.sevenzipjbinding.ICryptoGetTextPassword;
import net.sf.sevenzipjbinding.IInArchive;
import net.sf.sevenzipjbinding.IOutCreateArchive7z;
import net.sf.sevenzipjbinding.IOutCreateCallback;
import net.sf.sevenzipjbinding.IOutItem7z;
import net.sf.sevenzipjbinding.IProgress;
import net.sf.sevenzipjbinding.ISequentialInStream;
import net.sf.sevenzipjbinding.ISequentialOutStream;
import net.sf.sevenzipjbinding.IArchiveExtractCallback;
import net.sf.sevenzipjbinding.PropID;
import net.sf.sevenzipjbinding.SevenZip;
import net.sf.sevenzipjbinding.SevenZipException;
import net.sf.sevenzipjbinding.impl.OutItemFactory;
import net.sf.sevenzipjbinding.IInStream;
import net.sf.sevenzipjbinding.impl.RandomAccessFileInStream;
import net.sf.sevenzipjbinding.impl.RandomAccessFileOutStream;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 基于 7-Zip-JBinding（7-Zip 原生库）的后端：
 * 7Z 的创建与解压、RAR/RAR5 解压，以及 ISO/CAB/ARJ/LZH/WIM/CPIO/RPM/CHM 等格式的解压与测试。
 */
final class SevenZipBackend {
    private static final String CANCEL_MARKER = "ZLLCYZIP_CANCELLED";
    private static volatile boolean initialized;

    private SevenZipBackend() {
    }

    static synchronized void init() throws ArchiveException {
        if (initialized) return;
        try {
            SevenZip.initSevenZipFromPlatformJAR();
            initialized = true;
        } catch (Throwable t) {
            throw new ArchiveException(ArchiveException.Kind.UNSUPPORTED,
                    "无法加载 7-Zip 原生组件（当前系统或 CPU 架构可能不受支持）：" + t.getMessage(), t);
        }
    }

    private static net.sf.sevenzipjbinding.ArchiveFormat bindingFormat(Path archive, ArchiveFormat format) {
        String name = format.sevenZipName();
        if ("RAR".equals(name)) {
            // RAR5 签名第 7 个字节为 1
            try (RandomAccessFile raf = new RandomAccessFile(archive.toFile(), "r")) {
                raf.seek(6);
                int b = raf.read();
                if (b == 1) return net.sf.sevenzipjbinding.ArchiveFormat.RAR5;
            } catch (IOException ignored) {
            }
        }
        return net.sf.sevenzipjbinding.ArchiveFormat.valueOf(name);
    }

    private static String passwordString(char[] password) {
        return password == null || password.length == 0 ? null : new String(password);
    }

    private static final class Opened implements Closeable {
        final IInArchive in;
        final IInStream stream;

        Opened(IInArchive in, IInStream stream) {
            this.in = in;
            this.stream = stream;
        }

        @Override
        public void close() {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            try {
                stream.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static Opened open(Path archive, ArchiveFormat format, String password) throws SevenZipException, ArchiveException {
        IInStream stream = null;
        try {
            stream = format == ArchiveFormat.SEVEN_Z && SevenZipVolumes.SUFFIX.matcher(archive.getFileName().toString()).find()
                    ? new SevenZipVolumes(archive)
                    : new RandomAccessFileInStream(new RandomAccessFile(archive.toFile(), "r"));
            IInArchive in = password == null
                    ? SevenZip.openInArchive(bindingFormat(archive, format), stream)
                    : SevenZip.openInArchive(bindingFormat(archive, format), stream, password);
            return new Opened(in, stream);
        } catch (SevenZipException e) {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
            throw e;
        } catch (IOException e) {
            if (stream != null) {
                try {
                    stream.close();
                } catch (IOException ignored) {
                }
            }
            throw new SevenZipException(e);
        }
    }

    private static Object prop(IInArchive in, int index, PropID id) {
        try {
            return in.getProperty(index, id);
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isSymlink(IInArchive in, int index) {
        Object v = prop(in, index, PropID.SYM_LINK);
        return v instanceof String s && !s.isEmpty();
    }

    // ------------------------------------------------------------------ list

    static ArchiveListing list(Path archive, ArchiveFormat format, char[] password) throws ArchiveException {
        init();
        String pwd = passwordString(password);
        boolean hadPassword = pwd != null;
        try (Opened o = open(archive, format, pwd)) {
            IInArchive in = o.in;
            int n = in.getNumberOfItems();
            List<ArchiveEntry> entries = new ArrayList<>(Math.max(n, 0));
            for (int i = 0; i < n; i++) {
                Object rawPath = prop(in, i, PropID.PATH);
                if (!(rawPath instanceof String raw) || raw.isEmpty()) continue;
                String rel = PathUtil.safeRelPath(raw);
                if (rel.isEmpty()) continue;
                boolean dir = Boolean.TRUE.equals(prop(in, i, PropID.IS_FOLDER));
                if (!dir && isSymlink(in, i)) continue;
                long size = asLong(prop(in, i, PropID.SIZE), dir ? 0 : -1);
                long packed = asLong(prop(in, i, PropID.PACKED_SIZE), -1);
                long modified = asDate(prop(in, i, PropID.LAST_MODIFICATION_TIME));
                boolean encrypted = Boolean.TRUE.equals(prop(in, i, PropID.ENCRYPTED));
                entries.add(new ArchiveEntry(rel, dir, dir ? 0 : size, packed, modified, encrypted));
            }
            long archiveSize = -1;
            try {
                archiveSize = o.stream instanceof SevenZipVolumes volumes ? volumes.size() : Files.size(archive);
            } catch (IOException ignored) {
            }
            return new ArchiveListing(archive, format, entries, hadPassword, archiveSize);
        } catch (SevenZipException e) {
            if (!hadPassword) {
                throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED,
                        "无法打开压缩包：可能需要密码，或文件已损坏", e);
            }
            throw new ArchiveException(ArchiveException.Kind.WRONG_PASSWORD,
                    "密码错误，或压缩包已损坏", e);
        }
    }

    private static long asLong(Object v, long fallback) {
        return v instanceof Number n ? n.longValue() : fallback;
    }

    private static long asDate(Object v) {
        if (v instanceof Date d) return d.getTime();
        if (v instanceof Number n) return n.longValue();
        return -1;
    }

    // --------------------------------------------------------------- extract

    private static final class ItemInfo {
        String rel;
        boolean directory;
        long size;
        long modified;
        boolean encrypted;
    }

    static ExtractResult extract(Path archive, ArchiveFormat format, ExtractionOptions options, char[] password,
                                 CancellationToken token, ProgressListener listener) throws ArchiveException {
        init();
        String pwd = passwordString(password);
        try (Opened o = open(archive, format, pwd)) {
            IInArchive in = o.in;
            int n = in.getNumberOfItems();
            ItemInfo[] infos = new ItemInfo[n];
            boolean anyEncrypted = false;
            boolean anyDataEncrypted = false;
            for (int i = 0; i < n; i++) {
                ItemInfo info = new ItemInfo();
                Object rawPath = prop(in, i, PropID.PATH);
                info.rel = rawPath instanceof String s ? PathUtil.safeRelPath(s) : "";
                info.directory = Boolean.TRUE.equals(prop(in, i, PropID.IS_FOLDER));
                info.encrypted = Boolean.TRUE.equals(prop(in, i, PropID.ENCRYPTED));
                info.size = asLong(prop(in, i, PropID.SIZE), 0);
                info.modified = asDate(prop(in, i, PropID.LAST_MODIFICATION_TIME));
                boolean skip = info.rel.isEmpty() || (!info.directory && isSymlink(in, i));
                if (skip) {
                    info.rel = "";
                } else {
                    anyEncrypted |= info.encrypted;
                    if (!info.directory && info.encrypted) anyDataEncrypted = true;
                }
                infos[i] = info;
            }
            if (anyDataEncrypted && pwd == null) {
                throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码");
            }

            ExtractionSupport support = new ExtractionSupport(options, token);
            support.ensureDestination();
            Path[] fileTargets = new Path[n];
            List<Integer> fileIndices = new ArrayList<>();
            List<Object[]> dirTimes = new ArrayList<>();
            long plannedBytes = 0;

            // 先规划目录（含重命名后的前缀映射）
            for (int i = 0; i < n; i++) {
                ItemInfo info = infos[i];
                if (info.rel.isEmpty() || !info.directory) continue;
                Path t = support.resolve(info.rel, true);
                if (t != null && info.modified > 0 && options.preserveTimestamps()) {
                    dirTimes.add(new Object[]{t, info.modified});
                }
            }
            // 再规划文件
            for (int i = 0; i < n; i++) {
                ItemInfo info = infos[i];
                if (info.rel.isEmpty() || info.directory) continue;
                Path t = support.resolve(info.rel, false);
                if (t == null) continue;
                fileTargets[i] = t;
                fileIndices.add(i);
                if (info.size > 0) plannedBytes += info.size;
            }

            if (!fileIndices.isEmpty()) {
                token.throwIfCancelled();
                int[] indices = new int[fileIndices.size()];
                for (int k = 0; k < indices.length; k++) indices[k] = fileIndices.get(k);
                ExtractCallback cb = new ExtractCallback(infos, fileTargets, support, token, listener, pwd,
                        options.preserveTimestamps());
                try {
                    in.extract(indices, false, cb);
                } catch (SevenZipException e) {
                    if (token.isCancelled()) throw new OperationCancelledException();
                    if (cb.error != null) throw cb.error;
                    throw classifyExtractError(e, infos, pwd, null);
                }
                if (cb.error != null) throw cb.error;
                if (token.isCancelled()) throw new OperationCancelledException();
            }
            if (options.preserveTimestamps()) {
                for (int k = dirTimes.size() - 1; k >= 0; k--) {
                    PathUtil.setLastModifiedQuietly((Path) dirTimes.get(k)[0], (Long) dirTimes.get(k)[1]);
                }
            }
            return support.toResult();
        } catch (SevenZipException e) {
            if (token.isCancelled()) throw new OperationCancelledException();
            if (pwd == null) {
                throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "无法打开压缩包：可能需要密码，或文件已损坏", e);
            }
            throw new ArchiveException(ArchiveException.Kind.WRONG_PASSWORD, "无法打开压缩包：密码错误或文件已损坏", e);
        }
    }

    private static ArchiveException classifyExtractError(SevenZipException e, ItemInfo[] infos, String pwd, ItemInfo current) {
        if (pwd == null) return new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码", e);
        return new ArchiveException(ArchiveException.Kind.CORRUPT, "解压失败：数据损坏或密码不正确（" + friendly(e) + "）", e);
    }

    private static ArchiveException resultToException(ExtractOperationResult result, String pwd, ItemInfo info) {
        String name = info == null ? "" : "「" + info.rel + "」";
        boolean encrypted = info != null && info.encrypted;
        return switch (result) {
            case WRONG_PASSWORD -> new ArchiveException(
                    pwd == null ? ArchiveException.Kind.PASSWORD_REQUIRED : ArchiveException.Kind.WRONG_PASSWORD,
                    pwd == null ? "压缩包已加密，需要输入密码" : "密码不正确");
            case DATAERROR -> {
                if (encrypted) {
                    yield new ArchiveException(
                            pwd == null ? ArchiveException.Kind.PASSWORD_REQUIRED : ArchiveException.Kind.WRONG_PASSWORD,
                            pwd == null ? "压缩包已加密，需要输入密码" : "密码不正确（或数据已损坏）");
                }
                yield new ArchiveException(ArchiveException.Kind.CORRUPT, "解压" + name + "失败：数据错误，压缩包可能已损坏");
            }
            case CRCERROR -> new ArchiveException(ArchiveException.Kind.CORRUPT, "解压" + name + "失败：CRC 校验不通过，文件可能已损坏");
            case UNSUPPORTEDMETHOD -> new ArchiveException(ArchiveException.Kind.UNSUPPORTED, "不支持的压缩算法：" + name);
            case UNAVAILABLE, UNEXPECTED_END, DATA_AFTER_END, HEADERS_ERROR, IS_NOT_ARC ->
                    new ArchiveException(ArchiveException.Kind.CORRUPT, "解压" + name + "失败：压缩包数据不完整或已损坏");
            default -> new ArchiveException(ArchiveException.Kind.CORRUPT, "解压" + name + "失败：" + result);
        };
    }

    private static String friendly(SevenZipException t) {
        String m = t.getSevenZipExceptionMessage();
        if (m == null || m.isBlank()) m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m;
    }

    private static final class ExtractCallback implements IArchiveExtractCallback, ICryptoGetTextPassword {
        private final ItemInfo[] infos;
        private final Path[] targets;
        private final ExtractionSupport support;
        private final CancellationToken token;
        private final ProgressListener listener;
        private final String password;
        private final boolean preserveTimestamps;

        volatile ArchiveException error;
        private String currentPath = "";
        private int currentIndex = -1;
        private long total = -1;
        private ActiveOutput active;

        ExtractCallback(ItemInfo[] infos, Path[] targets, ExtractionSupport support, CancellationToken token,
                        ProgressListener listener, String password, boolean preserveTimestamps) {
            this.infos = infos;
            this.targets = targets;
            this.support = support;
            this.token = token;
            this.listener = listener;
            this.password = password;
            this.preserveTimestamps = preserveTimestamps;
        }

        @Override
        public String cryptoGetTextPassword() throws SevenZipException {
            return password == null ? "" : password;
        }

        @Override
        public void setTotal(long total) {
            this.total = total;
            listener.onProgress(0, total, currentPath);
        }

        @Override
        public void setCompleted(long complete) {
            listener.onProgress(complete, total, currentPath);
        }

        @Override
        public void prepareOperation(ExtractAskMode askMode) {
        }

        @Override
        public ISequentialOutStream getStream(int index, ExtractAskMode askMode) throws SevenZipException {
            if (token.isCancelled()) throw new SevenZipException(CANCEL_MARKER);
            currentIndex = index;
            currentPath = infos[index].rel;
            Path target = targets[index];
            if (target == null) return null;
            try {
                support.ensureParent(target);
                OutputStream fos = new BufferedOutputStream(Files.newOutputStream(target,
                        StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE),
                        IoUtil.BUFFER_SIZE);
                ActiveOutput out = new ActiveOutput(fos, target);
                active = out;
                return out;
            } catch (ArchiveException e) {
                if (error == null) error = e;
                throw new SevenZipException("ENSURE_PARENT_FAILED");
            } catch (IOException e) {
                throw new SevenZipException(e);
            }
        }

        @Override
        public void setOperationResult(ExtractOperationResult result) throws SevenZipException {
            ActiveOutput out = active;
            active = null;
            int idx = currentIndex;
            ItemInfo info = idx >= 0 && idx < infos.length ? infos[idx] : null;
            if (out != null) out.closeQuietly();
            if (result == ExtractOperationResult.OK) {
                if (out != null) {
                    support.countExtractedFile(out.written);
                    if (preserveTimestamps && info != null) {
                        PathUtil.setLastModifiedQuietly(out.target, info.modified);
                    }
                }
                return;
            }
            if (out != null) {
                try {
                    Files.deleteIfExists(out.target);
                } catch (IOException ignored) {
                }
            }
            if (error == null) error = resultToException(result, password, info);
            throw new SevenZipException("EXTRACT_FAILED:" + result.name());
        }

        private final class ActiveOutput implements ISequentialOutStream {
            final OutputStream fos;
            final Path target;
            long written;
            boolean closed;

            ActiveOutput(OutputStream fos, Path target) {
                this.fos = fos;
                this.target = target;
            }

            @Override
            public int write(byte[] data) throws SevenZipException {
                if (token.isCancelled()) {
                    abort();
                    throw new SevenZipException(CANCEL_MARKER);
                }
                try {
                    fos.write(data);
                } catch (IOException e) {
                    abort();
                    throw new SevenZipException(e);
                }
                written += data.length;
                return data.length;
            }

            private void abort() {
                closeQuietly();
                try {
                    Files.deleteIfExists(target);
                } catch (IOException ignored) {
                }
            }

            void closeQuietly() {
                if (closed) return;
                closed = true;
                try {
                    fos.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    // ------------------------------------------------------------------ test

    static TestResult test(Path archive, ArchiveFormat format, char[] password, CancellationToken token,
                           ProgressListener listener) throws ArchiveException {
        init();
        String pwd = passwordString(password);
        try (Opened o = open(archive, format, pwd)) {
            IInArchive in = o.in;
            int n = in.getNumberOfItems();
            List<Integer> fileIndices = new ArrayList<>();
            boolean anyEncrypted = false;
            for (int i = 0; i < n; i++) {
                boolean dir = Boolean.TRUE.equals(prop(in, i, PropID.IS_FOLDER));
                Object rawPath = prop(in, i, PropID.PATH);
                String rel = rawPath instanceof String s ? PathUtil.safeRelPath(s) : "";
                if (rel.isEmpty() || dir || isSymlink(in, i)) continue;
                fileIndices.add(i);
                if (Boolean.TRUE.equals(prop(in, i, PropID.ENCRYPTED))) anyEncrypted = true;
            }
            if (anyEncrypted && pwd == null) {
                throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "压缩包已加密，需要输入密码");
            }
            int[] indices = fileIndices.stream().mapToInt(Integer::intValue).toArray();
            TestCallback cb = new TestCallback(in, token, listener, pwd);
            try {
                if (indices.length > 0) in.extract(indices, true, cb);
            } catch (SevenZipException e) {
                if (token.isCancelled()) throw new OperationCancelledException();
                if (cb.failure != null) throw cb.failure;
                throw new ArchiveException(ArchiveException.Kind.CORRUPT, "测试失败：" + friendly(e), e);
            }
            if (cb.failure != null) {
                if (cb.failure.isPasswordProblem()) throw cb.failure;
                return new TestResult(false, indices.length, cb.completed, List.of(cb.failure.getMessage()));
            }
            return new TestResult(true, indices.length, cb.completed, List.of());
        } catch (SevenZipException e) {
            if (pwd == null) {
                throw new ArchiveException(ArchiveException.Kind.PASSWORD_REQUIRED, "无法打开压缩包：可能需要密码，或文件已损坏", e);
            }
            throw new ArchiveException(ArchiveException.Kind.WRONG_PASSWORD, "无法打开压缩包：密码错误或文件已损坏", e);
        }
    }

    private static final class TestCallback implements IArchiveExtractCallback, ICryptoGetTextPassword {
        private final IInArchive in;
        private final CancellationToken token;
        private final ProgressListener listener;
        private final String password;
        volatile ArchiveException failure;
        volatile long completed;
        private long total = -1;
        private String currentPath = "";
        private int currentIndex = -1;
        private int failedCount;

        TestCallback(IInArchive in, CancellationToken token, ProgressListener listener, String password) {
            this.in = in;
            this.token = token;
            this.listener = listener;
            this.password = password;
        }

        @Override
        public String cryptoGetTextPassword() {
            return password == null ? "" : password;
        }

        @Override
        public void setTotal(long total) {
            this.total = total;
            listener.onProgress(0, total, currentPath);
        }

        @Override
        public void setCompleted(long complete) {
            this.completed = complete;
            listener.onProgress(complete, total, currentPath);
        }

        @Override
        public void prepareOperation(ExtractAskMode askMode) {
        }

        @Override
        public ISequentialOutStream getStream(int index, ExtractAskMode askMode) {
            currentIndex = index;
            Object rawPath = prop(in, index, PropID.PATH);
            currentPath = rawPath instanceof String s ? s : "";
            return null;
        }

        @Override
        public void setOperationResult(ExtractOperationResult result) throws SevenZipException {
            if (result == ExtractOperationResult.OK) return;
            if (token.isCancelled()) throw new SevenZipException(CANCEL_MARKER);
            Object rawPath = currentIndex >= 0 ? prop(in, currentIndex, PropID.PATH) : null;
            String rel = rawPath instanceof String s ? s : "";
            boolean enc = currentIndex >= 0 && Boolean.TRUE.equals(prop(in, currentIndex, PropID.ENCRYPTED));
            ItemInfo info = new ItemInfo();
            info.rel = rel;
            info.encrypted = enc;
            ArchiveException ex = resultToException(result, password, info);
            if (failure == null) failure = ex;
            failedCount++;
            if (ex.isPasswordProblem()) throw new SevenZipException("TEST_FAILED:" + result.name());
            // 数据损坏则继续测试其余条目，收集更多信息
        }

        int failedCount() {
            return failedCount;
        }
    }

    // ---------------------------------------------------------------- create

    static CompressResult create7z(Path output, CompressionOptions options, SourcePlanner.Plan plan,
                                   CancellationToken token, ProgressListener listener) throws ArchiveException {
        init();
        boolean encrypt = options.hasPassword();
        String pwd = encrypt ? new String(options.password()) : null;
        boolean headerEncrypt = encrypt && options.encryptFileNames();
        Path parent = output.toAbsolutePath().getParent();
        Path tmp = null;
        boolean success = false;
        CreateCallbackBase cb = null;
        try {
            if (parent != null) Files.createDirectories(parent);
            tmp = Files.createTempFile(parent, "." + output.getFileName() + "-", ".part");
            try (IOutCreateArchive7z out = SevenZip.openOutArchive7z()) {
                out.setLevel(map7zLevel(options.level()));
                out.setSolid(true);
                out.setThreadCount(Math.max(1, options.threadCount()));
                if (headerEncrypt) out.setHeaderEncryption(true);
                cb = encrypt ? new EncryptedCreateCallback(plan, token, listener, pwd)
                        : new PlainCreateCallback(plan, token, listener);
                try (RandomAccessFile raf = new RandomAccessFile(tmp.toFile(), "rw")) {
                    raf.setLength(0);
                    out.createArchive(new RandomAccessFileOutStream(raf), plan.entryCount(), cb);
                }
                if (cb.error != null) throw cb.error;
                if (token.isCancelled()) throw new OperationCancelledException();
            }
            StreamBackend.moveReplacing(tmp, output);
            success = true;
            long outSize = Files.size(output);
            listener.onProgress(plan.totalBytes(), Math.max(plan.totalBytes(), 1), "");
            return new CompressResult(output, plan.entryCount(), plan.fileCount(), plan.totalBytes(), outSize);
        } catch (OperationCancelledException e) {
            throw e;
        } catch (SevenZipException e) {
            if (token.isCancelled()) throw new OperationCancelledException();
            if (cb != null && cb.error != null) throw cb.error;
            throw new ArchiveException(ArchiveException.Kind.IO, "创建 7Z 压缩包失败：" + friendly(e), e);
        } catch (IOException e) {
            throw ExtractionSupport.wrapIo("创建 7Z 压缩包失败", e);
        } finally {
            if (cb != null) cb.closeStreams();
            if (!success && tmp != null) StreamBackend.deleteQuietly(tmp);
        }
    }

    static int map7zLevel(CompressionLevel level) {
        return switch (level) {
            case STORE -> 0;
            case FASTEST -> 1;
            case FAST -> 3;
            case NORMAL -> 5;
            case STRONG -> 7;
            case EXTREME -> 9;
        };
    }

    private abstract static class CreateCallbackBase implements IOutCreateCallback<IOutItem7z> {
        final SourcePlanner.Plan plan;
        final CancellationToken token;
        final ProgressListener listener;
        final long total;
        final List<Closeable> streams = new ArrayList<>();
        final AtomicLong bytesRead = new AtomicLong();
        volatile ArchiveException error;
        private long lastReport;
        private volatile String currentEntry = "";

        CreateCallbackBase(SourcePlanner.Plan plan, CancellationToken token, ProgressListener listener) {
            this.plan = plan;
            this.token = token;
            this.listener = listener;
            this.total = plan.totalBytes() > 0 ? plan.totalBytes() : -1;
        }

        @Override
        public void setTotal(long total) {
            // 使用规划阶段统计的未压缩总量
        }

        @Override
        public void setCompleted(long complete) {
            report();
        }

        private void report() {
            long now = System.currentTimeMillis();
            if (now - lastReport >= 60) {
                lastReport = now;
                listener.onProgress(bytesRead.get(), total, currentEntry);
            }
        }

        @Override
        public void setOperationResult(boolean operationResultOk) {
            if (!operationResultOk && error == null) {
                error = new ArchiveException(ArchiveException.Kind.IO, "写入压缩数据失败");
            }
        }

        @Override
        public IOutItem7z getItemInformation(int index, OutItemFactory<IOutItem7z> factory) {
            SourcePlanner.SourceNode node = plan.nodes().get(index);
            IOutItem7z item = factory.createOutItem();
            item.setPropertyPath(node.entryName());
            item.setPropertyLastModificationTime(new Date(node.modified() > 0 ? node.modified() : System.currentTimeMillis()));
            if (node.directory()) {
                item.setPropertyIsDir(true);
                item.setPropertyAttributes(0x10);
            } else {
                item.setPropertyIsDir(false);
                item.setPropertyAttributes(0x20);
                item.setDataSize(node.size());
                configureFileItem(item);
            }
            return item;
        }

        abstract void configureFileItem(IOutItem7z item);

        @Override
        public ISequentialInStream getStream(int index) throws SevenZipException {
            SourcePlanner.SourceNode node = plan.nodes().get(index);
            if (node.directory()) return null;
            if (token.isCancelled()) throw new SevenZipException(CANCEL_MARKER);
            try {
                RandomAccessFile raf = new RandomAccessFile(node.path().toFile(), "r");
                currentEntry = node.entryName();
                InputStreamAdapter adapter = new InputStreamAdapter(raf, node.size(), node.entryName(), raf);
                synchronized (streams) {
                    streams.add(adapter);
                }
                return adapter;
            } catch (IOException e) {
                error = ExtractionSupport.wrapIo("无法读取文件：" + node.path(), e);
                throw new SevenZipException(e);
            }
        }

        void closeStreams() {
            synchronized (streams) {
                for (Closeable c : streams) {
                    try {
                        c.close();
                    } catch (IOException ignored) {
                    }
                }
                streams.clear();
            }
        }

        private final class InputStreamAdapter implements ISequentialInStream, Closeable {
            private final RandomAccessFile raf;
            private final RandomAccessFileInStream delegate;
            private final String name;
            private final Closeable owner;
            private long remaining;

            InputStreamAdapter(RandomAccessFile raf, long size, String name, Closeable owner) {
                this.raf = raf;
                this.delegate = new RandomAccessFileInStream(raf);
                this.name = name;
                this.owner = owner;
                this.remaining = size;
            }

            @Override
            public int read(byte[] data) throws SevenZipException {
                if (token.isCancelled()) throw new SevenZipException(CANCEL_MARKER);
                if (remaining <= 0) return 0;
                int want = (int) Math.min(data.length, remaining);
                byte[] tmp = want == data.length ? data : new byte[want];
                int n = delegate.read(tmp);
                if (n <= 0) return 0;
                if (tmp != data) System.arraycopy(tmp, 0, data, 0, n);
                remaining -= n;
                bytesRead.addAndGet(n);
                currentEntry = name;
                report();
                return n;
            }

            @Override
            public void close() throws IOException {
                owner.close();
            }
        }
    }

    private static final class PlainCreateCallback extends CreateCallbackBase {
        PlainCreateCallback(SourcePlanner.Plan plan, CancellationToken token, ProgressListener listener) {
            super(plan, token, listener);
        }

        @Override
        void configureFileItem(IOutItem7z item) {
            item.setPropertyEncrypted(false);
        }
    }

    private static final class EncryptedCreateCallback extends CreateCallbackBase implements ICryptoGetTextPassword {
        private final String password;

        EncryptedCreateCallback(SourcePlanner.Plan plan, CancellationToken token, ProgressListener listener, String password) {
            super(plan, token, listener);
            this.password = password;
        }

        @Override
        public String cryptoGetTextPassword() {
            return password;
        }

        @Override
        void configureFileItem(IOutItem7z item) {
            item.setPropertyEncrypted(true);
        }
    }

    // -------------------------------------------------------- verify password

    /**
     * 尝试验证密码。openedWithPassword 表示该压缩包在列出内容时就必须提供密码（文件头已加密）。
     */
    static boolean verifyPassword(Path archive, ArchiveFormat format, char[] password, boolean headerEncrypted,
                                  ArchiveListing listing) throws ArchiveException {
        init();
        String pwd = passwordString(password);
        if (pwd == null) return false;
        try (Opened o = open(archive, format, pwd)) {
            if (headerEncrypted) return true; // 能打开即证明密码正确
            IInArchive in = o.in;
            int n = in.getNumberOfItems();
            int best = -1;
            long bestSize = Long.MAX_VALUE;
            for (int i = 0; i < n; i++) {
                boolean dir = Boolean.TRUE.equals(prop(in, i, PropID.IS_FOLDER));
                boolean enc = Boolean.TRUE.equals(prop(in, i, PropID.ENCRYPTED));
                if (dir || !enc || isSymlink(in, i)) continue;
                long size = asLong(prop(in, i, PropID.SIZE), Long.MAX_VALUE);
                if (size < bestSize) {
                    bestSize = size;
                    best = i;
                }
            }
            if (best < 0) {
                // 没有任何加密条目：不需要密码
                return true;
            }
            final ExtractOperationResult[] result = {null};
            ExtractOperationResult r = in.extractSlow(best, data -> {
                return data.length;
            }, pwd);
            return r == ExtractOperationResult.OK;
        } catch (SevenZipException e) {
            return false;
        }
    }
}
