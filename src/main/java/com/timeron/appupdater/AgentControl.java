package com.timeron.appupdater;

import com.timeron.appupdater.core.AgentLock;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInfo;
import com.timeron.appupdater.core.Autostart;
import com.timeron.appupdater.core.SelfUpdater;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Włączanie i wyłączanie agenta powiadomień ({@link TrayAgent}) zgodnie z ustawieniami.
 * Działa tylko w wersji zbudowanej przez {@code deploy.bat}.
 * <p>
 * Agent ma osobny plik {@value #AGENT_EXE} (ten sam program, oszczędne ustawienia Javy: mała sterta,
 * prosty odśmiecacz), bo działa cały czas w tle. Okno główne zawsze otwiera się przez zwykły plik .exe.
 * W starszych wydaniach bez {@value #AGENT_EXE} agentem jest główny plik .exe z argumentem {@code --agent}.
 */
final class AgentControl {

    /** Nazwa pliku agenta (dodatkowy launcher jpackage w deploy.bat). */
    static final String AGENT_EXE = "AppUpdaterAgent.exe";
    /** Nazwa głównego pliku .exe AppUpdatera. */
    static final String MAIN_EXE = AppInfo.NAME + ".exe";

    private AgentControl() {
    }

    /** Folder AppUpdatera, jeśli program działa jako spakowany .exe. */
    private static Optional<Path> appDir() {
        return SelfUpdater.detect().map(SelfUpdater::appDir);
    }

    /** Plik .exe okna głównego - także wtedy, gdy pyta o niego agent działający z {@value #AGENT_EXE}. */
    static Optional<Path> mainExe() {
        return SelfUpdater.detect().map(updater -> {
            Path current = updater.exe();
            if (!current.getFileName().toString().equalsIgnoreCase(AGENT_EXE)) {
                return current;
            }
            return updater.appDir().resolve(MAIN_EXE);
        });
    }

    /** Plik .exe agenta: {@value #AGENT_EXE}, a w starszych wydaniach główny plik .exe. */
    static Optional<Path> agentExe() {
        return appDir().map(dir -> dir.resolve(AGENT_EXE))
                .filter(Files::isRegularFile)
                .or(AgentControl::mainExe);
    }

    static boolean isAvailable() {
        return mainExe().isPresent();
    }

    /**
     * Uzgadnia autostart i działanie agenta z ustawieniami: włączony agent jest dopisywany do autostartu
     * (z aktualną ścieżką .exe - zmienia się po aktualizacji) i uruchamiany, jeśli jeszcze nie działa.
     * Wyłączony agent sam się zamyka, gdy zobaczy zmianę w ustawieniach.
     * Wywoływać poza wątkiem interfejsu (uruchamia PowerShell).
     */
    static void apply(AppConfig config) throws IOException {
        Optional<Path> exe = agentExe();
        if (exe.isEmpty()) {
            return;
        }
        if (config.isAgentEnabled()) {
            Autostart.enable(exe.get());
            if (!AgentLock.isAgentRunning()) {
                start(exe.get(), Autostart.AGENT_ARG);
            }
        } else {
            Autostart.disable();
        }
    }

    /** Otwiera okno AppUpdatera; {@code selectApp} - aplikacja do zaznaczenia po sprawdzeniu aktualizacji. */
    static void openMainWindow(Path exe, String selectApp) throws IOException {
        start(exe, selectApp == null ? "" : AppUpdaterApplication.SELECT_ARG + selectApp);
    }

    /**
     * Uruchamia AppUpdatera jako niezależny proces (przez WMI) - zwykły proces potomny zostałby zabity
     * razem z rodzicem przez launcher z jpackage.
     */
    private static void start(Path exe, String argument) throws IOException {
        String commandLine = "\"" + exe + "\"" + (argument.isEmpty() ? "" : " \"" + argument + "\"");
        SelfUpdater.startDetached(commandLine, exe.getParent(), false);
    }
}
