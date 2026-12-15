package com.timeron.appupdater.core;

import java.net.ConnectException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystemException;
import java.nio.file.NoSuchFileException;
import java.util.zip.ZipException;

/** Czytelne, polskie opisy błędów dla użytkownika (szczegóły techniczne trafiają do {@link AppLog}). */
public final class Errors {

    private Errors() {
    }

    public static String describe(Throwable t) {
        if (t == null) {
            return "Nieznany błąd";
        }
        if (t instanceof java.io.UncheckedIOException && t.getCause() != null) {
            return describe(t.getCause());
        }
        if (t instanceof UnknownHostException) {
            return "Nie znaleziono serwera " + t.getMessage() + " (sprawdź adres i czy jesteś w sieci domowej).";
        }
        if (t instanceof HttpConnectTimeoutException || t instanceof HttpTimeoutException) {
            return "Przekroczono czas oczekiwania na serwer.";
        }
        if (t instanceof ConnectException) {
            Throwable cause = t.getCause();
            if (cause instanceof UnknownHostException || cause instanceof UnresolvedAddressException) {
                return "Nie znaleziono serwera (sprawdź adres i czy jesteś w sieci domowej).";
            }
            return "Nie można połączyć się z serwerem (czy Raspberry Pi i nginx działają?).";
        }
        // wyjątki plikowe Javy mają w komunikacie tylko ścieżkę, np. "C:\Aplikacje\PhotoN"
        if (t instanceof AccessDeniedException e) {
            return "Brak dostępu do " + files(e) + ". Plik może być otwarty w innym programie (np. w Eksploratorze), "
                    + "zablokowany przez antywirusa albo wymagać uprawnień administratora.";
        }
        if (t instanceof NoSuchFileException e) {
            return "Nie znaleziono pliku lub folderu " + files(e) + ".";
        }
        if (t instanceof FileAlreadyExistsException e) {
            return "Plik lub folder już istnieje: " + files(e) + ".";
        }
        if (t instanceof DirectoryNotEmptyException e) {
            return "Folder nie jest pusty: " + files(e) + ".";
        }
        if (t instanceof FileSystemException e) {
            String reason = e.getReason();
            return "Błąd dostępu do " + files(e) + (reason == null || reason.isBlank() ? "." : ": " + reason.strip());
        }
        if (t instanceof ZipException) {
            return "Uszkodzona paczka ZIP" + (t.getMessage() == null ? "" : " (" + t.getMessage() + ")")
                    + ". Spróbuj ponownie - jeśli błąd się powtarza, opublikuj paczkę jeszcze raz.";
        }
        String message = t.getMessage();
        if (message == null || message.isBlank()) {
            return t.getCause() != null ? describe(t.getCause()) : internal(t);
        }
        if (t instanceof RuntimeException && !(t instanceof IllegalArgumentException)
                && !(t instanceof IllegalStateException)) {
            return internal(t);
        }
        return message;
    }

    /** Błąd programu (np. NullPointerException) - komunikat Javy jest po angielsku i nic nie mówi użytkownikowi. */
    private static String internal(Throwable t) {
        return "Błąd wewnętrzny AppUpdatera (" + t.getClass().getSimpleName()
                + (t.getMessage() == null ? "" : ": " + t.getMessage()) + "). Szczegóły są w pliku logów.";
    }

    private static String files(FileSystemException e) {
        String file = e.getFile() == null ? "pliku" : e.getFile();
        return e.getOtherFile() == null ? file : file + " → " + e.getOtherFile();
    }
}
