module com.timeron.appupdater {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;
    requires java.desktop; // zasobnik systemowy i powiadomienia agenta (java.awt.SystemTray)

    opens com.timeron.appupdater to javafx.fxml;
    exports com.timeron.appupdater;
}
