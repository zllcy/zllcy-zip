package com.zllcy.zip.core;

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream;
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream;
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream;
import org.apache.commons.compress.compressors.zstandard.ZstdCompressorInputStream;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 支持的压缩/归档格式。
 */
public enum ArchiveFormat {
    SEVEN_Z("7Z", "7Z 压缩包", "7z", Backend.SEVENZIP, "SEVEN_ZIP", true, true, true, false,
            List.of("7z")),
    ZIP("ZIP", "ZIP 压缩包", "zip", Backend.ZIP4J, "ZIP", true, true, false, false,
            List.of("zip", "zipx", "jar")),
    RAR("RAR", "RAR 压缩包", "rar", Backend.SEVENZIP, "RAR", false, false, false, false,
            List.of("rar")),
    TAR("TAR", "TAR 归档", "tar", Backend.STREAM_TAR, null, true, false, false, false,
            List.of("tar")),
    TAR_GZ("TAR.GZ", "GZIP 压缩的 TAR 归档", "tar.gz", Backend.STREAM_TAR, null, true, false, false, false,
            List.of("tar.gz", "tgz")),
    TAR_BZ2("TAR.BZ2", "BZIP2 压缩的 TAR 归档", "tar.bz2", Backend.STREAM_TAR, null, true, false, false, false,
            List.of("tar.bz2", "tbz2", "tbz")),
    TAR_XZ("TAR.XZ", "XZ 压缩的 TAR 归档", "tar.xz", Backend.STREAM_TAR, null, true, false, false, false,
            List.of("tar.xz", "txz")),
    TAR_ZST("TAR.ZST", "ZSTD 压缩的 TAR 归档", "tar.zst", Backend.STREAM_TAR, null, true, false, false, false,
            List.of("tar.zst", "tzst", "tar.zstd")),
    GZ("GZ", "GZIP 压缩文件", "gz", Backend.STREAM_SINGLE, null, true, false, false, true,
            List.of("gz", "gzip")),
    BZ2("BZ2", "BZIP2 压缩文件", "bz2", Backend.STREAM_SINGLE, null, true, false, false, true,
            List.of("bz2", "bzip2")),
    XZ("XZ", "XZ 压缩文件", "xz", Backend.STREAM_SINGLE, null, true, false, false, true,
            List.of("xz")),
    ZST("ZST", "ZSTD 压缩文件", "zst", Backend.STREAM_SINGLE, null, true, false, false, true,
            List.of("zst", "zstd")),
    ISO("ISO", "ISO 光盘映像", "iso", Backend.SEVENZIP, "ISO", false, false, false, false,
            List.of("iso")),
    CAB("CAB", "Windows CAB 安装包", "cab", Backend.SEVENZIP, "CAB", false, false, false, false,
            List.of("cab")),
    ARJ("ARJ", "ARJ 压缩包", "arj", Backend.SEVENZIP, "ARJ", false, false, false, false,
            List.of("arj")),
    LZH("LZH", "LZH/LHA 压缩包", "lzh", Backend.SEVENZIP, "LZH", false, false, false, false,
            List.of("lzh", "lha")),
    WIM("WIM", "Windows 映像", "wim", Backend.SEVENZIP, "WIM", false, false, false, false,
            List.of("wim")),
    CPIO("CPIO", "CPIO 归档", "cpio", Backend.SEVENZIP, "CPIO", false, false, false, false,
            List.of("cpio")),
    RPM("RPM", "RPM 软件包", "rpm", Backend.SEVENZIP, "RPM", false, false, false, false,
            List.of("rpm")),
    CHM("CHM", "CHM 帮助文档", "chm", Backend.SEVENZIP, "CHM", false, false, false, false,
            List.of("chm")),
    XAR("XAR", "XAR 归档", "xar", Backend.SEVENZIP, "XAR", false, false, false, false,
            List.of("xar")),
    UDF("UDF", "UDF 光盘映像", "udf", Backend.SEVENZIP, "UDF", false, false, false, false,
            List.of("udf")),
    LZMA("LZMA", "LZMA 压缩文件", "lzma", Backend.STREAM_SINGLE, null, false, false, false, true,
            List.of("lzma"));

    public enum Backend {ZIP4J, SEVENZIP, STREAM_TAR, STREAM_SINGLE}

    private final String label;
    private final String description;
    private final String extension;
    private final Backend backend;
    private final String sevenZipName;
    private final boolean canCreate;
    private final boolean canEncrypt;
    private final boolean canEncryptNames;
    private final boolean singleFileOnly;
    private final List<String> extensions;

    ArchiveFormat(String label, String description, String extension, Backend backend, String sevenZipName,
                  boolean canCreate, boolean canEncrypt, boolean canEncryptNames, boolean singleFileOnly,
                  List<String> extensions) {
        this.label = label;
        this.description = description;
        this.extension = extension;
        this.backend = backend;
        this.sevenZipName = sevenZipName;
        this.canCreate = canCreate;
        this.canEncrypt = canEncrypt;
        this.canEncryptNames = canEncryptNames;
        this.singleFileOnly = singleFileOnly;
        this.extensions = extensions;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }

    /** 默认扩展名（不含点），如 "zip"、"tar.gz"。 */
    public String extension() {
        return extension;
    }

    public Backend backend() {
        return backend;
    }

    public String sevenZipName() {
        return sevenZipName;
    }

    public boolean canCreate() {
        return canCreate;
    }

    public boolean canEncrypt() {
        return canEncrypt;
    }

    public boolean canEncryptFileNames() {
        return canEncryptNames;
    }

    public boolean isSingleFileOnly() {
        return singleFileOnly;
    }

    public boolean isTarFamily() {
        return backend == Backend.STREAM_TAR;
    }

    public boolean isSevenZipBackend() {
        return backend == Backend.SEVENZIP;
    }

    /** 是否支持“存储（不压缩）”级别。 */
    public boolean supportsStore() {
        return this == ZIP || this == SEVEN_Z;
    }

    public List<String> extensions() {
        return extensions;
    }

    public String labelWithExtension() {
        return label + " (." + extension + ")";
    }

    /** 可按此格式创建的格式；单文件格式仅在只选中一个文件时可用。 */
    public static List<ArchiveFormat> creatableFormats(boolean singleRegularFile) {
        List<ArchiveFormat> list = new ArrayList<>();
        for (ArchiveFormat f : values()) {
            if (!f.canCreate) continue;
            if (f.singleFileOnly && !singleRegularFile) continue;
            list.add(f);
        }
        return list;
    }

    public static ArchiveFormat fromSevenZipName(String name) {
        for (ArchiveFormat f : values()) {
            if (name.equals(f.sevenZipName)) return f;
        }
        return null;
    }

    /** 根据扩展名（不读取文件内容）猜测格式。 */
    public static ArchiveFormat fromName(String fileName) {
        if (fileName == null) return null;
        String lower = fileName.toLowerCase(Locale.ROOT);
        // 先匹配复合扩展名，如 .tar.gz
        ArchiveFormat best = null;
        int bestLen = -1;
        for (ArchiveFormat f : values()) {
            if (f.backend == Backend.STREAM_SINGLE) continue;
            for (String ext : f.extensions) {
                String suffix = "." + ext;
                if (lower.endsWith(suffix) && suffix.length() > bestLen) {
                    best = f;
                    bestLen = suffix.length();
                }
            }
        }
        if (best != null && best != TAR) {
            // tar.gz 等复合格式优先于单文件 gz 等返回
            if (lower.matches(".*\\.tar\\.(gz|bz2|xz|zst|zstd)$") || best.isTarFamily()) return best;
        }
        // 单扩展名格式
        for (ArchiveFormat f : values()) {
            if (f.backend == Backend.STREAM_TAR) continue;
            for (String ext : f.extensions) {
                if (ext.contains(".")) continue;
                if (lower.endsWith("." + ext)) {
                    if (best != null) return best;
                    return f;
                }
            }
        }
        return best;
    }

    /** 去掉压缩包扩展名后的基础名称，例如 "a.tar.gz" -> "a"。 */
    public static String baseName(String fileName) {
        if (fileName == null) return "";
        String lower = fileName.toLowerCase(Locale.ROOT);
        var volume = SevenZipVolumes.SUFFIX.matcher(fileName);
        if (volume.find()) return fileName.substring(0, volume.start());
        List<String> all = new ArrayList<>();
        for (ArchiveFormat f : values()) all.addAll(f.extensions);
        all.sort(Comparator.comparingInt(String::length).reversed());
        for (String ext : all) {
            String suffix = "." + ext;
            if (lower.endsWith(suffix) && fileName.length() > suffix.length()) {
                return fileName.substring(0, fileName.length() - suffix.length());
            }
        }
        return fileName;
    }

    public static String baseName(Path archive) {
        Path fn = archive.getFileName();
        return baseName(fn == null ? archive.toString() : fn.toString());
    }

    public static String extensionWithDot(ArchiveFormat format) {
        return "." + format.extension;
    }

    public static boolean isKnownArchiveName(String fileName) {
        return fromName(fileName) != null;
    }

    /**
     * 根据文件头魔数识别格式；若无法识别则返回 null。
     * 对于 gz/bz2/xz/zst 会进一步判断内部是否为 tar。
     */
    public static ArchiveFormat detect(Path file) {
        if (file.getFileName() != null && SevenZipVolumes.SUFFIX.matcher(file.getFileName().toString()).find()) return SEVEN_Z;
        byte[] head;
        try (InputStream in = Files.newInputStream(file)) {
            head = in.readNBytes(32774);
        } catch (IOException e) {
            return null;
        }
        int n = head.length;
        if (n < 4) {
            return fromName(file.getFileName() == null ? "" : file.getFileName().toString());
        }
        // ZIP
        if (head[0] == 'P' && head[1] == 'K' && ((head[2] == 3 && head[3] == 4) || (head[2] == 5 && head[3] == 6)
                || (head[2] == 7 && head[3] == 8))) {
            return ZIP;
        }
        // 7Z
        if (n >= 6 && (head[0] & 0xFF) == 0x37 && (head[1] & 0xFF) == 0x7A && (head[2] & 0xFF) == 0xBC
                && (head[3] & 0xFF) == 0xAF && (head[4] & 0xFF) == 0x27 && (head[5] & 0xFF) == 0x1C) {
            return SEVEN_Z;
        }
        // RAR
        if (n >= 7 && head[0] == 'R' && head[1] == 'a' && head[2] == 'r' && head[3] == '!' && head[4] == 0x1A && head[5] == 0x07) {
            return RAR;
        }
        // GZIP
        if ((head[0] & 0xFF) == 0x1F && (head[1] & 0xFF) == 0x8B) {
            return compressedVariant(file, GZ, TAR_GZ);
        }
        // BZIP2
        if (head[0] == 'B' && head[1] == 'Z' && head[2] == 'h' && head[3] >= '1' && head[3] <= '9') {
            return compressedVariant(file, BZ2, TAR_BZ2);
        }
        // XZ
        if (n >= 6 && (head[0] & 0xFF) == 0xFD && head[1] == '7' && head[2] == 'z' && head[3] == 'X' && head[4] == 'Z' && head[5] == 0) {
            return compressedVariant(file, XZ, TAR_XZ);
        }
        // ZSTD
        if ((head[0] & 0xFF) == 0x28 && (head[1] & 0xFF) == 0xB5 && (head[2] & 0xFF) == 0x2F && (head[3] & 0xFF) == 0xFD) {
            return compressedVariant(file, ZST, TAR_ZST);
        }
        // TAR
        if (n >= 512 && TarArchiveInputStream.matches(head, 512)) {
            return TAR;
        }
        // ISO（CD001 位于 0x8001）
        if (n >= 32774 && matchesAscii(head, 32769, "CD001")) {
            return ISO;
        }
        if (n >= 4 && head[0] == 'M' && head[1] == 'S' && head[2] == 'C' && head[3] == 'F') {
            return CAB;
        }
        if (n >= 2 && (head[0] & 0xFF) == 0x60 && (head[1] & 0xFF) == 0xEA) {
            return ARJ;
        }
        if (n >= 5 && head[2] == '-' && head[3] == 'l' && head[4] == 'h') {
            return LZH;
        }
        if (n >= 8 && head[0] == 'M' && head[1] == 'S' && head[2] == 'W' && head[3] == 'I' && head[4] == 'M') {
            return WIM;
        }
        if (n >= 6 && (matchesAscii(head, 0, "070701") || matchesAscii(head, 0, "070702") || matchesAscii(head, 0, "070707"))) {
            return CPIO;
        }
        if (n >= 4 && (head[0] & 0xFF) == 0xED && (head[1] & 0xFF) == 0xAB && (head[2] & 0xFF) == 0xEE && (head[3] & 0xFF) == 0xDB) {
            return RPM;
        }
        if (n >= 4 && head[0] == 'I' && head[1] == 'T' && head[2] == 'S' && head[3] == 'F') {
            return CHM;
        }
        if (n >= 4 && head[0] == 'x' && head[1] == 'a' && head[2] == 'r' && head[3] == '!') {
            return XAR;
        }
        String name = file.getFileName() == null ? "" : file.getFileName().toString();
        return fromName(name);
    }

    private static ArchiveFormat compressedVariant(Path file, ArchiveFormat single, ArchiveFormat tarVariant) {
        String name = file.getFileName() == null ? "" : file.getFileName().toString().toLowerCase(Locale.ROOT);
        for (String ext : tarVariant.extensions) {
            if (ext.contains(".") && name.endsWith("." + ext)) return tarVariant;
        }
        // 通过解压前 512 字节判断内部是否是 tar
        try (InputStream raw = new BufferedInputStream(Files.newInputStream(file));
             InputStream in = openDecompressor(single, raw)) {
            byte[] buf = in.readNBytes(512);
            if (buf.length >= 512 && TarArchiveInputStream.matches(buf, 512)) {
                return tarVariant;
            }
        } catch (Exception ignored) {
            // 解压探测失败时按单文件格式处理，真正的错误会在打开时给出
        }
        return single;
    }

    /** 根据外层压缩格式打开对应的解压流。 */
    public static InputStream openDecompressor(ArchiveFormat singleFormat, InputStream raw) throws IOException {
        return switch (singleFormat) {
            case GZ -> new GzipCompressorInputStream(raw, true);
            case BZ2 -> new BZip2CompressorInputStream(raw, true);
            case XZ -> new XZCompressorInputStream(raw, true);
            case ZST -> new ZstdCompressorInputStream(raw);
            case LZMA -> new org.tukaani.xz.LZMAInputStream(raw, 256 * 1024);
            default -> throw new IOException("不是单文件压缩格式: " + singleFormat);
        };
    }

    /** 返回 tar 系列格式对应的外层压缩格式；TAR 返回 null。 */
    public static ArchiveFormat outerOfTar(ArchiveFormat format) {
        return switch (format) {
            case TAR -> null;
            case TAR_GZ -> GZ;
            case TAR_BZ2 -> BZ2;
            case TAR_XZ -> XZ;
            case TAR_ZST -> ZST;
            default -> null;
        };
    }

    public static ArchiveFormat tarOfOuter(ArchiveFormat outer) {
        return switch (outer) {
            case GZ -> TAR_GZ;
            case BZ2 -> TAR_BZ2;
            case XZ -> TAR_XZ;
            case ZST -> TAR_ZST;
            default -> null;
        };
    }

    private static boolean matchesAscii(byte[] data, int offset, String ascii) {
        if (offset + ascii.length() > data.length) return false;
        byte[] b = ascii.getBytes(StandardCharsets.US_ASCII);
        for (int i = 0; i < b.length; i++) {
            if (data[offset + i] != b[i]) return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return label;
    }

    static List<String> allExtensionsForTests() {
        List<String> all = new ArrayList<>();
        for (ArchiveFormat f : values()) all.addAll(f.extensions);
        return Arrays.asList(all.toArray(new String[0]));
    }
}
