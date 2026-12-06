package com.timeron.appupdater;

import com.timeron.appupdater.core.AgentLock;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInfo;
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
 * w zasobniku systemowym. Co jakiś czas sprawdza serwer i pokazuje powiadomienie Windows o nowych wersjach.
 * Kliknięcie powiadomienia (albo ikony) otwiera okno AppUpdatera z zaznaczoną aplikacją do aktualizacji.
 * <p>
 * O każdej wersji powiadamia raz (do ponownego uruchomienia agenta). Gdy serwer jest niedostępny
 * (np. poza siecią domową), nie pokazuje błędów - tylko opis w podpowiedzi ikony.
 * Zamyka się sam, gdy agent zostanie wyłączony w Ustawieniach.
 */
final class TrayAgent {

    /** Pierwsze sprawdzenie chwilę po starcie - przy logowaniu do Windows sieć bywa jeszcze niegotowa. */
    private static final long FIRST_CHECK_DELAY_SECONDS = 60;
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
    private ScheduledFuture<?> periodicCheck;
    private int scheduledInterval;
    /** Aplikacja do zaznaczenia po kliknięciu powiadomienia. */
    private volatile String selectOnOpen;
    private long lastOpenMillis;

    private TrayAgent() {
    }

    /** Uruchamia agenta i czeka, aż się zakończy. */
    static void run() {
        if (!SystemTray.isSupported()) {
            System.err.println("Zasobnik systemowy jest niedostępny - agent nie może działać.");
            return;
        }
        try (AgentLock lock = AgentLock.tryAcquire()) {
            if (lock == null) {
                return; // agent już działa
            }
            new TrayAgent().runUntilStopped();
        } catch (IOException e) {
            System.err.println("Agent: " + e);
        }
    }

    private void runUntilStopped() {
        config = AppConfig.load();
        configStamp = configStamp();
        try {
            EventQueue.invokeAndWait(this::createTrayIcon);
        } catch (Exception e) {
            System.err.println("Agent: nie udało się dodać ikony do zasobnika: " + e);
            return;
        }
        scheduler.scheduleWithFixedDelay(this::watchConfig, CONFIG_POLL_SECONDS, CONFIG_POLL_SECONDS, TimeUnit.SECONDS);
        reschedule(FIRST_CHECK_DELAY_SECONDS);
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
        menu.add(menuItem("Sprawdź teraz", () -> scheduler.execute(() -> check(true))));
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

    private void check(boolean manual) {
        String time = LocalTime.now().format(TIME);
        if (!config.isComplete()) {
            setTooltip("brak ustawień - otwórz AppUpdatera");
            if (manual) {
                notify(AppInfo.NAME, "Skonfiguruj folder z aplikacjami i adres serwera w Ustawieniach.",
                        TrayIcon.MessageType.WARNING);
            }
            return;
        }
        List<UpdateCheck.Update> updates;
        try {
            List<LocalApp> locals = new LocalAppScanner().scan(config.getAppsDir());
            List<RemoteApp> remotes = new UpdateServerClient(config.getServerUrl()).fetchIndex();
            updates = UpdateCheck.find(locals, remotes, AppInfo.version());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (IOException | RuntimeException e) {
            setTooltip("serwer niedostępny (" + time + ")");
            if (manual) {
                notify("Nie udało się sprawdzić aktualizacji", MainController.describe(e), TrayIcon.MessageType.ERROR);
            }
            return;
        }

        selectOnOpen = updates.isEmpty() ? null : updates.get(0).name();
        setTooltip(updates.isEmpty()
                ? "wszystko aktualne (" + time + ")"
                : "aktualizacje: " + updates.size() + " (" + time + ")");

        List<UpdateCheck.Update> fresh = updates.stream().filter(u -> !notified.contains(u.key())).toList();
        fresh.forEach(u -> notified.add(u.key()));
        if (!fresh.isEmpty()) {
            selectOnOpen = fresh.get(0).name();
            notify(fresh.size() == 1 ? "Nowa wersja: " + fresh.get(0).name() : "Nowe wersje aplikacji: " + fresh.size(),
                    describe(fresh) + "\nKliknij, aby otworzyć AppUpdater.", TrayIcon.MessageType.INFO);
        } else if (manual) {
            notify(AppInfo.NAME, updates.isEmpty()
                    ? "Wszystkie aplikacje są aktualne."
                    : "Dostępne aktualizacje: " + updates.size() + "\n" + describe(updates), TrayIcon.MessageType.INFO);
        }
    }

    private static String describe(List<UpdateCheck.Update> updates) {
        String text = updates.stream().limit(MAX_MESSAGE_LINES).map(Object::toString).collect(Collectors.joining("\n"));
        return updates.size() > MAX_MESSAGE_LINES ? text + "\n…i " + (updates.size() - MAX_MESSAGE_LINES) + " więcej" : text;
    }

    private void reschedule(long initialDelaySeconds) {
        if (periodicCheck != null) {
            periodicCheck.cancel(false);
        }
        scheduledInterval = config.getAgentIntervalMinutes();
        periodicCheck = scheduler.scheduleWithFixedDelay(() -> check(false),
                initialDelaySeconds, scheduledInterval * 60L, TimeUnit.SECONDS);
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
        } else if (config.getAgentIntervalMinutes() != scheduledInterval) {
            reschedule(config.getAgentIntervalMinutes() * 60L);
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
            Path exe = AgentControl.exe().orElse(null);
            if (exe == null) {
                notify(AppInfo.NAME, "Agent działa spoza pliku .exe - uruchom AppUpdatera ręcznie.",
                        TrayIcon.MessageType.WARNING);
                return;
            }
            try {
                AgentControl.openMainWindow(exe, selectApp);
            } catch (IOException e) {
                notify("Nie udało się otworzyć AppUpdatera", MainController.describe(e), TrayIcon.MessageType.ERROR);
            }
        });
    }
}
