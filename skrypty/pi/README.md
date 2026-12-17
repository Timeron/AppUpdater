# Raspberry Pi – serwer aktualizacji dla AppUpdatera

## Jak to działa

```
 Ty (Total Commander)                Raspberry Pi                     Komputery z Windows
 ────────────────────   SFTP    ┌──────────────────────────┐  HTTP   ──────────────────────
 wgrywasz FilmKraker-1.0.7.zip ─▶│ /srv/appupdater/files/   │◀──────── AppUpdater pobiera
 (konto appupdaterftp)          │   FilmKraker/*.zip       │ (tylko   index.json i paczki
                                │   index.json  ◀── timer  │  odczyt)
                                └──────────────────────────┘
```

- **SFTP** (konto `appupdaterftp`, zamknięte w `/srv/appupdater`) – tylko do wgrywania.
- **nginx** – udostępnia `/srv/appupdater/files` przez HTTP tylko do odczytu i tylko w sieci lokalnej.
- **appupdater-index.py** – co minutę (timer systemd) tworzy `index.json` z najnowszą wersją każdej aplikacji,
  sumą SHA-256 i opisem zmian, a w polu `previous` – starsze wersje (do wyboru w oknie „Instalacja”).
  Pomija pliki w trakcie wgrywania i uszkodzone zipy.

## Pliki

| Plik | Co robi |
|---|---|
| `setup-sftp-appupdater.sh` | tworzy konto SFTP `appupdaterftp`, katalogi i chroot w SSH |
| `setup-http-appupdater.sh` | instaluje nginx i timer generujący `index.json` |
| `appupdater-index.py` | generator `index.json` (instalowany do `/usr/local/bin`) |

## Instalacja krok po kroku

1. **Skopiuj folder `skrypty/pi`** na Pi, np. przez Total Commandera jako `timeron` do `/home/timeron/appupdater-pi/`.
2. **Zaloguj się na Pi:**
   ```powershell
   ssh timeron@timeron-pi.local
   ```
3. **Konto SFTP** (zapyta o hasło dla `appupdaterftp`):
   ```bash
   cd ~/appupdater-pi
   sudo bash setup-sftp-appupdater.sh
   ```
4. **Serwer HTTP i `index.json`:**
   ```bash
   sudo bash setup-http-appupdater.sh
   ```
5. **Wyloguj się i zaloguj ponownie** (`exit`, potem znowu `ssh …`), żeby `timeron` dostał nową grupę.
6. **Test z Windows:**
   - w przeglądarce: <http://timeron-pi.local/index.json> → `{"formatVersion": 1, "apps": []}`
   - `sftp appupdaterftp@timeron-pi.local` → wchodzi do `/files`
   - `ssh appupdaterftp@timeron-pi.local` → odmowa (tak ma być)

## Publikowanie nowej wersji aplikacji

Najprościej: okno **Publikowanie** w AppUpdaterze (komputer, na którym budujesz aplikacje) samo wysyła paczki,
których nie ma jeszcze na serwerze. Loguje się kluczem SSH, który trzeba raz dodać na Pi (niżej).

Ręcznie:

1. Połącz się przez SFTP jako `appupdaterftp` (Total Commander).
2. Wgraj paczkę do `/files/<NazwaAplikacji>/<NazwaAplikacji>-<wersja>.zip`, np.
   `/files/FilmKraker/FilmKraker-1.0.7.zip`.
   Nazwa katalogu musi być taka sama jak początek nazwy zipa.
3. Opcjonalnie wgraj opis zmian jako `/files/FilmKraker/FilmKraker-1.0.7.txt` (UTF-8). AppUpdater go wyświetli.
4. Po około 1–2 minutach nowa wersja pojawi się w `index.json`.

Starsze zipy warto zostawić – w oknie „Instalacja” można zainstalować wybraną starszą wersję. Jeśli najnowszy okaże się uszkodzony, `index.json` wskaże poprzednią poprawną wersję.
Żeby wycofać wersję, usuń jej zip z serwera.

## Archiwa danych (`/srv/appupdater/archiwa`)

Okno „Archiwa” w AppUpdaterze wysyła zipy z danymi aplikacji do `/archiwa/<Nazwa>/` (dla konta SFTP; na Pi
`/srv/appupdater/archiwa`). Katalog leży poza `/files`, więc nginx go nie udostępnia. Tworzy go
`setup-sftp-appupdater.sh`; na już skonfigurowanym Pi wystarczy raz:

```bash
sudo install -d -m 2770 -o appupdaterftp -g appupdaterftp /srv/appupdater/archiwa
```

`2770`: zapis dla konta SFTP i grupy `appupdaterftp` (także `timeron`), inni użytkownicy Pi nie mają dostępu.

## Klucz SSH do publikowania z AppUpdatera

AppUpdater generuje na każdym komputerze deweloperskim osobny klucz (`%APPDATA%\AppUpdater\publish_ed25519`)
i kopiuje do schowka polecenie, które dopisuje klucz publiczny dla konta `appupdaterftp`. Wklej je na Pi
w sesji administratora (`ssh timeron@timeron-pi.local`). Polecenie wygląda tak:

```bash
sudo install -d -m 755 -o root -g root /srv/appupdater/.ssh \
  && echo 'ssh-ed25519 AAAA... appupdater-publish@KOMPUTER' | sudo tee -a /srv/appupdater/.ssh/authorized_keys > /dev/null \
  && sudo chown root:root /srv/appupdater/.ssh/authorized_keys && sudo chmod 644 /srv/appupdater/.ssh/authorized_keys
```

- `/srv/appupdater` to katalog domowy konta SFTP, a sshd czyta klucze przed zamknięciem konta w chroot.
  Nie trzeba zmieniać `sshd_config`.
- Plik należy do root, więc konto SFTP może go tylko czytać (widzi go jako `/.ssh`), a nie zmienić.
- Logowanie hasłem (np. z Total Commandera) działa dalej.
- Żeby odebrać dostęp komputerowi, usuń jego wiersz: `sudo nano /srv/appupdater/.ssh/authorized_keys`.

## Diagnostyka

```bash
journalctl -u appupdater-index.service -n 50      # logi generatora (co pominął i dlaczego)
sudo systemctl start appupdater-index.service     # wymuś odświeżenie index.json teraz
systemctl list-timers appupdater-index.timer      # kiedy następne uruchomienie
sudo -u appupdaterftp python3 /usr/local/bin/appupdater-index.py -v --min-age 0   # ręcznie, ze szczegółami
sudo tail -f /var/log/nginx/access.log            # kto pobiera
```

## Uwagi

- Nginx nasłuchuje na porcie 80. Jeśli na Pi działa już inny serwer WWW, zmień `HTTP_PORT` w
  `setup-http-appupdater.sh` i w AppUpdaterze ustaw adres np. `http://timeron-pi.local:8080/`.
- Dostęp HTTP jest ograniczony do adresów prywatnych (192.168.x.x itd.). Nie przekierowuj tego portu na routerze.
- Używaj nazw plików bez polskich znaków i spacji.
