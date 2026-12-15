package com.timeron.appupdater;

import com.timeron.appupdater.core.AgentLock;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInfo;
import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.LocalApp;
import com.timeron.appupdater.core.LocalAppScanner;
import com.timeron.appupdater.core.RemoteApp;
import com.timeron.appupdater.core.UpdateCheck;
import com.timeron.appupdater.core.UpdateServerClient;

import javax.imageio.ImageIO;
import java.awt.AWTException;
import java.awt.Dimension;
import java.awt.EventQueue;
import java.awt.Image;
import java.awt.MenuItem;
import java.awt.PopupMenu;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Agent powiadomień: AppUpdater uruchomiony z argumentem {@code --agent} działa bez okna, jako ikona
 * w zasobniku systemowym. Sprawdza serwer zaraz po uruchomieniu, a potem co czas ustawiony w Ustawieniach
 * (domyślnie raz na dobę), i pokazuje powiadomienie Windows o nowych wersjach. Zmiana czasu w Ustawieniach
 * działa od razu, bez ponownego uruchamiania agenta.
 * Kliknięcie powiadomienia (albo ikony) otwiera okno AppUpdatera z zaznaczoną aplikacją do aktualizacji.
 * <p>
 * O każdej wersji powiadamia raz (do ponownego uruchomienia agenta). Gdy serwer jest niedostępny
 * (np. poza siecią domową albo sieć nie jest jeszcze gotowa po zalogowaniu), nie pokazuje błędów - tylko opis
 * w podpowiedzi ikony - i ponawia próbę co {@value #RETRY_MINUTES} minut, aż się uda.
 * Zamyka się sam, gdy agent zostanie wyłączony w Ustawieniach.
 */
final class TrayAgent {

    /** Pierwsze sprawdzenie zaraz po starcie (kilka sekund na ułożenie się ikony i sieci). */
    private static final long FIRST_CHECK_DELAY_SECONDS = 5;
    /** Ponowienie po nieudanym sprawdzeniu (serwer niedostępny, brak ustawień). */
    static final long RETRY_MINUTES = 15;
    private static final long CONFIG_POLL_SECONDS = 15;
    private static final int MAX_MESSAGE_LINES = 5;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    /** Dwuklik ikony wywołuje i kliknięcie, i akcję - otwieramy okno tylko raz. */
    private static final long OPEN_DEBOUNCE_MILLIS = 3000;

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "appupdater-agent");
        thread.setDaemon(true);
        return thread;
    });
    private final CountDownLatch stopped = new CountDownLatch(1);
    /** Wersje, o których już powiadomiono (klucz {@link UpdateCheck.Update#key()}). */
    private final Set<String> notified = new HashSet<>();

    private TrayIcon trayIcon;
    private AppConfig config;
    private FileTime configStamp;
    /** Zaplanowane automatyczne sprawdzenie; stan agenta zmieniany tylko w wątku {@link #scheduler}. */
    private ScheduledFuture<?> nextCheck;
    private int intervalMinutes;
    /** Ostatnie udane sprawdzenie albo {@code null}. */
    private Instant lastSuccess;
    /** Aplikacja do zaznaczenia po kliknięciu powiadomienia. */
    private volatile String selectOnOpen;
    private long lastOpenMillis;
    /** Czy nieudane sprawdzenie jest już w logu (żeby nie zapisywać każdego ponowienia). */
    private boolean failureLogged;

    private TrayAgent() {
    }

    /** Uruchamia agenta i czeka, aż się zakończy. */
    static void run() {
        if (!SystemTray.isSupported()) {
            AppLog.warn("Zasobnik systemowy jest niedostępny - agent nie może działać.");
            return;
        }
        try (AgentLock lock = AgentLock.tryAcquire()) {
            if (lock == null) {
                return; // agent już działa
            }
            new TrayAgent().runUntilStopped();
        } catch (IOException e) {
            AppLog.error("Agent: " + Errors.describe(e), e);
        }
    }

    private void runUntilStopped() {
        config = AppConfig.load();
        configStamp = configStamp();
        try {
            EventQueue.invokeAndWait(this::createTrayIcon);
        } catch (Exception e) {
            AppLog.error("Agent: nie udało się dodać ikony do zasobnika", e);
            return;
        }
        scheduler.scheduleWithFixedDelay(this::watchConfig, CONFIG_POLL_SECONDS, CONFIG_POLL_SECONDS, TimeUnit.SECONDS);
        intervalMinutes = config.getAgentIntervalMinutes();
        scheduleCheck(FIRST_CHECK_DELAY_SECONDS);
        try {
            stopped.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        scheduler.shutdownNow();
        try {
            EventQueue.invokeAndWait(() -> SystemTray.getSystemTray().remove(trayIcon));
        } catch (Exception ignored) {
            // zamykanie
        }
    }

    // ------------------------------------------------------------------ ikona i menu

    private void createTrayIcon() {
        PopupMenu menu = new PopupMenu();
        menu.add(menuItem("Otwórz AppUpdater", () -> open(selectOnOpen)));
        menu.add(menuItem("Sprawdź teraz", () -> scheduler.execute(() -> runCheck(true))));
        menu.addSeparator();
        menu.add(menuItem("Zamknij agenta", stopped::countDown));

        trayIcon = new TrayIcon(loadIcon(), AppInfo.NAME, menu);
        trayIcon.setImageAutoSize(true);
        // kliknięcie powiadomienia (i dwuklik ikony)
        trayIcon.addActionListener(e -> open(selectOnOpen));
        // pojedyncze kliknięcie ikony lewym przyciskiem
        trayIcon.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) {
                    open(selectOnOpen);
                }
            }
        });
        try {
            SystemTray.getSystemTray().add(trayIcon);
        } catch (AWTException e) {
            throw new IllegalStateException(e);
        }
        setTooltip("czekam na pierwsze sprawdzenie");
    }

    private static MenuItem menuItem(String label, Runnable action) {
        MenuItem item = new MenuItem(label);
        item.addActionListener(e -> action.run());
        return item;
    }

    /** Ikona programu w rozmiarze najbliższym rozmiarowi ikon w zasobniku (zależy od skalowania ekranu). */
    private static Image loadIcon() {
        Dimension size = SystemTray.getSystemTray().getTrayIconSize();
        int wanted = Math.max(size.width, size.height);
        int best = 256;
        for (int candidate : new int[]{16, 32, 48, 64, 256}) {
            if (candidate >= wanted) {
                best = candidate;
                break;
            }
        }
        try (InputStream in = TrayAgent.class.getResourceAsStream("icons/icon-" + best + ".png")) {
            if (in != null) {
                return ImageIO.read(in);
            }
        } catch (IOException ignored) {
            // niżej pusta ikona
        }
        return new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_ARGB);
    }

    private void setTooltip(String text) {
        EventQueue.invokeLater(() -> trayIcon.setToolTip(AppInfo.NAME + " - " + text));
    }

    private void notify(String caption, String text, TrayIcon.MessageType type) {
        EventQueue.invokeLater(() -> trayIcon.displayMessage(caption, text, type));
    }

    // ------------------------------------------------------------------ sprawdzanie

    private void scheduleCheck(long delaySeconds) {
        if (nextCheck != null) {
            nextCheck.cancel(false);
        }
        nextCheck = scheduler.schedule(() -> runCheck(false), delaySeconds, TimeUnit.SECONDS);
    }

    /** Sprawdza i planuje następne: po udanym za ustawiony czas, po nieudanym za {@value #RETRY_MINUTES} minut. */
    private void runCheck(boolean manual) {
        if (check(manual)) {
            lastSuccess = Instant.now();
            scheduleCheck(TimeUnit.MINUTES.toSeconds(intervalMinutes));
        } else if (!manual) {
            scheduleCheck(TimeUnit.MINUTES.toSeconds(Math.min(RETRY_MINUTES, intervalMinutes)));
        }
    }

    /** Nowy czas sprawdzania liczony od ostatniego udanego sprawdzenia (gdy już minął - sprawdzamy od razu). */
    private void applyInterval(int minutes) {
        if (minutes == intervalMinutes) {
            return;
        }
        intervalMinutes = minutes;
        if (lastSuccess != null) {
            long due = Duration.between(Instant.now(), lastSuccess.plus(Duration.ofMinutes(minutes))).toSeconds();
            scheduleCheck(Math.max(FIRST_CHECK_DELAY_SECONDS, due));
        }
    }

    /** @return {@code true}, jeśli udało się pobrać listę wersji z serwera */
    private boolean check(boolean manual) {
        String time = LocalTime.now().format(TIME);
        if (!config.isComplete()) {
            setTooltip("brak ustawień - otwórz AppUpdatera");
            if (manual) {
                notify(AppInfo.NAME, "Skonfiguruj folder z aplikacjami i adres serwera w Ustawieniach.",
                        TrayIcon.MessageType.WARNING);
            }
            return false;
        }
        List<UpdateCheck.Update> updates;
        try {
            List<LocalApp> locals = new LocalAppScanner().scan(config.getAppsDir());
            List<RemoteApp> remotes = UpdateServerClient.fetchIndex(config.getServerUrl());
            updates = UpdateCheck.find(locals, remotes, AppInfo.version());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException e) {
            setTooltip("serwer niedostępny (" + time + "), ponowię za " + RETRY_MINUTES + " min");
            if (!failureLogged || manual) {
                // ponowienia co kilka minut bez sieci zapisujemy tylko raz
                AppLog.warn("Sprawdzanie aktualizacji nie powiodło się: " + Errors.describe(e));
                failureLogged = true;
            }
            if (manual) {
                notify("Nie udało się sprawdzić aktualizacji", Errors.describe(e), TrayIcon.MessageType.ERROR);
            }
            return false;
        }
        if (failureLogged) {
            AppLog.info("Serwer znów dostępny");
            failureLogged = false;
        }

        selectOnOpen = updates.isEmpty() ? null : updates.get(0).name();
        setTooltip(updates.isEmpty()
                ? "wszystko aktualne (" + time + ")"
                : "aktualizacje: " + updates.size() + " (" + time + ")");

        List<UpdateCheck.Update> fresh = updates.stream().filter(u -> !notified.contains(u.key())).toList();
        fresh.forEach(u -> notified.add(u.key()));
        if (!fresh.isEmpty()) {
            AppLog.info("Nowe wersje: " + fresh.stream().map(Object::toString).collect(Collectors.joining(", ")));
            selectOnOpen = fresh.get(0).name();
            notify(fresh.size() == 1 ? "Nowa wersja: " + fresh.get(0).name() : "Nowe wersje aplikacji: " + fresh.size(),
                    describe(fresh) + "\nKliknij, aby otworzyć AppUpdater.", TrayIcon.MessageType.INFO);
        } else if (manual) {
            notify(AppInfo.NAME, updates.isEmpty()
                    ? "Wszystkie aplikacje są aktualne."
                    : "Dostępne aktualizacje: " + updates.size() + "\n" + describe(updates), TrayIcon.MessageType.INFO);
        }
        return true;
    }

    private static String describe(List<UpdateCheck.Update> updates) {
        String text = updates.stream().limit(MAX_MESSAGE_LINES).map(Object::toString).collect(Collectors.joining("\n"));
        return updates.size() > MAX_MESSAGE_LINES ? text + "\n…i " + (updates.size() - MAX_MESSAGE_LINES) + " więcej" : text;
    }

    /** Wczytuje ponownie zmienione ustawienia; wyłączony w Ustawieniach agent się zamyka. */
    private void watchConfig() {
        FileTime stamp = configStamp();
        if (stamp == null || stamp.equals(configStamp)) {
            return;
        }
        configStamp = stamp;
        config = AppConfig.load();
        if (!config.isAgentEnabled()) {
            stopped.countDown();
        } else {
            applyInterval(config.getAgentIntervalMinutes());
        }
    }

    private static FileTime configStamp() {
        try {
            return Files.getLastModifiedTime(AppConfig.configFile());
        } catch (IOException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ otwieranie okna

    /** Wywoływane w wątku AWT. */
    private void open(String selectApp) {
        long now = System.currentTimeMillis();
        if (now - lastOpenMillis < OPEN_DEBOUNCE_MILLIS) {
            return;
        }
        lastOpenMillis = now;
        scheduler.execute(() -> {
            Path exe = AgentControl.mainExe().orElse(null);
            if (exe == null) {
                notify(AppInfo.NAME, "Agent działa spoza pliku .exe - uruchom AppUpdatera ręcznie.",
                        TrayIcon.MessageType.WARNING);
                return;
            }
            try {
                AgentControl.openMainWindow(exe, selectApp);
            } catch (IOException e) {
                AppLog.error("Agent: nie udało się otworzyć AppUpdatera", e);
                notify("Nie udało się otworzyć AppUpdatera", Errors.describe(e), TrayIcon.MessageType.ERROR);
            }
        });
    }
}
