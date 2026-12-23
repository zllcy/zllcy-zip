package com.zllcy.zip.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ThemePreferenceTest {

    @Test
    void parsesConfigValuesCaseInsensitively() {
        assertEquals(ThemePreference.LIGHT, ThemePreference.fromId("light"));
        assertEquals(ThemePreference.DARK, ThemePreference.fromId("DARK"));
        assertEquals(ThemePreference.SYSTEM, ThemePreference.fromId(" System "));
    }

    @Test
    void fallsBackToLightForMissingOrUnknownValues() {
        assertEquals(ThemePreference.LIGHT, ThemePreference.fromId(null));
        assertEquals(ThemePreference.LIGHT, ThemePreference.fromId(""));
        assertEquals(ThemePreference.LIGHT, ThemePreference.fromId("unknown"));
    }

    @Test
    void resolvesFixedPreferencesAndExposesIds() {
        assertEquals(Theme.LIGHT, ThemePreference.LIGHT.resolve());
        assertEquals(Theme.DARK, ThemePreference.DARK.resolve());
        assertEquals("light", ThemePreference.LIGHT.id());
        assertEquals("dark", ThemePreference.DARK.id());
        assertEquals("system", ThemePreference.SYSTEM.id());
        assertEquals("跟随系统", ThemePreference.SYSTEM.displayName());
        assertEquals("跟随系统", ThemePreference.SYSTEM.toString());
    }
}
