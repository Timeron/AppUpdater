package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** Informacje o samym AppUpdaterze. Wersja pochodzi z pom.xml (wpisywana przy budowaniu). */
public final class AppInfo {

    /** Nazwa aplikacji - taka sama jak katalog na serwerze ({@code /files/AppUpdater/}). */
    public static final String NAME = "AppUpdater";

    private static final Version VERSION = loadVersion();

    private AppInfo() {
    }

    public static Version version() {
        return VERSION;
    }

    private static Version loadVersion() {
        try (InputStream in = AppInfo.class.getResourceAsStream("version.properties")) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                return Version.tryParse(props.getProperty("version")).orElse(Version.parse("0.0.0"));
            }
        } catch (IOException ignored) {
            // brak informacji o wersji
        }
        return Version.parse("0.0.0");
    }
}
