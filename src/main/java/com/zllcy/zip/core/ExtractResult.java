package com.zllcy.zip.core;

import java.util.List;

/** 解压结果统计。 */
public record ExtractResult(int filesExtracted, int directoriesCreated, int filesSkipped, long bytesWritten,
                            List<String> warnings) {
}
