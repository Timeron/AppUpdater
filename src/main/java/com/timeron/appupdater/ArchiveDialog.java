package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Archives;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.PublishKey;
import com.timeron.appupdater.core.SftpPublisher;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Archiwa: wysyłanie zipów z danymi aplikacji (np. kopii baz danych) z wybranego folderu na serwer,
 * do {@code /archiwa/<Nazwa>/}. Działa jak okno Publikowanie (ten sam serwer, użytkownik i klucz SSH):
 * porównuje folder z serwerem i domyślnie zaznacza najnowsze archiwum każdej aplikacji, jeśli go tam nie ma.
 */
final class ArchiveDialog extends Dialog<Void> {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());

    private final AppConfig config;
    private final Theme theme;

    private final TextField dirField = new TextField();
    private final ObservableList<Archives.Item> items = FXCollections.observableArrayList();
    private final TableView<Archives.Item> table = new TableView<>(items);
    private final TextArea log = new TextArea();
    private final Label statusLabel = new Label();
    private final ProgressBar progress = new ProgressBar();
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    /** Zaznaczenie "Wyślij"; klucz: ścieżka archiwum. */
    private final Map<Path, BooleanProperty> chosen = new HashMap<>();
    private final IntegerProperty chosenCount = new SimpleIntegerProperty(0);
    private final IntegerProperty olderCount = new SimpleIntegerProperty(0);

    ArchiveDialog(Window owner, AppConfig config, Theme theme) {
        this.config = config;
        this.theme = theme;
        initOwner(owner);
        setTitle("Archiwa");
        setHeaderText("Wysyłanie archiwów danych aplikacji na serwer (katalog " + Archives.REMOTE_ROOT + ")");
        setResizable(true);

        dirField.setText(config.getArchiveDir() == null ? "" : config.getArchiveDir().toString());
        dirField.setPromptText("folder z archiwami ZIP, np. FilmKraker-2026-12-17.zip");

        Button browse = new Button("Wybierz…");
        browse.setOnAction(e -> chooseFolder());
        Button check = new Button("Sprawdź");
        check.setOnAction(e -> check(null));
        check.setDefaultButton(true);
        Button upload = new Button("Wyślij zaznaczone");
        upload.setOnAction(e -> upload());
        Button selectOlder = new Button("Zaznacz starsze");
        selectOlder.setTooltip(new Tooltip("Zaznacza też starsze archiwa, których nie ma jeszcze na serwerze"));
        selectOlder.setOnAction(e -> selectOlder());
        Button piCommand = new Button("Kopiuj polecenie dla Pi");
        piCommand.setTooltip(new Tooltip("Polecenie tworzące katalog " + Archives.REMOTE_ROOT
                + " na Raspberry Pi (jednorazowo)"));
        piCommand.setOnAction(e -> showPiCommand(false));

        Label server = new Label(config.getPublishUser() + "@" + config.getPublishHost()
                + "  (adres, użytkownik i klucz SSH - jak w oknie Publikowanie)");
        server.getStyleClass().add("hint");

        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(10);
        ColumnConstraints grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().addAll(new ColumnConstraints(), grow, new ColumnConstraints());
        form.addRow(0, new Label("Folder z archiwami:"), dirField, browse);
        HBox serverRow = new HBox(8, server, piCommand);
        serverRow.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(server, Priority.ALWAYS);
        server.setMaxWidth(Double.MAX_VALUE);
        form.add(new Label("Serwer SFTP:"), 0, 1);
        form.add(serverRow, 1, 1, 2, 1);

        createColumns();
        table.setPlaceholder(new Label("Kliknij \"Sprawdź\", aby porównać folder z serwerem."));
        table.setPrefHeight(260);
        VBox.setVgrow(table, Priority.ALWAYS);

        log.setEditable(false);
        log.setPrefRowCount(5);
        log.getStyleClass().add("details");

        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setVisible(false);
        progress.setManaged(false);

        HBox actions = new HBox(8, check, upload, selectOlder, statusLabel);
        actions.setAlignment(Pos.CENTER_LEFT);

        Label rules = new Label("Nazwa aplikacji to początek nazwy pliku (do pierwszej cyfry po \"-\" lub \"_\"); "
                + "najnowsze archiwum (★) to to o najpóźniejszej dacie utworzenia.");
        rules.getStyleClass().add("hint");
        rules.setWrapText(true);

        VBox content = new VBox(12, form, actions, progress, table, rules, log);
        content.setPadding(new Insets(16));
        content.setPrefWidth(1040);
        getDialogPane().setContent(content);

        ButtonType close = new ButtonType("Zamknij", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(close);
        getDialogPane().lookupButton(close).disableProperty().bind(busy);

        check.disableProperty().bind(busy);
        browse.disableProperty().bind(busy);
        upload.disableProperty().bind(busy.or(chosenCount.isEqualTo(0)));
        upload.textProperty().bind(Bindings.createStringBinding(() -> chosenCount.get() == 0
                ? "Wyślij zaznaczone" : "Wyślij zaznaczone (" + chosenCount.get() + ")", chosenCount));
        selectOlder.disableProperty().bind(busy.or(olderCount.isEqualTo(0)));
        selectOlder.visibleProperty().bind(olderCount.greaterThan(0));
        selectOlder.managedProperty().bind(selectOlder.visibleProperty());

        setOnShown(e -> check.requestFocus());
        setResultConverter(button -> null);
    }

    private void createColumns() {
        TableColumn<Archives.Item, Archives.Item> send = new TableColumn<>("Wyślij");
        send.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        send.setCellFactory(col -> new SendCell());
        send.setPrefWidth(60);
        send.setMinWidth(60);
        send.setMaxWidth(60);
        send.setSortable(false);
        TableColumn<Archives.Item, String> name = new TableColumn<>("Aplikacja");
        name.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().archive().name()));
        name.setPrefWidth(140);
        TableColumn<Archives.Item, String> created = new TableColumn<>("Utworzono");
        created.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(DATE.format(c.getValue().archive().created())
                + (c.getValue().latest() ? "  ★" : "")));
        created.setPrefWidth(150);
        created.setMinWidth(150);
        TableColumn<Archives.Item, String> size = new TableColumn<>("Rozmiar");
        size.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(formatSize(c.getValue().archive().size())));
        size.setPrefWidth(85);
        size.setMinWidth(85);
        TableColumn<Archives.Item, String> server = new TableColumn<>("Na serwerze");
        server.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().onServer() == 0 ? "—"
                : c.getValue().onServer() + " arch."));
        server.setPrefWidth(100);
        server.setMinWidth(100);
        TableColumn<Archives.Item, Archives.State> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().state()));
        status.setPrefWidth(210);
        status.setMinWidth(210);
        status.setCellFactory(col -> new StatusCell<>(Archives.State::label, state -> switch (state) {
            case LATEST -> "status-update";
            case ON_SERVER -> "status-ok";
            case DIFFERENT -> "status-warn";
            case OLDER -> "status-muted";
        }));
        TableColumn<Archives.Item, String> file = new TableColumn<>("Plik");
        file.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(relative(c.getValue().archive().file())));
        file.setPrefWidth(240);
        table.getColumns().setAll(List.of(send, name, created, size, server, status, file));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    /** "1 archiwum", "3 archiwa", "5 archiwów". */
    static String archives(int count) {
        int tens = count % 100;
        int ones = count % 10;
        String word = count == 1 ? "archiwum"
                : ones >= 2 && ones <= 4 && (tens < 12 || tens > 14) ? "archiwa" : "archiwów";
        return count + " " + word;
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.ROOT, "%.0f kB", kb);
        }
        double mb = kb / 1024.0;
        return mb < 1024 ? String.format(Locale.ROOT, "%.1f MB", mb) : String.format(Locale.ROOT, "%.2f GB", mb / 1024);
    }

    private String relative(Path path) {
        Path dir = config.getArchiveDir();
        return dir != null && path.startsWith(dir) ? dir.relativize(path).toString() : path.toString();
    }

    // ------------------------------------------------------------------ katalog na Pi

    /** Polecenie tworzące katalog archiwów na Pi (kopiowane do schowka). */
    private void showPiCommand(boolean missing) {
        String command;
        try {
            command = Archives.piCommand(config.getPublishUser());
        } catch (IllegalArgumentException e) {
            showError("Nie można przygotować polecenia", e.getMessage());
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(command);
        Clipboard.getSystemClipboard().setContent(content);
        log("Polecenie dla Raspberry Pi skopiowane do schowka:\n" + command);

        TextArea text = new TextArea(command);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(3);
        text.getStyleClass().add("details");
        Label steps = new Label((missing ? "Na serwerze nie ma jeszcze katalogu " + Archives.REMOTE_ROOT + ".\n" : "")
                + """
                Polecenie jest w schowku. Wystarczy wykonać je raz:
                  1. Zaloguj się na konto administratora, np.:  ssh timeron@timeron-pi.local
                  2. Wklej polecenie (prawy przycisk myszy w terminalu) i zatwierdź Enterem.
                  3. Wróć tutaj i kliknij "Sprawdź".
                Katalog jest poza serwerem HTTP - archiwów nie da się pobrać przez przeglądarkę.""");
        steps.setWrapText(true);
        VBox box = new VBox(10, steps, text);
        box.setPrefWidth(620);

        Alert alert = new Alert(missing ? Alert.AlertType.WARNING : Alert.AlertType.INFORMATION);
        alert.initOwner(getDialogPane().getScene().getWindow());
        alert.setTitle("Katalog archiwa");
        alert.setHeaderText(missing ? "Brak katalogu " + Archives.REMOTE_ROOT + " na serwerze"
                : "Utworzenie katalogu " + Archives.REMOTE_ROOT + " na Raspberry Pi");
        alert.getDialogPane().setContent(box);
        theme.applyTo(alert);
        alert.showAndWait();
    }

    // ------------------------------------------------------------------ sprawdzanie i wysyłanie

    /** Zapisuje folder w ustawieniach; {@code null}, gdy jest poprawny, w przeciwnym razie opis błędu. */
    private String saveForm() {
        String dir = dirField.getText().trim();
        if (dir.isEmpty()) {
            return "Wskaż folder z archiwami.";
        }
        Path path;
        try {
            path = Paths.get(dir);
        } catch (RuntimeException e) {
            return "Niepoprawna ścieżka: " + dir;
        }
        if (!Files.isDirectory(path)) {
            return "Folder " + dir + " nie istnieje.";
        }
        if (config.getPublishHost() == null || config.getPublishHost().isBlank()
                || config.getPublishUser() == null || config.getPublishUser().isBlank()) {
            return "Ustaw adres serwera SFTP i użytkownika w oknie Publikowanie.";
        }
        config.setArchiveDir(path);
        try {
            config.save();
        } catch (IOException e) {
            log("Nie udało się zapisać ustawień: " + Errors.describe(e));
            AppLog.error("Archiwa: nie udało się zapisać ustawień", e);
        }
        return null;
    }

    private SftpPublisher publisher() {
        return new SftpPublisher(config.getPublishHost(), config.getPublishUser(), PublishKey.privateKey());
    }

    /** @param doneMessage komunikat po udanym sprawdzeniu albo {@code null} (domyślny) */
    private void check(String doneMessage) {
        String error = saveForm();
        if (error != null) {
            showError("Popraw ustawienia archiwów", error);
            return;
        }
        if (!PublishKey.exists()) {
            showError("Brak klucza SSH", "Najpierw wygeneruj klucz w oknie Publikowanie i dodaj go na Raspberry Pi.");
            return;
        }
        Path dir = config.getArchiveDir();
        SftpPublisher publisher = publisher();
        Task<CheckResult> task = new Task<>() {
            @Override
            protected CheckResult call() throws Exception {
                updateMessage("Przeglądanie folderu…");
                Archives.ScanResult local = Archives.scan(dir);
                updateMessage("Pobieranie listy archiwów z serwera…");
                List<Archives.RemoteArchive> remote = Archives.parseListing(publisher.listArchives());
                return new CheckResult(Archives.plan(local.archives(), remote), local.warnings());
            }
        };
        runTask(task, result -> {
            setItems(result.items());
            result.warnings().forEach(this::log);
            long toUpload = result.items().stream().filter(i -> i.state().upload()).count();
            long older = olderCount.get();
            String olderText = older == 0 ? "" : " Starszych spoza serwera: " + older + " (można je zaznaczyć).";
            statusLabel.setText(doneMessage != null ? doneMessage
                    : result.items().isEmpty() ? "W folderze nie ma plików ZIP."
                    : toUpload == 0 && older == 0 ? "Najnowsze archiwa są już na serwerze."
                    : "Najnowszych do wysłania: " + toUpload + "." + olderText);
        });
    }

    private void setItems(List<Archives.Item> list) {
        chosen.clear();
        for (Archives.Item item : list) {
            if (item.state().uploadable()) {
                BooleanProperty selected = new SimpleBooleanProperty(item.state().upload());
                selected.addListener((obs, was, now) -> updateChosenCount());
                chosen.put(item.archive().file(), selected);
            }
        }
        olderCount.set((int) list.stream().filter(i -> i.state().older()).count());
        items.setAll(list);
        updateChosenCount();
    }

    private void updateChosenCount() {
        chosenCount.set((int) chosen.values().stream().filter(BooleanProperty::get).count());
    }

    private void selectOlder() {
        items.stream().filter(i -> i.state().older()).forEach(i -> chosen.get(i.archive().file()).set(true));
    }

    private List<Archives.Item> chosenItems() {
        return items.stream().filter(i -> {
            BooleanProperty selected = chosen.get(i.archive().file());
            return selected != null && selected.get();
        }).toList();
    }

    /** Pole "Wyślij": tylko dla archiwów, które można wysłać. */
    private final class SendCell extends TableCell<Archives.Item, Archives.Item> {
        private final CheckBox box = new CheckBox();
        private BooleanProperty bound;

        SendCell() {
            setAlignment(Pos.CENTER);
            box.disableProperty().bind(busy);
        }

        @Override
        protected void updateItem(Archives.Item item, boolean empty) {
            super.updateItem(item, empty);
            if (bound != null) {
                box.selectedProperty().unbindBidirectional(bound);
                bound = null;
            }
            BooleanProperty selected = empty || item == null ? null : chosen.get(item.archive().file());
            if (selected == null) {
                setGraphic(null);
                return;
            }
            box.setSelected(selected.get());
            box.selectedProperty().bindBidirectional(selected);
            bound = selected;
            setGraphic(box);
        }
    }

    private void upload() {
        List<Archives.Item> toUpload = chosenItems();
        if (toUpload.isEmpty()) {
            return;
        }
        StringBuilder summary = new StringBuilder();
        long overwrite = 0;
        for (Archives.Item item : toUpload) {
            summary.append("• ").append(item.archive().fileName()).append(" (")
                    .append(formatSize(item.archive().size())).append(")  →  ")
                    .append(Archives.REMOTE_ROOT).append('/').append(item.remotePath());
            if (item.state() == Archives.State.DIFFERENT) {
                summary.append("  (nadpisze plik na serwerze)");
                overwrite++;
            }
            summary.append('\n');
        }
        Alert confirm = new Alert(overwrite > 0 ? Alert.AlertType.WARNING : Alert.AlertType.CONFIRMATION,
                summary.toString(), ButtonType.OK, Buttons.CANCEL);
        confirm.initOwner(getDialogPane().getScene().getWindow());
        confirm.setTitle("Potwierdzenie");
        confirm.setHeaderText("Wysłać na serwer " + archives(toUpload.size()) + "?");
        theme.applyTo(confirm);
        if (confirm.showAndWait().filter(b -> b == ButtonType.OK).isEmpty()) {
            return;
        }

        SftpPublisher publisher = publisher();
        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                List<String> errors = new ArrayList<>();
                int index = 0;
                for (Archives.Item item : toUpload) {
                    index++;
                    String label = item.archive().fileName();
                    String target = Archives.REMOTE_ROOT + "/" + item.remotePath();
                    updateMessage("[" + index + "/" + toUpload.size() + "] Wysyłanie " + label + "…");
                    updateProgress(index - 1, toUpload.size());
                    try {
                        publisher.uploadArchive(item);
                        AppLog.info("Wysłano archiwum " + label + " → " + target);
                        Platform.runLater(() -> log("Wysłano " + label + " → " + target));
                    } catch (IOException | RuntimeException e) {
                        AppLog.error("Wysyłanie archiwum " + label + " nie powiodło się: " + Errors.describe(e), e);
                        errors.add(label + ": " + Errors.describe(e));
                    }
                }
                updateProgress(toUpload.size(), toUpload.size());
                return errors;
            }
        };
        runTask(task, errors -> {
            int ok = toUpload.size() - errors.size();
            errors.forEach(e -> log("BŁĄD " + e));
            if (!errors.isEmpty()) {
                showError("Nie wszystkie archiwa zostały wysłane", String.join("\n\n", errors));
            }
            check("Wysłano: " + ok + (errors.isEmpty() ? "" : ", błędy: " + errors.size()) + ".");
        });
    }

    // ------------------------------------------------------------------ pomocnicze

    private void chooseFolder() {
        File selected = FolderChooser.choose(getDialogPane().getScene().getWindow(),
                "Folder z archiwami", dirField.getText()).orElse(null);
        if (selected != null) {
            dirField.setText(selected.getAbsolutePath());
            setItems(List.of());
        }
    }

    private void log(String line) {
        log.appendText((log.getText().isEmpty() ? "" : "\n") + line);
    }

    private <T> void runTask(Task<T> task, Consumer<T> onSuccess) {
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
            statusLabel.setText("Błąd.");
            if (task.getException() instanceof SftpPublisher.MissingArchiveDirException) {
                AppLog.warn("Archiwa: brak katalogu " + Archives.REMOTE_ROOT + " na serwerze");
                showPiCommand(true);
                return;
            }
            String message = Errors.describe(task.getException());
            log("BŁĄD " + message);
            showError("Wystąpił błąd", message, task.getException());
        });
        Thread thread = new Thread(task, "appupdater-archives");
        thread.setDaemon(true);
        thread.start();
    }

    private void showError(String header, String content) {
        showError(header, content, null);
    }

    private void showError(String header, String content, Throwable cause) {
        ErrorDialog.show(getDialogPane().getScene().getWindow(), theme, header, content, cause);
    }

    private record CheckResult(List<Archives.Item> items, List<String> warnings) {
    }
}
