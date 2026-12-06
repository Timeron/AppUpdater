package com.timeron.appupdater.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Lista dostępnych aktualizacji do powiadomienia (używana przez agenta). */
public final class UpdateCheck {

    private UpdateCheck() {
    }

    /** Aplikacja z nowszą wersją na serwerze. */
    public record Update(String name, String localVersion, Version remoteVersion) {

        /** Klucz do zapamiętania, o której wersji już powiadomiono. */
        public String key() {
            return name.toLowerCase(Locale.ROOT) + "@" + remoteVersion;
        }

        @Override
        public String toString() {
            return name + ": " + localVersion + " → " + remoteVersion;
        }
    }

    /**
     * Aplikacje z folderu, dla których serwer ma nowszą wersję, oraz sam AppUpdater
     * (także gdy nie leży w folderze z aplikacjami).
     */
    public static List<Update> find(List<LocalApp> locals, List<RemoteApp> remotes, Version selfVersion) {
        List<Update> updates = new ArrayList<>();
        for (AppStatus status : AppStatus.compare(locals, remotes)) {
            if (status.state() == AppStatus.State.UPDATE_AVAILABLE) {
                updates.add(new Update(status.name(), status.local().version().toString(), status.remote().version()));
            }
        }
        boolean selfListed = locals.stream().anyMatch(l -> l.name().equalsIgnoreCase(AppInfo.NAME));
        if (!selfListed) {
            remotes.stream()
                    .filter(r -> r.name().equalsIgnoreCase(AppInfo.NAME))
                    .filter(r -> r.version().isNewerThan(selfVersion))
                    .findFirst()
                    .ifPresent(r -> updates.add(new Update(AppInfo.NAME, selfVersion.toString(), r.version())));
        }
        return updates;
    }
}
