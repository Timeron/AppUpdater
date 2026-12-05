package com.timeron.appupdater;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.scene.Scene;
import javafx.scene.control.Dialog;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.List;
import java.util.Objects;

/** Motyw kolorystyczny aplikacji. Identyfikator ({@link #id()}) jest zapisywany w ustawieniach. */
enum Theme {
    DARK("dark", "Ciemny"),
    LIGHT("light", "Jasny");

    private static final String APP_CSS = "css/app.css";
    private static final String DARK_CSS = "css/dark.css";

    /** Motyw całej aplikacji - według niego kolorowany jest pasek tytułu każdego nowego okna. */
    private static Theme current = DARK;

    private final String id;
    private final String label;

    Theme(String id, String label) {
        this.id = id;
        this.label = label;
    }

    String id() {
        return id;
    }

    /** Motyw o podanym identyfikatorze; domyślnie ciemny. */
    static Theme fromId(String id) {
        for (Theme theme : values()) {
            if (theme.id.equalsIgnoreCase(Objects.requireNonNullElse(id, ""))) {
                return theme;
            }
        }
        return DARK;
    }

    /**
     * Ustawia pasek tytułu (Windows) każdego okna aplikacji w chwili jego pokazania:
     * okno główne, Ustawienia, potwierdzenia, błędy, "O programie" itd.
     * Wywołać raz przy starcie aplikacji.
     */
    static void installTitleBarHook() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    // runLater: okno natywne musi już istnieć i mieć tytuł
                    Platform.runLater(() -> applyTitleBar(window, current));
                }
            }
        });
    }

    /** Motyw całej aplikacji: style okna głównego i paski tytułu wszystkich otwartych okien. */
    void applyTo(Scene mainScene) {
        current = this;
        mainScene.getStylesheets().setAll(stylesheets());
        for (Window window : Window.getWindows()) {
            applyTitleBar(window, this);
        }
    }

    /** Style okna dialogowego (pasek tytułu ustawia {@link #installTitleBarHook()}). */
    void applyTo(Dialog<?> dialog) {
        dialog.getDialogPane().getStylesheets().setAll(stylesheets());
        if (dialog.isShowing()) {
            // podgląd motywu w otwartym oknie Ustawień
            WindowsTitleBar.apply(dialog.getTitle(), this == DARK);
        }
    }

    private static void applyTitleBar(Window window, Theme theme) {
        if (window instanceof Stage stage && stage.isShowing()) {
            WindowsTitleBar.apply(stage.getTitle(), theme == DARK);
        }
    }

    private List<String> stylesheets() {
        return this == DARK ? List.of(url(APP_CSS), url(DARK_CSS)) : List.of(url(APP_CSS));
    }

    private static String url(String resource) {
        return Objects.requireNonNull(Theme.class.getResource(resource), resource).toExternalForm();
    }

    @Override
    public String toString() {
        return label;
    }
}
