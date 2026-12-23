package com.zllcy.zip.ui;

import java.util.Locale;

/**
 * 用户的主题偏好：浅色、深色或跟随系统。
 * 实际生效的主题由 {@link #resolve()} 解析为具体的 {@link Theme}。
 */
public enum ThemePreference {
    LIGHT("light", "浅色", Theme.LIGHT),
    DARK("dark", "深色", Theme.DARK),
    SYSTEM("system", "跟随系统", null);

    private final String id;
    private final String displayName;
    private final Theme fixedTheme;

    ThemePreference(String id, String displayName, Theme fixedTheme) {
        this.id = id;
        this.displayName = displayName;
        this.fixedTheme = fixedTheme;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    /** 解析为实际生效的主题；跟随系统时读取 Windows 系统应用主题。 */
    public Theme resolve() {
        return this == SYSTEM ? SystemTheme.current() : fixedTheme;
    }

    public static ThemePreference fromId(String id) {
        if (id != null) {
            String normalized = id.trim().toLowerCase(Locale.ROOT);
            for (ThemePreference preference : values()) {
                if (preference.id.equals(normalized)) {
                    return preference;
                }
            }
        }
        return LIGHT;
    }

    @Override
    public String toString() {
        return displayName;
    }
}
