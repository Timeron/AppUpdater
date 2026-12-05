package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PreserveMatcherTest {

    @Test
    void matchesGlobs() {
        PreserveMatcher m = new PreserveMatcher(List.of("config/**", "*.db", "data", "**/user.ini"));
        assertTrue(m.matches("config/settings.json"));
        assertTrue(m.matches("config/sub/a.txt"));
        assertTrue(m.matches("app.db"));
        assertFalse(m.matches("lib/app.db"));          // *.db tylko w katalogu głównym
        assertTrue(m.matches("data/x/y.bin"));         // katalog obejmuje zawartość
        assertTrue(m.matches("user.ini"));
        assertTrue(m.matches("a/b/user.ini"));
        assertTrue(m.matches("CONFIG/Settings.json")); // bez rozróżniania wielkości liter
        assertFalse(m.matches("FilmKraker-1.0.6.exe"));
        assertFalse(m.matches("configuration.txt"));
    }
}
