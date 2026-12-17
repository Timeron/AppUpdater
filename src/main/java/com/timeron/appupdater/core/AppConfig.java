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
    public static final String DEFAULT_PUBLISH_HOST = "timeron-pi.local";
    public static final String DEFAULT_PUBLISH_USER = "appupdaterftp";

    private Path appsDir;
    private String serverUrl = DEFAULT_SERVER_URL;
    /** Identyfikator motywu: {@code dark} (domyślny) albo {@code light}. */
    private String theme = DEFAULT_THEME;
    /** Czy agent powiadomień ma działać w tle i startować razem z Windows. */
    private boolean agentEnabled;
    /** Co ile minut agent sprawdza serwer. */
    private int agentIntervalMinutes = DEFAULT_AGENT_INTERVAL_MINUTES;
    /** Publikowanie (komputer deweloperski): folder z gotowymi paczkami i konto SFTP. */
    private Path publishDir;
    private String publishHost = DEFAULT_PUBLISH_HOST;
    private String publishUser = DEFAULT_PUBLISH_USER;
    /** Folder z archiwami danych aplikacji (okno "Archiwa"). */
    private Path archiveDir;

    public static final String DEFAULT_THEME = "dark";
    /** Domyślnie raz na dobę. */
    public static final int DEFAULT_AGENT_INTERVAL_MINUTES = 24 * 60;
    public static final int MIN_AGENT_INTERVAL_MINUTES = 15;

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
                config.theme = props.getProperty("theme", DEFAULT_THEME).trim();
                config.agentEnabled = Boolean.parseBoolean(props.getProperty("agent", "false").trim());
                config.setAgentIntervalMinutes(parseInt(props.getProperty("agentIntervalMinutes"),
                        DEFAULT_AGENT_INTERVAL_MINUTES));
                String publish = props.getProperty("publishDir");
                if (publish != null && !publish.isBlank()) {
                    config.publishDir = Paths.get(publish.trim());
                }
                config.publishHost = props.getProperty("publishHost", DEFAULT_PUBLISH_HOST).trim();
                config.publishUser = props.getProperty("publishUser", DEFAULT_PUBLISH_USER).trim();
                String archive = props.getProperty("archiveDir");
                if (archive != null && !archive.isBlank()) {
                    config.archiveDir = Paths.get(archive.trim());
                }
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
        props.setProperty("theme", theme == null ? DEFAULT_THEME : theme);
        props.setProperty("agent", Boolean.toString(agentEnabled));
        props.setProperty("agentIntervalMinutes", Integer.toString(agentIntervalMinutes));
        if (publishDir != null) {
            props.setProperty("publishDir", publishDir.toString());
        }
        props.setProperty("publishHost", publishHost == null ? "" : publishHost);
        props.setProperty("publishUser", publishUser == null ? "" : publishUser);
        if (archiveDir != null) {
            props.setProperty("archiveDir", archiveDir.toString());
        }
        try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            props.store(writer, "AppUpdater");
        }
    }

    private static int parseInt(String text, int defaultValue) {
        try {
            return text == null ? defaultValue : Integer.parseInt(text.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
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

    public String getTheme() {
        return theme;
    }

    public void setTheme(String theme) {
        this.theme = theme;
    }

    public boolean isAgentEnabled() {
        return agentEnabled;
    }

    public void setAgentEnabled(boolean agentEnabled) {
        this.agentEnabled = agentEnabled;
    }

    public int getAgentIntervalMinutes() {
        return agentIntervalMinutes;
    }

    public void setAgentIntervalMinutes(int minutes) {
        this.agentIntervalMinutes = Math.max(MIN_AGENT_INTERVAL_MINUTES, minutes);
    }

    public Path getPublishDir() {
        return publishDir;
    }

    public void setPublishDir(Path publishDir) {
        this.publishDir = publishDir;
    }

    public String getPublishHost() {
        return publishHost;
    }

    public void setPublishHost(String publishHost) {
        this.publishHost = publishHost;
    }

    public String getPublishUser() {
        return publishUser;
    }

    public void setPublishUser(String publishUser) {
        this.publishUser = publishUser;
    }

    public Path getArchiveDir() {
        return archiveDir;
    }

    public void setArchiveDir(Path archiveDir) {
        this.archiveDir = archiveDir;
    }
}
