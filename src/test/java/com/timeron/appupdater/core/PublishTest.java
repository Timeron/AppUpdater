package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishTest {

    @TempDir
    Path dir;

    private void touch(String relative) throws IOException {
        Path file = dir.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.writeString(file, "x");
    }

    @Test
    void scannerFindsZipsInFolderAndSubfolders() throws IOException {
        touch("FilmKraker-1.0.7.zip");
        touch("FilmKraker-1.0.7.txt");
        touch("Notatnik/Notatnik-2.2.0.zip");
        touch("Notatnik/Notatnik-2.2.0.zip.bak");
        touch("bez-wersji.zip");
        touch("Kopie/FilmKraker-1.0.7.zip");
        touch(".ukryty/Ukryta-1.0.0.zip");
        touch("Gleboko/Dalej/Gleboka-1.0.0.zip");

        PublishScanner.Result result = new PublishScanner().scan(dir);

        assertEquals(List.of("FilmKraker 1.0.7", "Notatnik 2.2.0"),
                result.packages().stream().map(p -> p.name() + " " + p.version()).toList());
        assertNotNull(result.packages().get(0).notes());
        assertNull(result.packages().get(1).notes());
        assertEquals(2, result.warnings().size(), result.warnings().toString()); // bez-wersji.zip + duplikat
    }

    @Test
    void parsesSftpListing() {
        List<PublishPlan.RemoteFile> files = PublishPlan.parseListing(List.of(
                "sftp> cd \"/files\"",
                "FilmKraker/FilmKraker-1.0.6.zip",
                "FilmKraker/FilmKraker-1.0.7.zip",
                "filmkraker2/FilmKraker-9.0.0.zip",   // nazwa inna niż katalog - generator pomija
                "notatnik/Notatnik-2.1.0.zip",
                "Can't ls: \"/files/*/*.zip\" not found"));
        assertEquals(3, files.size());
        assertEquals("notatnik", files.get(2).folder());
    }

    @Test
    void plansOnlyMissingNewestVersions() {
        List<PublishScanner.Package> locals = List.of(
                pkg("FilmKraker", "1.0.7"),   // jest na serwerze
                pkg("FilmKraker", "1.0.8"),   // nowa wersja
                pkg("Notatnik", "2.0.0"),     // serwer ma nowszą
                pkg("NowaApka", "0.9.0"),     // w folderze jest nowsza
                pkg("NowaApka", "1.0.0"),     // nowa aplikacja
                pkg("Stara", "1.0.0"));       // jest na serwerze
        List<PublishPlan.RemoteFile> remote = PublishPlan.parseListing(List.of(
                "FilmKraker/FilmKraker-1.0.6.zip",
                "FilmKraker/FilmKraker-1.0.7.zip",
                "notatnik/Notatnik-2.1.0.zip",
                "Stara/Stara-1.0.0.zip"));

        Map<String, PublishPlan.Item> plan = PublishPlan.plan(locals, remote).stream()
                .collect(Collectors.toMap(i -> i.pkg().name() + " " + i.pkg().version(), Function.identity()));

        assertEquals(PublishPlan.State.ON_SERVER, plan.get("FilmKraker 1.0.7").state());
        assertEquals(PublishPlan.State.NEW_VERSION, plan.get("FilmKraker 1.0.8").state());
        assertEquals("1.0.7", plan.get("FilmKraker 1.0.8").serverNewest().toString());
        assertEquals(PublishPlan.State.SERVER_NEWER, plan.get("Notatnik 2.0.0").state());
        assertEquals("notatnik", plan.get("Notatnik 2.0.0").remoteFolder());
        assertEquals(PublishPlan.State.LOCAL_NEWER, plan.get("NowaApka 0.9.0").state());
        assertEquals(PublishPlan.State.NEW_APP, plan.get("NowaApka 1.0.0").state());
        assertEquals("NowaApka", plan.get("NowaApka 1.0.0").remoteFolder());
        assertEquals(PublishPlan.State.ON_SERVER, plan.get("Stara 1.0.0").state());
        // starsze wersje, których nie ma na serwerze, można wysłać na życzenie
        assertTrue(plan.get("Notatnik 2.0.0").state().older());
        assertTrue(plan.get("NowaApka 0.9.0").state().older());
        assertTrue(plan.get("FilmKraker 1.0.8").state().uploadable());
        assertFalse(plan.get("FilmKraker 1.0.8").state().older());
        assertFalse(plan.get("Stara 1.0.0").state().uploadable());
    }

    @Test
    void remoteNameUsesExistingFolder() {
        PublishPlan.Item item = PublishPlan.plan(List.of(pkg("Notatnik", "2.2.0")),
                PublishPlan.parseListing(List.of("notatnik/Notatnik-2.1.0.zip"))).get(0);
        assertEquals("notatnik/Notatnik-2.2.0.zip", PublishPlan.remoteName(item, false));
    }

    @Test
    void sftpHelpers() {
        assertEquals("\"C:/Wydania/A-1.0.0.zip\"", SftpPublisher.quote("C:\\Wydania\\A-1.0.0.zip"));
        assertTrue(SftpPublisher.describeError(List.of("appupdaterftp@pi: Permission denied (publickey,password).",
                "Connection closed")).contains("odrzucił klucz"));
        assertTrue(SftpPublisher.describeError(List.of("ssh: Could not resolve hostname x: No such host is known."))
                .contains("Nie znaleziono serwera"));
        assertThrows(IllegalArgumentException.class, () -> new SftpPublisher(" ", "u", dir));
    }

    @Test
    void piCommandAcceptsOnlyPublicKeys() {
        String command = PublishKey.piCommand("ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIabc+/= appupdater-publish@PC-1");
        assertTrue(command.contains("/srv/appupdater/.ssh/authorized_keys"));
        assertThrows(IllegalArgumentException.class, () -> PublishKey.piCommand("ssh-ed25519 AAA'; rm -rf / #"));
    }

    @Test
    void readsIconDeclaredInDescriptor() throws IOException {
        Path zip = zip("Demo-1.0.0.zip",
                "Demo/appupdater.properties", "name=Demo\nversion=1.0.0\nicon=appupdater/icon.png\n",
                "Demo/appupdater/icon.png", "PNG",
                "Demo/Demo.exe", "EXE");
        assertEquals("PNG", new String(PackageIcon.read(zip).orElseThrow(), java.nio.charset.StandardCharsets.UTF_8));

        Path noIcon = zip("Plain-2.0.0.zip",
                "appupdater.properties", "name=Plain\nversion=2.0.0\n",
                "Plain.exe", "EXE");
        assertTrue(PackageIcon.read(noIcon).isEmpty());

        Path missing = zip("Missing-1.0.0.zip",
                "appupdater.properties", "name=Missing\nversion=1.0.0\nicon=appupdater/icon.png\n");
        assertTrue(PackageIcon.read(missing).isEmpty());

        Path escape = zip("Escape-1.0.0.zip",
                "A/appupdater.properties", "icon=../secret.png\n",
                "A/x.png", "PNG");
        assertTrue(PackageIcon.read(escape).isEmpty());
    }

    @Test
    void iconPathMustStayInsideApp() {
        assertEquals("appupdater/icon.png", AppDescriptor.safeRelativePath(" appupdater\\icon.png "));
        assertNull(AppDescriptor.safeRelativePath("../icon.png"));
        assertNull(AppDescriptor.safeRelativePath("/icon.png"));
        assertNull(AppDescriptor.safeRelativePath("C:/icon.png"));
        assertNull(AppDescriptor.safeRelativePath("a//icon.png"));
        assertNull(AppDescriptor.safeRelativePath(""));
    }

    @Test
    void commonRoot() {
        assertEquals("A/", PackageIcon.commonRoot(List.of("A/x.exe", "A/b/c.dll")));
        assertEquals("", PackageIcon.commonRoot(List.of("A/x.exe", "B/c.dll")));
        assertEquals("", PackageIcon.commonRoot(List.of("x.exe", "A/c.dll")));
    }

    /** Zip z par: nazwa wpisu, zawartość. */
    private Path zip(String name, String... entries) throws IOException {
        Path zip = dir.resolve(name);
        try (java.util.zip.ZipOutputStream out = new java.util.zip.ZipOutputStream(Files.newOutputStream(zip))) {
            for (int i = 0; i < entries.length; i += 2) {
                out.putNextEntry(new java.util.zip.ZipEntry(entries[i]));
                out.write(entries[i + 1].getBytes(java.nio.charset.StandardCharsets.UTF_8));
                out.closeEntry();
            }
        }
        return zip;
    }

    private PublishScanner.Package pkg(String name, String version) {
        return new PublishScanner.Package(name, Version.parse(version), dir.resolve(name + "-" + version + ".zip"), null);
    }

    @Test
    void fingerprintMatchesSshKeygen() {
        // odcisk z "ssh-keygen -lf" dla tego klucza publicznego
        String key = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIFqeVegsEZsNAfu+hGZ0a86qSJw2LtSlAW7Ak8PnCzEr appupdater-publish@PC";
        assertEquals("SHA256:I9AsuS675qSgWGO8r8Loi8HQUHHos5bKUF0a6hrzdc0", PublishKey.fingerprint(key));
        assertThrows(IllegalArgumentException.class, () -> PublishKey.fingerprint("ssh-ed25519"));
    }

    @Test
    void rejectedKeyMessageIsRecognizable() {
        assertTrue(SftpPublisher.describeError(List.of("user@pi: Permission denied (publickey,password)."))
                .startsWith(SftpPublisher.KEY_REJECTED));
    }
}
