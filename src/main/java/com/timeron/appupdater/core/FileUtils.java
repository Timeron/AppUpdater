package com.timeron.appupdater.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;
import java.util.Collections;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

final class FileUtils {

    private FileUtils() {
    }

    /** Usuwa katalog razem z zawartością (zdejmuje też atrybut tylko-do-odczytu). */
    static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        Files.walkFileTree(path, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                clearReadOnly(file);
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                clearReadOnly(dir);
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    static void setHidden(Path path) {
        DosFileAttributeView view = Files.getFileAttributeView(path, DosFileAttributeView.class);
        if (view != null) {
            try {
                view.setHidden(true);
            } catch (IOException ignored) {
                // tylko kosmetyka
            }
        }
    }

    private static void clearReadOnly(Path path) {
        DosFileAttributeView view = Files.getFileAttributeView(path, DosFileAttributeView.class, LinkOption.NOFOLLOW_LINKS);
        if (view != null) {
            try {
                view.setReadOnly(false);
            } catch (IOException ignored) {
                // spróbujemy usunąć mimo to
            }
        }
    }

    /**
     * Rozpakowuje zip do {@code dest}. Jeśli wszystkie pliki w archiwum leżą w jednym katalogu
     * głównym (np. {@code FilmKraker/...}), ten katalog jest pomijany. Chroni przed "zip slip"
     * (ścieżkami wychodzącymi poza katalog docelowy).
     */
    static void extractZip(Path zip, Path dest) throws IOException {
        extractZip(zip, dest, ProgressListener.NONE);
    }

    /**
     * Jak {@link #extractZip(Path, Path)}, z postępem liczonym w bajtach po rozpakowaniu
     * ({@code total} = suma rozmiarów plików z archiwum).
     */
    static void extractZip(Path zip, Path dest, ProgressListener progress) throws IOException {
        Files.createDirectories(dest);
        Path destRoot = dest.toAbsolutePath().normalize();
        try (ZipFile zipFile = new ZipFile(zip.toFile())) {
            List<? extends ZipEntry> entries = Collections.list(zipFile.entries());
            String root = commonRoot(entries);
            long total = entries.stream().mapToLong(e -> Math.max(0, e.getSize())).sum();
            long done = 0;
            byte[] buffer = new byte[64 * 1024];
            progress.onProgress(0, total);
            for (ZipEntry entry : entries) {
                String name = entry.getName().replace('\\', '/');
                if (root != null) {
                    name = name.substring(root.length());
                }
                if (name.isEmpty()) {
                    continue;
                }
                Path out;
                try {
                    out = destRoot.resolve(name).normalize();
                } catch (RuntimeException e) {
                    throw new IOException("Niepoprawna nazwa pliku w archiwum: " + entry.getName(), e);
                }
                if (!out.startsWith(destRoot) || out.equals(destRoot)) {
                    throw new IOException("Niebezpieczna ścieżka w archiwum: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(out);
                } else {
                    Files.createDirectories(out.getParent());
                    try (InputStream in = zipFile.getInputStream(entry);
                         OutputStream os = Files.newOutputStream(out)) {
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            os.write(buffer, 0, n);
                            done += n;
                            progress.onProgress(done, Math.max(done, total));
                        }
                    }
                }
            }
        }
    }

    private static String commonRoot(List<? extends ZipEntry> entries) {
        String root = null;
        for (ZipEntry entry : entries) {
            String name = entry.getName().replace('\\', '/');
            int slash = name.indexOf('/');
            if (slash < 0) {
                return null; // plik bezpośrednio w katalogu głównym archiwum
            }
            String first = name.substring(0, slash + 1);
            if (root == null) {
                root = first;
            } else if (!root.equals(first)) {
                return null;
            }
        }
        return root;
    }
}
