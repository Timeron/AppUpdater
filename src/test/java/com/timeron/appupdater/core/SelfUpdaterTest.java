package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SelfUpdaterTest {

    @TempDir
    Path temp;

    @Test
    void versionComesFromPom() {
        assertNotEquals(Version.parse("0.0.0"), AppInfo.version(), "version.properties nie został przefiltrowany");
    }

    @Test
    void recognizesPackagedLauncher() throws IOException {
        Path appDir = Files.createDirectories(temp.resolve("apps/AppUpdater"));
        Path exe = Files.writeString(appDir.resolve("AppUpdater-1.0.0.exe"), "x");
        assertFalse(SelfUpdater.isPackagedLauncher(exe));
        Files.createDirectories(appDir.resolve("app"));
        Files.createDirectories(appDir.resolve("runtime"));
        assertTrue(SelfUpdater.isPackagedLauncher(exe));
        assertFalse(SelfUpdater.isPackagedLauncher(temp.resolve("jdk/bin/java.exe")));
    }

    @Test
    void preparesNewVersionNextToAppFolder() throws IOException {
        Path appDir = Files.createDirectories(temp.resolve("apps/AppUpdater"));
        Path exe = Files.writeString(appDir.resolve("AppUpdater-1.0.0.exe"), "old");
        SelfUpdater updater = new SelfUpdater(exe);
        assertTrue(updater.isAppDir(temp.resolve("apps/APPUPDATER")));

        Path zip = zip(Map.of(
                "AppUpdater/AppUpdater-1.0.1.exe", "new",
                "AppUpdater/appupdater.properties", "name=AppUpdater\nversion=1.0.1\nexe=AppUpdater-1.0.1.exe\n",
                "AppUpdater/app/a.jar", "jar"));
        SelfUpdater.Prepared prepared = updater.prepare(zip);

        assertEquals("AppUpdater-1.0.1.exe", prepared.exeName());
        assertEquals(temp.resolve("apps/.appupdater/staging/AppUpdater-selfupdate"), prepared.staging());
        assertTrue(Files.exists(prepared.staging().resolve("app/a.jar")));
    }

    @Test
    void rejectsPackageWithoutExe() throws IOException {
        Path appDir = Files.createDirectories(temp.resolve("apps/AppUpdater"));
        SelfUpdater updater = new SelfUpdater(Files.writeString(appDir.resolve("AppUpdater-1.0.0.exe"), "x"));
        Path zip = zip(Map.of("readme.txt", "brak exe"));
        assertThrows(IOException.class, () -> updater.prepare(zip));
        assertFalse(Files.exists(temp.resolve("apps/.appupdater/staging/AppUpdater-selfupdate")));
    }

    @Test
    void writesScriptWithBom() throws IOException {
        Path script = temp.resolve("selfupdate.ps1");
        SelfUpdater.writeScript(script);
        byte[] bytes = Files.readAllBytes(script);
        assertArrayEquals(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF},
                new byte[]{bytes[0], bytes[1], bytes[2]});
        assertTrue(new String(bytes, StandardCharsets.UTF_8).contains("Move-Item"));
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
