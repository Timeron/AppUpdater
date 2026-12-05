package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.RemoteApp;
import com.timeron.appupdater.core.UpdateServerClient;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Priority;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/** Okno ustawień: folder z aplikacjami i adres serwera aktualizacji. */
final class SettingsDialog extends Dialog<Boolean> {

    private final TextField appsDirField = new TextField();
    private final TextField serverUrlField = new TextField();
    private final Label testResult = new Label();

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

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        ColumnConstraints grow = new ColumnConstraints();
        grow.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(new ColumnConstraints(), grow, new ColumnConstraints());
        grid.addRow(0, new Label("Folder z aplikacjami:"), appsDirField, browse);
        grid.addRow(1, new Label("Adres serwera:"), serverUrlField, test);
        grid.add(testResult, 1, 2, 2, 1);
        appsDirField.setPrefColumnCount(36);

        getDialogPane().setContent(grid);
        getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        Node ok = getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(ActionEvent.ACTION, event -> {
            String error = validate();
            if (error != null) {
                testResult.setText(error);
                testResult.setStyle("-fx-text-fill: #c0392b;");
                event.consume();
            }
        });

        setResultConverter(button -> {
            if (button != ButtonType.OK) {
                return false;
            }
            config.setAppsDir(Paths.get(appsDirField.getText().trim()));
            config.setServerUrl(serverUrlField.getText().trim());
            return true;
        });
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
        DirectoryChooser chooser = new DirectoryChooser();
        chooser.setTitle("Folder z aplikacjami");
        try {
            Path current = Paths.get(appsDirField.getText().trim());
            if (Files.isDirectory(current)) {
                chooser.setInitialDirectory(current.toFile());
            }
        } catch (RuntimeException ignored) {
            // brak katalogu początkowego
        }
        File selected = chooser.showDialog(getDialogPane().getScene().getWindow());
        if (selected != null) {
            appsDirField.setText(selected.getAbsolutePath());
        }
    }

    private void testConnection(Button button) {
        String url = serverUrlField.getText();
        testResult.setStyle("");
        testResult.setText("Łączenie z " + url + "…");
        button.setDisable(true);
        Task<List<RemoteApp>> task = new Task<>() {
            @Override
            protected List<RemoteApp> call() throws Exception {
                return new UpdateServerClient(url).fetchIndex();
            }
        };
        task.setOnSucceeded(e -> {
            button.setDisable(false);
            testResult.setStyle("-fx-text-fill: #1e8449;");
            testResult.setText("Połączenie OK. Aplikacji na serwerze: " + task.getValue().size());
        });
        task.setOnFailed(e -> {
            button.setDisable(false);
            testResult.setStyle("-fx-text-fill: #c0392b;");
            testResult.setText("Błąd: " + MainController.describe(task.getException()));
        });
        Thread thread = new Thread(task, "appupdater-test-connection");
        thread.setDaemon(true);
        thread.start();
    }
}
