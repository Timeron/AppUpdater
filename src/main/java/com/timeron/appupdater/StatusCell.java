package com.timeron.appupdater;

import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;

import java.util.function.Function;

/**
 * Komórka statusu w postaci kolorowej plakietki. Kolory klas {@code status-*} są w css/app.css
 * (motyw ciemny nadpisuje tylko zmienne kolorów w css/dark.css).
 */
final class StatusCell<S, T> extends TableCell<S, T> {

    private static final String[] STYLES = {"status-update", "status-ok", "status-new", "status-warn", "status-muted"};

    private final Function<T, String> label;
    private final Function<T, String> style;
    private final Label badge = new Label();

    /**
     * @param label tekst statusu
     * @param style jedna z klas: status-update, status-ok, status-new, status-warn, status-muted
     */
    StatusCell(Function<T, String> label, Function<T, String> style) {
        this.label = label;
        this.style = style;
        badge.getStyleClass().add("badge");
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }

    @Override
    protected void updateItem(T state, boolean empty) {
        super.updateItem(state, empty);
        setText(null);
        if (empty || state == null) {
            setGraphic(null);
            return;
        }
        badge.setText(label.apply(state));
        badge.getStyleClass().removeAll(STYLES);
        badge.getStyleClass().add(style.apply(state));
        setGraphic(badge);
    }
}
