package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArtifactNameTest {

    @Test
    void parsesSimpleName() {
        ArtifactName a = ArtifactName.parse("FilmKraker-1.0.6.exe", "exe").orElseThrow();
        assertEquals("FilmKraker", a.name());
        assertEquals(Version.parse("1.0.6"), a.version());
    }

    @Test
    void nameMayContainDashesAndDigits() {
        ArtifactName a = ArtifactName.parse("My-App-2-1.0.zip", "zip").orElseThrow();
        assertEquals("My-App-2", a.name());
        assertEquals(Version.parse("1.0"), a.version());
    }

    @Test
    void parsesQualifier() {
        ArtifactName a = ArtifactName.parse("FilmKraker-2.0.0-beta1.EXE", "exe").orElseThrow();
        assertEquals("FilmKraker", a.name());
        assertEquals("beta1", a.version().qualifier());
    }

    @Test
    void rejectsNamesWithoutVersion() {
        assertTrue(ArtifactName.parse("FilmKraker.exe", "exe").isEmpty());
        assertTrue(ArtifactName.parse("FilmKraker-1.0.6.exe", "zip").isEmpty());
    }
}
