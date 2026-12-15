package com.timeron.appupdater;

import com.timeron.appupdater.core.AppLog;
import com.timeron.appupdater.core.Errors;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.stage.Window;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Okno błędu z przyciskiem "Pokaż log"; każdy pokazany błąd trafia też do pliku logów. */
final class ErrorDialog {

    private static final ButtonType SHOW_LOG = new ButtonType("Pokaż log", ButtonBar.ButtonData.HELP);

    private ErrorDialog() {
    }

    static void show(Window owner, Theme theme, String header, String content) {
        show(owner, theme, header, content, null);
    }

    /** Jak {@link #show(Window, Theme, String, String)}; {@code cause} trafia do logu ze stosem wywołań. */
    static void show(Window owner, Theme theme, String header, String content, Throwable cause) {
        if (cause != null) {
            AppLog.error(header + ": " + content, cause);
        } else {
            AppLog.warn(header + ": " + content);
        }
        Alert alert = new Alert(Alert.AlertType.ERROR, content, ButtonType.OK, SHOW_LOG);
        alert.initOwner(owner);
        alert.setTitle("Błąd");
        alert.setHeaderText(header);
        alert.getDialogPane().setMinWidth(520);
        Node showLog = alert.getDialogPane().lookupButton(SHOW_LOG);
        showLog.addEventFilter(ActionEvent.ACTION, e -> {
            e.consume(); // okno błędu zostaje otwarte
            openLog();
        });
        theme.applyTo(alert);
        alert.showAndWait();
    }

    /**
     * Otwiera plik logów w domyślnym edytorze (Notatnik) przez Eksploratora - edytor nie jest procesem
     * potomnym, więc nie zamknie się razem z AppUpdaterem.
     */
    static void openLog() {
        Path log = AppLog.file();
        try {
            if (!Files.exists(log)) {
                AppLog.info("Utworzono plik logów");
            }
            new ProcessBuilder("explorer.exe", log.toString()).start();
        } catch (IOException e) {
            AppLog.error("Nie udało się otworzyć pliku logów", e);
        }
    }

    /** Pokazuje plik logów zaznaczony w Eksploratorze. */
    static void showLogFolder() {
        Path log = AppLog.file();
        try {
            if (!Files.exists(log)) {
                AppLog.info("Utworzono plik logów");
            }
            new ProcessBuilder("explorer.exe", "/select," + log).start();
        } catch (IOException e) {
            AppLog.error("Nie udało się otworzyć folderu logów: " + Errors.describe(e), e);
        }
    }
}
