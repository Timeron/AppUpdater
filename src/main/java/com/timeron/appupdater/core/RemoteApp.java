package com.timeron.appupdater.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Wersja aplikacji dostępna na serwerze (jeden wpis z {@code index.json}).
 *
 * @param name     nazwa aplikacji (nazwa katalogu na serwerze)
 * @param version  wersja (we wpisie głównym - najnowsza)
 * @param file     ścieżka do zipa względem adresu serwera, np. {@code FilmKraker/FilmKraker-1.0.7.zip}
 * @param sha256   suma kontrolna SHA-256 zipa (hex)
 * @param size     rozmiar zipa w bajtach (0 = nieznany)
 * @param notes    opis zmian (może być pusty)
 * @param previous starsze wersje z serwera, od najnowszej (puste, gdy serwer ich nie podaje)
 */
public record RemoteApp(String name, Version version, String file, String sha256, long size, String notes,
                        List<RemoteApp> previous) {

    public RemoteApp {
        previous = previous == null ? List.of() : List.copyOf(previous);
    }

    public RemoteApp(String name, Version version, String file, String sha256, long size, String notes) {
        this(name, version, file, sha256, size, notes, List.of());
    }

    public String fileName() {
        int slash = file.lastIndexOf('/');
        return slash >= 0 ? file.substring(slash + 1) : file;
    }

    /** Wszystkie wersje do wyboru: najnowsza (ta) i starsze, od najnowszej. */
    public List<RemoteApp> allVersions() {
        List<RemoteApp> all = new ArrayList<>(previous.size() + 1);
        all.add(previous.isEmpty() ? this : new RemoteApp(name, version, file, sha256, size, notes));
        all.addAll(previous);
        return all;
    }
}
