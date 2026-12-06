package com.timeron.appupdater.core;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

/** Uruchamianie krótkich skryptów Windows PowerShell (przekazywanych jako -EncodedCommand, bez problemów z cudzysłowami). */
public final class PowerShell {

    private static final long TIMEOUT_SECONDS = 60;

    private PowerShell() {
    }

    /**
     * Wykonuje skrypt i czeka na jego zakończenie.
     *
     * @return wyjście skryptu (stdout i stderr)
     * @throws IOException gdy skrypt zakończył się kodem różnym od 0 albo trwał zbyt długo
     */
    public static String run(String script) throws IOException {
        String encoded = Base64.getEncoder().encodeToString(
                ("$ProgressPreference = 'SilentlyContinue'\n" + script).getBytes(StandardCharsets.UTF_16LE));
        Path output = Files.createTempFile("appupdater-ps", ".txt");
        try {
            Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                    "-ExecutionPolicy", "Bypass", "-EncodedCommand", encoded)
                    .redirectInput(ProcessBuilder.Redirect.from(new File("NUL")))
                    .redirectOutput(output.toFile())
                    .redirectErrorStream(true)
                    .start();
            try {
                if (!process.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IOException("Polecenie PowerShell trwało zbyt długo");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Przerwano polecenie PowerShell", e);
            }
            String text = new String(Files.readAllBytes(output), Charset.defaultCharset()).trim();
            if (process.exitValue() != 0) {
                throw new IOException(text.isEmpty() ? "PowerShell: kod " + process.exitValue() : text);
            }
            return text;
        } finally {
            Files.deleteIfExists(output);
        }
    }

    /** Tekst w apostrofach dla PowerShella (apostrof podwajany). */
    public static String literal(String text) {
        return "'" + text.replace("'", "''") + "'";
    }
}
