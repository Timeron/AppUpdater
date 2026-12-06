package com.timeron.appupdater;

import com.timeron.appupdater.core.AgentLock;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.Autostart;
import com.timeron.appupdater.core.SelfUpdater;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Włączanie i wyłączanie agenta powiadomień ({@link TrayAgent}) zgodnie z ustawieniami.
 * Działa tylko w wersji zbudowanej przez {@code deploy.bat} - agent to ten sam plik .exe z argumentem {@code --agent}.
 */
final class AgentControl {

    private AgentControl() {
    }

    /** Plik .exe AppUpdatera, jeśli program działa jako spakowany .exe. */
    static Optional<Path> exe() {
        return SelfUpdater.detect().map(SelfUpdater::exe);
    }

    static boolean isAvailable() {
        return exe().isPresent();
    }

    /**
     * Uzgadnia autostart i działanie agenta z ustawieniami: włączony agent jest dopisywany do autostartu
     * (z aktualną ścieżką .exe - zmienia się po aktualizacji) i uruchamiany, jeśli jeszcze nie działa.
     * Wyłączony agent sam się zamyka, gdy zobaczy zmianę w ustawieniach.
     * Wywoływać poza wątkiem interfejsu (uruchamia PowerShell).
     */
    static void apply(AppConfig config) throws IOException {
        Optional<Path> exe = exe();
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
