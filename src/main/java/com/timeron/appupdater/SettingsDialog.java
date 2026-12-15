package com.timeron.appupdater;

import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.Autostart;
import com.timeron.appupdater.core.RemoteApp;
import com.timeron.appupdater.core.UpdateServerClient;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.Window;
import javafx.util.StringConverter;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/** Okno ustawień: folder z aplikacjami, adres serwera, motyw i agent powiadomień. */
final class SettingsDialog extends Dialog<Boolean> {

    private final TextField appsDirField = new TextField();
    private final TextField serverUrlField = new TextField();
    private final Label testResult = new Label();
    private final ComboBox<Theme> themeBox = new ComboBox<>();
    private final CheckBox agentBox = new CheckBox("Powiadamiaj o nowych wersjach (agent w zasobniku systemowym)");
    private final Label autostartLabel = new Label();
    private final Button autostartButton = new Button("Ustaw…");
    private final ComboBox<Integer> intervalBox = new ComboBox<>();

    /** Częstotliwość sprawdzania przez agenta, w minutach. */
    private static final List<Integer> INTERVALS =
            List.of(15, 30, 60, 3 * 60, 6 * 60, 12 * 60, 24 * 60, 3 * 24 * 60, 7 * 24 * 60);

    SettingsDialog(Window owner, AppConfig config) {
        initOwner(owner);
        setTitle("Ustawienia");
        setHeaderText("Konfiguracja AppUpdatera na tym komputerze");

        appsDirField.setText(config.getAppsDir() == null ? "" : config.getAppsDir().toString());
        appsDirField.setPromptText("np. C:\\Aplikacje");
        serverUrlField.setText(config.getServerUrl());
        serverUrlField.setPromptText(AppConfig.DEFAULT_SERVER_URL);
        testResult.setWrapText(true);
        testResult.setMaxWidth(520);

        Button browse = new Button("Wybierz…");
        browse.setOnAction(e -> chooseFolder());
        Button test = new Button("Testuj połączenie");
        test.setOnAction(e -> testConnection(test));

        themeBox.getItems().setAll(Theme.values());
        themeBox.setValue(Theme.fromId(config.getTheme()));
        // podgląd motywu od razu w tym oknie
        themeBox.valueProperty().addListener((obs, old, theme) -> theme.applyTo(this));

        agentBox.setSelected(config.isAgentEnabled());
        intervalBox.getItems().setAll(INTERVALS);
        if (!INTERVALS.contains(config.getAgentIntervalMinutes())) {
            // wartość wpisana ręcznie w config.properties
            intervalBox.getItems().add(config.getAgentIntervalMinutes());
            intervalBox.getItems().sort(Integer::compare);
        }
        intervalBox.setValue(config.getAgentIntervalMinutes());
        intervalBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Integer minutes) {
                return minutes == null ? "" : describeInterval(minutes);
            }

            @Override
            public Integer fromString(String text) {
                return null;
            }
        });
        intervalBox.disableProperty().bind(agentBox.selectedProperty().not().or(agentBox.disabledProperty()));
        if (!AgentControl.isAvailable()) {
            agentBox.setDisable(true);
            agentBox.setText(agentBox.getText() + " - tylko w wersji .exe");
        }

        autostartButton.setOnAction(e -> openAutostart());
        autostartButton.setTooltip(new Tooltip(
                "Otwiera folder Autostart Windows i folder programu - przeciągnij do Autostartu skrót do agenta"));
        if (!AgentControl.isAvailable()) {
            autostartButton.setDisable(true);
            autostartLabel.setText("tylko w wersji .exe");
        } else {
            refreshAutostart();
            // po powrocie z okna skryptu pokazujemy aktualny stan
            setOnShown(e -> getDialogPane().getScene().getWindow().focusedProperty().addListener((obs, was, focused) -> {
                if (focused) {
                    refreshAutostart();
                }
            }));
        }
        HBox autostartRow = new HBox(10, autostartLabel, autostartButton);
        autostartRow.setAlignment(Pos.CENTER_LEFT);

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        ColumnConstraints grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(new ColumnConstraints(), grow, new ColumnConstraints());
        grid.addRow(0, new Label("Folder z aplikacjami:"), appsDirField, browse);
        grid.addRow(1, new Label("Adres serwera:"), serverUrlField, test);
        grid.addRow(2, new Label("Motyw:"), themeBox);
        grid.add(new Label("Agent:"), 0, 3);
        grid.add(agentBox, 1, 3, 2, 1);
        grid.addRow(4, new Label("Sprawdzaj co:"), intervalBox);
        grid.add(new Label("Start z Windows:"), 0, 5);
        grid.add(autostartRow, 1, 5, 2, 1);
        grid.add(new Label("Plik logów:"), 0, 6);
        grid.add(logRow(), 1, 6, 2, 1);
        grid.add(testResult, 1, 7, 2, 1);
        appsDirField.setPrefColumnCount(36);

        getDialogPane().setContent(grid);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, Buttons.CANCEL);

        Node ok = getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            String error = validate();
            if (error != null) {
                showMessage(error, "message-error");
                event.consume();
            }
        });

        setResultConverter(button -> {
            if (button != ButtonType.OK) {
                return false;
            }
            config.setAppsDir(Paths.get(appsDirField.getText().trim()));
            config.setServerUrl(serverUrlField.getText().trim());
            config.setTheme(themeBox.getValue().id());
            config.setAgentEnabled(agentBox.isSelected());
            config.setAgentIntervalMinutes(intervalBox.getValue());
            return true;
        });
    }

    /** Ścieżka do pliku logów z przyciskami do otwarcia go w Notatniku i w Eksploratorze. */
    private static HBox logRow() {
        Label path = new Label(AppLog.file().toString());
        path.setTooltip(new Tooltip("Przebieg aktualizacji, instalacji i publikowania oraz szczegóły błędów"));
        Button open = new Button("Otwórz");
        open.setOnAction(e -> ErrorDialog.openLog());
        Button folder = new Button("Pokaż w folderze");
        folder.setOnAction(e -> ErrorDialog.showLogFolder());
        HBox row = new HBox(10, path, open, folder);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    /** Odczytuje stan autostartu w tle (reg query) i pokazuje go obok przycisku. */
    private void refreshAutostart() {
        Thread thread = new Thread(() -> {
            Autostart.State state = AgentControl.autostartState();
            Platform.runLater(() -> autostartLabel.setText("Agent startuje z Windows: " + state.label()));
        }, "appupdater-autostart-state");
        thread.setDaemon(true);
        thread.start();
    }

    private void openAutostart() {
        try {
            AgentControl.openAutostartFolders();
            showMessage("Przeciągnij zaznaczony AppUpdaterAgent.exe do folderu Autostart z wciśniętym Alt "
                    + "(albo prawym przyciskiem - \"Utwórz skróty tutaj\"). Aby wyłączyć, usuń ten skrót.", "message-ok");
        } catch (IOException e) {
            AppLog.error("Nie udało się otworzyć folderu Autostart", e);
            showMessage(Errors.describe(e), "message-error");
        }
    }

    /** "15 minut", "1 godzinę", "3 godziny", "1 dzień", "7 dni" - do zdania "Sprawdzaj co …". */
    static String describeInterval(int minutes) {
        if (minutes % (24 * 60) == 0) {
            int days = minutes / (24 * 60);
            return days == 1 ? "1 dzień" : days + " dni";
        }
        if (minutes % 60 == 0) {
            return plural(minutes / 60, "godzinę", "godziny", "godzin");
        }
        return plural(minutes, "minutę", "minuty", "minut");
    }

    private static String plural(int n, String one, String few, String many) {
        if (n == 1) {
            return "1 " + one;
        }
        int lastTwo = n % 100;
        int last = n % 10;
        boolean isFew = last >= 2 && last <= 4 && (lastTwo < 12 || lastTwo > 14);
        return n + " " + (isFew ? few : many);
    }

    /** @param styleClass {@code message-ok}, {@code message-error} albo {@code null} (zwykły tekst) */
    private void showMessage(String text, String styleClass) {
        testResult.getStyleClass().removeAll("message-ok", "message-error");
        if (styleClass != null) {
            testResult.getStyleClass().add(styleClass);
        }
        testResult.setText(text);
    }

    private String validate() {
        String dir = appsDirField.getText().trim();
        if (dir.isEmpty()) {
            return "Wskaż folder z aplikacjami.";
        }
        try {
            if (!Files.isDirectory(Paths.get(dir))) {
                return "Folder " + dir + " nie istnieje.";
            }
        } catch (RuntimeException e) {
            return "Niepoprawna ścieżka: " + dir;
        }
        try {
            new UpdateServerClient(serverUrlField.getText());
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        return null;
    }

    private void chooseFolder() {
        File selected = FolderChooser.choose(getDialogPane().getScene().getWindow(),
                "Folder z aplikacjami", appsDirField.getText()).orElse(null);
        if (selected != null) {
            appsDirField.setText(selected.getAbsolutePath());
        }
    }

    private void testConnection(Button button) {
        String url = serverUrlField.getText();
        showMessage("Łączenie z " + url + "…", null);
        button.setDisable(true);
        Task<List<RemoteApp>> task = new Task<>() {
            @Override
            protected List<RemoteApp> call() throws Exception {
                return UpdateServerClient.fetchIndex(url);
            }
        };
        task.setOnSucceeded(e -> {
            button.setDisable(false);
            showMessage("Połączenie OK. Aplikacji na serwerze: " + task.getValue().size(), "message-ok");
        });
        task.setOnFailed(e -> {
            button.setDisable(false);
            showMessage("Błąd: " + Errors.describe(task.getException()), "message-error");
        });
        Thread thread = new Thread(task, "appupdater-test-connection");
        thread.setDaemon(true);
        thread.start();
    }
}
