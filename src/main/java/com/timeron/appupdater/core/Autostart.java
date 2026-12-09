package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Uruchamianie agenta powiadomień razem z Windows.
 * <p>
 * AppUpdater niczego tu nie zapisuje sam - program antywirusowy (AVG) blokuje ciche dopisywanie programów
 * do autostartu, także przez skrypty. Użytkownik sam kładzie skrót do {@code AppUpdaterAgent.exe}
 * w folderze Autostart Windows (przycisk w Ustawieniach otwiera oba foldery). Ta klasa tylko sprawdza stan:
 * skrót w folderze Autostart albo - z wcześniejszych wersji - wpis {@value #VALUE_NAME} w kluczu
 * {@code HKCU\Software\Microsoft\Windows\CurrentVersion\Run}.
 */
public final class Autostart {

    /** Argument, z którym plik .exe AppUpdatera działa jako agent w zasobniku systemowym. */
    public static final String AGENT_ARG = "--agent";

    static final String VALUE_NAME = "AppUpdaterAgent";
    private static final String RUN_KEY = "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run";
    private static final String AGENT_FILE = "appupdateragent.exe";

    /** Stan autostartu. */
    public enum State {
        ENABLED("włączony"),
        DISABLED("wyłączony"),
        /** Skrót lub wpis wskazuje inny folder (np. inną kopię AppUpdatera). */
        OTHER_PATH("włączony dla innego folderu"),
        UNKNOWN("nie udało się odczytać");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private Autostart() {
    }

    /** Folder Autostart bieżącego użytkownika ({@code shell:startup}). */
    public static Optional<Path> startupFolder() {
        String appData = System.getenv("APPDATA");
        if (appData == null || appData.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(Paths.get(appData, "Microsoft", "Windows", "Start Menu", "Programs", "Startup"));
    }

    /**
     * Stan autostartu agenta z folderu {@code appDir}. Czyta folder Autostart i rejestr ({@code reg query}) -
     * wywoływać poza wątkiem UI.
     */
    public static State state(Path appDir) {
        State shortcut = startupFolder().map(dir -> shortcutState(dir, appDir)).orElse(State.DISABLED);
        State registry;
        try {
            registry = runEntryState(readValue(), appDir);
        } catch (IOException e) {
            registry = State.UNKNOWN;
        }
        return combine(shortcut, registry);
    }

    /** Wystarczy jeden sposób wskazujący ten folder; potem inny folder, potem błąd odczytu. */
    static State combine(State a, State b) {
        for (State state : new State[]{State.ENABLED, State.OTHER_PATH, State.UNKNOWN}) {
            if (a == state || b == state) {
                return state;
            }
        }
        return State.DISABLED;
    }

    /** Skróty .lnk w folderze Autostart, które uruchamiają AppUpdaterAgent.exe. */
    static State shortcutState(Path startupDir, Path appDir) {
        if (!Files.isDirectory(startupDir)) {
            return State.DISABLED;
        }
        String expected = agentPath(appDir);
        State result = State.DISABLED;
        try (DirectoryStream<Path> links = Files.newDirectoryStream(startupDir, "*.{lnk,LNK,Lnk}")) {
            for (Path link : links) {
                if (Files.size(link) > 1024 * 1024) {
                    continue;
                }
                String text = shortcutText(Files.readAllBytes(link));
                if (text.contains(expected)) {
                    return State.ENABLED;
                }
                if (text.contains(AGENT_FILE)) {
                    result = State.OTHER_PATH;
                }
            }
        } catch (IOException e) {
            return State.UNKNOWN;
        }
        return result;
    }

    /**
     * Ścieżki w pliku .lnk są zapisane jako UTF-16 albo w kodowaniu systemowym - sprawdzamy obie postaci
     * (bez rozbierania formatu skrótu), małymi literami.
     */
    static String shortcutText(byte[] bytes) {
        // tekst UTF-16 może zaczynać się od parzystego albo nieparzystego bajtu
        String utf16 = new String(bytes, StandardCharsets.UTF_16LE)
                + "\n" + (bytes.length > 1 ? new String(bytes, 1, bytes.length - 1, StandardCharsets.UTF_16LE) : "");
        return (utf16 + "\n" + new String(bytes, StandardCharsets.ISO_8859_1)
                + "\n" + new String(bytes, Charset.defaultCharset())).toLowerCase(Locale.ROOT);
    }

    /** Wpis w kluczu Run (z wcześniejszych wersji AppUpdatera). */
    static State runEntryState(Optional<String> value, Path appDir) {
        if (value.isEmpty() || value.get().isBlank()) {
            return State.DISABLED;
        }
        String command = value.get().toLowerCase(Locale.ROOT);
        return command.contains(agentPath(appDir)) ? State.ENABLED : State.OTHER_PATH;
    }

    private static String agentPath(Path appDir) {
        return appDir.toAbsolutePath().normalize().resolve("AppUpdaterAgent.exe").toString().toLowerCase(Locale.ROOT);
    }

    /** Wartość wpisu w kluczu Run albo pusta, gdy go nie ma. */
    static Optional<String> readValue() throws IOException {
        Process process = new ProcessBuilder("reg.exe", "query", RUN_KEY, "/v", VALUE_NAME)
                .redirectErrorStream(true)
                .start();
        String output;
        try {
            output = new String(process.getInputStream().readAllBytes(), Charset.defaultCharset());
            if (!process.waitFor(15, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("reg query trwało zbyt długo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Przerwano odczyt rejestru", e);
        }
        if (process.exitValue() != 0) {
            return Optional.empty(); // brak wpisu
        }
        return parseQuery(output);
    }

    /** Wyciąga wartość z wyniku {@code reg query}: wiersz {@code AppUpdaterAgent    REG_SZ    wartość}. */
    static Optional<String> parseQuery(String output) {
        for (String line : output.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.regionMatches(true, 0, VALUE_NAME, 0, VALUE_NAME.length())) {
                int type = trimmed.indexOf("REG_");
                if (type < 0) {
                    continue;
                }
                String rest = trimmed.substring(type);
                int gap = rest.indexOf("    ");
                return Optional.of(gap < 0 ? "" : rest.substring(gap).trim());
            }
        }
        return Optional.empty();
    }
}
