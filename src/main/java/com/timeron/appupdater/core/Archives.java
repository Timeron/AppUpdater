package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Archiwa danych aplikacji (kopie baz danych itp.) - zipy wysyłane na serwer do {@code /archiwa/<Nazwa>/}.
 * <p>
 * Nazwę aplikacji wyznacza początek nazwy pliku: wszystko przed pierwszym separatorem ({@code -}, {@code _},
 * spacja, kropka), po którym jest cyfra, np. {@code FilmKraker-2026-12-17.zip} i {@code FilmKraker_baza.zip}
 * → {@code FilmKraker} / {@code FilmKraker_baza}, a {@code Safe.zip} → {@code Safe}. Aplikacja nie musi
 * być zarządzana przez AppUpdater. Najnowsze archiwum aplikacji to to o najpóźniejszej dacie utworzenia
 * (przy tej samej dacie - o "największej" nazwie, np. z późniejszą datą w nazwie).
 */
public final class Archives {

    /** Katalog archiwów widziany przez konto SFTP (na Pi: /srv/appupdater/archiwa, poza serwerem HTTP). */
    public static final String REMOTE_ROOT = "/archiwa";
    /** Katalog archiwów na Pi (poza chroot). */
    static final String PI_DIR = "/srv/appupdater/archiwa";

    /** Od najnowszego: data utworzenia, a przy remisie nazwa pliku (malejąco). */
    private static final Comparator<Archive> NEWEST_FIRST = Comparator.comparing(Archive::created)
            .thenComparing(a -> a.fileName().toLowerCase(Locale.ROOT)).reversed();

    private static final Pattern NAME = Pattern.compile("^(.+?)[-_ .]+\\d.*$");

    private Archives() {
    }

    /** Archiwum na tym komputerze. */
    public record Archive(String name, Path file, Instant created, long size) {
        public String fileName() {
            return file.getFileName().toString();
        }
    }

    /** Znalezione archiwa i ostrzeżenia o pominiętych plikach. */
    public record ScanResult(List<Archive> archives, List<String> warnings) {
    }

    /** Archiwum na serwerze: {@code folder/plik.zip} względem {@link #REMOTE_ROOT}. */
    public record RemoteArchive(String folder, String fileName, long size) {
    }

    public enum State {
        LATEST("Najnowsze - do wysłania", true, true),
        OLDER("Starsze - brak na serwerze", false, true),
        ON_SERVER("Jest już na serwerze", false, false),
        /** Plik o tej nazwie jest na serwerze, ale ma inny rozmiar - wysłanie go nadpisze. */
        DIFFERENT("Inny plik na serwerze", false, true);

        private final String label;
        private final boolean upload;
        private final boolean uploadable;

        State(String label, boolean upload, boolean uploadable) {
            this.label = label;
            this.upload = upload;
            this.uploadable = uploadable;
        }

        public String label() {
            return label;
        }

        /** Domyślnie zaznaczone do wysłania. */
        public boolean upload() {
            return upload;
        }

        /** Można je wysłać (na życzenie). */
        public boolean uploadable() {
            return uploadable;
        }

        /** Wysyłane tylko po zaznaczeniu (przycisk "Zaznacz starsze"). */
        public boolean older() {
            return this == OLDER;
        }
    }

    /**
     * Archiwum i jego stan. {@code remoteFolder} - katalog na serwerze (istniejący, z zachowaniem wielkości
     * liter, albo nowy o nazwie aplikacji); {@code latest} - najnowsze archiwum tej aplikacji w folderze;
     * {@code onServer} - liczba archiwów tej aplikacji na serwerze.
     */
    public record Item(Archive archive, State state, String remoteFolder, boolean latest, int onServer) {
        public String remotePath() {
            return remoteFolder + "/" + archive.fileName();
        }
    }

    /** Nazwa aplikacji z nazwy pliku (bez rozszerzenia .zip). */
    public static String appName(String fileName) {
        String base = fileName.toLowerCase(Locale.ROOT).endsWith(".zip")
                ? fileName.substring(0, fileName.length() - 4) : fileName;
        Matcher m = NAME.matcher(base);
        return (m.matches() ? m.group(1) : base).strip();
    }

    /** Zipy w podanym folderze i jego bezpośrednich podfolderach (bez ukrytych). */
    public static ScanResult scan(Path dir) throws IOException {
        List<Archive> archives = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Map<String, Path> seen = new HashMap<>();
        List<Path> folders = new ArrayList<>();
        folders.add(dir);
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(dir)) {
            for (Path entry : entries) {
                if (Files.isDirectory(entry) && !entry.getFileName().toString().startsWith(".")) {
                    folders.add(entry);
                }
            }
        }
        for (Path folder : folders) {
            try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.{zip,ZIP,Zip}")) {
                for (Path zip : files) {
                    String fileName = zip.getFileName().toString();
                    if (fileName.startsWith(".") || !Files.isRegularFile(zip)) {
                        continue;
                    }
                    String name = appName(fileName);
                    if (name.isEmpty()) {
                        warnings.add("Pominięto " + dir.relativize(zip) + ": z nazwy pliku nie wynika nazwa aplikacji");
                        continue;
                    }
                    Path other = seen.putIfAbsent(fileName.toLowerCase(Locale.ROOT), zip);
                    if (other != null) {
                        warnings.add("Pominięto " + dir.relativize(zip) + ": plik o tej nazwie jest już w "
                                + dir.relativize(other));
                        continue;
                    }
                    BasicFileAttributes attributes = Files.readAttributes(zip, BasicFileAttributes.class);
                    archives.add(new Archive(name, zip, attributes.creationTime().toInstant(), attributes.size()));
                }
            }
        }
        archives.sort(Comparator.comparing((Archive a) -> a.name().toLowerCase(Locale.ROOT))
                .thenComparing(NEWEST_FIRST));
        return new ScanResult(archives, warnings);
    }

    /** Wiersz {@code ls -l} sftp: uprawnienia, ?, właściciel, grupa, rozmiar, data (3 pola), ścieżka. */
    private static final Pattern REMOTE_LINE = Pattern.compile(
            "^-\\S*\\s+\\S+\\s+\\S+\\s+\\S+\\s+(\\d+)\\s+\\S+\\s+\\S+\\s+\\S+\\s+(?:\\./)?([^/]+)/([^/]+\\.zip)$",
            Pattern.CASE_INSENSITIVE);

    /** Archiwa z listingu sftp ({@code ls -l * /*.zip} w {@link #REMOTE_ROOT}). */
    public static List<RemoteArchive> parseListing(List<String> lines) {
        List<RemoteArchive> files = new ArrayList<>();
        for (String line : lines) {
            Matcher m = REMOTE_LINE.matcher(line.trim());
            if (m.matches() && !m.group(3).startsWith(".")) {
                files.add(new RemoteArchive(m.group(2), m.group(3), Long.parseLong(m.group(1))));
            }
        }
        return files;
    }

    public static List<Item> plan(List<Archive> locals, List<RemoteArchive> remote) {
        Map<String, Archive> latest = new HashMap<>();
        for (Archive archive : locals) {
            latest.merge(archive.name().toLowerCase(Locale.ROOT), archive,
                    (a, b) -> NEWEST_FIRST.compare(b, a) < 0 ? b : a);
        }
        List<Item> items = new ArrayList<>();
        for (Archive archive : locals) {
            List<RemoteArchive> sameApp = remote.stream()
                    .filter(r -> r.folder().equalsIgnoreCase(archive.name())).toList();
            String folder = sameApp.isEmpty() ? archive.name() : sameApp.get(0).folder();
            boolean isLatest = latest.get(archive.name().toLowerCase(Locale.ROOT)) == archive;
            RemoteArchive same = sameApp.stream()
                    .filter(r -> r.fileName().equalsIgnoreCase(archive.fileName())).findFirst().orElse(null);
            State state;
            if (same != null) {
                state = same.size() == archive.size() ? State.ON_SERVER : State.DIFFERENT;
            } else {
                state = isLatest ? State.LATEST : State.OLDER;
            }
            items.add(new Item(archive, state, folder, isLatest, sameApp.size()));
        }
        return items;
    }

    /** Polecenie dla Pi (konto administratora), które tworzy katalog archiwów dla konta SFTP. */
    public static String piCommand(String sftpUser) {
        if (!sftpUser.matches("[a-z_][a-z0-9_-]*")) {
            throw new IllegalArgumentException("Nieprawidłowa nazwa użytkownika SFTP: " + sftpUser);
        }
        return "sudo install -d -m 2770 -o " + sftpUser + " -g " + sftpUser + " " + PI_DIR
                + " && echo 'Katalog archiwa gotowy.'";
    }
}
