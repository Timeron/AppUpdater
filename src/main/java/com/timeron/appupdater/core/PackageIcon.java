package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Ikona aplikacji z paczki zip: plik wskazany przez {@code icon=} w {@code appupdater.properties}
 * (zalecane {@value AppDescriptor#DEFAULT_ICON}). Czytany jest tylko ten jeden plik, bez rozpakowywania paczki.
 */
public final class PackageIcon {

    /** Ikona to mały obrazek - większy plik to raczej pomyłka w paczce. */
    static final long MAX_BYTES = 1024 * 1024;

    private PackageIcon() {
    }

    /** Zawartość pliku ikony albo pusto, gdy paczka jej nie ma. */
    public static Optional<byte[]> read(Path zip) throws IOException {
        try (ZipFile zipFile = new ZipFile(zip.toFile())) {
            List<String> files = new ArrayList<>();
            zipFile.stream().filter(e -> !e.isDirectory()).forEach(e -> files.add(e.getName()));
            // pliki aplikacji bezpośrednio w zipie albo w jednym katalogu głównym (jak przy instalacji)
            String root = commonRoot(files);
            ZipEntry descriptorEntry = zipFile.getEntry(root + AppDescriptor.FILE_NAME);
            if (descriptorEntry == null) {
                return Optional.empty();
            }
            AppDescriptor descriptor;
            try (InputStream in = zipFile.getInputStream(descriptorEntry)) {
                descriptor = AppDescriptor.parse(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            if (descriptor.icon() == null) {
                return Optional.empty();
            }
            ZipEntry icon = zipFile.getEntry(root + descriptor.icon());
            if (icon == null || icon.isDirectory() || icon.getSize() > MAX_BYTES) {
                return Optional.empty();
            }
            try (InputStream in = zipFile.getInputStream(icon)) {
                byte[] bytes = in.readNBytes((int) MAX_BYTES + 1);
                return bytes.length > MAX_BYTES ? Optional.empty() : Optional.of(bytes);
            }
        }
    }

    /** {@code "Katalog/"}, gdy wszystkie pliki leżą w jednym katalogu głównym; w przeciwnym razie {@code ""}. */
    static String commonRoot(List<String> files) {
        String root = null;
        for (String file : files) {
            int slash = file.indexOf('/');
            if (slash <= 0) {
                return "";
            }
            String first = file.substring(0, slash + 1);
            if (root == null) {
                root = first;
            } else if (!root.equals(first)) {
                return "";
            }
        }
        return root == null ? "" : root;
    }
}
