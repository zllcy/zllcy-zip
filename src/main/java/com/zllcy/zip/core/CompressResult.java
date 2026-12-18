package com.zllcy.zip.core;

import java.nio.file.Path;

/** 压缩结果统计。 */
public record CompressResult(Path output, int entries, int files, long inputBytes, long outputBytes) {
}
