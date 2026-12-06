package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import com.timeron.appupdater.core.AppInfo;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.InputStream;

/**
 * Okno AppUpdatera (start przez {@link Launcher}). Argument {@code --select=Nazwa}: po starcie sprawdź
 * aktualizacje i zaznacz podaną aplikację - tak otwiera okno kliknięcie powiadomienia agenta.
 */
public class AppUpdaterApplication extends Application {

    static final String SELECT_ARG = "--select=";
    private static final int[] ICON_SIZES = {16, 32, 48, 64, 256};

    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(AppUpdaterApplication.class.getResource("main-view.fxml"));
        Scene scene = new Scene(loader.load(), 1080, 660);
        MainController controller = loader.getController();
        Theme.installTitleBarHook();

        stage.setTitle(AppInfo.NAME + " " + AppInfo.version());
        addIcons(stage);
        stage.setScene(scene);
        stage.show();

        String selectApp = getParameters().getRaw().stream()
                .filter(a -> a.startsWith(SELECT_ARG))
                .map(a -> a.substring(SELECT_ARG.length()))
                .filter(a -> !a.isBlank())
                .findFirst()
                .orElse(null);
        controller.init(stage, AppConfig.load());
        Platform.runLater(() -> controller.onStartup(selectApp));
    }

    private static void addIcons(Stage stage) throws IOException {
        for (int size : ICON_SIZES) {
            try (InputStream in = AppUpdaterApplication.class.getResourceAsStream("icons/icon-" + size + ".png")) {
                if (in != null) {
                    stage.getIcons().add(new Image(in));
                }
            }
        }
    }
}
