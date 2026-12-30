package com.zllcy.zip.core;

import net.sf.sevenzipjbinding.IInStream;
import net.sf.sevenzipjbinding.SevenZipException;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.TreeMap;
import java.util.regex.Pattern;

/** 将同目录的 7z 分卷映射到连续偏移量，只保持当前卷打开。 */
final class SevenZipVolumes implements IInStream {
    static final Pattern SUFFIX = Pattern.compile("(?i)\\.7z\\.[0-9]{3,9}$");
    private final TreeMap<Long, Path> parts = new TreeMap<>();
    private long size;
    private long position;
    private Path current;
    private RandomAccessFile file;

    SevenZipVolumes(Path selected) throws IOException {
        String name = selected.getFileName().toString();
        String prefix = name.substring(0, name.lastIndexOf('.') + 1);
        TreeMap<Long, Path> ordered = new TreeMap<>();
        try (var siblings = Files.newDirectoryStream(selected.toAbsolutePath().getParent())) {
            for (Path path : siblings) {
                String candidate = path.getFileName().toString();
                if (!candidate.regionMatches(true, 0, prefix, 0, prefix.length())) continue;
                String number = candidate.substring(prefix.length());
                if (!number.matches("[0-9]{3,9}")) continue;
                long index = Long.parseLong(number);
                if (index == 0) continue;
                if (ordered.put(index, path) != null) throw new IOException("重复分卷：" + candidate);
            }
        }
        long expected = 1;
        for (var part : ordered.entrySet()) {
            if (part.getKey() != expected) throw new IOException("缺少分卷：" + prefix + "%03d".formatted(expected));
            expected++;
            long length = Files.size(part.getValue());
            if (length == 0) throw new IOException("空分卷：" + part.getValue());
            parts.put(size, part.getValue());
            size += length;
        }
        if (parts.isEmpty()) throw new IOException("未找到分卷：" + name);
    }

    long size() {
        return size;
    }

    @Override
    public synchronized long seek(long offset, int origin) throws SevenZipException {
        long base = switch (origin) {
            case SEEK_SET -> 0;
            case SEEK_CUR -> position;
            case SEEK_END -> size;
            default -> throw new SevenZipException("无效的定位方式");
        };
        if (base + offset < 0) throw new SevenZipException("无效的分卷偏移量");
        return position = base + offset;
    }

    @Override
    public synchronized int read(byte[] data) throws SevenZipException {
        if (position >= size || data.length == 0) return 0;
        var part = parts.floorEntry(position);
        try {
            if (!part.getValue().equals(current)) {
                close();
                file = new RandomAccessFile(part.getValue().toFile(), "r");
                current = part.getValue();
            }
            file.seek(position - part.getKey());
            int count = file.read(data);
            if (count < 0) throw new IOException("分卷提前结束：" + current);
            position += count;
            return count;
        } catch (IOException e) {
            throw new SevenZipException(e);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        current = null;
        if (file != null) file.close();
    }
}
