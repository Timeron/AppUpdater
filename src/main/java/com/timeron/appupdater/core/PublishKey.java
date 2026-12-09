package com.timeron.appupdater.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Klucz SSH do publikowania (osobny dla AppUpdatera, bez hasła), w folderze ustawień:
 * {@code %APPDATA%\AppUpdater\publish_ed25519} i {@code .pub}.
 * Klucz publiczny trzeba raz dopisać na Raspberry Pi do {@code /srv/appupdater/.ssh/authorized_keys}
 * - polecenie zwraca {@link #piCommand(String)}.
 */
public final class PublishKey {

    /** Katalog domowy konta SFTP na Pi (z setup-sftp-appupdater.sh); sshd czyta klucze przed zamknięciem w chroot. */
    static final String PI_SSH_DIR = "/srv/appupdater/.ssh";

    private PublishKey() {
    }

    public static Path privateKey() {
        return AppConfig.configFile().resolveSibling("publish_ed25519");
    }

    public static Path publicKeyFile() {
        return privateKey().resolveSibling("publish_ed25519.pub");
    }

    public static boolean exists() {
        return Files.isRegularFile(privateKey()) && Files.isRegularFile(publicKeyFile());
    }

    /** Kiedy klucz został wygenerowany na tym komputerze (data pliku klucza prywatnego). */
    public static Optional<FileTime> created() {
        try {
            return exists() ? Optional.of(Files.getLastModifiedTime(privateKey())) : Optional.empty();
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    /**
     * Odcisk klucza publicznego w formacie OpenSSH ({@code SHA256:...}) - taki sam, jak pokazuje
     * {@code ssh-keygen -lf} na Pi, więc można porównać, czy dodano właściwy klucz.
     */
    public static String fingerprint(String publicKey) {
        String[] parts = publicKey.trim().split("\\s+");
        if (parts.length < 2) {
            throw new IllegalArgumentException("Nieprawidłowy klucz publiczny");
        }
        try {
            byte[] blob = Base64.getDecoder().decode(parts[1]);
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(blob);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(hash);
        } catch (IllegalArgumentException | NoSuchAlgorithmException e) {
            throw new IllegalArgumentException("Nieprawidłowy klucz publiczny", e);
        }
    }

    /** Tworzy nowy klucz ed25519 przez {@code ssh-keygen} (wbudowany w Windows 10/11). */
    public static void generate() throws IOException {
        if (exists()) {
            throw new IOException("Klucz już istnieje: " + privateKey());
        }
        Files.createDirectories(privateKey().getParent());
        String computer = System.getenv().getOrDefault("COMPUTERNAME", "windows");
        Path output = Files.createTempFile("appupdater-keygen", ".log");
        try {
            Process process = new ProcessBuilder(sshKeygenExe(), "-q", "-t", "ed25519", "-N", "",
                    "-C", "appupdater-publish@" + computer, "-f", privateKey().toString())
                    .redirectInput(ProcessBuilder.Redirect.from(new File("NUL")))
                    .redirectOutput(output.toFile())
                    .redirectErrorStream(true)
                    .start();
            try {
                if (!process.waitFor(30, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IOException("ssh-keygen trwał zbyt długo");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Przerwano ssh-keygen", e);
            }
            if (process.exitValue() != 0 || !exists()) {
                throw new IOException("Nie udało się wygenerować klucza: "
                        + Files.readString(output, Charset.defaultCharset()).trim());
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }

    public static String readPublicKey() throws IOException {
        return Files.readString(publicKeyFile(), StandardCharsets.UTF_8).trim();
    }

    /**
     * Polecenie do wklejenia w terminalu Pi (konto administratora, np. {@code ssh timeron@timeron-pi.local}).
     * Klucze należą do root i są tylko do odczytu - konto SFTP nie może ich zmienić.
     */
    public static String piCommand(String publicKey) {
        if (!publicKey.matches("ssh-[a-z0-9-]+ [A-Za-z0-9+/=]+( [\\w.@-]+)?")) {
            throw new IllegalArgumentException("Nieprawidłowy klucz publiczny");
        }
        String file = PI_SSH_DIR + "/authorized_keys";
        return "sudo install -d -m 755 -o root -g root " + PI_SSH_DIR
                + " && echo '" + publicKey + "' | sudo tee -a " + file + " > /dev/null"
                + " && sudo chown root:root " + file + " && sudo chmod 644 " + file
                + " && echo 'Klucz dodany.'";
    }

    static String sshKeygenExe() {
        Path system = Paths.get(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"),
                "System32", "OpenSSH", "ssh-keygen.exe");
        return Files.isRegularFile(system) ? system.toString() : "ssh-keygen";
    }
}
