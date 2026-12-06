package com.timeron.appupdater.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pobieranie przy serwerze, który przestaje wysyłać dane bez zrywania połączenia. */
class DownloadStallTest {

    @TempDir
    Path dir;

    /**
     * Jednorazowy serwer HTTP: odpowiada nagłówkiem z Content-Length {@code declared}, wysyła {@code body}
     * i trzyma połączenie otwarte {@code holdMillis} (udaje Raspberry Pi, które zniknęło z sieci).
     */
    private static ServerSocket serve(int declared, byte[] body, long holdMillis) throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                socket.getInputStream().read(new byte[8192]); // żądanie
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + declared + "\r\n"
                        + "Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.write(body);
                out.flush();
                Thread.sleep(holdMillis);
            } catch (IOException | InterruptedException ignored) {
                // koniec testu
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }

    /** Serwer wysyłający dane powoli: po {@code chunk} bajtów co {@code delayMillis}. */
    private static ServerSocket serveSlowly(byte[] body, int chunk, long delayMillis) throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread thread = new Thread(() -> {
            try (Socket socket = server.accept()) {
                socket.getInputStream().read(new byte[8192]);
                OutputStream out = socket.getOutputStream();
                out.write(("HTTP/1.1 200 OK\r\nContent-Length: " + body.length + "\r\n\r\n")
                        .getBytes(StandardCharsets.US_ASCII));
                for (int i = 0; i < body.length; i += chunk) {
                    out.write(body, i, Math.min(chunk, body.length - i));
                    out.flush();
                    Thread.sleep(delayMillis);
                }
            } catch (IOException | InterruptedException ignored) {
                // koniec testu
            }
        });
        thread.setDaemon(true);
        thread.start();
        return server;
    }

    @Test
    void slowButSteadyDownloadLongerThanTimeoutSucceeds() throws Exception {
        byte[] full = new byte[10_000];
        for (int i = 0; i < full.length; i++) {
            full[i] = (byte) (i * 7);
        }
        Path target = dir.resolve("Demo-1.0.0.zip");
        // ok. 3 s pobierania przy limicie bezczynności 1 s - dane przychodzą co 300 ms
        try (ServerSocket server = serveSlowly(full, 1000, 300);
             UpdateServerClient client = new UpdateServerClient(
                     "http://127.0.0.1:" + server.getLocalPort() + "/", Duration.ofSeconds(1))) {
            client.download(app(full), target, (d, t) -> { });
            assertArrayEquals(full, Files.readAllBytes(target));
        }
    }

    private static RemoteApp app(byte[] content) throws Exception {
        String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        return new RemoteApp("Demo", Version.parse("1.0.0"), "Demo/Demo-1.0.0.zip", sha, content.length, "");
    }

    @Test
    void stalledDownloadIsAbortedAndFileRemoved() throws Exception {
        byte[] full = new byte[1000];
        byte[] part = new byte[100];
        Path target = dir.resolve("Demo-1.0.0.zip");
        try (ServerSocket server = serve(full.length, part, 20_000);
             UpdateServerClient client = new UpdateServerClient(
                     "http://127.0.0.1:" + server.getLocalPort() + "/", Duration.ofSeconds(1))) {
            long start = System.nanoTime();
            IOException e = assertThrows(IOException.class, () -> client.download(app(full), target, (d, t) -> { }));
            long seconds = Duration.ofNanos(System.nanoTime() - start).toSeconds();
            assertTrue(e.getMessage().contains("przestał wysyłać dane"), e.getMessage());
            assertTrue(seconds < 10, "przerwanie trwało " + seconds + " s");
            assertFalse(Files.exists(target), "niepełny plik powinien zostać usunięty");
            assertFalse(Thread.currentThread().isInterrupted(), "flaga przerwania nie może zostać w wątku");
        }
    }

    @Test
    void normalDownloadStillWorks() throws Exception {
        byte[] full = new byte[300_000];
        for (int i = 0; i < full.length; i++) {
            full[i] = (byte) i;
        }
        Path target = dir.resolve("Demo-1.0.0.zip");
        try (ServerSocket server = serve(full.length, full, 0);
             UpdateServerClient client = new UpdateServerClient(
                     "http://127.0.0.1:" + server.getLocalPort() + "/", Duration.ofSeconds(1))) {
            client.download(app(full), target, (d, t) -> { });
            assertArrayEquals(full, Files.readAllBytes(target));
        }
    }
}
