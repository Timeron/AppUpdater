package com.timeron.appupdater.core;

import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Dopasowuje ścieżki względne (z separatorem {@code /}) do wzorców z pola {@code preserve}.
 * <ul>
 *     <li>{@code *} - dowolne znaki w obrębie jednego katalogu,</li>
 *     <li>{@code **} - dowolne znaki, także przez wiele katalogów,</li>
 *     <li>{@code ?} - jeden znak,</li>
 *     <li>wzorzec pasujący do katalogu (np. {@code config}) obejmuje całą jego zawartość.</li>
 * </ul>
 * Wielkość liter nie ma znaczenia (Windows).
 */
public final class PreserveMatcher {

    private final List<Pattern> patterns;

    public PreserveMatcher(Collection<String> globs) {
        this.patterns = globs.stream()
                .map(PreserveMatcher::normalize)
                .filter(g -> !g.isEmpty())
                .map(g -> Pattern.compile(toRegex(g), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE))
                .toList();
    }

    public boolean isEmpty() {
        return patterns.isEmpty();
    }

    /** @param relativePath ścieżka względem folderu aplikacji, np. {@code config/settings.json} */
    public boolean matches(String relativePath) {
        String path = relativePath.replace('\\', '/');
        // sprawdzamy samą ścieżkę oraz każdy katalog nadrzędny
        int idx = -1;
        do {
            idx = path.indexOf('/', idx + 1);
            String candidate = idx < 0 ? path : path.substring(0, idx);
            for (Pattern p : patterns) {
                if (p.matcher(candidate).matches()) {
                    return true;
                }
            }
        } while (idx >= 0);
        return false;
    }

    private static String normalize(String glob) {
        String g = glob.trim().replace('\\', '/');
        while (g.startsWith("./")) {
            g = g.substring(2);
        }
        while (g.startsWith("/")) {
            g = g.substring(1);
        }
        while (g.endsWith("/")) {
            g = g.substring(0, g.length() - 1);
        }
        return g;
    }

    static String toRegex(String glob) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                    i++;
                    if (i + 1 < glob.length() && glob.charAt(i + 1) == '/') {
                        i++;
                        sb.append("(?:.*/)?");
                    } else {
                        sb.append(".*");
                    }
                } else {
                    sb.append("[^/]*");
                }
            } else if (c == '?') {
                sb.append("[^/]");
            } else if ("\\.[]{}()+-^$|".indexOf(c) >= 0) {
                sb.append('\\').append(c);
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
