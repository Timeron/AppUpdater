package com.timeron.appupdater.core;

/**
 * Najnowsza wersja aplikacji dostępna na serwerze (jeden wpis z {@code index.json}).
 *
 * @param name    nazwa aplikacji (nazwa katalogu na serwerze)
 * @param version najnowsza wersja
 * @param file    ścieżka do zipa względem adresu serwera, np. {@code FilmKraker/FilmKraker-1.0.7.zip}
 * @param sha256  suma kontrolna SHA-256 zipa (hex)
 * @param size    rozmiar zipa w bajtach (0 = nieznany)
 * @param notes   opis zmian (może być pusty)
 */
public record RemoteApp(String name, Version version, String file, String sha256, long size, String notes) {

    public String fileName() {
        int slash = file.lastIndexOf('/');
        return slash >= 0 ? file.substring(slash + 1) : file;
    }
}
