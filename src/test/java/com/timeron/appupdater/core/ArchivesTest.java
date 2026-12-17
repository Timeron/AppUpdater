package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchivesTest {

    @TempDir
    Path dir;

    @Test
    void appNameIsPrefixBeforeDateOrNumber() {
        assertEquals("FilmKraker", Archives.appName("FilmKraker-2026-12-17.zip"));
        assertEquals("FilmKraker", Archives.appName("FilmKraker_20261217_1030.ZIP"));
        assertEquals("FilmKraker", Archives.appName("FilmKraker 2026-12-17.zip"));
        assertEquals("Film-Kraker", Archives.appName("Film-Kraker-1.zip"));
        assertEquals("FilmKraker_baza", Archives.appName("FilmKraker_baza.zip"));
        assertEquals("Safe", Archives.appName("Safe.zip"));
        assertEquals("Safe", Archives.appName("Safe.2026.zip"));
    }

    private Path archive(String relative, String content, Instant created) throws IOException {
        Path file = dir.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, content);
        Files.setAttribute(file, "basic:creationTime", java.nio.file.attribute.FileTime.from(created));
        return file;
    }

    @Test
    void scanFindsZipsInFolderAndSubfoldersNewestFirst() throws IOException {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");
        archive("FilmKraker-1.zip", "x", now.minusSeconds(3600));
        archive("FilmKraker/FilmKraker-2.zip", "xx", now);
        archive("Safe.zip", "x", now);
        archive("notatki.txt", "x", now);
        archive(".ukryte/Ukryte-1.zip", "x", now);
        archive("Kopie/Safe.zip", "x", now);

        Archives.ScanResult result = Archives.scan(dir);

        assertEquals(List.of("FilmKraker-2.zip", "FilmKraker-1.zip", "Safe.zip"),
                result.archives().stream().map(Archives.Archive::fileName).toList());
        assertEquals(2, result.archives().get(0).size());
        assertEquals(1, result.warnings().size());
        assertTrue(result.warnings().get(0).contains("Safe.zip"));
    }

    @Test
    void parsesSftpLongListing() {
        List<Archives.RemoteArchive> remote = Archives.parseListing(List.of(
                "-rw-******    ? 1001     1001     30891449 Dec  9 21:04 FilmKraker/FilmKraker-2026-12-01.zip",
                "-rw-rw----    1 1001     1001          12 Dec 17  2026 ./Safe/Safe.zip",
                "-rw-rw----    1 1001     1001          12 Dec 17 10:00 Safe/.Safe-2.zip.part",
                "drwxrwx---    2 1001     1001        4096 Dec 17 10:00 Safe/stare.zip",
                "Can't ls: \"/archiwa/*/*.zip\" not found"));
        assertEquals(List.of(
                new Archives.RemoteArchive("FilmKraker", "FilmKraker-2026-12-01.zip", 30891449),
                new Archives.RemoteArchive("Safe", "Safe.zip", 12)), remote);
    }

    @Test
    void planSelectsNewestArchiveOfEachApp() throws IOException {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");
        Path newest = archive("FilmKraker-2026-12-17.zip", "nowa", now);
        archive("FilmKraker-2026-12-10.zip", "stara", now.minusSeconds(7 * 86400));
        archive("FilmKraker-2026-12-01.zip", "x", now.minusSeconds(16 * 86400));
        archive("Safe.zip", "abc", now);
        archive("PhotoN-1.zip", "abc", now);

        List<Archives.Item> plan = Archives.plan(Archives.scan(dir).archives(), List.of(
                new Archives.RemoteArchive("filmkraker", "FilmKraker-2026-12-01.zip", 1),
                new Archives.RemoteArchive("Safe", "Safe.zip", 999)));
        Map<String, Archives.Item> byFile = plan.stream()
                .collect(Collectors.toMap(i -> i.archive().fileName(), Function.identity()));

        Archives.Item latest = byFile.get("FilmKraker-2026-12-17.zip");
        assertEquals(Archives.State.LATEST, latest.state());
        assertEquals(newest, latest.archive().file());
        assertEquals("filmkraker/FilmKraker-2026-12-17.zip", latest.remotePath());
        assertEquals(1, latest.onServer());
        assertEquals(Archives.State.OLDER, byFile.get("FilmKraker-2026-12-10.zip").state());
        assertFalse(byFile.get("FilmKraker-2026-12-10.zip").latest());
        assertEquals(Archives.State.ON_SERVER, byFile.get("FilmKraker-2026-12-01.zip").state());
        assertEquals(Archives.State.DIFFERENT, byFile.get("Safe.zip").state());
        assertTrue(byFile.get("Safe.zip").state().uploadable());
        assertFalse(byFile.get("Safe.zip").state().upload());
        assertEquals(Archives.State.LATEST, byFile.get("PhotoN-1.zip").state());
        assertEquals("PhotoN/PhotoN-1.zip", byFile.get("PhotoN-1.zip").remotePath());
    }

    @Test
    void sameCreationTimeNewestByFileName() throws IOException {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");
        archive("Safe-2026-12-01.zip", "x", now);
        archive("Safe-2026-12-17.zip", "x", now);
        List<Archives.Item> plan = Archives.plan(Archives.scan(dir).archives(), List.of());
        assertEquals("Safe-2026-12-17.zip", plan.get(0).archive().fileName());
        assertEquals(Archives.State.LATEST, plan.get(0).state());
        assertEquals(Archives.State.OLDER, plan.get(1).state());
    }

    @Test
    void piCommandCreatesPrivateArchiveDir() {
        assertEquals("sudo install -d -m 2770 -o appupdaterftp -g appupdaterftp /srv/appupdater/archiwa"
                + " && echo 'Katalog archiwa gotowy.'", Archives.piCommand("appupdaterftp"));
        assertThrows(IllegalArgumentException.class, () -> Archives.piCommand("x; rm -rf /"));
    }

    @Test
    void fileErrorIsNotReportedAsRejectedKey() {
        assertFalse(SftpPublisher.describeError(List.of("remote mkdir \"/probe\": Permission denied"))
                .startsWith(SftpPublisher.KEY_REJECTED));
    }
}
