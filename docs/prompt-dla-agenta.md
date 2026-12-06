# Polecenie dla agenta: dostosowanie aplikacji do AppUpdatera

Skopiuj tekst spod linii i wklej agentowi w projekcie aplikacji, którą AppUpdater ma aktualizować.
Jeśli aplikacja ma zapisywać dane w konkretnym miejscu, dopisz to na końcu.

---

Dostosuj ten projekt tak, żeby jego wydania mogły być automatycznie aktualizowane przez moje narzędzie AppUpdater. Najpierw przeanalizuj projekt: język, system budowania, sposób tworzenia pliku .exe i miejsca, w których aplikacja zapisuje pliki. Potem wprowadź zmiany i na końcu napisz mi podsumowanie.

## Jak działa AppUpdater (kontekst)

- Na każdym komputerze z Windows aplikacje leżą w jednym folderze, każda w osobnym podkatalogu, np. `C:\Aplikacje\FilmKraker\`. Aplikacje nie mają instalatora: to rozpakowany folder z plikiem .exe.
- Na serwerze (Raspberry Pi, HTTP) leżą paczki `FilmKraker/FilmKraker-1.0.7.zip`. AppUpdater porównuje wersje, pobiera zipa, sprawdza sumę SHA-256, rozpakowuje go do katalogu tymczasowego, a potem **podmienia cały folder aplikacji** (stary folder trafia do kopii zapasowej).
- Wszystko, czego nie ma w nowym zipie, znika z folderu aplikacji. Wyjątkiem są pliki zadeklarowane w `preserve` (opis niżej).

## Wymagania (kontrakt z AppUpdaterem)

1. **Paczka wydania:** proces budowania ma tworzyć plik `<NazwaAplikacji>-<wersja>.zip`, np. `FilmKraker-1.0.7.zip`.
   - Wersja ma format `X.Y.Z` (same liczby), opcjonalnie z kwalifikatorem zaczynającym się od litery: `2.0.0-beta1`. Wersje porównywane są liczbowo (`1.0.10 > 1.0.9`), a wersja bez kwalifikatora jest nowsza niż z kwalifikatorem.
   - Wersja ma pochodzić z jednego źródła w projekcie (np. `<version>` w `pom.xml`). Nie wpisuj jej ręcznie w kilku miejscach.
   - Bez spacji i polskich znaków w nazwach plików i katalogów wewnątrz zipa.
2. **Zawartość zipa = kompletny folder aplikacji**, gotowy do uruchomienia po rozpakowaniu: .exe, biblioteki, JRE (jeśli jest dołączane), zasoby. Pliki mogą leżeć bezpośrednio w katalogu głównym zipa albo w jednym katalogu `<NazwaAplikacji>/`, bo AppUpdater sam go pominie.
3. **Plik uruchomieniowy:** w katalogu głównym aplikacji ma być `<NazwaAplikacji>.exe` (np. `FilmKraker.exe`), **bez wersji w nazwie**, żeby skróty na pulpicie i w menu Start działały po aktualizacji. Jeśli projekt dziś tworzy `<NazwaAplikacji>-<wersja>.exe`, zmień to. Wersja trafia do `appupdater.properties` (punkt 4) i może też być w metadanych pliku .exe (np. `--app-version` w jpackage).
4. **Plik `appupdater.properties`** w katalogu głównym aplikacji (wymagany, generowany przy budowaniu, kodowanie UTF-8):
   ```properties
   name=FilmKraker
   version=1.0.7
   exe=FilmKraker.exe
   icon=appupdater/icon.png
   manual=appupdater/instrukcja.md
   preserve=
   ```
   - `name` musi być identyczne z nazwą w pliku zip i z nazwą katalogu na serwerze.
   - `icon` wskazuje ikonę aplikacji, którą AppUpdater pokazuje na liście. Przy budowaniu umieść ją w osobnym folderze `appupdater/` w katalogu głównym aplikacji jako `appupdater/icon.png`: PNG, kwadrat, najlepiej 256×256, z przezroczystym tłem, ten sam rysunek co ikona pliku .exe. Jeśli projekt ma już ikonę (np. `.ico` dla .exe albo PNG w zasobach), użyj jej (z `.ico` wybierz największy obraz i zapisz jako PNG). Jeśli projekt nie ma żadnej ikony, pomiń `icon` i napisz mi o tym w podsumowaniu.
   - `manual` wskazuje instrukcję użytkownika, którą AppUpdater wyświetla w sformatowanej postaci (tylko do odczytu). Umieść ją obok ikony jako `appupdater/instrukcja.md`: Markdown, UTF-8, po polsku, dla użytkownika, a nie dla programisty (do czego służy aplikacja, pierwsze uruchomienie, najważniejsze funkcje, gdzie są dane i ustawienia, typowe problemy). Jeśli projekt ma już instrukcję lub README dla użytkownika, oprzyj się na nim. Obsługiwane są: nagłówki, akapity, **pogrubienie**, *kursywa*, `kod`, listy (także zagnieżdżone i numerowane), bloki kodu, cytaty, tabele, linie poziome, linki http(s) i obrazki z plików w folderze `appupdater/` (ścieżki względne, np. `![Okno główne](okno.png)`). Surowy HTML nie jest obsługiwany.
   - `preserve` to lista wzorców (oddzielonych przecinkami) plików użytkownika w folderze aplikacji, które mają przetrwać aktualizację. Wzorce: `*` oznacza dowolne znaki w jednym katalogu, `**` dowolne znaki przez wiele katalogów, a nazwa katalogu obejmuje całą jego zawartość. Przykład: `preserve=config/**, data, *.db`.
5. **Dane użytkownika:** najlepiej, żeby aplikacja trzymała ustawienia, bazy i logi **poza** swoim folderem, np. w `%APPDATA%\<NazwaAplikacji>\`. Jeśli dziś zapisuje je w folderze aplikacji:
   - zaproponuj przeniesienie do `%APPDATA%\<NazwaAplikacji>\` z jednorazową migracją przy starcie (jeśli w starym miejscu są dane, a w nowym nie ma, skopiuj je),
   - albo, jeśli przeniesienie jest ryzykowne, wypisz te ścieżki w `preserve`.
   Nowa wersja nie może nadpisywać danych użytkownika domyślnymi plikami.
6. **Przenośność:** aplikacja nie może zależeć od ścieżki, w której leży, ani od nazwy swojego folderu. Ma używać ścieżek względnych do własnego katalogu i nie może korzystać z rejestru ani instalatora. AppUpdater w trakcie aktualizacji przenosi folder i zmienia jego nazwę.
7. **Uruchomiona aplikacja blokuje pliki.** Nie dodawaj procesów działających w tle po zamknięciu okna (zasobnik systemowy, usługi), chyba że już istnieją. Jeśli istnieją, napisz mi o tym.
8. **Opis zmian (opcjonalnie):** jeśli projekt ma changelog, niech budowanie tworzy obok zipa plik `<NazwaAplikacji>-<wersja>.txt` (UTF-8, zwykły tekst) z opisem zmian tej wersji. AppUpdater go wyświetli.

## Zadania

1. Przeanalizuj projekt i opisz mi krótko obecny sposób budowania i pakowania oraz miejsca, gdzie aplikacja zapisuje pliki.
2. Dostosuj budowanie tak, żeby jednym poleceniem (np. `mvnw package` albo skryptem `build-release.ps1`) powstawał w katalogu `release/` lub `target/` plik `<NazwaAplikacji>-<wersja>.zip` spełniający punkty 1–4 (oraz opcjonalnie `.txt` z punktu 8).
3. Zrealizuj punkt 5 (dane użytkownika) i ustaw właściwe `preserve`.
4. Zbuduj paczkę i sprawdź ją: rozpakuj zip do katalogu tymczasowego, sprawdź nazwy plików i zawartość `appupdater.properties`, a jeśli się da, uruchom .exe z tego katalogu.
5. Nie zmieniaj logiki biznesowej aplikacji poza tym, co wynika z tych wymagań. Nie publikuj niczego na serwer.
6. Na koniec napisz:
   - jakim poleceniem zbudować wydanie i gdzie leży gotowy zip,
   - jakie dane użytkownika znalazłeś i co z nimi zrobiłeś (przeniesione czy w `preserve`),
   - jak podnieść wersję przy następnym wydaniu,
   - co wymaga mojej decyzji albo ręcznego sprawdzenia.
