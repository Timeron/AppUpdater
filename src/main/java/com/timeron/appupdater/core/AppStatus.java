package com.timeron.appupdater.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Wynik porównania aplikacji lokalnej z wersją na serwerze.
 *
 * @param local  aplikacja lokalna albo {@code null} (jest tylko na serwerze)
 * @param remote wersja na serwerze albo {@code null} (brak na serwerze lub serwer nie był sprawdzany)
 */
public record AppStatus(LocalApp local, RemoteApp remote, State state) {

    public enum State {
        UPDATE_AVAILABLE("Dostępna aktualizacja"),
        UP_TO_DATE("Aktualna"),
        LOCAL_NEWER("Lokalna nowsza niż na serwerze"),
        UNKNOWN_VERSION("Nie rozpoznano wersji lokalnej"),
        NOT_INSTALLED("Nie zainstalowana"),
        NOT_ON_SERVER("Brak na serwerze"),
        NOT_CHECKED("Nie sprawdzono serwera");

        private final String label;

        State(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public String name() {
        return local != null ? local.name() : remote.name();
    }

    /** Czy można zainstalować wersję z serwera (aktualizacja, pierwsza instalacja lub nadpisanie nieznanej). */
    public boolean canInstall() {
        return remote != null && (state == State.UPDATE_AVAILABLE
                || state == State.NOT_INSTALLED
                || state == State.UNKNOWN_VERSION);
    }

    /**
     * @param remotes lista z serwera albo {@code null}, jeśli serwer nie był sprawdzany
     */
    public static List<AppStatus> compare(List<LocalApp> locals, List<RemoteApp> remotes) {
        Map<String, RemoteApp> remoteByName = remotes == null ? Map.of() : remotes.stream()
                .collect(Collectors.toMap(r -> key(r.name()), Function.identity(), (a, b) -> a));
        List<AppStatus> result = new ArrayList<>();
        Set<String> matched = new HashSet<>();
        for (LocalApp local : locals) {
            RemoteApp remote = remoteByName.get(key(local.name()));
            if (remote != null) {
                matched.add(key(local.name()));
            }
            result.add(new AppStatus(local, remote, stateOf(local, remote, remotes != null)));
        }
        if (remotes != null) {
            for (RemoteApp remote : remotes) {
                if (!matched.contains(key(remote.name()))) {
                    result.add(new AppStatus(null, remote, State.NOT_INSTALLED));
                }
            }
        }
        result.sort(Comparator.comparing((AppStatus s) -> key(s.name())));
        return result;
    }

    private static State stateOf(LocalApp local, RemoteApp remote, boolean serverChecked) {
        if (!serverChecked) {
            return local.hasVersion() ? State.NOT_CHECKED : State.UNKNOWN_VERSION;
        }
        if (remote == null) {
            return State.NOT_ON_SERVER;
        }
        if (!local.hasVersion()) {
            return State.UNKNOWN_VERSION;
        }
        int cmp = remote.version().compareTo(local.version());
        if (cmp > 0) {
            return State.UPDATE_AVAILABLE;
        }
        return cmp == 0 ? State.UP_TO_DATE : State.LOCAL_NEWER;
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
