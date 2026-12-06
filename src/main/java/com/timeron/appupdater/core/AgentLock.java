package com.timeron.appupdater.core;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/**
 * Blokada pliku {@code agent.lock} obok ustawień: dzięki niej działa najwyżej jeden agent na użytkownika.
 * System zwalnia blokadę sam, gdy proces agenta się zakończy (także gdy zostanie zabity).
 */
public final class AgentLock implements AutoCloseable {

    private final FileChannel channel;
    private final FileLock lock;

    private AgentLock(FileChannel channel, FileLock lock) {
        this.channel = channel;
        this.lock = lock;
    }

    static Path lockFile() {
        return AppConfig.configFile().resolveSibling("agent.lock");
    }

    /** Zajmuje blokadę; {@code null}, jeśli trzyma ją inny proces (agent już działa). */
    public static AgentLock tryAcquire() throws IOException {
        Path file = lockFile();
        Files.createDirectories(file.getParent());
        FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) {
                channel.close();
                return null;
            }
            return new AgentLock(channel, lock);
        } catch (IOException | RuntimeException e) {
            channel.close();
            throw e;
        }
    }

    /** Czy agent działa (w innym procesie). */
    public static boolean isAgentRunning() {
        try {
            AgentLock lock = tryAcquire();
            if (lock == null) {
                return true;
            }
            lock.close();
            return false;
        } catch (IOException e) {
            return false;
        }
    }

    @Override
    public void close() throws IOException {
        try {
            lock.release();
        } finally {
            channel.close();
        }
    }
}
