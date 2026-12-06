package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UpdateCheckTest {

    private static LocalApp local(String name, String version) {
        return new LocalApp(name, Version.parse(version), Path.of("C:/Aplikacje", name), null, List.of(), "test");
    }

    private static RemoteApp remote(String name, String version) {
        return new RemoteApp(name, Version.parse(version), name + "/" + name + "-" + version + ".zip", "00", 1, "");
    }

    @Test
    void findsOnlyNewerVersions() {
        List<UpdateCheck.Update> updates = UpdateCheck.find(
                List.of(local("FilmKraker", "1.0.6"), local("Notatnik", "2.1.0"), local("Stary", "0.9")),
                List.of(remote("FilmKraker", "1.0.7"), remote("Notatnik", "2.1.0"), remote("NowaApka", "1.0.0")),
                Version.parse("1.0.0"));
        assertEquals(1, updates.size());
        assertEquals("FilmKraker: 1.0.6 → 1.0.7", updates.get(0).toString());
        assertEquals("filmkraker@1.0.7", updates.get(0).key());
    }

    @Test
    void reportsSelfUpdateWhenAppUpdaterIsOutsideAppsFolder() {
        List<UpdateCheck.Update> updates = UpdateCheck.find(List.of(),
                List.of(remote("AppUpdater", "1.2.0")), Version.parse("1.1.0"));
        assertEquals(List.of("AppUpdater: 1.1.0 → 1.2.0"), updates.stream().map(Object::toString).toList());

        assertEquals(List.of(), UpdateCheck.find(List.of(),
                List.of(remote("AppUpdater", "1.1.0")), Version.parse("1.1.0")));
    }

    @Test
    void doesNotDuplicateSelfWhenAppUpdaterIsInAppsFolder() {
        List<UpdateCheck.Update> updates = UpdateCheck.find(List.of(local("AppUpdater", "1.1.0")),
                List.of(remote("AppUpdater", "1.2.0")), Version.parse("1.1.0"));
        assertEquals(1, updates.size());
    }
}
