package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonAndIndexTest {

    @Test
    void parsesAllTypes() {
        Object v = Json.parse("{\"a\": [1, -2.5e3, true, false, null], \"b\": \"x\\\"\\u0105\\n\"}");
        Map<?, ?> m = (Map<?, ?>) v;
        List<?> a = (List<?>) m.get("a");
        assertEquals(new BigDecimal("1"), a.get(0));
        assertEquals(new BigDecimal("-2.5e3"), a.get(1));
        assertEquals(Boolean.TRUE, a.get(2));
        assertEquals(Boolean.FALSE, a.get(3));
        assertNull(a.get(4));
        assertEquals("x\"ą\n", m.get("b"));
    }

    @Test
    void rejectsInvalidJson() {
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{\"a\": }"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("[1, 2"));
        assertThrows(IllegalArgumentException.class, () -> Json.parse("{} x"));
    }

    @Test
    void parsesIndexAndSkipsBrokenEntries() {
        String json = """
                {
                  "formatVersion": 1,
                  "apps": [
                    {"name": "FilmKraker", "version": "1.0.7", "file": "FilmKraker/FilmKraker-1.0.7.zip",
                     "sha256": "abc", "size": 1234, "notes": "Poprawki"},
                    {"name": "Broken", "version": "x.y", "file": "Broken/Broken-x.zip", "sha256": "abc"},
                    {"name": "NoNotes", "version": "2.0", "file": "NoNotes/NoNotes-2.0.zip", "sha256": "def"}
                  ]
                }
                """;
        List<RemoteApp> apps = UpdateServerClient.parseIndex(json);
        assertEquals(2, apps.size());
        RemoteApp first = apps.get(0);
        assertEquals("FilmKraker", first.name());
        assertEquals(Version.parse("1.0.7"), first.version());
        assertEquals(1234, first.size());
        assertEquals("FilmKraker-1.0.7.zip", first.fileName());
        assertEquals("", apps.get(1).notes());
    }

    @Test
    void encodesFilePathsAndRejectsTraversal() {
        UpdateServerClient client = new UpdateServerClient("http://timeron-pi.local");
        assertEquals("http://timeron-pi.local/Moja%20Apka/Moja%20Apka-1.0.zip",
                client.resolveFile("Moja Apka/Moja Apka-1.0.zip").toString());
        assertThrows(IllegalArgumentException.class, () -> client.resolveFile("../etc/passwd"));
    }
}
