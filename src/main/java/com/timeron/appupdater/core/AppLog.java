package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Mały plik logów {@code %APPDATA%\AppUpdater\appupdater.log} (obok {@code config.properties}).
 * <p>
 * Zapisuje najważniejsze operacje (aktualizacje, instalacje, publikowanie) i błędy z pełnym
 * stosem wywołań. Okno i agent powiadomień piszą do tego samego pliku, każdy wpis ma znacznik
 * {@code [okno]} albo {@code [agent]}. Po przekroczeniu {@value #MAX_SIZE} bajtów plik
 * przenoszony jest do {@code appupdater.log.1} (jedna poprzednia część), więc log nie rośnie bez końca.
 * <p>
 * Zapis do logu nigdy nie zgłasza wyjątku - problem z logiem nie może przerwać aktualizacji.
 */
public final class AppLog {

    public static final String FILE_NAME = "appupdater.log";
    static final long MAX_SIZE = 1024 * 1024;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static volatile Path file = AppConfig.configFile().resolveSibling(FILE_NAME);
    private static volatile String source = "okno";

    private AppLog() {
    }

    /** Plik logów. */
    public static Path file() {
        return file;
    }

    /** Zmienia plik logów (testy). */
    static void useFile(Path logFile) {
        file = logFile;
    }

    /**
     * Początek działania procesu: znacznik wpisów, informacja o wersji i zapis nieobsłużonych wyjątków.
     *
     * @param processSource {@code okno} albo {@code agent}
     */
    public static void start(String processSource) {
        source = processSource;
        Thread.setDefaultUncaughtExceptionHandler(
                (thread, e) -> error("Nieobsłużony błąd w wątku " + thread.getName(), e));
        info("Start " + AppInfo.NAME + " " + AppInfo.version()
                + " (Java " + Runtime.version() + ", " + System.getProperty("os.name")
                + " " + System.getProperty("os.version") + ")");
    }

    public static void info(String message) {
        write("INFO ", message, null);
    }

    public static void warn(String message) {
        write("UWAGA", message, null);
    }

    /** Błąd z opisem dla użytkownika i pełnym stosem wywołań (gdy {@code error != null}). */
    public static void error(String message, Throwable error) {
        write("BŁĄD ", message, error);
    }

    private static synchronized void write(String level, String message, Throwable error) {
        try {
            StringBuilder entry = new StringBuilder()
                    .append(LocalDateTime.now().format(TIME)).append(' ')
                    .append(level).append(" [").append(source).append("] ")
                    .append(message == null ? "" : message.strip().replace("\n", "\n    "))
                    .append(System.lineSeparator());
            if (error != null) {
                StringWriter trace = new StringWriter();
                error.printStackTrace(new PrintWriter(trace));
                entry.append(trace.toString().replace("\t", "    "));
            }
            Path target = file;
            Files.createDirectories(target.getParent());
            rotateIfNeeded(target);
            Files.writeString(target, entry, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException | RuntimeException ignored) {
            // log jest pomocniczy - jego błąd nie może przerwać pracy programu
        }
    }

    static void rotateIfNeeded(Path target) {
        try {
            if (Files.isRegularFile(target) && Files.size(target) > MAX_SIZE) {
                Files.move(target, target.resolveSibling(target.getFileName() + ".1"),
                        StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // plik chwilowo otwarty przez drugi proces (okno / agent) - przeniesiemy przy następnym wpisie
        }
    }
}
