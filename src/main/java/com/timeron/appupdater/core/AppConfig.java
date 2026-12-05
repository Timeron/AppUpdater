package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Ustawienia AppUpdatera zapisywane w {@code %APPDATA%\AppUpdater\config.properties}
 * (osobno na każdym komputerze).
 */
public final class AppConfig {

    public static final String DEFAULT_SERVER_URL = "http://timeron-pi.local/";

    private Path appsDir;
    private String serverUrl = DEFAULT_SERVER_URL;

    public static Path configFile() {
        String appData = System.getenv("APPDATA");
        Path base = appData != null && !appData.isBlank()
                ? Paths.get(appData, "AppUpdater")
                : Paths.get(System.getProperty("user.home"), ".appupdater");
        return base.resolve("config.properties");
    }

    public static AppConfig load() {
        AppConfig config = new AppConfig();
        Path file = configFile();
        if (Files.isRegularFile(file)) {
            Properties props = new Properties();
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                props.load(reader);
                String dir = props.getProperty("appsDir");
                if (dir != null && !dir.isBlank()) {
                    config.appsDir = Paths.get(dir.trim());
                }
                config.serverUrl = props.getProperty("serverUrl", DEFAULT_SERVER_URL).trim();
            } catch (IOException | RuntimeException e) {
                System.err.println("Nie udało się wczytać ustawień " + file + ": " + e);
            }
        }
        return config;
    }

    public void save() throws IOException {
        Path file = configFile();
        Files.createDirectories(file.getParent());
        Properties props = new Properties();
        if (appsDir != null) {
            props.setProperty("appsDir", appsDir.toString());
        }
        props.setProperty("serverUrl", serverUrl == null ? "" : serverUrl);
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            props.store(writer, "AppUpdater");
        }
    }

    public boolean isComplete() {
        return appsDir != null && Files.isDirectory(appsDir) && serverUrl != null && !serverUrl.isBlank();
    }

    public Path getAppsDir() {
        return appsDir;
    }

    public void setAppsDir(Path appsDir) {
        this.appsDir = appsDir;
    }

    public String getServerUrl() {
        return serverUrl;
    }

    public void setServerUrl(String serverUrl) {
        this.serverUrl = serverUrl;
    }
}
