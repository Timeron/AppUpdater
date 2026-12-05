module com.timeron.appupdater {
    requires javafx.controls;
    requires javafx.fxml;
    requires java.net.http;

    opens com.timeron.appupdater to javafx.fxml;
    exports com.timeron.appupdater;
}
