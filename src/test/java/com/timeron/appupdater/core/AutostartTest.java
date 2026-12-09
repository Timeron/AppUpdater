package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AutostartTest {

    @TempDir
    Path temp;

    @Test
    void parsesRegQueryOutput() {
        String output = """

                HKEY_CURRENT_USER\\Software\\Microsoft\\Windows\\CurrentVersion\\Run
                    AppUpdaterAgent    REG_SZ    "C:\\Aplikacje\\App Updater\\AppUpdaterAgent.exe" --agent

                """;
        assertEquals(Optional.of("\"C:\\Aplikacje\\App Updater\\AppUpdaterAgent.exe\" --agent"),
                Autostart.parseQuery(output));
        assertEquals(Optional.empty(), Autostart.parseQuery("BŁĄD: Nie można odnaleźć określonego klucza"));
    }

    @Test
    void recognizesRunEntryForThisFolder() {
        Path dir = Path.of("C:\\Aplikacje\\AppUpdater");
        assertEquals(Autostart.State.ENABLED, Autostart.runEntryState(
                Optional.of("\"c:\\aplikacje\\appupdater\\AppUpdaterAgent.exe\" --agent"), dir));
        assertEquals(Autostart.State.OTHER_PATH, Autostart.runEntryState(
                Optional.of("\"C:\\Aplikacje\\AppUpdater2\\AppUpdaterAgent.exe\" --agent"), dir));
        assertEquals(Autostart.State.DISABLED, Autostart.runEntryState(Optional.empty(), dir));
    }

    @Test
    void recognizesShortcutInStartupFolder() throws IOException {
        Path startup = Files.createDirectories(temp.resolve("Startup"));
        Path appDir = temp.resolve("Aplikacje").resolve("AppUpdater");
        assertEquals(Autostart.State.DISABLED, Autostart.shortcutState(startup, appDir));

        // skrót innej kopii AppUpdatera (ścieżka w UTF-16, jak w plikach .lnk)
        Path other = temp.resolve("Inne").resolve("AppUpdater").resolve("AppUpdaterAgent.exe");
        Files.write(startup.resolve("Inny.lnk"), lnk(other.toString()));
        assertEquals(Autostart.State.OTHER_PATH, Autostart.shortcutState(startup, appDir));

        // skrót tego folderu, ścieżka w kodowaniu jednobajtowym i innej wielkości liter
        String own = appDir.resolve("AppUpdaterAgent.exe").toString().toUpperCase();
        Files.write(startup.resolve("AppUpdaterAgent.exe - skrót.lnk"),
                ("L\0\0\0junk" + own + "\0more").getBytes(StandardCharsets.ISO_8859_1));
        assertEquals(Autostart.State.ENABLED, Autostart.shortcutState(startup, appDir));
    }

    @Test
    void combinesShortcutAndRegistry() {
        assertEquals(Autostart.State.ENABLED, Autostart.combine(Autostart.State.DISABLED, Autostart.State.ENABLED));
        assertEquals(Autostart.State.OTHER_PATH, Autostart.combine(Autostart.State.OTHER_PATH, Autostart.State.UNKNOWN));
        assertEquals(Autostart.State.UNKNOWN, Autostart.combine(Autostart.State.DISABLED, Autostart.State.UNKNOWN));
        assertEquals(Autostart.State.DISABLED, Autostart.combine(Autostart.State.DISABLED, Autostart.State.DISABLED));
    }

    private static byte[] lnk(String path) {
        byte[] header = {0x4C, 0, 0, 0, 1, 2, 3};
        byte[] text = path.getBytes(StandardCharsets.UTF_16LE);
        byte[] all = new byte[header.length + text.length];
        System.arraycopy(header, 0, all, 0, header.length);
        System.arraycopy(text, 0, all, header.length, text.length);
        return all;
    }
}
