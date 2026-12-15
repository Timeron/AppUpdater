package com.timeron.appupdater.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.ConnectException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.zip.ZipException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AppLogTest {

    @TempDir
    Path temp;
    private Path original;

    @BeforeEach
    void useTempLog() {
        original = AppLog.file();
        AppLog.useFile(temp.resolve("logs").resolve(AppLog.FILE_NAME));
    }

    @AfterEach
    void restoreLog() {
        AppLog.useFile(original);
    }

    @Test
    void writesEntriesWithStackTrace() throws IOException {
        AppLog.info("Aktualizacja PhotoN: 2.0.0 → 2.0.1");
        AppLog.error("Instalacja nie powiodła się", new IOException("dysk pełny", new IllegalStateException("przyczyna")));

        String log = Files.readString(AppLog.file(), StandardCharsets.UTF_8);
        assertTrue(log.contains("INFO  [okno] Aktualizacja PhotoN: 2.0.0 → 2.0.1"), log);
        assertTrue(log.contains("BŁĄD  [okno] Instalacja nie powiodła się"), log);
        assertTrue(log.contains("java.io.IOException: dysk pełny"), log);
        assertTrue(log.contains("Caused by: java.lang.IllegalStateException: przyczyna"), log);
        assertTrue(log.contains("AppLogTest.writesEntriesWithStackTrace"), log);
    }

    @Test
    void indentsMultilineMessages() throws IOException {
        AppLog.warn("pierwsza\ndruga");
        assertTrue(Files.readString(AppLog.file()).contains("pierwsza\n    druga"));
    }

    @Test
    void rotatesLargeFile() throws IOException {
        Files.createDirectories(AppLog.file().getParent());
        Files.write(AppLog.file(), new byte[(int) AppLog.MAX_SIZE + 1]);

        AppLog.info("po rotacji");

        Path old = AppLog.file().resolveSibling(AppLog.FILE_NAME + ".1");
        assertEquals(AppLog.MAX_SIZE + 1, Files.size(old));
        assertTrue(Files.readString(AppLog.file()).contains("po rotacji"));
        assertTrue(Files.size(AppLog.file()) < 200);
    }

    @Test
    void neverThrowsWhenLogCannotBeWritten() throws IOException {
        Path blocker = temp.resolve("plik");
        Files.writeString(blocker, "to nie folder");
        AppLog.useFile(blocker.resolve(AppLog.FILE_NAME));
        AppLog.error("nic się nie stanie", new RuntimeException()); // brak wyjątku
    }

    @Test
    void describesFileErrorsInPolish() {
        String denied = Errors.describe(new AccessDeniedException("C:\\Aplikacje\\PhotoN"));
        assertTrue(denied.startsWith("Brak dostępu do C:\\Aplikacje\\PhotoN."), denied);
        assertTrue(denied.contains("antywirusa"), denied);

        assertEquals("Nie znaleziono pliku lub folderu C:\\a → C:\\b.",
                Errors.describe(new NoSuchFileException("C:\\a", "C:\\b", null)));
        assertEquals("Błąd dostępu do C:\\a: Proces nie może uzyskać dostępu do pliku.",
                Errors.describe(new FileSystemException("C:\\a", null, "Proces nie może uzyskać dostępu do pliku. ")));
        assertTrue(Errors.describe(new ZipException("invalid END header")).startsWith("Uszkodzona paczka ZIP"));
        assertTrue(Errors.describe(new java.io.UncheckedIOException(new AccessDeniedException("C:\\x")))
                .startsWith("Brak dostępu do C:\\x"));
    }

    @Test
    void keepsOwnMessagesAndHidesInternalOnes() {
        assertEquals("Paczka X.zip jest pusta", Errors.describe(new IOException("Paczka X.zip jest pusta")));
        assertEquals("Niepoprawny adres", Errors.describe(new IllegalArgumentException("Niepoprawny adres")));
        assertTrue(Errors.describe(new ConnectException()).startsWith("Nie można połączyć się z serwerem"));

        String npe = Errors.describe(new NullPointerException("Cannot invoke \"x()\""));
        assertTrue(npe.startsWith("Błąd wewnętrzny AppUpdatera (NullPointerException"), npe);
        assertTrue(npe.endsWith("Szczegóły są w pliku logów."), npe);
        assertFalse(Errors.describe(new IOException()).isBlank());
    }
}
