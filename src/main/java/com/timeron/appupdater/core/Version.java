package com.timeron.appupdater.core;

import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Numer wersji w formacie {@code X.Y.Z[-kwalifikator]}, np. {@code 1.0.7} albo {@code 2.0.0-beta1}.
 * <p>
 * Zasady porównywania (takie same jak w skrypcie {@code appupdater-index.py} na serwerze):
 * <ul>
 *     <li>liczby porównywane są po kolei jako liczby, więc {@code 1.0.10 > 1.0.9},</li>
 *     <li>brakujące części traktowane są jak zera, więc {@code 1.0 == 1.0.0},</li>
 *     <li>wersja bez kwalifikatora jest nowsza niż z kwalifikatorem: {@code 1.0.7 > 1.0.7-beta},</li>
 *     <li>kwalifikatory porównywane są alfabetycznie, bez rozróżniania wielkości liter.</li>
 * </ul>
 */
public final class Version implements Comparable<Version> {

    /** Wzorzec wersji; używany też przy rozpoznawaniu nazw plików. */
    public static final String REGEX = "\\d+(?:\\.\\d+)*(?:-[A-Za-z][0-9A-Za-z.]*)?";

    private static final Pattern PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)*)(?:-([A-Za-z][0-9A-Za-z.]*))?");

    private final long[] numbers;
    private final String qualifier;
    private final String text;

    private Version(long[] numbers, String qualifier, String text) {
        this.numbers = numbers;
        this.qualifier = qualifier;
        this.text = text;
    }

    public static Version parse(String text) {
        return tryParse(text).orElseThrow(() -> new IllegalArgumentException("Niepoprawny numer wersji: " + text));
    }

    public static Optional<Version> tryParse(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String trimmed = text.trim();
        Matcher m = PATTERN.matcher(trimmed);
        if (!m.matches()) {
            return Optional.empty();
        }
        String[] parts = m.group(1).split("\\.");
        long[] numbers = new long[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                numbers[i] = Long.parseLong(parts[i]);
            }
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
        return Optional.of(new Version(numbers, m.group(2), trimmed));
    }

    public String qualifier() {
        return qualifier;
    }

    public boolean isNewerThan(Version other) {
        return compareTo(other) > 0;
    }

    @Override
    public int compareTo(Version other) {
        int length = Math.max(numbers.length, other.numbers.length);
        for (int i = 0; i < length; i++) {
            long a = i < numbers.length ? numbers[i] : 0;
            long b = i < other.numbers.length ? other.numbers[i] : 0;
            if (a != b) {
                return Long.compare(a, b);
            }
        }
        if (qualifier == null && other.qualifier == null) {
            return 0;
        }
        if (qualifier == null) {
            return 1;
        }
        if (other.qualifier == null) {
            return -1;
        }
        return qualifier.compareToIgnoreCase(other.qualifier);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Version v && compareTo(v) == 0;
    }

    @Override
    public int hashCode() {
        int length = numbers.length;
        while (length > 0 && numbers[length - 1] == 0) {
            length--;
        }
        int hash = Arrays.hashCode(Arrays.copyOf(numbers, length));
        return 31 * hash + (qualifier == null ? 0 : qualifier.toLowerCase(Locale.ROOT).hashCode());
    }

    @Override
    public String toString() {
        return text;
    }
}
