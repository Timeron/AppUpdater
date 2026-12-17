# AppUpdater

Aplikacja dla Windows, która utrzymuje aktualne wersje moich programów na kilku komputerach.

Programy nie mają instalatora: każdy leży w osobnym podkatalogu wspólnego folderu, np. `C:\Aplikacje\FilmKraker\`.
Nowe wersje wgrywam na domowy serwer (Raspberry Pi). AppUpdater porównuje wersje lokalne z wersjami na serwerze
i na żądanie podmienia programy na nowsze.

## Funkcje

- **Przegląd aplikacji:** wykrywa programy w folderze z aplikacjami i ich wersje
  (z pliku `appupdater.properties` albo z nazwy pliku `Nazwa-1.0.6.exe`).
- **Sprawdzanie aktualizacji:** porównuje wersje lokalne z listą `index.json` na serwerze. Wersje porównywane są
  liczbowo (`1.0.10 > 1.0.9`), a wersja bez kwalifikatora jest nowsza niż z kwalifikatorem (`1.0.7 > 1.0.7-beta`).
- **Bezpieczna aktualizacja:**
  - sprawdza, czy aplikacja nie jest uruchomiona,
  - pobiera paczkę i weryfikuje rozmiar oraz sumę SHA-256; gdy serwer przez 30 s nie przyśle żadnych danych
    (np. Raspberry Pi zniknie z sieci w trakcie), pobieranie jest przerywane, a niepełny plik usuwany,
  - rozpakowuje ją do katalogu tymczasowego i podmienia folder przez zmianę nazwy,
  - zachowuje pliki użytkownika wskazane w `preserve`,
  - w razie błędu zostawia nienaruszoną starą wersję.
- **Instalacja nowych aplikacji:** okno „Instalacja” pokazuje aplikacje z serwera, których nie ma jeszcze w folderze
  z aplikacjami. Domyślnie instaluje najnowszą wersję; w kolumnie „Wersja” można wybrać starszą (lista `previous`
  w `index.json`). Każda aplikacja ma pasek postępu pobierania i rozpakowywania; można zaznaczyć kilka naraz.
- **Kopia zapasowa:** poprzednia wersja każdej aplikacji jest zachowywana. Przycisk „Przywróć poprzednią wersję” cofa aktualizację.
- **Samoaktualizacja:** jeśli na serwerze jest nowsza wersja AppUpdatera, program pokazuje pasek z przyciskiem
  „Zaktualizuj AppUpdatera”. Po kliknięciu sam się podmienia i uruchamia ponownie.
- **Ustawienia na każdym komputerze osobno:** folder z aplikacjami, adres serwera i motyw są zapisywane w
  `%APPDATA%\AppUpdater\config.properties`.
- **Publikowanie (komputer deweloperski):** okno „Publikowanie” porównuje paczki `Nazwa-1.2.3.zip` z wybranego
  folderu z plikami na serwerze i wysyła przez SFTP te, których tam jeszcze nie ma, do właściwego katalogu.
- **Archiwa danych:** okno „Archiwa” wysyła zipy z danymi aplikacji (np. kopie baz danych) z wybranego folderu
  do `/archiwa/<Nazwa>/` na Pi – poza serwerem HTTP. Domyślnie zaznacza najnowsze archiwum każdej aplikacji.
- **Agent powiadomień (opcjonalny):** ikona w zasobniku systemowym (start razem z Windows przez skrót w Autostarcie),
  sprawdza serwer przy uruchomieniu i potem co ustawiony czas (domyślnie raz na dobę), i pokazuje powiadomienie
  o nowych wersjach. Kliknięcie powiadomienia
  otwiera AppUpdatera z zaznaczoną aplikacją do aktualizacji. Włączany w Ustawieniach.
- **Plik logów:** `%APPDATA%\AppUpdater\appupdater.log` zapisuje aktualizacje, instalacje, przywrócenia,
  publikowanie, samoaktualizację i błędy z pełnym stosem wywołań. Okno i agent piszą do tego samego pliku
  (znaczniki `[okno]`, `[agent]`, `[samoaktualizacja]`). Po 1 MB plik przechodzi do `appupdater.log.1`.
  Okna błędów mają przycisk „Pokaż log”, a Ustawienia wiersz „Plik logów”. Komunikaty błędów plikowych
  (brak dostępu, plik zajęty, uszkodzony ZIP) są opisane po polsku zamiast samej ścieżki.
- **Motyw ciemny (domyślny) lub jasny:** wybór w oknie Ustawień. Na Windows 10/11 ciemny jest też pasek tytułu okna.

## Architektura

```
 Komputer deweloperski           Raspberry Pi (sieć domowa)                Komputery z Windows
 ─────────────────────   SFTP   ┌──────────────────────────────┐   HTTP   ───────────────────
 Nazwa-1.0.7.zip  ─────────────▶│ /srv/appupdater/files/       │◀───────── AppUpdater
 (Total Commander,              │   FilmKraker/*.zip, *.txt    │  (tylko   pobiera index.json
  konto appupdaterftp)          │   AppUpdater/*.zip           │  odczyt)  i paczki zip
                                │   index.json  ◀── timer 1 min│
                                └──────────────────────────────┘
```

- **SFTP** (konto `appupdaterftp`, zamknięte w chroot) służy tylko do wgrywania nowych wersji.
- **nginx** udostępnia paczki przez HTTP tylko do odczytu i tylko w sieci lokalnej. AppUpdater nie zna żadnego hasła.
- **`appupdater-index.py`** (timer systemd co minutę) tworzy `index.json` z najnowszą wersją każdej aplikacji,
  jej sumą SHA-256 i opisem zmian oraz listą starszych wersji (`previous`, do okna „Instalacja”).
  Pomija pliki w trakcie wgrywania i uszkodzone zipy. Po zmianie skryptu zainstaluj go na Pi ponownie
  (`sudo install -m 755 appupdater-index.py /usr/local/bin/`).

Szczegóły konfiguracji serwera: [`skrypty/pi/README.md`](skrypty/pi/README.md).

## Szybki start

### 1. Serwer (Raspberry Pi)

Skopiuj folder `skrypty/pi` na Pi i uruchom:

```bash
sudo bash setup-sftp-appupdater.sh    # konto SFTP + katalogi
sudo bash setup-http-appupdater.sh    # nginx + automatyczny index.json
```

Sprawdź w przeglądarce: <http://timeron-pi.local/index.json>.

### 2. AppUpdater (Windows)

```bat
deploy.bat
```

Rozpakuj `target\release\AppUpdater-<wersja>.zip` (np. do `C:\Aplikacje\`) i uruchom `AppUpdater.exe`.
Na docelowym komputerze nie trzeba instalować Javy, bo jest wbudowana w paczkę.
Przy pierwszym uruchomieniu wskaż folder z aplikacjami i adres serwera (domyślnie `http://timeron-pi.local/`).

### 3. Publikowanie nowej wersji aplikacji

**Z AppUpdatera (zalecane):**
1. Kliknij „Publikowanie” i wskaż folder, do którego trafiają gotowe paczki (`Nazwa-1.2.3.zip`, opcjonalnie
   `Nazwa-1.2.3.txt` z opisem zmian; mogą też leżeć w podfolderach, np. `Wydania\FilmKraker\`).
2. Za pierwszym razem kliknij „Wygeneruj klucz”. Polecenie dla Pi trafi do schowka: wklej je w terminalu Pi
   (`ssh timeron@timeron-pi.local`). Szczegóły: [`skrypty/pi/README.md`](skrypty/pi/README.md#klucz-ssh-do-publikowania-z-appupdatera).
3. Kliknij „Sprawdź”, a potem „Wyślij zaznaczone”. Nowe wersje są zaznaczone od razu. Starsze wersje, których nie ma
   na serwerze, zaznacz ręcznie albo przyciskiem „Zaznacz starsze” – trafią do listy `previous` (okno „Instalacja”),
   a najnowsza wersja na serwerze się nie zmieni.

Wysyłana jest tylko najnowsza wersja każdej aplikacji z folderu i tylko wtedy, gdy na serwerze nie ma tej
ani nowszej wersji. Plik jest wgrywany pod tymczasową nazwą i przemianowywany na końcu, więc serwer nigdy nie
udostępni niekompletnego zipa. Do połączenia służy wbudowany w Windows klient OpenSSH (`sftp.exe`) i osobny klucz
SSH bez hasła; hasło konta SFTP nie jest nigdzie zapisywane.

**Ręcznie** (np. Total Commander): wgraj przez SFTP (konto `appupdaterftp`) do katalogu `/files/<Nazwa>/`:

- `<Nazwa>-<wersja>.zip`, np. `/files/FilmKraker/FilmKraker-1.0.7.zip`,
- opcjonalnie `<Nazwa>-<wersja>.txt` z opisem zmian (UTF-8).

Po 1–2 minutach nowa wersja pojawi się w `index.json`, a AppUpdater zobaczy ją po kliknięciu „Sprawdź aktualizacje”.

### 4. Archiwa danych aplikacji

Okno **Archiwa** przechowuje na Pi kopie danych aplikacji (bazy danych itp.) spakowane do ZIP. Aplikacja nie musi
być zarządzana przez AppUpdater.

- **Nazwa aplikacji** to początek nazwy pliku, do pierwszej cyfry po `-`, `_`, spacji lub kropce:
  `FilmKraker-2026-12-17.zip` i `FilmKraker_20261217.zip` → `FilmKraker`, `Safe.zip` → `Safe`.
- **Najnowsze archiwum** aplikacji to to o najpóźniejszej dacie utworzenia pliku (przy remisie – o „największej”
  nazwie). Jest oznaczone ★ i zaznaczone do wysłania, jeśli nie ma go na serwerze; starsze można dołączyć
  przyciskiem „Zaznacz starsze”.
- Pliki trafiają do `/archiwa/<Nazwa>/<plik>.zip` (na Pi: `/srv/appupdater/archiwa`). Katalog nie jest
  udostępniany przez nginx, więc archiwów nie da się pobrać przez przeglądarkę. Plik o tej samej nazwie, ale innym
  rozmiarze, jest oznaczony „Inny plik na serwerze” – wysłanie go nadpisze (po potwierdzeniu).
- Serwer, użytkownik i klucz SSH są te same co w oknie „Publikowanie”.
- **Jednorazowo** trzeba utworzyć katalog na Pi. Przycisk „Kopiuj polecenie dla Pi” (okno pokazuje je też samo,
  gdy katalogu brakuje) kopiuje do schowka:
  ```bash
  sudo install -d -m 2770 -o appupdaterftp -g appupdaterftp /srv/appupdater/archiwa
  ```
  Wklej je w sesji `ssh timeron@timeron-pi.local`. Nowe instalacje Pi tworzą ten katalog w `setup-sftp-appupdater.sh`.

## Wymagania dla aktualizowanych aplikacji

Każda aplikacja publikowana na serwerze musi spełniać kilka zasad:

1. **Paczka:** `<Nazwa>-<wersja>.zip`, wersja `X.Y.Z` (opcjonalnie `-kwalifikator`, np. `2.0.0-beta1`).
   Bez spacji i polskich znaków w nazwach plików.
2. **Zawartość:** kompletny folder aplikacji (pliki bezpośrednio w zipie albo w jednym katalogu głównym).
3. **Plik uruchomieniowy:** `<Nazwa>.exe` w głównym katalogu aplikacji, bez wersji w nazwie, żeby skróty działały
   po aktualizacji. Starsza konwencja `<Nazwa>-<wersja>.exe` też jest rozpoznawana.
4. **Plik `appupdater.properties`** (wymagany, gdy wersji nie ma w nazwie .exe):
   ```properties
   name=FilmKraker
   version=1.0.7
   exe=FilmKraker.exe
   icon=appupdater/icon.png
   manual=appupdater/instrukcja.md
   preserve=config/**, data, *.db
   ```
   `icon` (opcjonalne) to ikona aplikacji w PNG (kwadrat, najlepiej 256×256), trzymana w osobnym folderze
   `appupdater/` w paczce. AppUpdater pokazuje ją na liście aplikacji w głównym oknie oraz w oknie „Publikowanie”
   (tam czyta z zipa tylko ten jeden plik).
   `manual` (opcjonalne) to instrukcja użytkownika w Markdown, obok ikony. Bez wpisu AppUpdater i tak szuka
   `appupdater/instrukcja.md`. Instrukcję otwiera przycisk „Instrukcja” albo dwuklik w wiersz aplikacji:
   osobne okno, tylko do odczytu, z formatowaniem (nagłówki, listy, tabele, kod, cytaty, linki, obrazki z folderu
   aplikacji). Linki http(s) otwierają się w przeglądarce; obrazki z internetu nie są pobierane.
   `preserve` to pliki użytkownika, które mają przetrwać aktualizację. Wzorce: `*` oznacza dowolne znaki w jednym
   katalogu, `**` dowolne znaki przez wiele katalogów, a nazwa katalogu obejmuje całą jego zawartość.
5. **Dane użytkownika:** najlepiej trzymać je poza folderem aplikacji (np. `%APPDATA%\<Nazwa>\`).
   AppUpdater podmienia cały folder, więc wszystko, czego nie ma w paczce ani w `preserve`, zniknie.
6. **Przenośność:** aplikacja nie może zależeć od ścieżki, w której leży, ani używać rejestru czy instalatora.

Gotowe polecenie dla agenta AI, który dostosuje do tych zasad inny projekt:
[`docs/prompt-dla-agenta.md`](docs/prompt-dla-agenta.md).

## Budowanie i wersje AppUpdatera

Wymagania: JDK 22+ (z `jpackage`), Windows 10/11.

| Polecenie | Działanie |
|---|---|
| `deploy.bat` | buduje bieżącą wersję z `pom.xml` |
| `deploy.bat patch` | podnosi wersję `1.2.3 → 1.2.4` i buduje |
| `deploy.bat minor` | podnosi wersję `1.2.3 → 1.3.0` i buduje |
| `deploy.bat major` | podnosi wersję `1.2.3 → 2.0.0` i buduje |
| `deploy.bat 1.5.0` | ustawia podaną wersję (musi być wyższa) i buduje |

`deploy.bat` uruchamia testy, tworzy przez `jpackage` plik `AppUpdater.exe` z ikoną i wbudowaną Javą
(wersja jest w `appupdater.properties` i we właściwościach pliku, ale nie w nazwie, więc skróty działają po aktualizacji),
dodaje `appupdater.properties` i pakuje całość do `target\release\AppUpdater-<wersja>.zip`.
Na koniec kopiuje zip do wspólnego folderu wydań `C:\__Programowanie\__Projekty\__Releases` (inny folder: zmienna
środowiskowa `RELEASES_DIR`) - stamtąd okno „Publikowanie” wyśle go na serwer.

Okno ma oszczędne ustawienia Javy (`--java-options` w `deploy.bat`): Serial GC, sterta od 16 do 256 MB
oddawana systemowi po odśmiecaniu, tylko kompilator C1 i mniejsze stosy wątków. W pomiarze na 1.0.15 pamięć
prywatna spadła z ok. 196 do 121 MB, liczba wątków z 53 do 36, a czas procesora przy starcie o połowę.

Żeby wydać nową wersję AppUpdatera:
1. Uruchom `deploy.bat patch`.
2. Wyślij zip na serwer: „Publikowanie” z folderem `__Releases` albo ręcznie do `/files/AppUpdater/`.
3. Zrób commit zmiany wersji w `pom.xml`.

Zainstalowane AppUpdatery zaktualizują się same.

### Samoaktualizacja – jak działa

Działający program nie może podmienić własnych plików, więc:
1. AppUpdater pobiera i weryfikuje paczkę, a potem rozpakowuje ją obok swojego folderu (`.appupdater\staging`).
2. Uruchamia skrypt `selfupdate.ps1` i się zamyka.
3. Skrypt czeka na zamknięcie programu, przenosi stary folder do `.appupdater\backup`, wstawia nowy i uruchamia nową wersję.
   W razie błędu przywraca starą wersję i pokazuje komunikat. Przebieg zapisuje we wspólnym pliku logów `%APPDATA%\AppUpdater\appupdater.log`.

Skrypt jest uruchamiany przez WMI (`Win32_Process.Create`). Launcher z `jpackage` trzyma aplikację w obiekcie
zadania (job object), który zabija procesy potomne przy zamknięciu programu, więc zwykły proces potomny zginąłby razem z nim.

Samoaktualizacja działa tylko w wersji zbudowanej przez `deploy.bat`, a nie przy uruchomieniu z IDE.

### Agent powiadomień – jak działa

- Agent to `AppUpdaterAgent.exe` w folderze AppUpdatera: ten sam program (argument `--agent`), bez okna,
  z ikoną w zasobniku (AWT `SystemTray`). Ma osobne, oszczędne ustawienia Javy
  ([`packaging/AppUpdaterAgent.properties`](packaging/AppUpdaterAgent.properties)): Serial GC, sterta do 64 MB,
  tylko kompilator C1. Między sprawdzeniami zajmuje ok. 64 MB pamięci prywatnej (domyślne ustawienia Javy: ~370 MB)
  i praktycznie nie używa procesora. Połączenie HTTP jest zamykane po każdym sprawdzeniu.
- Włącza się go w Ustawieniach („Powiadamiaj o nowych wersjach”). Tam też ustawia się, co ile ma sprawdzać serwer
  (od 15 minut do 7 dni, domyślnie 1 dzień), osobno na każdym komputerze. Zmiana działa od razu, bez restartu agenta:
  następne sprawdzenie liczy się od ostatniego udanego.
  AppUpdater uruchamia wtedy agenta (przez Eksploratora, jak dwuklik) przy każdym swoim starcie.
- **Start z Windows** ustawia użytkownik: przycisk „Ustaw…” w Ustawieniach otwiera folder Autostart
  (`shell:startup`) i folder programu z zaznaczonym `AppUpdaterAgent.exe` - wystarczy przeciągnąć go z Alt
  (albo prawym przyciskiem → „Utwórz skróty tutaj”). Wyłączenie = usunięcie skrótu. Ustawienia pokazują stan
  (rozpoznają też wpis `AppUpdaterAgent` w kluczu `Run` ze starszych wersji). AppUpdater celowo nie dopisuje się
  do autostartu sam: antywirusy (np. AVG, IDP.Generic) blokują programy i skrypty, które to robią.
- Pierwsze sprawdzenie następuje zaraz po uruchomieniu (czyli przy starcie Windows), potem co ustawiony czas.
  O każdej wersji agent powiadamia raz. Gdy serwer jest niedostępny (np. poza domem albo sieć nie jest jeszcze
  gotowa po zalogowaniu), nic nie pokazuje, ponawia próbę co 15 minut, a stan widać w podpowiedzi ikony.
- Kliknięcie powiadomienia lub ikony otwiera AppUpdatera z argumentem `--select=<Nazwa>`: program sprawdza
  aktualizacje i zaznacza tę aplikację. Menu ikony (prawy przycisk): Otwórz, Sprawdź teraz, Zamknij agenta.
- Po wyłączeniu w Ustawieniach agent zamyka się sam w ciągu kilkunastu sekund (skrót w Autostarcie zostaje,
  ale agent od razu się zamknie; po przeniesieniu folderu skrót trzeba utworzyć ponownie).
  Samoaktualizacja zamyka agenta przed podmianą plików, a nowa wersja uruchamia go ponownie.
- Przy włączonym trybie „Nie przeszkadzać” Windows nie pokazuje dymków, tylko odkłada je do centrum powiadomień.

Działa tylko w wersji zbudowanej przez `deploy.bat`.

### Uruchomienie podczas programowania

```bat
mvnw.cmd javafx:run     REM uruchomienie aplikacji
mvnw.cmd test           REM testy jednostkowe
```

## Struktura projektu

```
├── deploy.bat                          budowanie .exe i paczki zip, podbijanie wersji
├── packaging/
│   ├── AppUpdater.ico                  ikona pliku .exe
│   └── version.ps1                     odczyt i zmiana wersji w pom.xml
├── docs/prompt-dla-agenta.md           polecenie dostosowujące inne aplikacje
├── skrypty/
│   ├── pi/                             konfiguracja serwera (SFTP, nginx, index.json)
│   └── ikona/GenerujIkone.java         generator ikony
└── src/main/java/com/timeron/appupdater/
    ├── Launcher.java                   start: okno albo agent (--agent)
    ├── AppUpdaterApplication.java      start JavaFX
    ├── TrayAgent.java                  agent powiadomień w zasobniku
    ├── AgentControl.java               uruchamianie agenta, folder Autostart
    ├── PublishDialog.java              okno publikowania paczek na serwer
    ├── MainController.java             okno główne
    ├── SettingsDialog.java             okno ustawień
    └── core/                           logika bez interfejsu
        ├── LocalAppScanner.java        wykrywanie aplikacji i wersji w folderze
        ├── UpdateServerClient.java     pobieranie index.json i paczek (HTTP, SHA-256)
        ├── AppInstaller.java           instalacja, podmiana, kopia zapasowa
        ├── SelfUpdater.java            samoaktualizacja AppUpdatera
        ├── PublishScanner.java         paczki do publikacji w folderze
        ├── PublishPlan.java            co wysłać (porównanie z serwerem)
        ├── SftpPublisher.java          wysyłanie przez sftp.exe
        ├── PublishKey.java             klucz SSH do publikowania
        ├── AppStatus.java              porównanie wersji lokalnych i na serwerze
        ├── Version.java                numer wersji i porównywanie
        └── Json.java                   minimalny parser JSON
```

Technologie: Java 22, JavaFX 21, Maven. Poza JavaFX projekt nie ma zależności: HTTP, SHA-256, zip i JSON obsługuje sam JDK.
Serwer: Raspberry Pi OS, OpenSSH, nginx, Python 3.
