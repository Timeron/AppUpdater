package com.timeron.appupdater;

import com.timeron.appupdater.core.LocalApp;
import com.timeron.appupdater.core.Markdown;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextAlignment;
import javafx.scene.text.TextFlow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.awt.Desktop;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Okno z instrukcją aplikacji (Markdown) - tylko do odczytu. Treść jest wyświetlana natywnymi kontrolkami
 * JavaFX (bez przeglądarki): linki http(s)/mailto otwierają się w domyślnej przeglądarce, obrazki są
 * wczytywane tylko z folderu aplikacji.
 */
final class ManualWindow {

    /** Instrukcja to tekst - większy plik to raczej pomyłka w paczce. */
    private static final long MAX_BYTES = 2 * 1024 * 1024;
    /** Szerokość tekstu wygodna do czytania. */
    private static final double MAX_TEXT_WIDTH = 860;

    private final LocalApp app;
    private final Path baseDir;

    private ManualWindow(LocalApp app) {
        this.app = app;
        this.baseDir = app.manual().getParent();
    }

    /** Otwiera instrukcję w nowym oknie (niemodalnym). */
    static Stage open(Window owner, LocalApp app, Theme theme) throws IOException {
        if (Files.size(app.manual()) > MAX_BYTES) {
            throw new IOException("Plik instrukcji jest za duży: " + app.manual());
        }
        String text = Files.readString(app.manual(), StandardCharsets.UTF_8);
        return new ManualWindow(app).show(owner, Markdown.parse(text), theme);
    }

    private Stage show(Window owner, List<Markdown.Block> blocks, Theme theme) {
        VBox content = new VBox(12);
        content.getStyleClass().add("markdown");
        content.setMaxWidth(MAX_TEXT_WIDTH);
        content.getChildren().setAll(render(blocks));

        StackPane page = new StackPane(content);
        page.setAlignment(Pos.TOP_CENTER);
        page.setPadding(new Insets(24, 32, 32, 32));

        ScrollPane scroll = new ScrollPane(page);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("manual-scroll");

        Scene scene = new Scene(scroll, 900, 760);
        theme.applyTo(scene);
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle("Instrukcja – " + app.name());
        if (owner instanceof Stage s) {
            stage.getIcons().setAll(s.getIcons());
        }
        stage.setScene(scene);
        stage.show();
        return stage;
    }

    // ===== bloki =====

    private List<Node> render(List<Markdown.Block> blocks) {
        List<Node> nodes = new ArrayList<>();
        for (Markdown.Block block : blocks) {
            nodes.add(render(block));
        }
        return nodes;
    }

    private Node render(Markdown.Block block) {
        return switch (block) {
            case Markdown.Heading h -> {
                TextFlow flow = flow(h.content(), "md-h" + h.level());
                flow.getStyleClass().add("md-heading");
                yield flow;
            }
            case Markdown.Paragraph p -> flow(p.content(), "md-p");
            case Markdown.ListBlock l -> list(l);
            case Markdown.CodeBlock c -> {
                Text code = new Text(c.code());
                code.getStyleClass().addAll("md-text", "md-codeblock-text");
                TextFlow flow = new TextFlow(code);
                flow.getStyleClass().add("md-codeblock");
                yield flow;
            }
            case Markdown.Quote q -> {
                VBox box = new VBox(8);
                box.getStyleClass().add("md-quote");
                box.getChildren().setAll(render(q.content()));
                yield box;
            }
            case Markdown.Rule r -> {
                Region line = new Region();
                line.getStyleClass().add("md-rule");
                yield line;
            }
            case Markdown.Table t -> table(t);
        };
    }

    private Node list(Markdown.ListBlock list) {
        VBox box = new VBox(6);
        box.getStyleClass().add("md-list");
        int number = list.start();
        for (List<Markdown.Block> item : list.items()) {
            Label marker = new Label(list.ordered() ? number++ + "." : "•");
            marker.getStyleClass().add("md-list-marker");
            marker.setMinWidth(list.ordered() ? 26 : 16);
            VBox body = new VBox(6);
            body.getChildren().setAll(render(item));
            HBox.setHgrow(body, Priority.ALWAYS);
            HBox row = new HBox(4, marker, body);
            row.setAlignment(Pos.TOP_LEFT);
            box.getChildren().add(row);
        }
        return box;
    }

    private Node table(Markdown.Table table) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("md-table");
        for (int c = 0; c < table.header().size(); c++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setHgrow(Priority.SOMETIMES);
            cc.setHalignment(switch (table.align().get(c)) {
                case CENTER -> HPos.CENTER;
                case RIGHT -> HPos.RIGHT;
                case LEFT -> HPos.LEFT;
            });
            grid.getColumnConstraints().add(cc);
            grid.add(cell(table.header().get(c), "md-th", table.align().get(c)), c, 0);
        }
        for (int r = 0; r < table.rows().size(); r++) {
            List<List<Markdown.Inline>> row = table.rows().get(r);
            for (int c = 0; c < row.size(); c++) {
                grid.add(cell(row.get(c), r % 2 == 0 ? "md-td" : "md-td-alt", table.align().get(c)), c, r + 1);
            }
        }
        // szeroka tabela przewija się w poziomie zamiast ściskać tekst
        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToHeight(true);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("md-table-scroll");
        return scroll;
    }

    private Node cell(List<Markdown.Inline> content, String styleClass, Markdown.Align align) {
        TextFlow flow = flow(content, "md-cell");
        flow.setTextAlignment(switch (align) {
            case CENTER -> TextAlignment.CENTER;
            case RIGHT -> TextAlignment.RIGHT;
            case LEFT -> TextAlignment.LEFT;
        });
        StackPane cell = new StackPane(flow);
        cell.getStyleClass().addAll("md-cell-box", styleClass);
        cell.setAlignment(Pos.CENTER_LEFT);
        cell.setMaxWidth(Double.MAX_VALUE);
        return cell;
    }

    // ===== tekst =====

    private TextFlow flow(List<Markdown.Inline> content, String styleClass) {
        TextFlow flow = new TextFlow();
        flow.getStyleClass().add(styleClass);
        for (Markdown.Inline inline : content) {
            flow.getChildren().add(switch (inline) {
                case Markdown.Span s -> span(s);
                case Markdown.Image img -> image(img);
            });
        }
        return flow;
    }

    private Node span(Markdown.Span span) {
        if (span.code()) {
            Label code = new Label(span.text());
            code.getStyleClass().add("md-code");
            if (span.link() != null) {
                makeLink(code, span.link());
            }
            return code;
        }
        Text text = new Text(span.text());
        text.getStyleClass().add("md-text");
        if (span.bold()) {
            text.getStyleClass().add("md-bold");
        }
        if (span.italic()) {
            text.getStyleClass().add("md-italic");
        }
        if (span.bold() && span.italic()) {
            text.getStyleClass().add("md-bold-italic");
        }
        if (span.link() != null) {
            text.getStyleClass().add("md-link");
            makeLink(text, span.link());
        }
        return text;
    }

    private Node image(Markdown.Image img) {
        Path file = localFile(img.src());
        if (file != null) {
            Image image = new Image(file.toUri().toString(), true);
            ImageView view = new ImageView(image);
            view.setPreserveRatio(true);
            // nie powiększaj małych obrazków, duże dopasuj do szerokości tekstu
            image.widthProperty().addListener((obs, old, w) ->
                    view.setFitWidth(Math.min(w.doubleValue(), MAX_TEXT_WIDTH)));
            if (!img.alt().isBlank()) {
                Tooltip.install(view, new Tooltip(img.alt()));
            }
            return view;
        }
        // obrazek z internetu albo spoza folderu aplikacji - nie pobieramy, pokazujemy opis
        Text alt = new Text(img.alt().isBlank() ? "[obrazek]" : "[" + img.alt() + "]");
        alt.getStyleClass().addAll("md-text", "md-italic", "md-muted");
        return alt;
    }

    /** Plik wskazany ścieżką względną, o ile leży w folderze aplikacji; w przeciwnym razie {@code null}. */
    private Path localFile(String src) {
        if (src == null || src.isBlank() || src.matches("(?i)^[a-z][a-z0-9+.-]*:.*")) {
            return null; // http:, https:, file:, data: itp.
        }
        try {
            Path file = baseDir.resolve(src.replace('\\', '/')).normalize();
            Path root = app.folder().toAbsolutePath().normalize();
            return file.toAbsolutePath().startsWith(root) && Files.isRegularFile(file) ? file : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static void makeLink(Node node, String url) {
        boolean external = url.matches("(?i)^(https?:|mailto:).*");
        if (!external) {
            return; // linki do plików i kotwice w instrukcji tylko jako tekst
        }
        node.setCursor(Cursor.HAND);
        Tooltip.install(node, new Tooltip(url));
        node.setOnMouseClicked(e -> openInBrowser(url));
    }

    private static void openInBrowser(String url) {
        Thread thread = new Thread(() -> {
            try {
                Desktop.getDesktop().browse(URI.create(url));
            } catch (IOException | RuntimeException ignored) {
                // brak przeglądarki albo niepoprawny adres - nic nie robimy
            }
        }, "appupdater-open-link");
        thread.setDaemon(true);
        thread.start();
    }
}
