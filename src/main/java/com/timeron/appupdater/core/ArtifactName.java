package com.timeron.appupdater.core;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rozpoznaje nazwę aplikacji i wersję z nazwy pliku w formacie {@code Nazwa-wersja.rozszerzenie},
 * np. {@code FilmKraker-1.0.6.exe} albo {@code Film-Kraker-2.0.0-beta.zip}.
 * <p>
 * Nazwa może zawierać myślniki - za wersję uznawana jest ostatnia część po myślniku,
 * która wygląda jak numer wersji.
 */
public record ArtifactName(String name, Version version) {

    public static Optional<ArtifactName> parse(String fileName, String extension) {
        Pattern pattern = Pattern.compile(
                "^(.+)-(" + Version.REGEX + ")\\." + Pattern.quote(extension) + "$",
                Pattern.CASE_INSENSITIVE);
        Matcher m = pattern.matcher(fileName);
        if (!m.matches()) {
            return Optional.empty();
        }
        return Version.tryParse(m.group(2)).map(v -> new ArtifactName(m.group(1), v));
    }
}
