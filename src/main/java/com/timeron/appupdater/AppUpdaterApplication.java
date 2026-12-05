package com.timeron.appupdater;

import com.timeron.appupdater.core.AppConfig;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

public class AppUpdaterApplication extends Application {

    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(AppUpdaterApplication.class.getResource("main-view.fxml"));
        Scene scene = new Scene(loader.load(), 980, 620);
        MainController controller = loader.getController();

        stage.setTitle("AppUpdater");
        stage.setScene(scene);
        stage.show();

        controller.init(stage, AppConfig.load());
        Platform.runLater(controller::onStartup);
    }
}
