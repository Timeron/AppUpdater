package com.timeron.appupdater;

import javafx.scene.control.TableCell;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;

import java.util.function.Function;

/**
 * Komórka tabeli z ikoną aplikacji i nazwą. Wiersze bez ikony mają puste miejsce tej samej szerokości,
 * więc nazwy są wyrównane.
 */
final class IconNameCell<S> extends TableCell<S, String> {

    /** Rozmiar ikony w tabeli. Obrazy wczytujemy w podwójnym rozmiarze - ostre przy skalowaniu ekranu 200%. */
    static final int SIZE = 16;

    private final Function<S, Image> iconOf;
    private final ImageView view = new ImageView();
    private final StackPane box = new StackPane(view);

    IconNameCell(Function<S, Image> iconOf) {
        this.iconOf = iconOf;
        view.setFitWidth(SIZE);
        view.setFitHeight(SIZE);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        box.setMinSize(SIZE, SIZE);
        box.setPrefSize(SIZE, SIZE);
        box.setMaxSize(SIZE, SIZE);
        setGraphicTextGap(6);
    }

    @Override
    protected void updateItem(String text, boolean empty) {
        super.updateItem(text, empty);
        S item = empty || getTableRow() == null ? null : getTableRow().getItem();
        if (item == null) {
            setText(null);
            setGraphic(null);
            return;
        }
        setText(text);
        view.setImage(iconOf.apply(item));
        setGraphic(box);
    }
}
