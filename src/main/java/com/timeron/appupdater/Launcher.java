package com.timeron.appupdater;

import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Autostart;
import javafx.application.Application;

import java.util.Arrays;

/**
 * Punkt startowy programu (plik .exe z jpackage i {@code mvnw javafx:run}).
 * <ul>
 *     <li>{@code --agent} - agent powiadomień w zasobniku systemowym, bez okna i bez JavaFX ({@link TrayAgent}),</li>
 *     <li>w pozostałych przypadkach okno AppUpdatera ({@link AppUpdaterApplication}).</li>
 * </ul>
 */
public class Launcher {
    public static void main(String[] args) {
        if (Arrays.asList(args).contains(Autostart.AGENT_ARG)) {
            AppLog.start("agent");
            TrayAgent.run();
            System.exit(0);
        }
        AppLog.start("okno");
        Application.launch(AppUpdaterApplication.class, args);
    }
}
