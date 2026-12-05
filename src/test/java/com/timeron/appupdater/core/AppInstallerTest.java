package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppInstallerTest {

    @TempDir
    Path temp;

    @Test
    void scannerRecognizesVersions() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Path a = Files.createDirectories(apps.resolve("FilmKraker"));
        Files.writeString(a.resolve("FilmKraker-1.0.6.exe"), "x");
        Files.writeString(a.resolve("FilmKraker-1.0.10.exe"), "x"); // pozostałość - wybierana najwyższa
        Path b = Files.createDirectories(apps.resolve("Inna"));
        Files.writeString(b.resolve(AppDescriptor.FILE_NAME), "name=InnaApka\nversion=2.1\npreserve=config/**, *.db\n");
        Files.createDirectories(apps.resolve("Pusta"));
        Files.createDirectories(apps.resolve(".appupdater"));

        List<LocalApp> found = new LocalAppScanner().scan(apps);
        assertEquals(3, found.size());
        LocalApp film = found.get(0);
        assertEquals("FilmKraker", film.name());
        assertEquals(Version.parse("1.0.10"), film.version());
        LocalApp inna = found.get(1);
        assertEquals("InnaApka", inna.name());
        assertEquals(List.of("config/**", "*.db"), inna.preserve());
        LocalApp pusta = found.get(2);
        assertNull(pusta.version());
    }

    @Test
    void updatesKeepingUserFilesAndAllowsRestore() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Path folder = Files.createDirectories(apps.resolve("FilmKraker"));
        Files.writeString(folder.resolve("FilmKraker-1.0.6.exe"), "old");
        Files.writeString(folder.resolve("old-only.txt"), "remove me");
        Files.writeString(folder.resolve(AppDescriptor.FILE_NAME),
                "name=FilmKraker\nversion=1.0.6\npreserve=config/**\n");
        Files.createDirectories(folder.resolve("config"));
        Files.writeString(folder.resolve("config/settings.json"), "user settings");

        Map<String, String> files = new LinkedHashMap<>();
        // zip z jednym katalogiem głównym - powinien zostać "spłaszczony"
        files.put("FilmKraker/FilmKraker-1.0.7.exe", "new");
        files.put("FilmKraker/" + AppDescriptor.FILE_NAME, "name=FilmKraker\nversion=1.0.7\npreserve=config/**\n");
        files.put("FilmKraker/config/settings.json", "default settings");
        files.put("FilmKraker/lib/app.jar", "jar");
        Path zip = zip(files);

        LocalApp existing = new LocalAppScanner().scanFolder(folder);
        RemoteApp remote = new RemoteApp("FilmKraker", Version.parse("1.0.7"), "FilmKraker/FilmKraker-1.0.7.zip",
                "-", 0, "");
        AppInstaller installer = new AppInstaller(apps);
        installer.install(zip, remote, existing);

        assertTrue(Files.exists(folder.resolve("FilmKraker-1.0.7.exe")));
        assertTrue(Files.exists(folder.resolve("lib/app.jar")));
        assertFalse(Files.exists(folder.resolve("FilmKraker-1.0.6.exe")));
        assertFalse(Files.exists(folder.resolve("old-only.txt")));
        assertEquals("user settings", Files.readString(folder.resolve("config/settings.json")));

        LocalApp updated = new LocalAppScanner().scanFolder(folder);
        assertEquals(Version.parse("1.0.7"), updated.version());
        assertEquals(Version.parse("1.0.6"), installer.backupOf(updated).orElseThrow().version());

        installer.restoreBackup(updated);
        LocalApp restored = new LocalAppScanner().scanFolder(folder);
        assertEquals(Version.parse("1.0.6"), restored.version());
        assertEquals(Version.parse("1.0.7"), installer.backupOf(restored).orElseThrow().version());
    }

    @Test
    void installsNewApp() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Path zip = zip(Map.of("NowaApka-1.0.exe", "x", "lib/a.jar", "y"));
        RemoteApp remote = new RemoteApp("NowaApka", Version.parse("1.0"), "NowaApka/NowaApka-1.0.zip", "-", 0, "");
        Path installed = new AppInstaller(apps).install(zip, remote, null);
        assertEquals(apps.resolve("NowaApka"), installed);
        assertTrue(Files.exists(installed.resolve("NowaApka-1.0.exe")));
        assertTrue(Files.exists(installed.resolve("lib/a.jar")));
    }

    @Test
    void rejectsZipSlipAndKeepsOldVersion() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Path folder = Files.createDirectories(apps.resolve("Evil"));
        Files.writeString(folder.resolve("Evil-1.0.exe"), "old");
        Path zip = zip(Map.of("Evil-1.1.exe", "x", "../../outside.txt", "pwned"));
        LocalApp existing = new LocalAppScanner().scanFolder(folder);
        RemoteApp remote = new RemoteApp("Evil", Version.parse("1.1"), "Evil/Evil-1.1.zip", "-", 0, "");

        assertThrows(IOException.class, () -> new AppInstaller(apps).install(zip, remote, existing));
        assertTrue(Files.exists(folder.resolve("Evil-1.0.exe")));
        assertFalse(Files.exists(temp.resolve("outside.txt")));
    }

    @Test
    void comparesLocalAndRemote() {
        LocalApp a = new LocalApp("FilmKraker", Version.parse("1.0.6"), temp.resolve("FilmKraker"), null, List.of(), "");
        LocalApp b = new LocalApp("Stara", Version.parse("3.0"), temp.resolve("Stara"), null, List.of(), "");
        RemoteApp ra = new RemoteApp("filmkraker", Version.parse("1.0.7"), "f", "s", 0, "");
        RemoteApp rc = new RemoteApp("Nowa", Version.parse("1.0"), "f", "s", 0, "");

        List<AppStatus> statuses = AppStatus.compare(List.of(a, b), List.of(ra, rc));
        assertEquals(AppStatus.State.UPDATE_AVAILABLE, statuses.get(0).state());
        assertEquals(AppStatus.State.NOT_INSTALLED, statuses.get(1).state());
        assertEquals(AppStatus.State.NOT_ON_SERVER, statuses.get(2).state());

        assertEquals(AppStatus.State.NOT_CHECKED, AppStatus.compare(List.of(a), null).get(0).state());
    }

    private Path zip(Map<String, String> files) throws IOException {
        Path zip = Files.createTempFile(temp, "pkg", ".zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> e : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return zip;
    }
}
