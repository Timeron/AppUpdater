package com.timeron.appupdater.core;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** Aplikacje z serwera, których jeszcze nie ma w folderze z aplikacjami (okno „Instalacja”). */
public final class InstallList {

    private InstallList() {
    }

    /**
     * @param folderExists folder {@code <appsDir>/<nazwa>} już istnieje, choć nie rozpoznano w nim tej aplikacji -
     *                     instalacja by go nie nadpisała
     */
    public record Candidate(RemoteApp remote, Path target, boolean folderExists) {
    }

    /**
     * Pomija aplikacje już zainstalowane (po nazwie, bez względu na wielkość liter) i sam AppUpdater,
     * który aktualizuje się osobno.
     */
    public static List<Candidate> find(Path appsDir, List<LocalApp> locals, List<RemoteApp> remotes) {
        Set<String> installed = locals.stream().map(l -> key(l.name())).collect(Collectors.toSet());
        return remotes.stream()
                .filter(r -> !installed.contains(key(r.name())))
                .filter(r -> !r.name().equalsIgnoreCase(AppInfo.NAME))
                .filter(r -> AppInstaller.isPlainFolderName(r.name()))
                .sorted(Comparator.comparing(r -> key(r.name())))
                .map(r -> {
                    Path target = appsDir.resolve(r.name());
                    return new Candidate(r, target, Files.exists(target));
                })
                .toList();
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }
}
