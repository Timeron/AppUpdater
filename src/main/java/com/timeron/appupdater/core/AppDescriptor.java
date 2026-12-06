package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Properties;

/**
 * Plik {@code appupdater.properties} w głównym folderze aplikacji:
 * <pre>
 * name=FilmKraker
 * version=1.0.7
 * exe=FilmKraker.exe
 * icon=appupdater/icon.png
 * manual=appupdater/instrukcja.md
 * preserve=config/**, data/**, *.db
 * </pre>
 * Jeśli istnieje, ma pierwszeństwo przed rozpoznawaniem wersji z nazwy pliku .exe.
 * {@code icon} (opcjonalne) - ikona aplikacji w PNG, ścieżka względem folderu aplikacji.
 * {@code manual} (opcjonalne) - instrukcja w Markdown; bez wpisu używany jest {@value #DEFAULT_MANUAL}, jeśli istnieje.
 */
public record AppDescriptor(String name, Version version, String exe, String icon, String manual,
                            List<String> preserve) {

    public static final String FILE_NAME = "appupdater.properties";
    /** Zalecane miejsce ikony w paczce: osobny folder na pliki dla AppUpdatera. */
    public static final String DEFAULT_ICON = "appupdater/icon.png";
    /** Zalecane miejsce instrukcji (Markdown) - obok ikony. */
    public static final String DEFAULT_MANUAL = "appupdater/instrukcja.md";

    public static Optional<AppDescriptor> read(Path folder) throws IOException {
        Path file = folder.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return Optional.of(parse(reader));
        }
    }

    public static AppDescriptor parse(Reader reader) throws IOException {
        Properties props = new Properties();
        props.load(reader);
        String name = trimToNull(props.getProperty("name"));
        Version version = Version.tryParse(props.getProperty("version")).orElse(null);
        String exe = trimToNull(props.getProperty("exe"));
        String icon = safeRelativePath(props.getProperty("icon"));
        String manual = safeRelativePath(props.getProperty("manual"));
        List<String> preserve = parseList(props.getProperty("preserve"));
        return new AppDescriptor(name, version, exe, icon, manual, preserve);
    }

    /** Ścieżka względna ze znakami "/" albo {@code null}, gdy pusta lub wychodzi poza folder aplikacji. */
    static String safeRelativePath(String value) {
        String path = trimToNull(value);
        if (path == null) {
            return null;
        }
        path = path.replace('\\', '/');
        if (path.startsWith("/") || path.contains(":")
                || Arrays.stream(path.split("/")).anyMatch(part -> part.isEmpty() || part.equals("..") || part.equals("."))) {
            return null;
        }
        return path;
    }

    static List<String> parseList(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        return Arrays.stream(value.split("[,;]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toList();
    }

    private static String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
