package com.timeron.appupdater.core;

import java.io.IOException;
import java.util.List;

/** Aplikacja jest uruchomiona, więc nie można podmienić jej plików. */
public class AppRunningException extends IOException {

    public AppRunningException(String appName, List<String> processes) {
        super("Aplikacja " + appName + " jest uruchomiona - zamknij ją i spróbuj ponownie.\n"
                + String.join("\n", processes));
    }
}
