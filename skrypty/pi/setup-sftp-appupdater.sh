#!/usr/bin/env bash
# =============================================================================
#  setup-sftp-appupdater.sh
#  Konfiguracja konta SFTP dla aplikacji AppUpdater na Raspberry Pi
# =============================================================================
#
#  CO ROBI TEN SKRYPT
#  ------------------
#  1. Tworzy użytkownika SFTP (domyślnie: appupdaterftp) bez powłoki
#     (/usr/sbin/nologin), więc może on łączyć się tylko przez SFTP,
#     a nie przez zwykłe SSH.
#  2. Tworzy katalog chroot /srv/appupdater oraz katalog na dane
#     /srv/appupdater/files.
#       - /srv/appupdater        -> właściciel root, 755 (wymóg OpenSSH:
#                                   katalog chroot nie może być zapisywalny
#                                   przez nikogo poza root)
#       - /srv/appupdater/files  -> właściciel appupdaterftp, tu użytkownik
#                                   może czytać/zapisywać, tworzyć podkatalogi
#  3. (opcjonalnie, SHARED_GROUP_ACCESS=yes) Daje kontu administratora
#     (timeron) prawo zapisu do /files przez wspólną grupę + bit setgid,
#     żeby pliki wgrywane przez oba konta były wzajemnie edytowalne.
#  4. Dopisuje na KOŃCU /etc/ssh/sshd_config blok "Match User", który:
#       - zamyka użytkownika w chroot (widzi /srv/appupdater jako "/"),
#       - wymusza internal-sftp i startuje w katalogu /files,
#       - blokuje terminal, przekierowanie portów i X11.
#     Przed zmianą robi kopię zapasową sshd_config, a po zmianie sprawdza
#     składnię (sshd -t). Przy błędzie przywraca kopię i NIE restartuje SSH,
#     więc nie odetnie Ci dostępu.
#
#  CO WIDZI UŻYTKOWNIK SFTP
#  ------------------------
#     /          = /srv/appupdater        (tylko odczyt)
#     /files/... = /srv/appupdater/files  (odczyt i zapis, z podkatalogami)
#     /archiwa/..= /srv/appupdater/archiwa (archiwa danych, poza HTTP)
#     reszta systemu plików jest niewidoczna
#
#  WYMAGANIA
#  ---------
#  - Raspberry Pi OS / Debian z zainstalowanym OpenSSH (ssh.service)
#  - uruchomienie jako root (sudo)
#
#  JAK URUCHOMIĆ
#  -------------
#  1. Skopiuj ten plik na Pi (np. Total Commander / SFTP do /home/timeron).
#  2. Zaloguj się:      ssh timeron@timeron-pi.local
#  3. Uruchom:          sudo bash setup-sftp-appupdater.sh
#  4. Podaj hasło dla nowego użytkownika, gdy skrypt o nie poprosi.
#     (Hasło celowo NIE jest zapisane w tym pliku - plik jest w repozytorium.)
#  5. NIE zamykaj bieżącej sesji SSH, dopóki nie sprawdzisz logowania
#     z drugiego okna.
#
#  TEST (z Windows, PowerShell)
#  ----------------------------
#     sftp appupdaterftp@timeron-pi.local   -> powinno wejść do /files
#     ssh  appupdaterftp@timeron-pi.local   -> powinno odmówić (brak powłoki)
#
#  UWAGI
#  -----
#  - Nazwa użytkownika: Debian domyślnie NIE akceptuje wielkich liter
#    (np. "appUpdaterFTP" -> "invalid user name"). Stąd małe litery.
#    Jeśli bardzo chcesz wielkie litery, zmień SFTP_USER i dodaj do
#    useradd flagę --badname.
#  - Blok Match jest dopisywany na końcu sshd_config, a nie do
#    /etc/ssh/sshd_config.d/ - pliki z .d/ są wczytywane na początku
#    i blok Match mógłby "połknąć" późniejsze ustawienia globalne.
#  - Skrypt można uruchomić ponownie: istniejący użytkownik i istniejący
#    blok Match nie zostaną zduplikowane.
#  - Po dodaniu timeron do grupy trzeba się wylogować i zalogować ponownie,
#    żeby nowa grupa zaczęła działać.
#  - To konto służy do WGRYWANIA nowych wersji (np. z Total Commandera).
#    Aplikacja AppUpdater pobiera paczki przez HTTP (tylko odczyt) -
#    patrz setup-http-appupdater.sh - i nie potrzebuje tego hasła.
# =============================================================================

set -euo pipefail

# ----------------------------- KONFIGURACJA ----------------------------------
SFTP_USER="appupdaterftp"           # login konta SFTP
CHROOT_DIR="/srv/appupdater"        # katalog chroot (widziany jako "/")
DATA_DIR="${CHROOT_DIR}/files"      # katalog z danymi (widziany jako "/files")
ARCHIVE_DIR="${CHROOT_DIR}/archiwa" # archiwa danych aplikacji (widziany jako "/archiwa", poza HTTP)
ADMIN_USER="timeron"                # konto administratora Pi
SHARED_GROUP_ACCESS="yes"           # yes = timeron też może zapisywać w /files
SSHD_CONFIG="/etc/ssh/sshd_config"
# -----------------------------------------------------------------------------

if [[ ${EUID} -ne 0 ]]; then
    echo "Ten skrypt trzeba uruchomić jako root: sudo bash $0" >&2
    exit 1
fi

echo "==> 1/4 Użytkownik ${SFTP_USER}"
if id "${SFTP_USER}" &>/dev/null; then
    echo "    Użytkownik już istnieje - pomijam tworzenie."
else
    # -M: bez katalogu domowego, -s nologin: brak powłoki
    useradd -M -d "${CHROOT_DIR}" -s /usr/sbin/nologin "${SFTP_USER}"
    echo "    Ustaw hasło dla ${SFTP_USER}:"
    passwd "${SFTP_USER}"
fi

echo "==> 2/4 Katalogi ${CHROOT_DIR} i ${DATA_DIR}"
mkdir -p "${DATA_DIR}"
# katalog chroot: root i 755 - wymóg OpenSSH
chown root:root "${CHROOT_DIR}"
chmod 755 "${CHROOT_DIR}"
# katalog z danymi: należy do użytkownika SFTP
chown "${SFTP_USER}:${SFTP_USER}" "${DATA_DIR}"
chmod 755 "${DATA_DIR}"
# archiwa danych (okno "Archiwa"): tylko konto SFTP i jego grupa
install -d -m 2770 -o "${SFTP_USER}" -g "${SFTP_USER}" "${ARCHIVE_DIR}"

if [[ "${SHARED_GROUP_ACCESS}" == "yes" ]]; then
    echo "==> 3/4 Wspólna grupa: ${ADMIN_USER} -> grupa ${SFTP_USER}"
    usermod -aG "${SFTP_USER}" "${ADMIN_USER}"
    chown -R "${SFTP_USER}:${SFTP_USER}" "${DATA_DIR}"
    chmod -R g+rwX "${DATA_DIR}"
    # setgid: nowe pliki/katalogi dziedziczą grupę
    find "${DATA_DIR}" -type d -exec chmod g+s {} +
    SFTP_UMASK="0002"   # pliki tworzone przez SFTP z zapisem dla grupy
else
    echo "==> 3/4 Wspólna grupa wyłączona - pomijam."
    SFTP_UMASK="0022"
fi

echo "==> 4/4 Konfiguracja SSH (${SSHD_CONFIG})"
if grep -qE "^[[:space:]]*Match[[:space:]]+User[[:space:]]+${SFTP_USER}([[:space:]]|$)" "${SSHD_CONFIG}"; then
    echo "    Blok 'Match User ${SFTP_USER}' już istnieje - nie dopisuję."
    echo "    (Jeśli chcesz go zmienić, edytuj ręcznie: sudo nano ${SSHD_CONFIG})"
else
    BACKUP="${SSHD_CONFIG}.bak-$(date +%Y%m%d-%H%M%S)"
    cp -p "${SSHD_CONFIG}" "${BACKUP}"
    echo "    Kopia zapasowa: ${BACKUP}"

    cat >> "${SSHD_CONFIG}" <<EOF

# --- AppUpdater SFTP (dodane przez setup-sftp-appupdater.sh) ---
Match User ${SFTP_USER}
    ChrootDirectory ${CHROOT_DIR}
    ForceCommand internal-sftp -d /files -u ${SFTP_UMASK}
    PasswordAuthentication yes
    AllowTcpForwarding no
    X11Forwarding no
    PermitTTY no
EOF

    if ! sshd -t; then
        echo "!!! Błąd w konfiguracji SSH - przywracam kopię zapasową." >&2
        cp -p "${BACKUP}" "${SSHD_CONFIG}"
        exit 1
    fi
fi

# sprawdzenie składni także przy ponownym uruchomieniu
sshd -t
systemctl restart ssh
echo "    SSH zrestartowany."

echo
echo "Gotowe. Przetestuj z innego okna (nie zamykaj tej sesji):"
echo "    sftp ${SFTP_USER}@$(hostname).local"
echo "    ssh  ${SFTP_USER}@$(hostname).local   (powinno odmówić)"
if [[ "${SHARED_GROUP_ACCESS}" == "yes" ]]; then
    echo "Pamiętaj: ${ADMIN_USER} musi się wylogować i zalogować ponownie, żeby nowa grupa zadziałała."
fi
