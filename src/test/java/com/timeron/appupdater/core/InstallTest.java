package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Okno „Instalacja”: starsze wersje w index.json, lista do instalacji, postęp rozpakowywania. */
class InstallTest {

    @TempDir
    Path temp;

    @Test
    void parsesPreviousVersionsNewestFirst() {
        String json = """
                {"formatVersion": 1, "apps": [
                  {"name": "Demo", "version": "1.10.0", "file": "Demo/Demo-1.10.0.zip", "sha256": "aa", "size": 5,
                   "previous": [
                     {"version": "1.0.0", "file": "Demo/Demo-1.0.0.zip", "sha256": "cc", "size": 3},
                     {"version": "1.2.0", "file": "Demo/Demo-1.2.0.zip", "sha256": "bb", "size": 4, "notes": "poprawki"},
                     {"version": "1.2", "file": "Demo/Demo-1.2.zip", "sha256": "dd"},
                     {"version": "2.0.0", "file": "Demo/Demo-2.0.0.zip", "sha256": "ee"},
                     {"version": "1.1.0", "file": "Demo/Demo-1.1.0.zip"}
                   ]},
                  {"name": "Solo", "version": "2.0", "file": "Solo/Solo-2.0.zip", "sha256": "ff"}
                ]}""";
        List<RemoteApp> apps = UpdateServerClient.parseIndex(json);
        RemoteApp demo = apps.get(0);
        assertEquals("1.10.0", demo.version().toString());
        // duplikat 1.2, wersja nowsza od najnowszej i wpis bez sha256 są pomijane
        assertEquals(List.of("1.10.0", "1.2.0", "1.0.0"),
                demo.allVersions().stream().map(v -> v.version().toString()).toList());
        RemoteApp old = demo.previous().get(0);
        assertEquals("Demo", old.name());
        assertEquals("Demo-1.2.0.zip", old.fileName());
        assertEquals("poprawki", old.notes());
        assertEquals(4, old.size());
        assertTrue(demo.allVersions().get(0).previous().isEmpty());
        assertEquals(1, apps.get(1).allVersions().size());
    }

    @Test
    void listsOnlyAppsMissingFromFolder() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Files.createDirectories(apps.resolve("Zajety"));
        List<LocalApp> locals = List.of(new LocalApp("filmkraker", null, apps.resolve("FilmKraker"), null, List.of(), "folder"));
        List<RemoteApp> remotes = List.of(
                remote("FilmKraker"), remote("Nowa"), remote(AppInfo.NAME), remote("Zajety"), remote("..\\zle"), remote("Alfa"));

        List<InstallList.Candidate> found = InstallList.find(apps, locals, remotes);
        assertEquals(List.of("Alfa", "Nowa", "Zajety"), found.stream().map(c -> c.remote().name()).toList());
        assertFalse(found.get(1).folderExists());
        assertEquals(apps.resolve("Nowa"), found.get(1).target());
        assertTrue(found.get(2).folderExists());
    }

    @Test
    void installsNewAppWithExtractProgress() throws IOException {
        Path apps = Files.createDirectories(temp.resolve("apps"));
        Path zip = temp.resolve("Nowa-1.0.0.zip");
        byte[] big = new byte[300_000];
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("Nowa/Nowa.exe"));
            out.write(big);
            out.closeEntry();
            out.putNextEntry(new ZipEntry("Nowa/appupdater.properties"));
            out.write("name=Nowa\nversion=1.0.0\nexe=Nowa.exe\n".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        List<long[]> progress = new ArrayList<>();
        Path folder = new AppInstaller(apps).install(zip, remote("Nowa"), null, (done, total) -> progress.add(new long[]{done, total}));

        assertEquals(apps.resolve("Nowa"), folder);
        assertEquals(big.length, Files.size(folder.resolve("Nowa.exe")));
        assertTrue(progress.size() > 2, "postęp powinien być zgłaszany w trakcie");
        long[] last = progress.get(progress.size() - 1);
        assertEquals(last[1], last[0], "na końcu rozpakowano wszystko");
        assertTrue(last[1] > big.length);
        assertEquals("1.0.0", new LocalAppScanner().scanFolder(folder).version().toString());
    }

    @Test
    void rejectsUnsafeAppName() {
        assertThrows(IOException.class, () -> new AppInstaller(temp).install(temp.resolve("x.zip"), remote("../x"), null));
        assertTrue(AppInstaller.isPlainFolderName("Film Kraker 2"));
        assertFalse(AppInstaller.isPlainFolderName("a:b"));
        assertFalse(AppInstaller.isPlainFolderName(".."));
    }

    private static RemoteApp remote(String name) {
        return new RemoteApp(name, Version.parse("1.0.0"), name + "/" + name + "-1.0.0.zip", "00", 0, "");
    }
}
