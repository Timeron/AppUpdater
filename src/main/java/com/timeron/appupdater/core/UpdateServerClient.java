package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Klient serwera aktualizacji (HTTP, tylko odczyt). Pobiera {@code index.json} i paczki zip,
 * weryfikując rozmiar i sumę SHA-256.
 */
public final class UpdateServerClient implements AutoCloseable {

    public static final String INDEX_FILE = "index.json";

    /** Po takim czasie bez żadnych danych z serwera pobieranie jest przerywane. */
    public static final Duration DEFAULT_STALL_TIMEOUT = Duration.ofSeconds(30);

    /** Wątek pilnujący, czy pobieranie nie stoi w miejscu (np. Raspberry Pi straciło sieć w trakcie). */
    private static final ScheduledExecutorService WATCHDOG = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "appupdater-download-watchdog");
        thread.setDaemon(true);
        return thread;
    });

    private final URI baseUri;
    private final HttpClient http;
    private final Duration stallTimeout;

    public UpdateServerClient(String serverUrl) {
        this(serverUrl, DEFAULT_STALL_TIMEOUT);
    }

    /** @param stallTimeout po ilu sekundach bez danych przerwać pobieranie (testy używają krótszego) */
    UpdateServerClient(String serverUrl, Duration stallTimeout) {
        this.stallTimeout = stallTimeout;
        this.baseUri = normalizeBaseUri(serverUrl);
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    /** Jednorazowe pobranie listy wersji; połączenie (i wątek klienta HTTP) jest od razu zamykane. */
    public static List<RemoteApp> fetchIndex(String serverUrl) throws IOException, InterruptedException {
        try (UpdateServerClient client = new UpdateServerClient(serverUrl)) {
            return client.fetchIndex();
        }
    }

    /** Zamyka klienta HTTP razem z jego wątkiem - ważne w agencie, który działa cały czas. */
    @Override
    public void close() {
        http.close();
    }

    static URI normalizeBaseUri(String serverUrl) {
        if (serverUrl == null || serverUrl.isBlank()) {
            throw new IllegalArgumentException("Nie podano adresu serwera");
        }
        String url = serverUrl.trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            throw new IllegalArgumentException("Adres serwera musi zaczynać się od http:// lub https://");
        }
        if (!url.endsWith("/")) {
            url += "/";
        }
        return URI.create(url);
    }

    public List<RemoteApp> fetchIndex() throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(baseUri.resolve(INDEX_FILE))
                .timeout(Duration.ofSeconds(20))
                .header("Cache-Control", "no-cache")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            throw new IOException("Serwer zwrócił kod HTTP " + response.statusCode() + " dla " + request.uri());
        }
        return parseIndex(response.body());
    }

    /** Parsuje zawartość {@code index.json}. Wpisy z błędami są pomijane. */
    public static List<RemoteApp> parseIndex(String json) {
        Object root = Json.parse(json);
        if (!(root instanceof Map<?, ?> rootMap) || !(rootMap.get("apps") instanceof List<?> apps)) {
            throw new IllegalArgumentException("Niepoprawny index.json: brak listy \"apps\"");
        }
        List<RemoteApp> result = new ArrayList<>();
        for (Object item : apps) {
            if (!(item instanceof Map<?, ?> app)) {
                continue;
            }
            String name = string(app, "name");
            RemoteApp latest = name == null ? null : entry(name, app);
            if (latest == null) {
                continue;
            }
            // starsze wersje (od generatora z 2026-12); starszy serwer ich nie podaje
            List<RemoteApp> previous = new ArrayList<>();
            if (app.get("previous") instanceof List<?> list) {
                for (Object old : list) {
                    if (old instanceof Map<?, ?> oldMap) {
                        RemoteApp version = entry(name, oldMap);
                        if (version != null && latest.version().isNewerThan(version.version())
                                && previous.stream().noneMatch(p -> p.version().compareTo(version.version()) == 0)) {
                            previous.add(version);
                        }
                    }
                }
            }
            previous.sort((a, b) -> b.version().compareTo(a.version()));
            result.add(new RemoteApp(latest.name(), latest.version(), latest.file(), latest.sha256(), latest.size(),
                    latest.notes(), previous));
        }
        return result;
    }

    /** Jeden wpis wersji albo {@code null}, gdy brakuje wymaganych pól. */
    private static RemoteApp entry(String name, Map<?, ?> map) {
        String file = string(map, "file");
        String sha256 = string(map, "sha256");
        Optional<Version> version = Version.tryParse(string(map, "version"));
        if (file == null || sha256 == null || version.isEmpty()) {
            return null;
        }
        long size = map.get("size") instanceof BigDecimal n ? n.longValue() : 0;
        String notes = string(map, "notes");
        return new RemoteApp(name, version.get(), file, sha256, size, notes == null ? "" : notes);
    }

    /**
     * Pobiera paczkę do pliku {@code target}. Po pobraniu sprawdza rozmiar i SHA-256;
     * jeśli się nie zgadzają, usuwa plik i rzuca wyjątek. Gdy serwer przez {@link #DEFAULT_STALL_TIMEOUT}
     * nie przyśle żadnych danych (także na początku, zanim odpowie), pobieranie jest przerywane.
     */
    public void download(RemoteApp app, Path target, ProgressListener listener) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(resolveFile(app.file())).timeout(stallTimeout).GET().build();
        HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() != 200) {
            response.body().close();
            throw new IOException("Serwer zwrócił kod HTTP " + response.statusCode() + " dla " + request.uri());
        }
        long total = app.size() > 0 ? app.size() : response.headers().firstValueAsLong("Content-Length").orElse(-1);
        MessageDigest digest = sha256();
        Files.createDirectories(target.getParent());
        long done = 0;

        // Odczyt czeka na dane bez limitu. Gdy serwer zniknie bez zerwania połączenia, czekałby bardzo długo,
        // więc osobny wątek przerywa odczyt i zamyka strumień po stallTimeout bez danych.
        InputStream in = response.body();
        Thread reader = Thread.currentThread();
        AtomicLong lastData = new AtomicLong(System.nanoTime());
        AtomicBoolean stalled = new AtomicBoolean();
        long checkMillis = Math.max(100, stallTimeout.toMillis() / 6);
        ScheduledFuture<?> watchdog = WATCHDOG.scheduleWithFixedDelay(() -> {
            if (System.nanoTime() - lastData.get() > stallTimeout.toNanos() && stalled.compareAndSet(false, true)) {
                reader.interrupt();
                try {
                    in.close();
                } catch (IOException ignored) {
                    // i tak przerywamy
                }
            }
        }, checkMillis, checkMillis, TimeUnit.MILLISECONDS);
        try (in; OutputStream out = Files.newOutputStream(target)) {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) {
                lastData.set(System.nanoTime());
                if (Thread.currentThread().isInterrupted()) {
                    throw new InterruptedIOException("Pobieranie przerwane");
                }
                out.write(buffer, 0, n);
                digest.update(buffer, 0, n);
                done += n;
                listener.onProgress(done, total);
            }
        } catch (IOException e) {
            Files.deleteIfExists(target);
            if (!stalled.get()) {
                throw e;
            }
        } finally {
            watchdog.cancel(false);
        }
        if (stalled.get()) {
            Thread.interrupted(); // przerwanie pochodziło od strażnika, nie od użytkownika
            Files.deleteIfExists(target);
            throw new IOException("Serwer przestał wysyłać dane (brak danych przez " + stallTimeout.toSeconds()
                    + " s) - pobieranie " + app.fileName() + " przerwane. Spróbuj ponownie, gdy serwer będzie dostępny.");
        }
        if (app.size() > 0 && done != app.size()) {
            Files.deleteIfExists(target);
            throw new IOException("Niepełne pobieranie " + app.fileName() + ": " + done + " z " + app.size() + " bajtów");
        }
        String actual = HexFormat.of().formatHex(digest.digest());
        if (!actual.equalsIgnoreCase(app.sha256())) {
            Files.deleteIfExists(target);
            throw new IOException("Niezgodna suma kontrolna SHA-256 pliku " + app.fileName()
                    + " (plik uszkodzony lub podmieniony)");
        }
    }

    URI resolveFile(String file) {
        StringBuilder path = new StringBuilder();
        for (String segment : file.split("/")) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException("Niepoprawna ścieżka pliku w index.json: " + file);
            }
            if (!path.isEmpty()) {
                path.append('/');
            }
            path.append(URLEncoder.encode(segment, StandardCharsets.UTF_8).replace("+", "%20"));
        }
        return baseUri.resolve(path.toString());
    }

    private static String string(Map<?, ?> map, String key) {
        return map.get(key) instanceof String s && !s.isBlank() ? s : null;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
