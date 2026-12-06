package com.timeron.appupdater.core;

import java.nio.file.Path;
import java.util.List;

/**
 * Aplikacja znaleziona w lokalnym folderze z aplikacjami.
 *
 * @param name     nazwa aplikacji (z {@code appupdater.properties} albo z nazwy pliku .exe;
 *                 jeśli nie udało się jej rozpoznać - nazwa folderu)
 * @param version  wersja albo {@code null}, jeśli nie udało się jej rozpoznać
 * @param folder   folder aplikacji
 * @param exe      plik uruchomieniowy albo {@code null}
 * @param preserve wzorce plików użytkownika, które mają przetrwać aktualizację
 * @param source   skąd pochodzi informacja o wersji (do wyświetlenia)
 * @param icon     ikona aplikacji ({@code icon=} w {@code appupdater.properties}) albo {@code null}
 * @param manual   instrukcja w Markdown ({@code manual=} albo {@code appupdater/instrukcja.md}) albo {@code null}
 */
public record LocalApp(String name, Version version, Path folder, Path exe, List<String> preserve, String source,
                       Path icon, Path manual) {

    /** Aplikacja bez ikony i instrukcji. */
    public LocalApp(String name, Version version, Path folder, Path exe, List<String> preserve, String source) {
        this(name, version, folder, exe, preserve, source, null, null);
    }

    public boolean hasVersion() {
        return version != null;
    }
}
