package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionTest {

    @Test
    void comparesNumericallyNotAlphabetically() {
        assertTrue(Version.parse("1.0.10").isNewerThan(Version.parse("1.0.9")));
        assertTrue(Version.parse("2.0").isNewerThan(Version.parse("1.99.99")));
    }

    @Test
    void missingPartsAreZeros() {
        assertEquals(Version.parse("1.0"), Version.parse("1.0.0"));
        assertEquals(Version.parse("1.0").hashCode(), Version.parse("1.0.0").hashCode());
        assertTrue(Version.parse("1.0.1").isNewerThan(Version.parse("1.0")));
    }

    @Test
    void releaseIsNewerThanQualifier() {
        assertTrue(Version.parse("1.0.7").isNewerThan(Version.parse("1.0.7-beta")));
        assertTrue(Version.parse("1.0.7-beta2").isNewerThan(Version.parse("1.0.7-beta1")));
        assertTrue(Version.parse("1.0.7-RC1").isNewerThan(Version.parse("1.0.7-beta")));
    }

    @Test
    void rejectsGarbage() {
        assertTrue(Version.tryParse("abc").isEmpty());
        assertTrue(Version.tryParse("1..2").isEmpty());
        assertTrue(Version.tryParse("").isEmpty());
        assertTrue(Version.tryParse(null).isEmpty());
    }
}
