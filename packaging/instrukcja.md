# AppUpdater – instrukcja

AppUpdater sprawdza, czy na serwerze są nowsze wersje Twoich aplikacji, i aktualizuje je jednym kliknięciem.
Aplikacje leżą w jednym folderze (np. `C:\Aplikacje`), każda w osobnym podkatalogu.

## Pierwsze uruchomienie

1. Otwórz **Ustawienia**.
2. Wskaż **folder z aplikacjami** i **adres serwera** (np. `http://timeron-pi.local/`).
3. Kliknij **Testuj połączenie**, a potem **Zapisz**.

## Sprawdzanie i aktualizacja

Kliknij **Sprawdź aktualizacje**. Status każdej aplikacji pokazuje kolorowa plakietka:

| Status | Znaczenie |
|:-------|:----------|
| Dostępna aktualizacja | Na serwerze jest nowsza wersja |
| Aktualna | Masz najnowszą wersję |
| Nie zainstalowana | Aplikacja jest tylko na serwerze |
| Brak na serwerze | Aplikacja jest tylko na tym komputerze |

- **Aktualizuj zaznaczoną** – aktualizuje aplikację zaznaczoną w tabeli.
- **Aktualizuj wszystkie** – aktualizuje wszystkie aplikacje z nową wersją.
- **Przywróć poprzednią wersję** – wraca do kopii zapasowej zrobionej przy ostatniej aktualizacji.
- **Instalacja** – lista aplikacji z serwera, których nie masz jeszcze na komputerze. Zaznacz jedną lub kilka
  (Ctrl, Shift) i kliknij **Zainstaluj zaznaczone**. Domyślnie instalowana jest najnowsza wersja; starszą wybierzesz
  w kolumnie **Wersja**. Postęp pobierania i rozpakowywania widać przy każdej aplikacji.

> Przed aktualizacją zamknij aktualizowaną aplikację. Twoje dane (wskazane przez autora aplikacji)
> zostają zachowane, a poprzednia wersja trafia do kopii zapasowej.

## Gdy coś się nie uda

Okno błędu opisuje przyczynę, np. że aplikacja jest uruchomiona albo plik jest zablokowany.
Przycisk **Pokaż log** otwiera plik logów w Notatniku. W logu jest przebieg aktualizacji, instalacji
i publikowania oraz szczegóły techniczne błędów. W oknie **Instalacja** przyczynę błędu widać też
w szczegółach zaznaczonej aplikacji.

Plik logów to `%APPDATA%\AppUpdater\appupdater.log`. Otworzysz go też w **Ustawieniach** (wiersz „Plik logów”).
Przydaje się, gdy zgłaszasz problem.

## Archiwa danych

Okno **Archiwa** wysyła na Raspberry Pi zipy z danymi aplikacji, np. kopie baz danych. Wskaż folder z archiwami
i kliknij **Sprawdź**. Najnowsze archiwum każdej aplikacji (★, według daty utworzenia pliku) jest zaznaczone,
jeśli nie ma go jeszcze na serwerze. Nazwę aplikacji bierze się z początku nazwy pliku, np. `FilmKraker-2026-12-17.zip`.
Kliknij **Wyślij zaznaczone**. Za pierwszym razem trzeba raz utworzyć katalog na Pi – okno samo poda polecenie.

## Instrukcje aplikacji

Jeśli aplikacja ma instrukcję, zaznacz ją i kliknij **Instrukcja** albo kliknij dwukrotnie jej wiersz.

## Powiadomienia o nowych wersjach

W **Ustawieniach** możesz włączyć agenta. Działa w zasobniku systemowym i co ustawiony czas sprawdza serwer.
Aby startował razem z Windows, kliknij w Ustawieniach **Ustaw…** przy „Start z Windows” i przeciągnij
zaznaczony `AppUpdaterAgent.exe` do otwartego folderu Autostart z wciśniętym **Alt**. Aby wyłączyć - usuń ten skrót. Kliknięcie powiadomienia otwiera AppUpdatera z zaznaczoną aplikacją.

## Motyw

Przycisk ze *słońcem* lub *księżycem* na pasku narzędzi przełącza motyw jasny i ciemny.

---

Problemy i pomysły: <https://github.com/Timeron/AppUpdater>
