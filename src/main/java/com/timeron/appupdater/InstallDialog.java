package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInstaller;
import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.InstallList;
import com.timeron.appupdater.core.LocalAppScanner;
import com.timeron.appupdater.core.ProgressListener;
import com.timeron.appupdater.core.RemoteApp;
import com.timeron.appupdater.core.UpdateServerClient;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Instalacja: lista aplikacji z serwera, których nie ma jeszcze w folderze z aplikacjami.
 * Domyślnie instaluje najnowszą wersję; w kolumnie "Wersja" można wybrać starszą (jeśli serwer je podaje).
 * Pokazuje postęp pobierania i rozpakowywania każdej aplikacji.
 */
final class InstallDialog extends Dialog<Boolean> {

    /** Stan wiersza. */
    enum RowState {
        READY("Do instalacji", "status-new"),
        BLOCKED("Folder już istnieje", "status-warn"),
        WAITING("Oczekuje", "status-muted"),
        DOWNLOADING("Pobieranie", "status-update"),
        EXTRACTING("Rozpakowywanie", "status-update"),
        DONE("Zainstalowano", "status-ok"),
        FAILED("Błąd", "status-warn");

        final String label;
        final String style;

        RowState(String label, String style) {
            this.label = label;
            this.style = style;
        }
    }

    /** Postęp wiersza: {@code value} 0..1, -1 = nieokreślony, {@code null} = nie pokazuj paska. */
    record Progress(Double value, String text) {
        static final Progress NONE = new Progress(null, "");
    }

    /** Wiersz tabeli. Właściwości zmieniane są tylko w wątku UI. */
    static final class Row {
        final InstallList.Candidate candidate;
        final ObjectProperty<RemoteApp> chosen;
        final ObjectProperty<RowState> state;
        final ObjectProperty<Progress> progress = new SimpleObjectProperty<>(Progress.NONE);

        Row(InstallList.Candidate candidate) {
            this.candidate = candidate;
            this.chosen = new SimpleObjectProperty<>(candidate.remote().allVersions().get(0));
            this.state = new SimpleObjectProperty<>(candidate.folderExists() ? RowState.BLOCKED : RowState.READY);
        }

        String name() {
            return candidate.remote().name();
        }

        boolean installable() {
            return state.get() == RowState.READY || state.get() == RowState.FAILED;
        }
    }

    private final AppConfig config;
    private final Theme theme;
    private final ObservableList<Row> rows = FXCollections.observableArrayList(
            row -> new javafx.beans.Observable[]{row.state});
    private final TableView<Row> table = new TableView<>(rows);
    private final TextArea details = new TextArea();
    private final Label statusLabel = new Label();
    private final ProgressBar progress = new ProgressBar();
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    private int installed;

    InstallDialog(Window owner, AppConfig config, Theme theme) {
        this.config = config;
        this.theme = theme;
        initOwner(owner);
        setTitle("Instalacja");
        setHeaderText("Instalacja aplikacji z serwera do folderu " + config.getAppsDir());
        setResizable(true);

        createColumns();
        table.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        table.setPlaceholder(new Label("Pobieranie listy aplikacji…"));
        table.setPrefHeight(220);
        VBox.setVgrow(table, Priority.ALWAYS);
        table.getSelectionModel().selectedItemProperty().addListener((obs, old, row) -> showDetails(row));

        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(5);
        details.getStyleClass().add("details");
        details.setPromptText("Zaznacz aplikację, aby zobaczyć szczegóły wybranej wersji.");

        Button refresh = new Button("Odśwież");
        refresh.setOnAction(e -> refresh());
        Button install = new Button();
        install.setDefaultButton(true);
        install.setOnAction(e -> install());
        ObservableList<Row> selected = table.getSelectionModel().getSelectedItems();
        install.textProperty().bind(Bindings.createStringBinding(() -> {
            long count = selected.stream().filter(Row::installable).count();
            return count == 0 ? "Zainstaluj zaznaczone" : "Zainstaluj zaznaczone (" + count + ")";
        }, selected, rows));
        install.disableProperty().bind(busy.or(Bindings.createBooleanBinding(
                () -> selected.stream().noneMatch(Row::installable), selected, rows)));
        refresh.disableProperty().bind(busy);

        progress.setPrefWidth(220);
        progress.setVisible(false);
        progress.setManaged(false);
        statusLabel.setWrapText(true);
        statusLabel.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(statusLabel, Priority.ALWAYS);
        HBox actions = new HBox(8, install, refresh, progress, statusLabel);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label("Domyślnie instalowana jest najnowsza wersja - starszą wybierzesz w kolumnie \"Wersja\". "
                + "Zaznacz kilka aplikacji z Ctrl lub Shift.");
        hint.setWrapText(true);
        hint.getStyleClass().add("hint");

        VBox content = new VBox(12, hint, table, actions, details);
        content.setPadding(new Insets(16));
        content.setPrefWidth(960);
        getDialogPane().setContent(content);

        ButtonType close = new ButtonType("Zamknij", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(close);
        getDialogPane().lookupButton(close).disableProperty().bind(busy);
        setOnCloseRequest(e -> {
            if (busy.get()) {
                e.consume(); // nie przerywamy instalacji w połowie
            }
        });
        setResultConverter(button -> installed > 0);
        setOnShown(e -> refresh());
    }

    private void createColumns() {
        TableColumn<Row, String> name = new TableColumn<>("Aplikacja");
        name.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().name()));
        name.setPrefWidth(160);

        TableColumn<Row, RemoteApp> version = new TableColumn<>("Wersja");
        version.setCellValueFactory(c -> c.getValue().chosen);
        version.setCellFactory(col -> new VersionCell());
        version.setPrefWidth(200);

        TableColumn<Row, RemoteApp> size = new TableColumn<>("Rozmiar");
        size.setCellValueFactory(c -> c.getValue().chosen);
        size.setCellFactory(col -> new TableCell<>() {
            @Override
            protected void updateItem(RemoteApp item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null || item.size() <= 0 ? null : megabytes(item.size()));
            }
        });
        size.setPrefWidth(90);

        TableColumn<Row, RowState> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> c.getValue().state);
        status.setCellFactory(col -> new StatusCell<>(s -> s.label, s -> s.style));
        status.setPrefWidth(150);

        TableColumn<Row, Progress> bar = new TableColumn<>("Postęp");
        bar.setCellValueFactory(c -> c.getValue().progress);
        bar.setCellFactory(col -> new ProgressCell());
        bar.setPrefWidth(300);

        table.getColumns().setAll(List.of(name, version, size, status, bar));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    /** Wybór wersji: lista rozwijana z najnowszą na górze; zablokowana w trakcie i po instalacji. */
    private final class VersionCell extends TableCell<Row, RemoteApp> {
        private final ComboBox<RemoteApp> combo = new ComboBox<>();
        private Row bound;

        VersionCell() {
            combo.setMaxWidth(Double.MAX_VALUE);
            combo.setCellFactory(list -> new VersionListCell());
            combo.setButtonCell(new VersionListCell());
            combo.valueProperty().addListener((obs, old, value) -> {
                if (bound != null && value != null && value != bound.chosen.get()) {
                    bound.chosen.set(value);
                    showDetails(table.getSelectionModel().getSelectedItem());
                }
            });
        }

        @Override
        protected void updateItem(RemoteApp item, boolean empty) {
            super.updateItem(item, empty);
            Row row = empty || getTableRow() == null ? null : getTableRow().getItem();
            bound = null;
            if (row == null) {
                combo.disableProperty().unbind();
                setGraphic(null);
                return;
            }
            combo.getItems().setAll(row.candidate.remote().allVersions());
            combo.setValue(row.chosen.get());
            combo.disableProperty().bind(busy.or(Bindings.createBooleanBinding(
                    () -> !row.installable() || combo.getItems().size() < 2, row.state)));
            bound = row;
            setGraphic(combo);
        }
    }

    private final class VersionListCell extends ListCell<RemoteApp> {
        @Override
        protected void updateItem(RemoteApp item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : versionLabel(item));
        }
    }

    /** "1.0.9 (najnowsza)" dla najnowszej wersji danej aplikacji. */
    private String versionLabel(RemoteApp version) {
        boolean newest = rows.stream()
                .map(r -> r.candidate.remote())
                .filter(r -> r.name().equals(version.name()))
                .anyMatch(r -> r.version().compareTo(version.version()) == 0);
        return version.version() + (newest ? "  (najnowsza)" : "");
    }

    private static final class ProgressCell extends TableCell<Row, Progress> {
        private final ProgressBar bar = new ProgressBar();
        private final Label text = new Label();
        private final HBox box = new HBox(8, bar, text);

        ProgressCell() {
            bar.setPrefWidth(110);
            bar.setMinWidth(80);
            box.setAlignment(Pos.CENTER_LEFT);
            text.setMinWidth(0);
        }

        @Override
        protected void updateItem(Progress item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            if (empty || item == null || (item.value() == null && item.text().isEmpty())) {
                setGraphic(null);
                setTooltip(null);
                return;
            }
            bar.setVisible(item.value() != null);
            bar.setManaged(item.value() != null);
            if (item.value() != null) {
                bar.setProgress(item.value());
            }
            text.setText(item.text());
            setTooltip(new javafx.scene.control.Tooltip(item.text()));
            setGraphic(box);
        }
    }

    // ------------------------------------------------------------------ lista

    private void refresh() {
        Path appsDir = config.getAppsDir();
        String serverUrl = config.getServerUrl();
        Task<List<InstallList.Candidate>> task = new Task<>() {
            @Override
            protected List<InstallList.Candidate> call() throws Exception {
                updateProgress(-1, 1);
                updateMessage("Przeglądanie folderu " + appsDir + "…");
                var locals = new LocalAppScanner().scan(appsDir);
                updateMessage("Pobieranie listy aplikacji z " + serverUrl + "…");
                return InstallList.find(appsDir, locals, UpdateServerClient.fetchIndex(serverUrl));
            }
        };
        runTask(task, candidates -> {
            rows.setAll(candidates.stream().map(Row::new).toList());
            table.setPlaceholder(new Label("Wszystkie aplikacje z serwera są już w folderze " + appsDir + "."));
            long blocked = rows.stream().filter(r -> r.state.get() == RowState.BLOCKED).count();
            statusLabel.setText(rows.isEmpty() ? "Nie ma nic do zainstalowania."
                    : "Do instalacji: " + (rows.size() - blocked)
                    + (blocked > 0 ? ". Folder o nazwie aplikacji już istnieje (zmień jego nazwę lub usuń go, "
                    + "aby zainstalować): " + blocked : ""));
            rows.stream().filter(Row::installable).findFirst().ifPresent(r -> table.getSelectionModel().select(r));
        }, () -> table.setPlaceholder(new Label("Nie udało się pobrać listy z serwera. Kliknij \"Odśwież\".")));
    }

    private void showDetails(Row row) {
        if (row == null) {
            details.clear();
            return;
        }
        RemoteApp r = row.chosen.get();
        StringBuilder sb = new StringBuilder();
        Progress progress = row.progress.get();
        if (row.state.get() == RowState.FAILED && progress != null && progress.text() != null
                && !progress.text().isBlank()) {
            sb.append("Instalacja nie powiodła się:\n").append(progress.text())
                    .append("\n(szczegóły: przycisk \"Pokaż log\" w oknie błędu albo ").append(AppLog.file())
                    .append(")\n\n");
        }
        sb.append(r.name()).append(' ').append(versionLabel(r).trim()).append('\n');
        sb.append("  Plik:     ").append(r.file());
        if (r.size() > 0) {
            sb.append("  (").append(megabytes(r.size())).append(')');
        }
        sb.append('\n');
        sb.append("  SHA-256:  ").append(r.sha256()).append('\n');
        sb.append("  Folder:   ").append(row.candidate.target()).append('\n');
        int versions = row.candidate.remote().allVersions().size();
        sb.append("  Wersje na serwerze: ").append(versions)
                .append(versions == 1 ? " (dostępna tylko najnowsza)" : "").append('\n');
        if (!r.notes().isBlank()) {
            sb.append("\nZmiany:\n").append(r.notes()).append('\n');
        }
        details.setText(sb.toString());
    }

    // ------------------------------------------------------------------ instalacja

    private void install() {
        List<Row> toInstall = table.getSelectionModel().getSelectedItems().stream().filter(Row::installable).toList();
        if (toInstall.isEmpty()) {
            return;
        }
        StringBuilder summary = new StringBuilder();
        for (Row row : toInstall) {
            summary.append("• ").append(row.name()).append(' ').append(row.chosen.get().version())
                    .append("  →  ").append(row.candidate.target()).append('\n');
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, summary.toString(), ButtonType.OK, Buttons.CANCEL);
        confirm.initOwner(getDialogPane().getScene().getWindow());
        confirm.setTitle("Potwierdzenie");
        confirm.setHeaderText("Zainstalować " + toInstall.size() + " aplikacj" + (toInstall.size() == 1 ? "ę" : "e") + "?");
        theme.applyTo(confirm);
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) {
            return;
        }

        List<RemoteApp> versions = toInstall.stream().map(r -> r.chosen.get()).toList();
        toInstall.forEach(r -> {
            r.state.set(RowState.WAITING);
            r.progress.set(Progress.NONE);
        });
        AppInstaller installer = new AppInstaller(config.getAppsDir());
        String serverUrl = config.getServerUrl();
        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() throws Exception {
                List<String> errors = new ArrayList<>();
                try (UpdateServerClient client = new UpdateServerClient(serverUrl)) {
                    for (int i = 0; i < toInstall.size(); i++) {
                        Row row = toInstall.get(i);
                        RemoteApp remote = versions.get(i);
                        String prefix = "[" + (i + 1) + "/" + toInstall.size() + "] " + row.name() + " " + remote.version();
                        int index = i;
                        // postęp całości: pobieranie to 70% pracy przy jednej aplikacji, rozpakowywanie 30%
                        Consumer<Double> overall = fraction -> updateProgress(index + fraction, toInstall.size());
                        Path zip = installer.downloadDir().resolve(remote.fileName());
                        String what = row.name() + " " + remote.version();
                        try {
                            AppLog.info("Instalacja " + what + " do " + row.candidate.target());
                            setState(row, RowState.DOWNLOADING, new Progress(-1.0, "łączenie…"));
                            updateMessage(prefix + ": pobieranie…");
                            client.download(remote, zip, reporter(row, fraction -> overall.accept(fraction * 0.7)));
                            setState(row, RowState.EXTRACTING, new Progress(0.0, "0%"));
                            updateMessage(prefix + ": rozpakowywanie…");
                            Path folder = installer.install(zip, remote, null,
                                    reporter(row, fraction -> overall.accept(0.7 + fraction * 0.3)));
                            AppLog.info("Zainstalowano " + what + " w " + folder);
                            setState(row, RowState.DONE, new Progress(null, "folder " + folder.getFileName()));
                            Platform.runLater(() -> installed++);
                        } catch (IOException | RuntimeException e) {
                            String message = Errors.describe(e);
                            AppLog.error("Instalacja " + what + " nie powiodła się: " + message, e);
                            setState(row, RowState.FAILED, new Progress(null, message));
                            errors.add(what + ": " + message);
                        } finally {
                            Files.deleteIfExists(zip);
                        }
                    }
                }
                updateProgress(1, 1);
                return errors;
            }
        };
        runTask(task, errors -> {
            int ok = toInstall.size() - errors.size();
            statusLabel.setText("Zainstalowano: " + ok + (errors.isEmpty() ? "" : ", błędy: " + errors.size()));
            showDetails(table.getSelectionModel().getSelectedItem());
            if (!errors.isEmpty()) {
                showError("Nie wszystkie aplikacje zostały zainstalowane", String.join("\n\n", errors)
                        + "\n\nSzczegóły techniczne są w pliku logów.");
            }
        }, () -> toInstall.stream().filter(r -> r.state.get() != RowState.DONE && r.state.get() != RowState.FAILED)
                .forEach(r -> setState(r, RowState.FAILED, Progress.NONE)));
    }

    /**
     * Postęp z wątku roboczego do wiersza. Wiersz odświeżany jest tylko, gdy zmieni się pełny procent,
     * żeby nie zasypać wątku UI przy każdym kawałku danych.
     */
    private static ProgressListener reporter(Row row, Consumer<Double> overall) {
        int[] lastPercent = {-1};
        return (done, total) -> {
            if (total <= 0) {
                setState(row, null, new Progress(-1.0, megabytes(done)));
                return;
            }
            int percent = (int) (done * 100 / total);
            if (percent == lastPercent[0]) {
                return;
            }
            lastPercent[0] = percent;
            double fraction = (double) done / total;
            overall.accept(fraction);
            setState(row, null, new Progress(fraction, percent + "%  ·  " + megabytes(done, total)));
        };
    }

    /** Zmienia stan i postęp wiersza w wątku UI; {@code state == null} zostawia stan bez zmian. */
    private static void setState(Row row, RowState state, Progress progress) {
        Runnable update = () -> {
            if (state != null) {
                row.state.set(state);
            }
            row.progress.set(progress);
        };
        if (Platform.isFxApplicationThread()) {
            update.run();
        } else {
            Platform.runLater(update);
        }
    }

    /** "2,8 / 6,0 MB" */
    private static String megabytes(long done, long total) {
        return String.format("%.1f / %.1f MB", done / 1024.0 / 1024.0, total / 1024.0 / 1024.0);
    }

    private static String megabytes(long bytes) {
        return String.format("%.1f MB", bytes / 1024.0 / 1024.0);
    }

    // ------------------------------------------------------------------ pomocnicze

    private <T> void runTask(Task<T> task, Consumer<T> onSuccess, Runnable onFailure) {
        busy.set(true);
        progress.setVisible(true);
        progress.setManaged(true);
        progress.progressProperty().bind(task.progressProperty());
        statusLabel.textProperty().bind(task.messageProperty());
        Runnable finish = () -> {
            statusLabel.textProperty().unbind();
            progress.progressProperty().unbind();
            progress.setVisible(false);
            progress.setManaged(false);
            busy.set(false);
        };
        task.setOnSucceeded(e -> {
            finish.run();
            onSuccess.accept(task.getValue());
        });
        task.setOnFailed(e -> {
            finish.run();
            onFailure.run();
            statusLabel.setText("Błąd.");
            showError("Wystąpił błąd", Errors.describe(task.getException()), task.getException());
        });
        Thread thread = new Thread(task, "appupdater-install");
        thread.setDaemon(true);
        thread.start();
    }

    private void showError(String header, String content) {
        showError(header, content, null);
    }

    private void showError(String header, String content, Throwable cause) {
        ErrorDialog.show(getDialogPane().getScene().getWindow(), theme, header, content, cause);
    }
}
