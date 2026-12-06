package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Uruchamianie agenta powiadomień razem z Windows: wartość {@value #VALUE_NAME} w kluczu
 * {@code HKCU\Software\Microsoft\Windows\CurrentVersion\Run} (tylko bieżący użytkownik, bez uprawnień administratora).
 */
public final class Autostart {

    /** Argument, z którym plik .exe AppUpdatera działa jako agent w zasobniku systemowym. */
    public static final String AGENT_ARG = "--agent";

    static final String VALUE_NAME = "AppUpdaterAgent";
    private static final String RUN_KEY = "HKCU:\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";

    private Autostart() {
    }

    /** Wiersz polecenia zapisywany w rejestrze. */
    public static String commandLine(Path exe) {
        return "\"" + exe.toAbsolutePath().normalize() + "\" " + AGENT_ARG;
    }

    /** Dodaje (lub poprawia ścieżkę po aktualizacji) wpis autostartu. */
    public static void enable(Path exe) throws IOException {
        PowerShell.run("Set-ItemProperty -LiteralPath " + PowerShell.literal(RUN_KEY)
                + " -Name " + PowerShell.literal(VALUE_NAME)
                + " -Value " + PowerShell.literal(commandLine(exe)));
    }

    /** Usuwa wpis autostartu (brak wpisu nie jest błędem). */
    public static void disable() throws IOException {
        PowerShell.run("Remove-ItemProperty -LiteralPath " + PowerShell.literal(RUN_KEY)
                + " -Name " + PowerShell.literal(VALUE_NAME) + " -ErrorAction SilentlyContinue; exit 0");
    }
}
