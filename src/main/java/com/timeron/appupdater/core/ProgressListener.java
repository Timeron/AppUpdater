package com.timeron.appupdater.core;

/** Informacja o postępie pobierania. {@code total} może wynosić -1, gdy rozmiar jest nieznany. */
@FunctionalInterface
public interface ProgressListener {

    ProgressListener NONE = (done, total) -> {
    };

    void onProgress(long done, long total);
}
