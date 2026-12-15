package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Instaluje / podmienia wersje aplikacji w folderze z aplikacjami.
 * <p>
 * Katalog roboczy {@code <folder z aplikacjami>/.appupdater}:
 * <ul>
 *     <li>{@code download/} - pobrane paczki (usuwane po instalacji),</li>
 *     <li>{@code staging/} - rozpakowywana nowa wersja,</li>
 *     <li>{@code backup/<folder>} - poprzednia wersja każdej aplikacji (do przywrócenia).</li>
 * </ul>
 * Podmiana odbywa się przez zmianę nazw katalogów, więc w razie błędu stara wersja zostaje nienaruszona.
 */
public final class AppInstaller {

    public static final String WORK_DIR_NAME = ".appupdater";

    private final Path appsDir;
    private final Path workDir;
    private final LocalAppScanner scanner = new LocalAppScanner();

    public AppInstaller(Path appsDir) {
        this.appsDir = appsDir;
        this.workDir = appsDir.resolve(WORK_DIR_NAME);
    }

    public Path downloadDir() throws IOException {
        return ensureDir(workDir.resolve("download"));
    }

    /**
     * Instaluje paczkę {@code zip}.
     *
     * @param existing obecna wersja aplikacji albo {@code null} przy pierwszej instalacji
     * @return folder z zainstalowaną aplikacją
     */
    public Path install(Path zip, RemoteApp remote, LocalApp existing) throws IOException {
        return install(zip, remote, existing, ProgressListener.NONE);
    }

    /** Jak {@link #install(Path, RemoteApp, LocalApp)}, z postępem rozpakowywania (w bajtach). */
    public Path install(Path zip, RemoteApp remote, LocalApp existing, ProgressListener extractProgress)
            throws IOException {
        if (existing != null) {
            checkNotRunning(existing);
        }
        if (existing == null && !isPlainFolderName(remote.name())) {
            throw new IOException("Niepoprawna nazwa aplikacji: " + remote.name());
        }
        Path target = existing != null ? existing.folder() : appsDir.resolve(remote.name());
        if (existing == null && Files.exists(target)) {
            throw new IOException("Folder " + target + " już istnieje");
        }

        Path staging = ensureDir(workDir.resolve("staging")).resolve(target.getFileName() + "-" + remote.version());
        FileUtils.deleteRecursively(staging);
        try {
            FileUtils.extractZip(zip, staging, extractProgress);
            try (Stream<Path> content = Files.list(staging)) {
                if (content.findAny().isEmpty()) {
                    throw new IOException("Paczka " + zip.getFileName() + " jest pusta");
                }
            }
            if (existing != null) {
                copyPreservedFiles(existing, staging);
                replaceFolder(existing.folder(), staging);
            } else {
                Files.move(staging, target);
            }
        } finally {
            FileUtils.deleteRecursively(staging);
        }
        return target;
    }

    /** Poprzednia wersja aplikacji zachowana podczas ostatniej aktualizacji. */
    public Optional<LocalApp> backupOf(LocalApp app) throws IOException {
        Path backup = backupPath(app.folder());
        if (!Files.isDirectory(backup)) {
            return Optional.empty();
        }
        return Optional.of(scanner.scanFolder(backup));
    }

    /**
     * Zamienia miejscami bieżącą wersję z kopią zapasową - po przywróceniu bieżąca wersja
     * staje się kopią zapasową, więc operację można cofnąć.
     */
    public void restoreBackup(LocalApp app) throws IOException {
        Path backup = backupPath(app.folder());
        if (!Files.isDirectory(backup)) {
            throw new IOException("Brak kopii zapasowej dla " + app.name());
        }
        checkNotRunning(app);
        Path temp = ensureDir(workDir.resolve("staging")).resolve(app.folder().getFileName() + "-restore");
        FileUtils.deleteRecursively(temp);
        moveFolder(app.folder(), temp, app.name());
        try {
            Files.move(backup, app.folder());
        } catch (IOException e) {
            Files.move(temp, app.folder());
            throw e;
        }
        Files.move(temp, backup);
    }

    private void replaceFolder(Path current, Path staging) throws IOException {
        Path backup = backupPath(current);
        ensureDir(backup.getParent());
        FileUtils.deleteRecursively(backup);
        moveFolder(current, backup, current.getFileName().toString());
        try {
            Files.move(staging, current);
        } catch (IOException e) {
            // przywracamy poprzednią wersję
            Files.move(backup, current);
            throw new IOException("Nie udało się podmienić wersji (przywrócono poprzednią): " + Errors.describe(e), e);
        }
    }

    private void moveFolder(Path from, Path to, String appName) throws IOException {
        try {
            Files.move(from, to);
        } catch (IOException e) {
            throw new IOException("Nie można przenieść folderu " + from + ". Prawdopodobnie aplikacja " + appName
                    + " jest uruchomiona albo jej pliki są otwarte (np. w Eksploratorze lub edytorze).", e);
        }
    }

    private void copyPreservedFiles(LocalApp existing, Path staging) throws IOException {
        Set<String> patterns = new LinkedHashSet<>(existing.preserve());
        AppDescriptor.read(staging).ifPresent(d -> patterns.addAll(d.preserve()));
        PreserveMatcher matcher = new PreserveMatcher(patterns);
        if (matcher.isEmpty()) {
            return;
        }
        Path source = existing.folder();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(source)) {
            files = walk.filter(Files::isRegularFile).toList();
        }
        for (Path file : files) {
            String relative = source.relativize(file).toString().replace('\\', '/');
            if (relative.equalsIgnoreCase(AppDescriptor.FILE_NAME) || !matcher.matches(relative)) {
                continue;
            }
            Path destination = staging.resolve(relative);
            Files.createDirectories(destination.getParent());
            Files.copy(file, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        }
    }

    private void checkNotRunning(LocalApp app) throws IOException {
        Path folder = app.folder().toAbsolutePath().normalize();
        Optional<Path> self = ProcessHandle.current().info().command().map(Paths::get);
        if (self.isPresent() && isInside(self.get(), folder)) {
            throw new IOException("Tej operacji nie można wykonać na działającym AppUpdaterze (" + app.name()
                    + "). Do aktualizacji użyj przycisku \"Zaktualizuj AppUpdatera\".");
        }
        List<String> running = new ArrayList<>();
        ProcessHandle.allProcesses().forEach(p -> p.info().command().ifPresent(cmd -> {
            try {
                if (isInside(Paths.get(cmd), folder)) {
                    running.add("PID " + p.pid() + ": " + cmd);
                }
            } catch (RuntimeException ignored) {
                // nietypowa ścieżka procesu
            }
        }));
        if (!running.isEmpty()) {
            throw new AppRunningException(app.name(), running);
        }
    }

    /** Nazwa nadaje się na folder bezpośrednio w folderze z aplikacjami (bez ścieżek i znaków specjalnych). */
    static boolean isPlainFolderName(String name) {
        return name != null && !name.isBlank() && !name.equals(".") && !name.equals("..")
                && name.chars().noneMatch(c -> c < 32 || "\\/:*?\"<>|".indexOf(c) >= 0)
                && !name.endsWith(".") && !name.endsWith(" ");
    }

    private static boolean isInside(Path file, Path folder) {
        String f = file.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        String d = folder.toString().toLowerCase(Locale.ROOT);
        return f.startsWith(d.endsWith("\\") || d.endsWith("/") ? d : d + folder.getFileSystem().getSeparator());
    }

    private Path backupPath(Path appFolder) {
        return workDir.resolve("backup").resolve(appFolder.getFileName().toString());
    }

    private Path ensureDir(Path dir) throws IOException {
        if (!Files.isDirectory(workDir)) {
            Files.createDirectories(workDir);
            FileUtils.setHidden(workDir);
        }
        return Files.createDirectories(dir);
    }
}
