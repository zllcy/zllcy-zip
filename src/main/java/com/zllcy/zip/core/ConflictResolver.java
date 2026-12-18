package com.zllcy.zip.core;

import java.nio.file.Path;

/** 解压过程中遇到同名文件时询问用户。实现可能在后台线程中被调用。 */
@FunctionalInterface
public interface ConflictResolver {
    ConflictChoice resolve(Path target, boolean targetIsDirectory, boolean incomingIsDirectory);
}
