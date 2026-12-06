package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Wyszukuje gotowe paczki {@code Nazwa-1.2.3.zip} do publikacji: w podanym folderze i jego bezpośrednich
 * podfolderach (np. {@code Wydania\FilmKraker\FilmKraker-1.0.7.zip}). Opis zmian to plik {@code Nazwa-1.2.3.txt}
 * obok zipa (opcjonalny).
 */
public final class PublishScanner {

    /** Paczka do publikacji. {@code notes} - plik z opisem zmian albo {@code null}. */
    public record Package(String name, Version version, Path zip, Path notes) {
    }

    /** Znalezione paczki i ostrzeżenia o pominiętych plikach. */
    public record Result(List<Package> packages, List<String> warnings) {
    }

    public Result scan(Path dir) throws IOException {
        List<Package> packages = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Set<String> seen = new HashSet<>();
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
                    if (!Files.isRegularFile(zip)) {
                        continue;
                    }
                    String fileName = zip.getFileName().toString();
                    Optional<ArtifactName> artifact = ArtifactName.parse(fileName, "zip");
                    if (artifact.isEmpty()) {
                        warnings.add("Pominięto " + dir.relativize(zip) + ": nazwa nie ma postaci Nazwa-1.2.3.zip");
                        continue;
                    }
                    String key = artifact.get().name().toLowerCase(Locale.ROOT) + "@" + artifact.get().version();
                    if (!seen.add(key)) {
                        warnings.add("Pominięto " + dir.relativize(zip) + ": ta sama wersja jest już w innym miejscu folderu");
                        continue;
                    }
                    Path notes = zip.resolveSibling(fileName.substring(0, fileName.length() - 4) + ".txt");
                    packages.add(new Package(artifact.get().name(), artifact.get().version(), zip,
                            Files.isRegularFile(notes) ? notes : null));
                }
            }
        }
        packages.sort(Comparator.comparing((Package p) -> p.name().toLowerCase(Locale.ROOT))
                .thenComparing(Package::version));
        return new Result(packages, warnings);
    }
}
