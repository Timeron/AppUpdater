package com.timeron.appupdater;

import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.PackageIcon;
import com.timeron.appupdater.core.PublishKey;
import com.timeron.appupdater.core.PublishPlan;
import com.timeron.appupdater.core.PublishScanner;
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
import javafx.scene.control.Tooltip;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.Clipboard;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

import java.io.ByteArrayInputStream;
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
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Publikowanie (na komputerze, na którym powstają aplikacje): porównuje paczki {@code Nazwa-1.2.3.zip}
 * z podanego folderu z plikami na serwerze i wysyła przez SFTP te, których tam jeszcze nie ma.
 */
final class PublishDialog extends Dialog<Void> {


    private final AppConfig config;
    private final Theme theme;

    private final TextField dirField = new TextField();
    private final TextField hostField = new TextField();
    private final TextField userField = new TextField();
    private final Label keyLabel = new Label();
    private final Button generateKeyButton = new Button("Wygeneruj klucz");
    private final Button copyCommandButton = new Button("Kopiuj polecenie dla Pi");
    private final ObservableList<PublishPlan.Item> items = FXCollections.observableArrayList();
    private final TableView<PublishPlan.Item> table = new TableView<>(items);
    private final TextArea log = new TextArea();
    private final Label statusLabel = new Label();
    private final ProgressBar progress = new ProgressBar();
    private final BooleanProperty busy = new SimpleBooleanProperty(false);
    /** Zaznaczenie "Wyślij" dla paczek, których nie ma na serwerze; klucz: ścieżka zipa. */
    private final Map<Path, BooleanProperty> chosen = new HashMap<>();
    private final IntegerProperty chosenCount = new SimpleIntegerProperty(0);
    private final IntegerProperty olderCount = new SimpleIntegerProperty(0);
    /** Ikony aplikacji z paczek; klucz: ścieżka, rozmiar i data zmiany zipa. */
    private final Map<String, Optional<Image>> icons = new ConcurrentHashMap<>();

    PublishDialog(Window owner, AppConfig config, Theme theme) {
        this.config = config;
        this.theme = theme;
        initOwner(owner);
        setTitle("Publikowanie");
        setHeaderText("Wysyłanie nowych wersji aplikacji na serwer");
        setResizable(true);

        dirField.setText(config.getPublishDir() == null ? "" : config.getPublishDir().toString());
        dirField.setPromptText("folder z gotowymi paczkami Nazwa-1.2.3.zip");
        hostField.setText(config.getPublishHost());
        hostField.setPromptText(AppConfig.DEFAULT_PUBLISH_HOST);
        userField.setText(config.getPublishUser());
        userField.setPromptText(AppConfig.DEFAULT_PUBLISH_USER);
        userField.setPrefColumnCount(14);

        Button browse = new Button("Wybierz…");
        browse.setOnAction(e -> chooseFolder());
        generateKeyButton.setOnAction(e -> generateKey());
        copyCommandButton.setOnAction(e -> showKeyPopup(false));
        Button check = new Button("Sprawdź");
        check.setOnAction(e -> check(null));
        check.setDefaultButton(true);
        Button upload = new Button("Wyślij zaznaczone");
        Button selectOlder = new Button("Zaznacz starsze");
        selectOlder.setTooltip(new Tooltip("Zaznacza też starsze wersje, których nie ma jeszcze na serwerze "
                + "(będzie je można zainstalować w oknie \"Instalacja\")"));
        selectOlder.setOnAction(e -> selectOlder());
        upload.setOnAction(e -> upload());

        GridPane form = new GridPane();
        form.setHgap(8);
        form.setVgap(10);
        ColumnConstraints grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        form.getColumnConstraints().addAll(new ColumnConstraints(), grow, new ColumnConstraints());
        form.addRow(0, new Label("Folder z paczkami:"), dirField, browse);
        HBox server = new HBox(8, hostField, new Label("użytkownik:"), userField);
        server.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        HBox.setHgrow(hostField, Priority.ALWAYS);
        form.add(new Label("Serwer SFTP:"), 0, 1);
        form.add(server, 1, 1, 2, 1);
        HBox key = new HBox(8, keyLabel, generateKeyButton, copyCommandButton);
        key.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        form.add(new Label("Klucz SSH:"), 0, 2);
        form.add(key, 1, 2, 2, 1);

        createColumns();
        table.setPlaceholder(new Label("Kliknij \"Sprawdź\", aby porównać folder z serwerem."));
        table.setPrefHeight(260);
        VBox.setVgrow(table, Priority.ALWAYS);

        log.setEditable(false);
        log.setPrefRowCount(6);
        log.getStyleClass().add("details");

        progress.setMaxWidth(Double.MAX_VALUE);
        progress.setVisible(false);
        progress.setManaged(false);

        HBox actions = new HBox(8, check, upload, selectOlder, statusLabel);
        actions.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        VBox content = new VBox(12, form, actions, progress, table, log);
        content.setPadding(new Insets(16));
        content.setPrefWidth(880);
        getDialogPane().setContent(content);

        ButtonType close = new ButtonType("Zamknij", ButtonBar.ButtonData.CANCEL_CLOSE);
        getDialogPane().getButtonTypes().add(close);
        getDialogPane().lookupButton(close).disableProperty().bind(busy);

        check.disableProperty().bind(busy);
        browse.disableProperty().bind(busy);
        generateKeyButton.disableProperty().bind(busy);
        upload.disableProperty().bind(busy.or(chosenCount.isEqualTo(0)));
        upload.textProperty().bind(Bindings.createStringBinding(() -> chosenCount.get() == 0
                ? "Wyślij zaznaczone" : "Wyślij zaznaczone (" + chosenCount.get() + ")", chosenCount));
        selectOlder.disableProperty().bind(busy.or(olderCount.isEqualTo(0)));
        selectOlder.visibleProperty().bind(olderCount.greaterThan(0));
        selectOlder.managedProperty().bind(selectOlder.visibleProperty());

        updateKeyState();
        // bez tego fokus trafia na "Zamknij" i Enter zamyka okno zamiast uruchomić "Sprawdź"
        setOnShown(e -> check.requestFocus());
        setResultConverter(button -> null);
    }

    private void createColumns() {
        TableColumn<PublishPlan.Item, PublishPlan.Item> send = new TableColumn<>("Wyślij");
        send.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue()));
        send.setCellFactory(col -> new SendCell());
        send.setPrefWidth(60);
        send.setMinWidth(60);
        send.setMaxWidth(60);
        send.setSortable(false);
        TableColumn<PublishPlan.Item, String> name = new TableColumn<>("Aplikacja");
        name.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().pkg().name()));
        name.setPrefWidth(170);
        name.setCellFactory(col -> new IconNameCell<>(
                item -> icons.getOrDefault(iconKey(item.pkg()), Optional.empty()).orElse(null)));
        TableColumn<PublishPlan.Item, String> version = new TableColumn<>("Wersja");
        version.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().pkg().version().toString()));
        version.setPrefWidth(90);
        TableColumn<PublishPlan.Item, String> server = new TableColumn<>("Na serwerze");
        server.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue().serverNewest() == null ? "—" : c.getValue().serverNewest().toString()));
        server.setPrefWidth(100);
        TableColumn<PublishPlan.Item, PublishPlan.State> status = new TableColumn<>("Status");
        status.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(c.getValue().state()));
        status.setPrefWidth(230);
        status.setCellFactory(col -> new StatusCell<>(PublishPlan.State::label, state -> state.upload() ? "status-update"
                : state == PublishPlan.State.ON_SERVER ? "status-ok" : "status-muted"));
        TableColumn<PublishPlan.Item, String> file = new TableColumn<>("Plik");
        file.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(relative(c.getValue().pkg().zip())
                + (c.getValue().pkg().notes() != null ? "  (+ opis zmian)" : "")));
        file.setPrefWidth(260);
        table.getColumns().setAll(List.of(send, name, version, server, status, file));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
    }

    private String relative(Path path) {
        Path dir = config.getPublishDir();
        return dir != null && path.startsWith(dir) ? dir.relativize(path).toString() : path.toString();
    }

    // ------------------------------------------------------------------ klucz SSH

    private void updateKeyState() {
        boolean exists = PublishKey.exists();
        keyLabel.setText(exists ? "wygenerowany na tym komputerze (" + PublishKey.privateKey().getFileName() + ")"
                : "brak na tym komputerze - wygeneruj klucz");
        generateKeyButton.setVisible(!exists);
        generateKeyButton.setManaged(!exists);
        copyCommandButton.setDisable(!exists);
    }

    private void generateKey() {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                updateMessage("Generowanie klucza…");
                PublishKey.generate();
                return null;
            }
        };
        runTask(task, v -> {
            updateKeyState();
            statusLabel.setText("Klucz wygenerowany.");
            showKeyPopup(true);
        });
    }

    private static final DateTimeFormatter KEY_DATE = DateTimeFormatter.ofPattern("d.MM.yyyy HH:mm");

    /**
     * Okno "Klucz SSH": czy klucz jest już na tym komputerze, czy Raspberry Pi go zna (próbne logowanie
     * w tle) i - jeśli trzeba - polecenie dla Pi (kopiowane do schowka).
     *
     * @param justGenerated klucz został właśnie wygenerowany
     */
    private void showKeyPopup(boolean justGenerated) {
        String publicKey;
        String command;
        String fingerprint;
        try {
            publicKey = PublishKey.readPublicKey();
            command = PublishKey.piCommand(publicKey);
            fingerprint = PublishKey.fingerprint(publicKey);
        } catch (IOException | IllegalArgumentException e) {
            showError("Nie udało się odczytać klucza publicznego", Errors.describe(e), e);
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(command);
        Clipboard.getSystemClipboard().setContent(content);
        log("Polecenie dla Raspberry Pi skopiowane do schowka:\n" + command);

        String created = PublishKey.created()
                .map(t -> KEY_DATE.format(t.toInstant().atZone(ZoneId.systemDefault())))
                .orElse("?");
        Label localState = new Label(justGenerated
                ? "Klucz został właśnie wygenerowany (" + created + ")."
                : "Klucz jest już wygenerowany (" + created + ") - nie trzeba tworzyć nowego.");
        localState.setWrapText(true);
        localState.getStyleClass().add("message-ok");
        Label localDetails = new Label(PublishKey.privateKey() + "\nOdcisk: " + fingerprint);
        localDetails.getStyleClass().add("hint");
        localDetails.setWrapText(true);

        Label piState = new Label("Sprawdzanie, czy Raspberry Pi zna ten klucz…");
        piState.setWrapText(true);
        piState.getStyleClass().add("hint");

        GridPane state = new GridPane();
        state.setHgap(10);
        state.setVgap(6);
        Label onComputer = new Label("Ten komputer:");
        Label onPi = new Label("Raspberry Pi:");
        onComputer.setMinWidth(Label.USE_PREF_SIZE);
        onPi.setMinWidth(Label.USE_PREF_SIZE);
        state.add(onComputer, 0, 0);
        state.add(new VBox(2, localState, localDetails), 1, 0);
        state.add(onPi, 0, 1);
        state.add(piState, 1, 1);
        ColumnConstraints grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        state.getColumnConstraints().addAll(new ColumnConstraints(), grow);

        TextArea text = new TextArea(command);
        text.setEditable(false);
        text.setWrapText(true);
        text.setPrefRowCount(5);
        text.getStyleClass().add("details");
        Label steps = new Label("""
                Polecenie jest w schowku. Jeśli Raspberry Pi nie zna klucza (jednorazowo na tym komputerze):
                  1. Zaloguj się na konto administratora, np.:  ssh timeron@timeron-pi.local
                  2. Wklej polecenie (prawy przycisk myszy w terminalu) i zatwierdź Enterem.
                  3. Wróć tutaj i kliknij "Sprawdź".
                Klucz publiczny nie jest tajny; klucz prywatny zostaje na tym komputerze.""");
        VBox instructions = new VBox(10, steps, text);

        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.initOwner(getDialogPane().getScene().getWindow());
        alert.setTitle("Klucz SSH");
        alert.setHeaderText("Klucz SSH do publikowania");
        VBox box = new VBox(14, state, instructions);
        box.setPrefWidth(660);
        alert.getDialogPane().setContent(box);
        theme.applyTo(alert);

        // do próby logowania wystarczy adres i użytkownik - folder z paczkami nie jest potrzebny
        SftpPublisher publisher;
        try {
            publisher = new SftpPublisher(hostField.getText(), userField.getText(), PublishKey.privateKey());
        } catch (IllegalArgumentException e) {
            publisher = null;
            piState.setText("Nie sprawdzono: " + e.getMessage());
        }
        if (publisher != null) {
            SftpPublisher checked = publisher;
            Thread thread = new Thread(() -> {
                SftpPublisher.AccessResult result = checked.checkAccess();
                Platform.runLater(() -> showPiAccess(result, piState, instructions, alert));
            }, "appupdater-key-check");
            thread.setDaemon(true);
            thread.start();
        }
        alert.showAndWait();
    }

    private void showPiAccess(SftpPublisher.AccessResult result, Label piState, VBox instructions, Alert alert) {
        piState.getStyleClass().removeAll("hint", "message-ok", "message-error");
        switch (result.access()) {
            case ACCEPTED -> {
                piState.setText("Zna ten klucz - nic nie trzeba robić, możesz publikować.");
                piState.getStyleClass().add("message-ok");
                instructions.setVisible(false);
                instructions.setManaged(false);
            }
            case REJECTED -> {
                piState.setText("Nie zna jeszcze tego klucza - trzeba go dodać na Pi poleceniem poniżej.");
                piState.getStyleClass().add("message-error");
            }
            case UNKNOWN -> {
                piState.setText("Nie udało się sprawdzić: " + result.detail());
                piState.getStyleClass().add("message-error");
            }
        }
        if (alert.isShowing()) {
            alert.getDialogPane().getScene().getWindow().sizeToScene();
        }
    }

    // ------------------------------------------------------------------ sprawdzanie i wysyłanie

    /** Zapisuje pola formularza w ustawieniach; {@code null}, gdy są poprawne, w przeciwnym razie opis błędu. */
    private String saveForm() {
        String dir = dirField.getText().trim();
        if (dir.isEmpty()) {
            return "Wskaż folder z paczkami.";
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
        if (hostField.getText().isBlank() || userField.getText().isBlank()) {
            return "Podaj adres serwera SFTP i użytkownika.";
        }
        config.setPublishDir(path);
        config.setPublishHost(hostField.getText().trim());
        config.setPublishUser(userField.getText().trim());
        try {
            config.save();
        } catch (IOException e) {
            log("Nie udało się zapisać ustawień: " + Errors.describe(e));
            AppLog.error("Publikowanie: nie udało się zapisać ustawień", e);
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
            showError("Popraw ustawienia publikowania", error);
            return;
        }
        if (!PublishKey.exists()) {
            showError("Brak klucza SSH", "Najpierw wygeneruj klucz i dodaj go na Raspberry Pi.");
            return;
        }
        Path dir = config.getPublishDir();
        SftpPublisher publisher = publisher();
        Task<CheckResult> task = new Task<>() {
            @Override
            protected CheckResult call() throws Exception {
                updateMessage("Przeglądanie folderu…");
                PublishScanner.Result local = new PublishScanner().scan(dir);
                updateMessage("Odczyt ikon aplikacji…");
                loadIcons(local.packages());
                updateMessage("Pobieranie listy plików z serwera…");
                List<PublishPlan.RemoteFile> remote = PublishPlan.parseListing(publisher.listZips());
                return new CheckResult(PublishPlan.plan(local.packages(), remote), local.warnings());
            }
        };
        runTask(task, result -> {
            setItems(result.items());
            result.warnings().forEach(this::log);
            long toUpload = result.items().stream().filter(i -> i.state().upload()).count();
            long older = olderCount.get();
            String olderText = older == 0 ? "" : " Starszych wersji spoza serwera: " + older + " (można je zaznaczyć).";
            statusLabel.setText(doneMessage != null ? doneMessage
                    : result.items().isEmpty() ? "W folderze nie ma paczek Nazwa-1.2.3.zip."
                    : toUpload == 0 && older == 0 ? "Wszystko jest już na serwerze."
                    : "Nowych do wysłania: " + toUpload + "." + olderText);
        });
    }

    /** Ustawia wiersze tabeli; nowe wersje są zaznaczone do wysłania, starsze - nie. */
    private void setItems(List<PublishPlan.Item> list) {
        chosen.clear();
        for (PublishPlan.Item item : list) {
            if (item.state().uploadable()) {
                BooleanProperty selected = new SimpleBooleanProperty(item.state().upload());
                selected.addListener((obs, was, now) -> updateChosenCount());
                chosen.put(item.pkg().zip(), selected);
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
        items.stream().filter(i -> i.state().older())
                .forEach(i -> chosen.get(i.pkg().zip()).set(true));
    }

    private List<PublishPlan.Item> chosenItems() {
        return items.stream().filter(i -> {
            BooleanProperty selected = chosen.get(i.pkg().zip());
            return selected != null && selected.get();
        }).toList();
    }

    /** Pole "Wyślij": tylko dla paczek, których nie ma na serwerze. */
    private final class SendCell extends TableCell<PublishPlan.Item, PublishPlan.Item> {
        private final CheckBox box = new CheckBox();
        private BooleanProperty bound;

        SendCell() {
            setAlignment(javafx.geometry.Pos.CENTER);
            box.disableProperty().bind(busy);
        }

        @Override
        protected void updateItem(PublishPlan.Item item, boolean empty) {
            super.updateItem(item, empty);
            if (bound != null) {
                box.selectedProperty().unbindBidirectional(bound);
                bound = null;
            }
            BooleanProperty selected = empty || item == null ? null : chosen.get(item.pkg().zip());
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
        List<PublishPlan.Item> toUpload = chosenItems();
        if (toUpload.isEmpty()) {
            return;
        }
        StringBuilder summary = new StringBuilder();
        for (PublishPlan.Item item : toUpload) {
            summary.append("• ").append(item.pkg().name()).append(' ').append(item.pkg().version())
                    .append("  →  ").append(SftpPublisher.REMOTE_ROOT).append('/')
                    .append(PublishPlan.remoteName(item, false)).append('\n');
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION, summary.toString(), ButtonType.OK, Buttons.CANCEL);
        confirm.initOwner(getDialogPane().getScene().getWindow());
        confirm.setTitle("Potwierdzenie");
        confirm.setHeaderText("Wysłać na serwer " + toUpload.size() + " paczk" + (toUpload.size() == 1 ? "ę" : "i") + "?");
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
                for (PublishPlan.Item item : toUpload) {
                    index++;
                    String label = item.pkg().name() + " " + item.pkg().version();
                    updateMessage("[" + index + "/" + toUpload.size() + "] Wysyłanie " + label + "…");
                    updateProgress(index - 1, toUpload.size());
                    try {
                        publisher.upload(item);
                        AppLog.info("Opublikowano " + label + " → " + SftpPublisher.REMOTE_ROOT + "/"
                                + PublishPlan.remoteName(item, false));
                        String line = "Wysłano " + label + " → " + SftpPublisher.REMOTE_ROOT + "/"
                                + PublishPlan.remoteName(item, false);
                        javafx.application.Platform.runLater(() -> log(line));
                    } catch (IOException | RuntimeException e) {
                        AppLog.error("Publikowanie " + label + " nie powiodło się: " + Errors.describe(e), e);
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
                showError("Nie wszystkie paczki zostały wysłane", String.join("\n\n", errors));
            }
            check("Wysłano: " + ok + (errors.isEmpty() ? "" : ", błędy: " + errors.size())
                    + ". Serwer dopisze je do index.json w ciągu 1–2 minut.");
        });
    }

    // ------------------------------------------------------------------ ikony

    private static String iconKey(PublishScanner.Package pkg) {
        File zip = pkg.zip().toFile();
        return zip.getAbsolutePath() + "|" + zip.length() + "|" + zip.lastModified();
    }

    /** Wczytuje ikony z paczek (tylko nowych lub zmienionych; icon= w appupdater.properties). Poza wątkiem UI. */
    private void loadIcons(List<PublishScanner.Package> packages) {
        for (PublishScanner.Package pkg : packages) {
            icons.computeIfAbsent(iconKey(pkg), key -> {
                try {
                    return PackageIcon.read(pkg.zip())
                            .map(bytes -> new Image(new ByteArrayInputStream(bytes), IconNameCell.SIZE * 2, IconNameCell.SIZE * 2, true, true))
                            .filter(image -> !image.isError());
                } catch (IOException | RuntimeException e) {
                    return Optional.empty(); // ikona to tylko ozdoba
                }
            });
        }
    }

    // ------------------------------------------------------------------ pomocnicze

    private void chooseFolder() {
        File selected = FolderChooser.choose(getDialogPane().getScene().getWindow(),
                "Folder z paczkami do publikacji", dirField.getText()).orElse(null);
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
            String message = Errors.describe(task.getException());
            log("BŁĄD " + message);
            showError("Wystąpił błąd", message, task.getException());
        });
        Thread thread = new Thread(task, "appupdater-publish");
        thread.setDaemon(true);
        thread.start();
    }

    private void showError(String header, String content) {
        showError(header, content, null);
    }

    private void showError(String header, String content, Throwable cause) {
        ErrorDialog.show(getDialogPane().getScene().getWindow(), theme, header, content, cause);
    }

    private record CheckResult(List<PublishPlan.Item> items, List<String> warnings) {
    }
}
