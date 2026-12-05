package com.timeron.appupdater.core;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Samoaktualizacja AppUpdatera.
 * <p>
 * Działający program nie może podmienić własnych plików, więc:
 * <ol>
 *     <li>{@link #prepare} rozpakowuje nową wersję do katalogu tymczasowego (obok folderu programu,
 *         żeby podmiana była zwykłą zmianą nazwy na tym samym dysku),</li>
 *     <li>{@link #launch} uruchamia skrypt {@code selfupdate.ps1}, po czym AppUpdater musi się zamknąć,</li>
 *     <li>skrypt czeka na zamknięcie, zamienia foldery (stary trafia do kopii zapasowej)
 *         i uruchamia nową wersję.</li>
 * </ol>
 * Działa tylko w wersji zbudowanej przez {@code deploy.bat} (plik .exe z folderami {@code app} i {@code runtime}),
 * a nie przy uruchomieniu z IDE lub Mavena.
 */
public final class SelfUpdater {

    private static final String SCRIPT_RESOURCE = "selfupdate.ps1";

    private final Path exe;
    private final Path appDir;
    private final Path workDir;

    SelfUpdater(Path exe) {
        this.exe = exe.toAbsolutePath().normalize();
        this.appDir = this.exe.getParent();
        this.workDir = appDir.getParent().resolve(AppInstaller.WORK_DIR_NAME);
    }

    /** Zwraca obiekt, jeśli AppUpdater działa jako spakowany plik .exe. */
    public static Optional<SelfUpdater> detect() {
        return ProcessHandle.current().info().command()
                .map(Paths::get)
                .filter(SelfUpdater::isPackagedLauncher)
                .map(SelfUpdater::new);
    }

    static boolean isPackagedLauncher(Path exe) {
        String name = exe.getFileName().toString().toLowerCase(Locale.ROOT);
        Path dir = exe.toAbsolutePath().getParent();
        return name.endsWith(".exe")
                && !name.equals("java.exe") && !name.equals("javaw.exe")
                && dir != null && dir.getParent() != null
                && Files.isDirectory(dir.resolve("app"))
                && Files.isDirectory(dir.resolve("runtime"));
    }

    /** Folder, w którym jest zainstalowany AppUpdater. */
    public Path appDir() {
        return appDir;
    }

    public Path downloadDir() throws IOException {
        return ensureDir(workDir.resolve("download"));
    }

    /** Czy podany folder to folder działającego AppUpdatera. */
    public boolean isAppDir(Path folder) {
        return folder.toAbsolutePath().normalize().toString()
                .equalsIgnoreCase(appDir.toString());
    }

    /** Rozpakowuje paczkę z nową wersją i sprawdza, czy zawiera plik .exe. */
    public Prepared prepare(Path zip) throws IOException {
        Path staging = ensureDir(workDir.resolve("staging")).resolve(appDir.getFileName() + "-selfupdate");
        FileUtils.deleteRecursively(staging);
        try {
            FileUtils.extractZip(zip, staging);
            String exeName = findExe(staging);
            return new Prepared(staging, exeName);
        } catch (IOException | RuntimeException e) {
            FileUtils.deleteRecursively(staging);
            throw e;
        }
    }

    /**
     * Uruchamia skrypt podmieniający pliki. Po wywołaniu tej metody AppUpdater powinien się
     * natychmiast zamknąć - skrypt czeka na zakończenie procesu {@code pid}.
     */
    public void launch(Prepared prepared, long pid) throws IOException {
        Path script = ensureDir(workDir).resolve("selfupdate.ps1");
        writeScript(script);
        Path backup = workDir.resolve("backup").resolve(appDir.getFileName().toString());
        String commandLine = String.join(" ",
                "powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -WindowStyle Hidden",
                "-File", quote(script),
                "-ProcessId", Long.toString(pid),
                "-AppDir", quote(appDir),
                "-NewDir", quote(prepared.staging()),
                "-BackupDir", quote(backup),
                "-NewExe", quote(appDir.resolve(prepared.exeName())),
                "-OldExe", quote(exe),
                "-LogFile", quote(workDir.resolve("selfupdate.log")));
        startDetached(commandLine, workDir);
    }

    /**
     * Uruchamia proces przez WMI (Win32_Process.Create), a nie bezpośrednio.
     * <p>
     * Launcher .exe z jpackage trzyma aplikację w obiekcie zadania (job object) z opcją
     * "zabij przy zamknięciu" - proces potomny uruchomiony zwykłym ProcessBuilderem zostałby
     * zabity razem z AppUpdaterem. Proces utworzony przez WMI jest poza tym obiektem zadania.
     */
    static void startDetached(String commandLine, Path workingDir) throws IOException {
        String ps = "$si = New-CimInstance -ClassName Win32_ProcessStartup -ClientOnly"
                + " -Property @{ ShowWindow = [uint16]0 }\n"
                + "$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{"
                + " CommandLine = " + psLiteral(commandLine) + ";"
                + " CurrentDirectory = " + psLiteral(workingDir.toString()) + ";"
                + " ProcessStartupInformation = $si }\n"
                + "if ($r.ReturnValue -ne 0) { [Console]::Error.WriteLine('Win32_Process.Create: kod ' + $r.ReturnValue); exit 1 }\n";
        String encoded = Base64.getEncoder().encodeToString(ps.getBytes(StandardCharsets.UTF_16LE));
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                .redirectInput(ProcessBuilder.Redirect.from(new File("NUL")))
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectErrorStream(false)
                .start();
        try {
            if (!process.waitFor(60, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("Uruchamianie skryptu aktualizacji trwało zbyt długo");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Przerwano uruchamianie skryptu aktualizacji", e);
        }
        if (process.exitValue() != 0) {
            String error = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            throw new IOException("Nie udało się uruchomić skryptu aktualizacji: "
                    + (error.isEmpty() ? "kod " + process.exitValue() : error));
        }
    }

    private static String quote(Path path) {
        return "\"" + path + "\"";
    }

    /** Tekst w apostrofach dla PowerShella (apostrof podwajany). */
    private static String psLiteral(String text) {
        return "'" + text.replace("'", "''") + "'";
    }

    static void writeScript(Path target) throws IOException {
        try (InputStream in = SelfUpdater.class.getResourceAsStream(SCRIPT_RESOURCE)) {
            if (in == null) {
                throw new IOException("Brak zasobu " + SCRIPT_RESOURCE);
            }
            try (OutputStream out = Files.newOutputStream(target)) {
                // BOM - Windows PowerShell 5.1 bez niego czyta plik jako ANSI (polskie znaki)
                out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
                in.transferTo(out);
            }
        }
    }

    private static String findExe(Path staging) throws IOException {
        Optional<AppDescriptor> descriptor = AppDescriptor.read(staging);
        if (descriptor.isPresent() && descriptor.get().exe() != null
                && Files.isRegularFile(staging.resolve(descriptor.get().exe()))) {
            return descriptor.get().exe();
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(staging, "*.{exe,EXE,Exe}")) {
            for (Path file : files) {
                Optional<ArtifactName> artifact = ArtifactName.parse(file.getFileName().toString(), "exe");
                if (artifact.isPresent() && artifact.get().name().equalsIgnoreCase(AppInfo.NAME)) {
                    return file.getFileName().toString();
                }
            }
        }
        throw new IOException("Paczka nie zawiera pliku " + AppInfo.NAME + "-<wersja>.exe");
    }

    private Path ensureDir(Path dir) throws IOException {
        if (!Files.isDirectory(workDir)) {
            Files.createDirectories(workDir);
            FileUtils.setHidden(workDir);
        }
        return Files.createDirectories(dir);
    }

    /** Rozpakowana nowa wersja gotowa do podmiany. */
    public record Prepared(Path staging, String exeName) {
    }
}
