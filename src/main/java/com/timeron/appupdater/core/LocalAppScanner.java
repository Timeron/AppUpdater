package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Przegląda folder z aplikacjami. Każdy podkatalog to jedna aplikacja.
 * <p>
 * Wersja ustalana jest w kolejności:
 * <ol>
 *     <li>plik {@code appupdater.properties} (pola {@code name} i {@code version}),</li>
 *     <li>nazwa pliku {@code Nazwa-wersja.exe} w głównym katalogu aplikacji.</li>
 * </ol>
 * Katalogi zaczynające się od kropki (np. roboczy {@code .appupdater}) są pomijane.
 */
public final class LocalAppScanner {

    public List<LocalApp> scan(Path appsDir) throws IOException {
        List<LocalApp> result = new ArrayList<>();
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(appsDir, Files::isDirectory)) {
            for (Path dir : dirs) {
                if (dir.getFileName().toString().startsWith(".")) {
                    continue;
                }
                result.add(scanFolder(dir));
            }
        }
        result.sort(Comparator.comparing((LocalApp a) -> a.name().toLowerCase())
                .thenComparing(a -> a.folder().getFileName().toString().toLowerCase()));
        return result;
    }

    public LocalApp scanFolder(Path dir) throws IOException {
        String folderName = dir.getFileName().toString();
        Optional<AppDescriptor> descriptor = AppDescriptor.read(dir);
        List<String> preserve = descriptor.map(AppDescriptor::preserve).orElse(List.of());

        if (descriptor.isPresent() && descriptor.get().name() != null && descriptor.get().version() != null) {
            AppDescriptor d = descriptor.get();
            Path exe = d.exe() != null ? dir.resolve(d.exe()) : findExe(dir, d.name()).orElse(null);
            return new LocalApp(d.name(), d.version(), dir, exe, preserve, AppDescriptor.FILE_NAME,
                    existing(dir, d.icon()),
                    existing(dir, d.manual() != null ? d.manual() : AppDescriptor.DEFAULT_MANUAL));
        }

        List<Exe> exes = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.{exe,EXE,Exe}")) {
            for (Path file : files) {
                if (Files.isRegularFile(file)) {
                    ArtifactName.parse(file.getFileName().toString(), "exe")
                            .ifPresent(a -> exes.add(new Exe(file, a)));
                }
            }
        }
        if (exes.isEmpty()) {
            return new LocalApp(folderName, null, dir, null, preserve, "nie rozpoznano");
        }
        // Pierwszeństwo mają pliki, których nazwa zgadza się z nazwą folderu; potem najwyższa wersja.
        List<Exe> matchingFolder = exes.stream()
                .filter(e -> e.artifact().name().equalsIgnoreCase(folderName))
                .toList();
        List<Exe> candidates = matchingFolder.isEmpty() ? exes : matchingFolder;
        Exe best = candidates.stream()
                .max(Comparator.comparing((Exe e) -> e.artifact().version()))
                .orElseThrow();
        return new LocalApp(best.artifact().name(), best.artifact().version(), dir, best.file(), preserve,
                "nazwa pliku .exe");
    }

    /** {@code Nazwa.exe} (zalecane - skróty działają po aktualizacji) albo {@code Nazwa-1.2.3.exe}. */
    private Optional<Path> findExe(Path dir, String appName) throws IOException {
        Path plain = dir.resolve(appName + ".exe");
        if (Files.isRegularFile(plain)) {
            return Optional.of(plain);
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.{exe,EXE,Exe}")) {
            for (Path file : files) {
                Optional<ArtifactName> a = ArtifactName.parse(file.getFileName().toString(), "exe");
                if (a.isPresent() && a.get().name().equalsIgnoreCase(appName)) {
                    return Optional.of(file);
                }
            }
        }
        return Optional.empty();
    }

    /** Plik w folderze aplikacji albo {@code null}, gdy nie podano ścieżki lub pliku nie ma. */
    private static Path existing(Path dir, String relative) {
        if (relative == null) {
            return null;
        }
        Path file = dir.resolve(relative);
        return Files.isRegularFile(file) ? file : null;
    }

    private record Exe(Path file, ArtifactName artifact) {
    }
}
