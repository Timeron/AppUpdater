package com.timeron.appupdater;

import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/** Okno wyboru folderu z bezpiecznym katalogiem początkowym. */
final class FolderChooser {

    private FolderChooser() {
    }

    /**
     * Pokazuje okno wyboru folderu.
     *
     * @param current tekst z pola formularza; puste lub niepoprawne pole - bez katalogu początkowego
     * @return wybrany folder albo pusty, gdy anulowano
     */
    static Optional<File> choose(Window owner, String title, String current) {
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle(title);
        initialDirectory(current).ifPresent(chooser::setInitialDirectory);
        return Optional.ofNullable(chooser.showDialog(owner));
    }

    /**
     * Katalog początkowy - tylko istniejący, bezwzględny. Puste pole to {@code Paths.get("")}, czyli
     * katalog bieżący, a {@code new File("")} jako katalog początkowy sprawia, że okno Windows
     * w ogóle się nie otwiera.
     */
    static Optional<File> initialDirectory(String current) {
        if (current == null || current.isBlank()) {
            return Optional.empty();
        }
        try {
            Path path = Paths.get(current.trim());
            if (path.isAbsolute() && Files.isDirectory(path)) {
                return Optional.of(path.toFile());
            }
        } catch (RuntimeException ignored) {
            // niepoprawna ścieżka - bez katalogu początkowego
        }
        return Optional.empty();
    }
}
