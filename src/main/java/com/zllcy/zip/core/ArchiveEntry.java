package com.zllcy.zip.core;

/**
 * 压缩包内的一项（统一使用斜杠分隔、不含首尾斜杠的安全相对路径）。
 *
 * @param path        规范化后的相对路径
 * @param directory   是否为目录
 * @param size        解压后大小（字节），未知为 -1
 * @param packedSize  压缩后大小（字节），未知为 -1
 * @param modified    最后修改时间（epoch 毫秒），未知为 -1
 * @param encrypted   是否加密
 */
public record ArchiveEntry(String path, boolean directory, long size, long packedSize, long modified, boolean encrypted) {
    public String name() {
        int idx = path.lastIndexOf('/');
        return idx < 0 ? path : path.substring(idx + 1);
    }

    public String parent() {
        int idx = path.lastIndexOf('/');
        return idx < 0 ? "" : path.substring(0, idx);
    }
}
