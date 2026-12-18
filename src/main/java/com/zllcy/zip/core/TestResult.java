package com.zllcy.zip.core;

import java.util.List;

/** 压缩包完整性测试结果。 */
public record TestResult(boolean ok, int itemsTested, long bytesTested, List<String> errors) {
}
