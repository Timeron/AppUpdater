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
 * Opcjonalny plik {@code appupdater.properties} w głównym folderze aplikacji:
 * <pre>
 * name=FilmKraker
 * version=1.0.7
 * exe=FilmKraker-1.0.7.exe
 * preserve=config/**, data/**, *.db
 * </pre>
 * Jeśli istnieje, ma pierwszeństwo przed rozpoznawaniem wersji z nazwy pliku .exe.
 */
public record AppDescriptor(String name, Version version, String exe, List<String> preserve) {

    public static final String FILE_NAME = "appupdater.properties";

    public static Optional<AppDescriptor> read(Path folder) throws IOException {
        Path file = folder.resolve(FILE_NAME);
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        Properties props = new Properties();
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            props.load(reader);
        }
        String name = trimToNull(props.getProperty("name"));
        Version version = Version.tryParse(props.getProperty("version")).orElse(null);
        String exe = trimToNull(props.getProperty("exe"));
        List<String> preserve = parseList(props.getProperty("preserve"));
        return Optional.of(new AppDescriptor(name, version, exe, preserve));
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
