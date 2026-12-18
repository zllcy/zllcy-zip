package com.zllcy.zip;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppVersionTest {
    @Test
    void versionComesFromPom() {
        assertFalse(AppVersion.get().isBlank());
        assertFalse(AppVersion.get().contains("${"), "版本资源应已由 Maven 过滤替换");
        assertTrue(AppVersion.get().matches("^\\d+\\.\\d+\\.\\d+.*"), AppVersion.get());
    }
}
