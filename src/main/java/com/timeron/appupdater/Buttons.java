package com.timeron.appupdater;

import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;

/** Przyciski okien dialogowych z polskimi napisami (JavaFX ma tylko angielskie domyślne). */
final class Buttons {

    /** Zamiennik {@link ButtonType#CANCEL}: ta sama rola (Esc, zamknięcie okna), napis "Anuluj". */
    static final ButtonType CANCEL = new ButtonType("Anuluj", ButtonBar.ButtonData.CANCEL_CLOSE);

    private Buttons() {
    }
}
