package com.timeron.appupdater.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Porównanie paczek z folderu z plikami na serwerze: co trzeba wysłać, a co już tam jest. */
public final class PublishPlan {

    private PublishPlan() {
    }

    public enum State {
        NEW_APP("Nowa aplikacja - do wysłania", true, true),
        NEW_VERSION("Nowa wersja - do wysłania", true, true),
        ON_SERVER("Jest już na serwerze", false, false),
        /** Starsza niż najnowsza na serwerze i jej tam nie ma - można ją wysłać (np. do okna "Instalacja"). */
        SERVER_NEWER("Starsza wersja - brak na serwerze", false, true),
        /** W folderze jest nowsza wersja, a tej nie ma na serwerze - można ją wysłać. */
        LOCAL_NEWER("Starsza wersja - brak na serwerze", false, true);

        private final String label;
        private final boolean upload;
        private final boolean uploadable;

        State(String label, boolean upload, boolean uploadable) {
            this.label = label;
            this.upload = upload;
            this.uploadable = uploadable;
        }

        public String label() {
            return label;
        }

        /** Domyślnie zaznaczona do wysłania (nowa wersja lub aplikacja). */
        public boolean upload() {
            return upload;
        }

        /** Można ją wysłać - nie ma jej jeszcze na serwerze (także starsza wersja, na życzenie). */
        public boolean uploadable() {
            return uploadable;
        }

        /** Starsza wersja, której nie ma na serwerze - wysyłana tylko po zaznaczeniu. */
        public boolean older() {
            return uploadable && !upload;
        }
    }

    /** Zip na serwerze: {@code folder/Nazwa-wersja.zip} (ścieżka względem {@code /files}). */
    public record RemoteFile(String folder, String name, Version version) {
    }

    /**
     * Paczka z folderu i jej stan. {@code remoteFolder} - katalog na serwerze, do którego trafi
     * (istniejący katalog aplikacji, z zachowaniem wielkości liter, albo nowy o nazwie aplikacji).
     * {@code serverNewest} - najnowsza wersja tej aplikacji na serwerze albo {@code null}.
     */
    public record Item(PublishScanner.Package pkg, State state, String remoteFolder, Version serverNewest) {
    }

    private static final Pattern REMOTE_LINE = Pattern.compile("^(?:\\./)?([^/]+)/([^/]+\\.zip)$", Pattern.CASE_INSENSITIVE);

    /**
     * Wyciąga zipy z listingu sftp ({@code ls -1 * /*.zip}). Pomija echo poleceń i komunikaty,
     * a także zipy, których nazwa nie zgadza się z nazwą katalogu (generator index.json też je pomija).
     */
    public static List<RemoteFile> parseListing(List<String> lines) {
        List<RemoteFile> files = new ArrayList<>();
        for (String line : lines) {
            Matcher m = REMOTE_LINE.matcher(line.trim());
            if (!m.matches()) {
                continue;
            }
            String folder = m.group(1);
            ArtifactName.parse(m.group(2), "zip")
                    .filter(a -> a.name().equalsIgnoreCase(folder))
                    .ifPresent(a -> files.add(new RemoteFile(folder, a.name(), a.version())));
        }
        return files;
    }

    public static List<Item> plan(List<PublishScanner.Package> locals, List<RemoteFile> remote) {
        List<Item> items = new ArrayList<>();
        for (PublishScanner.Package pkg : locals) {
            List<RemoteFile> sameApp = remote.stream().filter(r -> r.name().equalsIgnoreCase(pkg.name())).toList();
            Version serverNewest = sameApp.stream().map(RemoteFile::version).max(Version::compareTo).orElse(null);
            String folder = sameApp.isEmpty() ? pkg.name() : sameApp.get(0).folder();
            boolean localNewer = locals.stream().anyMatch(o -> o.name().equalsIgnoreCase(pkg.name())
                    && o.version().compareTo(pkg.version()) > 0);

            State state;
            if (sameApp.stream().anyMatch(r -> r.version().compareTo(pkg.version()) == 0)) {
                state = State.ON_SERVER;
            } else if (localNewer) {
                state = State.LOCAL_NEWER;
            } else if (serverNewest != null && serverNewest.compareTo(pkg.version()) > 0) {
                state = State.SERVER_NEWER;
            } else {
                state = serverNewest == null ? State.NEW_APP : State.NEW_VERSION;
            }
            items.add(new Item(pkg, state, folder, serverNewest));
        }
        return items;
    }

    /** Nazwa pliku na serwerze (wielkość liter jak w folderze lokalnym). */
    public static String remoteName(Item item, boolean notes) {
        String fileName = (notes ? item.pkg().notes() : item.pkg().zip()).getFileName().toString();
        return item.remoteFolder() + "/" + fileName;
    }
}
