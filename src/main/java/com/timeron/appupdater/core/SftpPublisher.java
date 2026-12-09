package com.timeron.appupdater.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Wysyłanie paczek na serwer przez SFTP - wbudowanym w Windows 10/11 klientem OpenSSH ({@code sftp.exe}),
 * z logowaniem kluczem {@link PublishKey} (bez hasła).
 * <p>
 * Plik jest wgrywany pod tymczasową nazwą {@code .Nazwa-1.2.3.zip.part} i dopiero na końcu zmieniana jest
 * jego nazwa - generator {@code index.json} nigdy nie zobaczy niekompletnego zipa.
 */
public final class SftpPublisher {

    /** Katalog z danymi widziany przez konto SFTP (chroot na Pi: /srv/appupdater/files). */
    public static final String REMOTE_ROOT = "/files";

    static final String KEY_REJECTED = "Serwer odrzucił klucz SSH.";

    private final String host;
    private final String user;
    private final Path key;

    public SftpPublisher(String host, String user, Path key) {
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("Podaj adres serwera SFTP.");
        }
        if (user == null || user.isBlank()) {
            throw new IllegalArgumentException("Podaj użytkownika SFTP.");
        }
        this.host = host.trim();
        this.user = user.trim();
        this.key = key;
    }

    /** Czy serwer wpuszcza ten klucz. */
    public enum Access {
        /** Logowanie kluczem działa - nic nie trzeba robić. */
        ACCEPTED,
        /** Serwer połączył się, ale odrzucił klucz - trzeba go dodać na Pi. */
        REJECTED,
        /** Nie udało się sprawdzić (serwer niedostępny, zły adres itp.). */
        UNKNOWN
    }

    /** Wynik {@link #checkAccess()}; {@code detail} - opis błędu przy {@link Access#UNKNOWN}. */
    public record AccessResult(Access access, String detail) {
    }

    /** Próbne logowanie kluczem (bez zmian na serwerze). */
    public AccessResult checkAccess() {
        try {
            run(List.of("pwd"));
            return new AccessResult(Access.ACCEPTED, "");
        } catch (IOException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            return message.startsWith(KEY_REJECTED)
                    ? new AccessResult(Access.REJECTED, message)
                    : new AccessResult(Access.UNKNOWN, message);
        }
    }

    /** Ścieżki zipów na serwerze względem {@link #REMOTE_ROOT}, np. {@code FilmKraker/FilmKraker-1.0.7.zip}. */
    public List<String> listZips() throws IOException {
        // "-" na początku: brak pasujących plików (pusty serwer) nie jest błędem
        return run(List.of("cd " + quote(REMOTE_ROOT), "-ls -1 */*.zip"));
    }

    /** Wysyła paczkę (i opis zmian, jeśli jest) do katalogu aplikacji na serwerze. */
    public void upload(PublishPlan.Item item) throws IOException {
        List<String> commands = new ArrayList<>();
        commands.add("cd " + quote(REMOTE_ROOT));
        commands.add("-mkdir " + quote(item.remoteFolder()));
        // najpierw opis zmian, żeby był gotowy, zanim generator zobaczy zip
        if (item.pkg().notes() != null) {
            addPut(commands, item.pkg().notes(), PublishPlan.remoteName(item, true));
        }
        addPut(commands, item.pkg().zip(), PublishPlan.remoteName(item, false));
        run(commands);
    }

    private static void addPut(List<String> commands, Path local, String remote) {
        int slash = remote.lastIndexOf('/');
        String temp = remote.substring(0, slash + 1) + "." + remote.substring(slash + 1) + ".part";
        commands.add("-rm " + quote(temp));
        commands.add("put " + quote(local.toAbsolutePath().toString()) + " " + quote(temp));
        commands.add("rename " + quote(temp) + " " + quote(remote));
    }

    /** Argument polecenia sftp w cudzysłowie; ukośniki Windows zamieniane na "/" (sftp traktuje "\" jako znak ucieczki). */
    static String quote(String path) {
        return "\"" + path.replace('\\', '/') + "\"";
    }

    private List<String> run(List<String> commands) throws IOException {
        if (!Files.isRegularFile(key)) {
            throw new IOException("Brak klucza SSH " + key + ". Wygeneruj go w oknie Publikowanie.");
        }
        Path batch = Files.createTempFile("appupdater-sftp", ".txt");
        Path output = Files.createTempFile("appupdater-sftp", ".log");
        try {
            Files.writeString(batch, String.join("\n", commands) + "\n", StandardCharsets.UTF_8);
            Process process = new ProcessBuilder(
                    sftpExe(), "-b", batch.toString(), "-i", key.toString(),
                    "-o", "IdentitiesOnly=yes",
                    "-o", "PasswordAuthentication=no",
                    "-o", "StrictHostKeyChecking=accept-new",
                    "-o", "ConnectTimeout=15",
                    user + "@" + host)
                    .redirectInput(ProcessBuilder.Redirect.from(new File("NUL")))
                    .redirectOutput(output.toFile())
                    .redirectErrorStream(true)
                    .start();
            int exit;
            try {
                exit = process.waitFor();
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IOException("Przerwano połączenie SFTP", e);
            }
            List<String> lines = Files.readAllLines(output, Charset.defaultCharset());
            if (exit != 0) {
                throw new IOException(describeError(lines));
            }
            return lines.stream().filter(l -> !l.startsWith("sftp>")).toList();
        } finally {
            Files.deleteIfExists(batch);
            Files.deleteIfExists(output);
        }
    }

    /** Czytelny opis błędu sftp (ostatnie istotne wiersze wyjścia). */
    static String describeError(List<String> lines) {
        String all = String.join("\n", lines);
        String lower = all.toLowerCase(Locale.ROOT);
        if (lower.contains("permission denied")) {
            return KEY_REJECTED + " Dodaj klucz publiczny na Raspberry Pi "
                    + "(przycisk \"Kopiuj polecenie dla Pi\" w oknie Publikowanie).";
        }
        if (lower.contains("could not resolve hostname")) {
            return "Nie znaleziono serwera SFTP (sprawdź adres i czy jesteś w sieci domowej).";
        }
        if (lower.contains("connection timed out") || lower.contains("connection refused")) {
            return "Nie można połączyć się z serwerem SFTP (czy Raspberry Pi jest włączone?).";
        }
        if (lower.contains("host key verification failed") || lower.contains("remote host identification has changed")) {
            return "Klucz serwera nie zgadza się z zapamiętanym w known_hosts (przeinstalowany system na Pi?). "
                    + "Usuń stary wpis: ssh-keygen -R <adres serwera>.";
        }
        List<String> relevant = lines.stream().filter(l -> !l.isBlank() && !l.startsWith("sftp>")).toList();
        String tail = String.join("\n", relevant.subList(Math.max(0, relevant.size() - 5), relevant.size()));
        return tail.isEmpty() ? "Błąd SFTP." : "Błąd SFTP:\n" + tail;
    }

    static String sftpExe() {
        Path system = Paths.get(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"),
                "System32", "OpenSSH", "sftp.exe");
        return Files.isRegularFile(system) ? system.toString() : "sftp";
    }
}
