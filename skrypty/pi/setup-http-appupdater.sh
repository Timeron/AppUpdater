#!/usr/bin/env bash
# =============================================================================
#  setup-http-appupdater.sh
#  Serwer HTTP (nginx, tylko odczyt) + automatyczny index.json dla AppUpdatera
# =============================================================================
#
#  URUCHAMIAĆ PO setup-sftp-appupdater.sh (korzysta z utworzonego tam
#  użytkownika i katalogu /srv/appupdater/files).
#
#  CO ROBI TEN SKRYPT
#  ------------------
#  1. Instaluje nginx i python3.
#  2. Konfiguruje nginx tak, żeby udostępniał /srv/appupdater/files pod
#     http://<host>/ - TYLKO DO ODCZYTU i TYLKO dla adresów z sieci lokalnej
#     (10.x, 172.16-31.x, 192.168.x, link-local IPv6). Domyślna strona nginx
#     jest wyłączana. Pliki ukryte (zaczynające się od kropki) są niedostępne.
#  3. Instaluje generator /usr/local/bin/appupdater-index.py oraz timer
#     systemd, który co minutę odświeża /srv/appupdater/files/index.json.
#     Generator działa jako użytkownik appupdaterftp (nie root).
#
#  JAK URUCHOMIĆ
#  -------------
#  W katalogu, do którego skopiowałeś cały folder skrypty/pi:
#      sudo bash setup-http-appupdater.sh
#
#  TEST
#  ----
#      curl http://localhost/index.json              (na Pi)
#      http://timeron-pi.local/index.json            (w przeglądarce na Windows)
#      journalctl -u appupdater-index.service -n 30  (logi generatora)
#
#  Skrypt można uruchamiać wielokrotnie (np. po zmianie konfiguracji).
# =============================================================================

set -euo pipefail

# ----------------------------- KONFIGURACJA ----------------------------------
SFTP_USER="appupdaterftp"
DATA_DIR="/srv/appupdater/files"
HTTP_PORT="80"
NGINX_SITE="/etc/nginx/sites-available/appupdater"
INDEX_SCRIPT="/usr/local/bin/appupdater-index.py"
# -----------------------------------------------------------------------------

SCRIPT_DIR="$(cd "$(dirname "$(readlink -f "$0")")" && pwd)"

if [[ ${EUID} -ne 0 ]]; then
    echo "Ten skrypt trzeba uruchomić jako root: sudo bash $0" >&2
    exit 1
fi
if ! id "${SFTP_USER}" &>/dev/null || [[ ! -d "${DATA_DIR}" ]]; then
    echo "Brak użytkownika ${SFTP_USER} lub katalogu ${DATA_DIR}." >&2
    echo "Najpierw uruchom: sudo bash setup-sftp-appupdater.sh" >&2
    exit 1
fi
if [[ ! -f "${SCRIPT_DIR}/appupdater-index.py" ]]; then
    echo "Brak pliku ${SCRIPT_DIR}/appupdater-index.py - skopiuj cały folder skrypty/pi." >&2
    exit 1
fi

echo "==> 1/4 Instalacja nginx i python3"
apt-get update -qq
DEBIAN_FRONTEND=noninteractive apt-get install -y -qq nginx python3 > /dev/null

echo "==> 2/4 Konfiguracja nginx (${NGINX_SITE})"
cat > "${NGINX_SITE}" <<EOF
# AppUpdater - paczki aplikacji, tylko do odczytu, tylko sieć lokalna
# (wygenerowane przez setup-http-appupdater.sh)
server {
    listen ${HTTP_PORT} default_server;
    listen [::]:${HTTP_PORT} default_server;
    server_name _;

    root ${DATA_DIR};
    charset utf-8;
    server_tokens off;

    # tylko sieć lokalna
    allow 127.0.0.1;
    allow ::1;
    allow 10.0.0.0/8;
    allow 172.16.0.0/12;
    allow 192.168.0.0/16;
    allow fe80::/10;
    allow fc00::/7;
    deny all;

    # pliki ukryte (np. tymczasowy .index.json.tmp)
    location ~ /\. {
        deny all;
    }

    # spis wersji - zawsze świeży
    location = /index.json {
        add_header Cache-Control "no-cache";
    }

    # lista plików w przeglądarce (wygodne do podglądu)
    location / {
        autoindex on;
        autoindex_exact_size off;
        autoindex_localtime on;
    }
}
EOF
ln -sf "${NGINX_SITE}" /etc/nginx/sites-enabled/appupdater
rm -f /etc/nginx/sites-enabled/default
nginx -t
systemctl enable --now nginx > /dev/null
systemctl reload nginx

echo "==> 3/4 Generator index.json (${INDEX_SCRIPT})"
install -m 755 "${SCRIPT_DIR}/appupdater-index.py" "${INDEX_SCRIPT}"

cat > /etc/systemd/system/appupdater-index.service <<EOF
[Unit]
Description=AppUpdater - generowanie index.json

[Service]
Type=oneshot
User=${SFTP_USER}
Group=${SFTP_USER}
StateDirectory=appupdater
UMask=0022
Nice=10
IOSchedulingClass=idle
ExecStart=/usr/bin/python3 ${INDEX_SCRIPT} --root ${DATA_DIR}
EOF

cat > /etc/systemd/system/appupdater-index.timer <<EOF
[Unit]
Description=AppUpdater - odświeżanie index.json co minutę

[Timer]
OnBootSec=1min
OnUnitActiveSec=1min
AccuracySec=10s

[Install]
WantedBy=timers.target
EOF

systemctl daemon-reload
systemctl enable --now appupdater-index.timer > /dev/null

echo "==> 4/4 Pierwsze wygenerowanie index.json"
systemctl start appupdater-index.service
journalctl -u appupdater-index.service -n 5 --no-pager || true

echo
echo "Gotowe."
echo "  Spis wersji:   http://$(hostname).local/index.json"
echo "  Lista plików:  http://$(hostname).local/"
echo "Nowe paczki wgrywaj przez SFTP do /files/<NazwaAplikacji>/<NazwaAplikacji>-<wersja>.zip"
echo "index.json odświeży się automatycznie w ciągu ok. 2 minut."
