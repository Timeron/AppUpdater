package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInfo;
import com.timeron.appupdater.core.AppInstaller;
import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.SelfUpdater;
import javafx.application.Platform;
import javafx.scene.layout.HBox;
import com.timeron.appupdater.core.AppStatus;
import com.timeron.appupdater.core.LocalApp;
import com.timeron.appupdater.core.LocalAppScanner;
import com.timeron.appupdater.core.RemoteApp;
import com.timeron.appupdater.core.UpdateServerClient;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.binding.Bindings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.shape.SVGPath;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

public class MainController {

    @FXML private Button checkButton;
    @FXML private Button installButton;
    @FXML private Button updateSelectedButton;
    @FXML private Button updateAllButton;
    @FXML private Button restoreButton;
    @FXML private Button settingsButton;
    @FXML private Button publishButton;
    @FXML private Button archivesButton;
    @FXML private Button themeButton;
    @FXML private Button manualButton;
    @FXML private TableView<AppStatus> table;
    @FXML private TableColumn<AppStatus, String> nameColumn;
    @FXML private TableColumn<AppStatus, String> folderColumn;
    @FXML private TableColumn<AppStatus, String> localVersionColumn;
    @FXML private TableColumn<AppStatus, String> remoteVersionColumn;
    @FXML private TableColumn<AppStatus, AppStatus.State> statusColumn;
    @FXML private TextArea detailsArea;
    @FXML private ProgressBar progressBar;
    @FXML private Label statusLabel;
    @FXML private HBox selfUpdateBar;
    @FXML private Label selfUpdateLabel;
    @FXML private Button selfUpdateButton;

    /** Ikony przełącznika motywu (siatka 24x24). */
    private static final String SUN_ICON = "M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10z"
            + "M11 1h2v3h-2z M11 20h2v3h-2z M1 11h3v2H1z M20 11h3v2h-3z"
            + "M4.22 5.64l1.42-1.42 2.12 2.12-1.42 1.42z M16.24 17.66l1.42-1.42 2.12 2.12-1.42 1.42z"
            + "M4.22 18.36l2.12-2.12 1.42 1.42-2.12 2.12z M16.24 6.34l2.12-2.12 1.42 1.42-2.12 2.12z";
    private static final String MOON_ICON = "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z";

    /** {@code null}, gdy AppUpdater nie działa jako spakowany .exe (np. z IDE). */
    private final SelfUpdater selfUpdater = SelfUpdater.detect().orElse(null);
    /** Nowsza wersja AppUpdatera na serwerze albo {@code null}. */
    private RemoteApp selfRemote;


    private final ObservableList<AppStatus> rows = FXCollections.observableArrayList();
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    /** Ostatnia lista z serwera; {@code null} = serwer jeszcze nie był sprawdzany. */
    private List<RemoteApp> lastRemote;
    /** Otwarte okna instrukcji - zmieniają motyw razem z oknem głównym. */
    private final List<Stage> manualWindows = new ArrayList<>();
    /** Ikony aplikacji (appupdater/icon.png); czyszczone przy każdym przeglądaniu folderu. */
    private final Map<Path, Image> icons = new HashMap<>();
    private final ObjectProperty<Optional<LocalApp>> selectedBackup = new SimpleObjectProperty<>(Optional.empty());

    private Stage stage;
    private AppConfig config;

    @FXML
    private void initialize() {
        table.setItems(rows);
        nameColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().name() + (isSelf(c.getValue()) ? "  (ten program)" : "")));
        nameColumn.setCellFactory(col -> new IconNameCell<>(this::iconOf));
        folderColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().local() == null ? "" : c.getValue().local().folder().getFileName().toString()));
        localVersionColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().local() == null || !c.getValue().local().hasVersion()
                        ? "—" : c.getValue().local().version().toString()));
        remoteVersionColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().remote() == null ? "—" : c.getValue().remote().version().toString()));
        statusColumn.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().state()));
        statusColumn.setCellFactory(col -> new StatusCell<>(AppStatus.State::label, state -> switch (state) {
            case UPDATE_AVAILABLE -> "status-update";
            case UP_TO_DATE -> "status-ok";
            case NOT_INSTALLED -> "status-new";
            case UNKNOWN_VERSION, LOCAL_NEWER -> "status-warn";
            default -> "status-muted";
        }));

        table.getSelectionModel().selectedItemProperty().addListener((obs, old, selected) -> showDetails(selected));

        checkButton.disableProperty().bind(busy);
        settingsButton.disableProperty().bind(busy);
        publishButton.disableProperty().bind(busy);
        archivesButton.disableProperty().bind(busy);
        installButton.disableProperty().bind(busy);
        installButton.setTooltip(new Tooltip("Pobierz i zainstaluj aplikacje z serwera, których nie ma jeszcze w folderze"));
        updateSelectedButton.disableProperty().bind(busy.or(Bindings.createBooleanBinding(() -> {
            AppStatus s = table.getSelectionModel().getSelectedItem();
            return s == null || !s.canInstall();
        }, table.getSelectionModel().selectedItemProperty())));
        updateAllButton.disableProperty().bind(busy.or(Bindings.createBooleanBinding(
                () -> updatableRows().isEmpty(), rows)));
        selfUpdateButton.disableProperty().bind(busy);
        manualButton.disableProperty().bind(Bindings.createBooleanBinding(() -> {
            AppStatus s = table.getSelectionModel().getSelectedItem();
            return s == null || s.local() == null || s.local().manual() == null;
        }, table.getSelectionModel().selectedItemProperty()));
        manualButton.setTooltip(new Tooltip("Instrukcja zaznaczonej aplikacji (tylko do odczytu)"));
        table.setRowFactory(tv -> {
            TableRow<AppStatus> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                // dwuklik w aplikację z instrukcją otwiera instrukcję
                if (e.getClickCount() == 2 && !row.isEmpty() && row.getItem().local() != null
                        && row.getItem().local().manual() != null) {
                    openManual(row.getItem().local());
                }
            });
            return row;
        });
        restoreButton.disableProperty().bind(busy.or(Bindings.createBooleanBinding(
                () -> selectedBackup.get().isEmpty(), selectedBackup)));
    }

    void init(Stage stage, AppConfig config) {
        this.stage = stage;
        this.config = config;
        theme().applyTo(stage.getScene());
        updateThemeButton();
    }

    /** Szybkie przełączenie motywu jasny/ciemny z paska narzędzi; wybór jest zapisywany w ustawieniach. */
    @FXML
    private void onToggleTheme() {
        config.setTheme((theme() == Theme.DARK ? Theme.LIGHT : Theme.DARK).id());
        applyTheme();
        try {
            config.save();
        } catch (IOException e) {
            showError("Nie udało się zapisać ustawień", Errors.describe(e), e);
        }
    }

    /** Motyw z ustawień: okno główne, otwarte instrukcje i przycisk przełącznika. */
    private void applyTheme() {
        Theme theme = theme();
        theme.applyTo(stage.getScene());
        manualWindows.forEach(w -> theme.applyTo(w.getScene()));
        updateThemeButton();
    }

    @FXML
    private void onManual() {
        AppStatus s = table.getSelectionModel().getSelectedItem();
        if (s != null && s.local() != null && s.local().manual() != null) {
            openManual(s.local());
        }
    }

    /** Otwiera instrukcję; jeśli jest już otwarta dla tej aplikacji, tylko ją pokazuje. */
    private void openManual(LocalApp app) {
        for (Stage w : manualWindows) {
            if (app.manual().equals(w.getUserData())) {
                w.setIconified(false);
                w.toFront();
                return;
            }
        }
        try {
            Stage window = ManualWindow.open(stage, app, theme());
            window.setUserData(app.manual());
            manualWindows.add(window);
            window.setOnHidden(e -> manualWindows.remove(window));
        } catch (IOException | RuntimeException e) {
            showError("Nie udało się otworzyć instrukcji", Errors.describe(e), e);
        }
    }

    /** Przycisk pokazuje motyw, na który przełączy: słońce w ciemnym, księżyc w jasnym. */
    private void updateThemeButton() {
        boolean dark = theme() == Theme.DARK;
        SVGPath icon = new SVGPath();
        icon.setContent(dark ? SUN_ICON : MOON_ICON);
        icon.getStyleClass().add("icon");
        String tip = dark ? "Przełącz na motyw jasny" : "Przełącz na motyw ciemny";
        themeButton.setGraphic(icon);
        themeButton.setTooltip(new Tooltip(tip));
        themeButton.setAccessibleText(tip);
    }

    private Theme theme() {
        return Theme.fromId(config.getTheme());
    }

    /** @param selectApp aplikacja do zaznaczenia po sprawdzeniu aktualizacji (otwarcie z powiadomienia agenta) albo {@code null} */
    void onStartup(String selectApp) {
        syncAgent(false);
        if (!config.isComplete() && !openSettings()) {
            statusLabel.setText("Skonfiguruj folder z aplikacjami i adres serwera (Ustawienia).");
            return;
        }
        if (selectApp != null) {
            checkUpdates(selectApp);
        } else {
            scanLocal("Gotowe. Kliknij \"Sprawdź aktualizacje\", aby porównać z serwerem.");
        }
    }

    // ------------------------------------------------------------------ akcje

    @FXML
    private void onCheck() {
        checkUpdates(null);
    }

    private void checkUpdates(String selectApp) {
        if (!config.isComplete() && !openSettings()) {
            return;
        }
        Path appsDir = config.getAppsDir();
        String serverUrl = config.getServerUrl();
        Task<CheckResult> task = new Task<>() {
            @Override
            protected CheckResult call() throws Exception {
                updateMessage("Przeglądanie folderu " + appsDir + "…");
                List<LocalApp> locals = new LocalAppScanner().scan(appsDir);
                updateMessage("Pobieranie listy wersji z " + serverUrl + "…");
                try {
                    return new CheckResult(locals, UpdateServerClient.fetchIndex(serverUrl), null);
                } catch (IOException | IllegalArgumentException e) {
                    return new CheckResult(locals, null, e);
                }
            }
        };
        runTask(task, result -> {
            if (result.remote() != null) {
                lastRemote = result.remote();
                showSelfUpdateBar();
            }
            setRows(AppStatus.compare(result.locals(), lastRemote));
            if (result.error() != null) {
                statusLabel.setText("Nie udało się połączyć z serwerem.");
                showError("Błąd połączenia z serwerem", Errors.describe(result.error()), result.error());
            } else {
                long updates = rows.stream().filter(s -> s.state() == AppStatus.State.UPDATE_AVAILABLE).count();
                statusLabel.setText(updates == 0
                        ? "Wszystkie aplikacje są aktualne."
                        : "Dostępne aktualizacje: " + updates);
            }
            if (selectApp != null) {
                select(selectApp);
            }
        });
    }

    private void select(String appName) {
        rows.stream()
                .filter(s -> s.name().equalsIgnoreCase(appName))
                .findFirst()
                .ifPresent(s -> {
                    table.getSelectionModel().select(s);
                    table.scrollTo(s);
                    table.requestFocus();
                });
    }

    @FXML
    private void onUpdateSelected() {
        AppStatus selected = table.getSelectionModel().getSelectedItem();
        if (selected == null || !selected.canInstall()) {
            return;
        }
        if (isSelf(selected)) {
            selfUpdate(selected.remote());
        } else {
            update(List.of(selected));
        }
    }

    @FXML
    private void onUpdateAll() {
        update(updatableRows());
    }

    @FXML
    private void onSelfUpdate() {
        if (selfRemote != null) {
            selfUpdate(selfRemote);
        }
    }

    @FXML
    private void onAbout() {
        String location = selfUpdater != null
                ? selfUpdater.appDir().toString()
                : "uruchomiono spoza pliku .exe (IDE / Maven)";
        String content = "Wersja: " + AppInfo.version() + "\n"
                + "Folder programu: " + location + "\n"
                + "Java: " + System.getProperty("java.version") + "\n\n"
                + "Ustawienia: " + AppConfig.configFile() + "\n"
                + "Serwer: " + config.getServerUrl() + "\n"
                + "Folder z aplikacjami: " + (config.getAppsDir() == null ? "—" : config.getAppsDir());
        Alert alert = new Alert(Alert.AlertType.INFORMATION, content, ButtonType.OK);
        alert.initOwner(stage);
        alert.setTitle("O programie");
        alert.setHeaderText(AppInfo.NAME + " " + AppInfo.version());
        alert.getDialogPane().setMinWidth(520);
        theme().applyTo(alert);
        alert.showAndWait();
    }

    @FXML
    private void onRestore() {
        AppStatus selected = table.getSelectionModel().getSelectedItem();
        Optional<LocalApp> backup = selectedBackup.get();
        if (selected == null || selected.local() == null || backup.isEmpty()) {
            return;
        }
        LocalApp current = selected.local();
        if (!confirm("Przywrócić poprzednią wersję?",
                current.name() + ": " + versionText(current) + " → " + versionText(backup.get())
                        + "\n\nObecna wersja zostanie zachowana jako kopia zapasowa.")) {
            return;
        }
        AppInstaller installer = new AppInstaller(config.getAppsDir());
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                updateMessage("Przywracanie " + current.name() + "…");
                installer.restoreBackup(current);
                return null;
            }
        };
        AppLog.info("Przywracanie " + current.name() + ": " + versionText(current) + " → " + versionText(backup.get()));
        runTask(task, v -> {
            AppLog.info("Przywrócono " + current.name() + " " + versionText(backup.get()));
            scanLocal("Przywrócono " + current.name() + " " + versionText(backup.get()) + ".");
        });
    }

    /** Pobranie i rozpakowanie aplikacji z serwera, których jeszcze nie ma w folderze z aplikacjami. */
    @FXML
    private void onInstall() {
        if (!config.isComplete() && !openSettings()) {
            return;
        }
        InstallDialog dialog = new InstallDialog(stage, config, theme());
        theme().applyTo(dialog);
        if (dialog.showAndWait().orElse(false)) {
            scanLocal("Zainstalowano nowe aplikacje.");
        }
    }

    /** Wysyłanie nowych wersji z folderu z paczkami na serwer (komputer deweloperski). */
    @FXML
    private void onPublish() {
        PublishDialog dialog = new PublishDialog(stage, config, theme());
        theme().applyTo(dialog);
        dialog.showAndWait();
    }

    /** Wysyłanie archiwów danych aplikacji (kopii baz danych itp.) na serwer. */
    @FXML
    private void onArchives() {
        ArchiveDialog dialog = new ArchiveDialog(stage, config, theme());
        theme().applyTo(dialog);
        dialog.showAndWait();
    }

    @FXML
    private void onSettings() {
        if (openSettings()) {
            lastRemote = null;
            scanLocal("Ustawienia zapisane.");
        }
    }

    // ------------------------------------------------------------------ logika

    /** Aplikacje do „Aktualizuj wszystkie” - bez samego AppUpdatera (ma osobną ścieżkę). */
    private List<AppStatus> updatableRows() {
        return rows.stream()
                .filter(s -> s.state() == AppStatus.State.UPDATE_AVAILABLE && !isSelf(s))
                .toList();
    }

    private boolean isSelf(AppStatus s) {
        return selfUpdater != null && s.local() != null && selfUpdater.isAppDir(s.local().folder());
    }

    private void showSelfUpdateBar() {
        selfRemote = lastRemote.stream()
                .filter(r -> r.name().equalsIgnoreCase(AppInfo.NAME))
                .filter(r -> r.version().isNewerThan(AppInfo.version()))
                .findFirst()
                .orElse(null);
        boolean show = selfRemote != null;
        selfUpdateBar.setVisible(show);
        selfUpdateBar.setManaged(show);
        if (!show) {
            return;
        }
        String text = "Dostępna nowa wersja AppUpdatera: " + selfRemote.version()
                + " (masz " + AppInfo.version() + ").";
        if (selfUpdater == null) {
            text += " Program uruchomiono spoza pliku .exe - zaktualizuj go ręcznie.";
        }
        selfUpdateLabel.setText(text);
        selfUpdateButton.setVisible(selfUpdater != null);
        selfUpdateButton.setManaged(selfUpdater != null);
    }

    private void selfUpdate(RemoteApp remote) {
        if (selfUpdater == null) {
            showError("Samoaktualizacja niedostępna",
                    "AppUpdater uruchomiono spoza pliku .exe (np. z IDE). Zaktualizuj go ręcznie.");
            return;
        }
        if (!confirm("Zaktualizować AppUpdatera do wersji " + remote.version() + "?",
                "Obecna wersja: " + AppInfo.version() + "\n\n"
                        + "AppUpdater zamknie się, podmieni pliki i uruchomi ponownie.\n"
                        + "Poprzednia wersja zostanie zachowana jako kopia zapasowa.")) {
            return;
        }
        AppLog.info("Samoaktualizacja AppUpdatera: " + AppInfo.version() + " → " + remote.version());
        String serverUrl = config.getServerUrl();
        Task<SelfUpdater.Prepared> task = new Task<>() {
            @Override
            protected SelfUpdater.Prepared call() throws Exception {
                Path zip = selfUpdater.downloadDir().resolve(remote.fileName());
                try (UpdateServerClient client = new UpdateServerClient(serverUrl)) {
                    updateMessage("Pobieranie " + remote.fileName() + "…");
                    client.download(remote, zip, (done, total) -> {
                        if (total > 0) {
                            updateProgress(done, total);
                            updateMessage("Pobieranie AppUpdatera " + (done * 100 / total) + "%");
                        }
                    });
                    updateProgress(-1, 1);
                    updateMessage("Rozpakowywanie…");
                    return selfUpdater.prepare(zip);
                } finally {
                    Files.deleteIfExists(zip);
                }
            }
        };
        runTask(task, prepared -> {
            try {
                selfUpdater.launch(prepared, ProcessHandle.current().pid());
            } catch (IOException e) {
                showError("Nie udało się uruchomić aktualizacji", Errors.describe(e), e);
                return;
            }
            Platform.exit();
            System.exit(0);
        });
    }

    private void update(List<AppStatus> toUpdate) {
        if (toUpdate.isEmpty()) {
            return;
        }
        StringBuilder summary = new StringBuilder();
        for (AppStatus s : toUpdate) {
            summary.append("• ").append(s.name()).append(": ")
                    .append(s.local() == null ? "nowa instalacja" : versionText(s.local()))
                    .append(" → ").append(s.remote().version()).append('\n');
        }
        summary.append("\nUpewnij się, że te aplikacje są zamknięte.");
        if (!confirm("Zaktualizować " + toUpdate.size() + " aplikacj" + (toUpdate.size() == 1 ? "ę" : "e") + "?",
                summary.toString())) {
            return;
        }

        AppInstaller installer = new AppInstaller(config.getAppsDir());
        String serverUrl = config.getServerUrl();
        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() throws Exception {
                try (UpdateServerClient client = new UpdateServerClient(serverUrl)) {
                    return updateAll(client);
                }
            }

            private List<String> updateAll(UpdateServerClient client) throws Exception {
                List<String> errors = new ArrayList<>();
                int index = 0;
                for (AppStatus s : toUpdate) {
                    index++;
                    String prefix = "[" + index + "/" + toUpdate.size() + "] " + s.name() + ": ";
                    RemoteApp remote = s.remote();
                    Path zip = installer.downloadDir().resolve(remote.fileName());
                    String change = s.name() + ": " + (s.local() == null ? "nowa instalacja" : versionText(s.local()))
                            + " → " + remote.version();
                    try {
                        AppLog.info("Aktualizacja " + change);
                        updateMessage(prefix + "pobieranie " + remote.fileName() + "…");
                        client.download(remote, zip, (done, total) -> {
                            if (total > 0) {
                                updateProgress(done, total);
                                updateMessage(prefix + "pobieranie " + (done * 100 / total) + "%");
                            } else {
                                updateProgress(-1, 1);
                            }
                        });
                        updateProgress(-1, 1);
                        updateMessage(prefix + "instalowanie " + remote.version() + "…");
                        installer.install(zip, remote, s.local());
                        AppLog.info("Zaktualizowano " + change);
                    } catch (IOException | RuntimeException e) {
                        AppLog.error("Aktualizacja " + change + " nie powiodła się: " + Errors.describe(e), e);
                        errors.add(s.name() + ": " + Errors.describe(e));
                    } finally {
                        Files.deleteIfExists(zip);
                    }
                }
                return errors;
            }
        };
        runTask(task, errors -> {
            int ok = toUpdate.size() - errors.size();
            scanLocal("Zaktualizowano: " + ok + (errors.isEmpty() ? "" : ", błędy: " + errors.size()));
            if (!errors.isEmpty()) {
                showError("Nie wszystkie aktualizacje się powiodły", String.join("\n\n", errors)
                        + "\n\nSzczegóły techniczne są w pliku logów.");
            }
        });
    }

    private void scanLocal(String doneMessage) {
        if (!config.isComplete()) {
            return;
        }
        Path appsDir = config.getAppsDir();
        Task<List<LocalApp>> task = new Task<>() {
            @Override
            protected List<LocalApp> call() throws Exception {
                updateMessage("Przeglądanie folderu " + appsDir + "…");
                return new LocalAppScanner().scan(appsDir);
            }
        };
        runTask(task, locals -> {
            setRows(AppStatus.compare(locals, lastRemote));
            statusLabel.setText(doneMessage);
        });
    }

    private void setRows(List<AppStatus> statuses) {
        icons.clear(); // ikona mogła się zmienić po aktualizacji
        AppStatus selected = table.getSelectionModel().getSelectedItem();
        rows.setAll(statuses);
        if (selected != null) {
            rows.stream()
                    .filter(s -> s.name().equalsIgnoreCase(selected.name()))
                    .findFirst()
                    .ifPresent(s -> table.getSelectionModel().select(s));
        }
        showDetails(table.getSelectionModel().getSelectedItem());
    }

    /** Ikona aplikacji albo {@code null}; wczytywana w tle, pokazuje się, gdy będzie gotowa. */
    private Image iconOf(AppStatus s) {
        Path icon = s.local() == null ? null : s.local().icon();
        if (icon == null) {
            return null;
        }
        int size = IconNameCell.SIZE * 2;
        return icons.computeIfAbsent(icon, p -> new Image(p.toUri().toString(), size, size, true, true, true));
    }

    private void showDetails(AppStatus s) {
        selectedBackup.set(Optional.empty());
        if (s == null) {
            detailsArea.clear();
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append(s.name()).append(" — ").append(s.state().label()).append("\n\n");
        if (s.local() != null) {
            LocalApp l = s.local();
            sb.append("Lokalnie\n");
            sb.append("  Folder:   ").append(l.folder()).append('\n');
            sb.append("  Wersja:   ").append(versionText(l)).append("  (źródło: ").append(l.source()).append(")\n");
            if (l.exe() != null) {
                sb.append("  Plik:     ").append(l.exe().getFileName()).append('\n');
            }
            if (l.manual() != null) {
                sb.append("  Instrukcja: ").append(l.folder().relativize(l.manual()))
                        .append("  (przycisk \"Instrukcja\" albo dwuklik w wiersz)\n");
            }
            if (!l.preserve().isEmpty()) {
                sb.append("  Zachowywane przy aktualizacji: ").append(String.join(", ", l.preserve())).append('\n');
            }
            try {
                Optional<LocalApp> backup = new AppInstaller(config.getAppsDir()).backupOf(l);
                selectedBackup.set(backup);
                backup.ifPresent(b -> sb.append("  Kopia zapasowa: ").append(versionText(b)).append('\n'));
            } catch (IOException e) {
                sb.append("  Kopia zapasowa: błąd odczytu (").append(e.getMessage()).append(")\n");
            }
            sb.append('\n');
        }
        if (s.remote() != null) {
            RemoteApp r = s.remote();
            sb.append("Na serwerze\n");
            sb.append("  Wersja:   ").append(r.version()).append('\n');
            sb.append("  Plik:     ").append(r.file());
            if (r.size() > 0) {
                sb.append("  (").append(String.format("%.1f MB", r.size() / 1024.0 / 1024.0)).append(')');
            }
            sb.append('\n');
            sb.append("  SHA-256:  ").append(r.sha256()).append('\n');
            if (!r.notes().isBlank()) {
                sb.append("\nZmiany:\n").append(r.notes()).append('\n');
            }
        }
        detailsArea.setText(sb.toString());
    }

    private <T> void runTask(Task<T> task, Consumer<T> onSuccess) {
        busy.set(true);
        progressBar.setVisible(true);
        progressBar.setManaged(true);
        progressBar.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());
        Runnable finish = () -> {
            statusLabel.textProperty().unbind();
            progressBar.progressProperty().unbind();
            progressBar.setVisible(false);
            progressBar.setManaged(false);
            busy.set(false);
        };
        task.setOnSucceeded(e -> {
            finish.run();
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            finish.run();
            statusLabel.setText("Błąd.");
            showError("Wystąpił błąd", Errors.describe(task.getException()), task.getException());
        });
        Thread thread = new Thread(task, "appupdater-task");
        thread.setDaemon(true);
        thread.start();
    }

    /**
     * Uzgadnia agenta powiadomień z ustawieniami (autostart, uruchomienie) w tle.
     * Przy starcie także poprawia ścieżkę w autostarcie, która zmienia się po aktualizacji AppUpdatera.
     */
    private void syncAgent(boolean reportErrors) {
        AppConfig snapshot = config;
        Thread thread = new Thread(() -> {
            try {
                AgentControl.apply(snapshot);
            } catch (IOException e) {
                if (reportErrors) {
                    Platform.runLater(() -> showError("Nie udało się ustawić agenta powiadomień", Errors.describe(e), e));
                } else {
                    AppLog.error("Agent powiadomień: " + Errors.describe(e), e);
                }
            }
        }, "appupdater-agent-sync");
        thread.setDaemon(true);
        thread.start();
    }

    private boolean openSettings() {
        SettingsDialog dialog = new SettingsDialog(stage, config);
        theme().applyTo(dialog);
        boolean saved = dialog.showAndWait().orElse(false);
        if (saved) {
            applyTheme();
            try {
                config.save();
            } catch (IOException e) {
                showError("Nie udało się zapisać ustawień", Errors.describe(e), e);
            }
            syncAgent(true);
        }
        return saved && config.isComplete();
    }

    private boolean confirm(String header, String content) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, content, ButtonType.OK, Buttons.CANCEL);
        alert.initOwner(stage);
        alert.setTitle("Potwierdzenie");
        alert.setHeaderText(header);
        theme().applyTo(alert);
        return alert.showAndWait().filter(b -> b == ButtonType.OK).isPresent();
    }

    private void showError(String header, String content) {
        showError(header, content, null);
    }

    private void showError(String header, String content, Throwable cause) {
        ErrorDialog.show(stage, theme(), header, content, cause);
    }

    private static String versionText(LocalApp app) {
        return app.hasVersion() ? app.version().toString() : "nieznana wersja";
    }

    /** Czytelny opis błędu dla użytkownika (zob. {@link Errors#describe}). */
    static String describe(Throwable t) {
        return Errors.describe(t);
    }

    private record CheckResult(List<LocalApp> locals, List<RemoteApp> remote, Exception error) {
    }
}
