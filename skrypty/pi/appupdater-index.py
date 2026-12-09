#!/usr/bin/env python3
"""
appupdater-index.py - generuje index.json dla AppUpdatera.

Przegląda katalog z paczkami (domyślnie /srv/appupdater/files) o strukturze:

    files/
    ├── FilmKraker/
    │   ├── FilmKraker-1.0.6.zip
    │   ├── FilmKraker-1.0.7.zip
    │   └── FilmKraker-1.0.7.txt      (opcjonalny opis zmian)
    └── InnaApka/
        └── InnaApka-2.3.0.zip

i zapisuje files/index.json z najnowszą wersją każdej aplikacji oraz listą starszych wersji
("previous", od najnowszej - do wyboru w oknie "Instalacja"; starsze AppUpdatery ją ignorują):

    {"formatVersion": 1, "apps": [{"name": "FilmKraker", "version": "1.0.7",
      "file": "FilmKraker/FilmKraker-1.0.7.zip", "sha256": "...", "size": 123, "notes": "...",
      "previous": [{"version": "1.0.6", "file": "FilmKraker/FilmKraker-1.0.6.zip",
                    "sha256": "...", "size": 120, "notes": ""}]}]}

Zasady:
  - nazwa zipa musi mieć postać <NazwaKatalogu>-<wersja>.zip (wielkość liter bez znaczenia),
  - pliki zmienione w ciągu ostatnich --min-age sekund są pomijane (wgrywanie w toku),
  - każdy zip jest sprawdzany (testzip); uszkodzony jest pomijany (jako najnowsza brana jest poprzednia wersja),
  - wyniki (SHA-256, poprawność) są zapamiętywane w pliku cache, więc duże pliki
    nie są liczone przy każdym uruchomieniu,
  - index.json jest zapisywany atomowo i tylko wtedy, gdy się zmienił.

Porównywanie wersji jest takie samo jak w aplikacji AppUpdater (Version.java):
numerycznie, brakujące części = 0, wersja bez kwalifikatora (-beta) jest nowsza.

Uruchamiany co minutę przez systemd (appupdater-index.timer). Ręcznie:
    sudo systemctl start appupdater-index.service
    journalctl -u appupdater-index.service -n 50
"""

import argparse
import hashlib
import json
import os
import re
import sys
import time
import zipfile
from pathlib import Path

VERSION_REGEX = r"\d+(?:\.\d+)*(?:-[A-Za-z][0-9A-Za-z.]*)?"
ZIP_RE = re.compile(r"^(?P<name>.+)-(?P<version>" + VERSION_REGEX + r")\.zip$", re.IGNORECASE)
VERSION_RE = re.compile(r"^(\d+(?:\.\d+)*)(?:-([A-Za-z][0-9A-Za-z.]*))?$")
NOTES_MAX_CHARS = 20000


def log(message):
    print(message, flush=True)


def version_key(version):
    """Klucz sortowania zgodny z Version.compareTo w Javie."""
    m = VERSION_RE.match(version)
    numbers = [int(x) for x in m.group(1).split(".")]
    while numbers and numbers[-1] == 0:
        numbers.pop()
    qualifier = m.group(2)
    return (numbers, 1 if qualifier is None else 0, (qualifier or "").lower())


def check_zip(path):
    """Liczy SHA-256 i sprawdza integralność archiwum."""
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    try:
        with zipfile.ZipFile(path) as zf:
            if not zf.namelist():
                return {"ok": False, "error": "puste archiwum"}
            bad = zf.testzip()
            if bad is not None:
                return {"ok": False, "error": "uszkodzony plik w archiwum: " + bad}
    except (zipfile.BadZipFile, OSError) as e:
        return {"ok": False, "error": "niepoprawny zip: " + str(e)}
    return {"ok": True, "sha256": digest.hexdigest()}


def read_notes(zip_path):
    notes = zip_path.with_suffix(".txt")
    if not notes.is_file():
        return ""
    try:
        return notes.read_text(encoding="utf-8", errors="replace").strip()[:NOTES_MAX_CHARS]
    except OSError:
        return ""


def load_json(path, default):
    try:
        with open(path, encoding="utf-8") as f:
            return json.load(f)
    except (OSError, ValueError):
        return default


def write_atomic(path, text, mode=0o644):
    tmp = path.with_name("." + path.name + ".tmp")
    with open(tmp, "w", encoding="utf-8") as f:
        f.write(text)
    os.chmod(tmp, mode)
    os.replace(tmp, path)


def build_index(root, cache, min_age, verbose):
    now = time.time()
    new_cache = {}
    apps = []
    for app_dir in sorted(root.iterdir(), key=lambda p: p.name.lower()):
        if not app_dir.is_dir() or app_dir.name.startswith("."):
            continue
        candidates = []
        for f in app_dir.iterdir():
            if not f.is_file():
                continue
            m = ZIP_RE.match(f.name)
            if not m:
                continue
            if m.group("name").lower() != app_dir.name.lower():
                log(f"POMIJAM {app_dir.name}/{f.name}: nazwa pliku nie zgadza się z nazwą katalogu")
                continue
            st = f.stat()
            if now - st.st_mtime < min_age:
                log(f"POMIJAM {app_dir.name}/{f.name}: plik zmieniony przed chwilą (wgrywanie w toku?)")
                continue
            candidates.append((version_key(m.group("version")), m.group("version"), f, st))

        candidates.sort(key=lambda c: c[0], reverse=True)
        entry = None
        for _, version, f, st in candidates:
            rel = f"{app_dir.name}/{f.name}"
            cache_key = f"{rel}|{st.st_size}|{int(st.st_mtime)}"
            result = cache.get(cache_key)
            if result is None:
                if verbose:
                    log(f"Sprawdzam {rel}…")
                result = check_zip(f)
            new_cache[cache_key] = result
            if not result.get("ok"):
                log(f"POMIJAM {rel}: {result.get('error')}")
                continue
            version_entry = {
                "version": version,
                "file": rel,
                "sha256": result["sha256"],
                "size": st.st_size,
                "notes": read_notes(f),
            }
            if entry is None:
                # najnowsza poprawna wersja
                entry = {"name": app_dir.name, **version_entry, "previous": []}
                apps.append(entry)
                if verbose:
                    log(f"{app_dir.name}: {version}")
            else:
                # starsze wersje - do wyboru w oknie "Instalacja"
                entry["previous"].append(version_entry)
        if entry is None and verbose and not candidates:
            log(f"{app_dir.name}: brak paczek")
    return {"formatVersion": 1, "apps": apps}, new_cache


def main():
    parser = argparse.ArgumentParser(description="Generuje index.json dla AppUpdatera")
    parser.add_argument("--root", default="/srv/appupdater/files", help="katalog z paczkami")
    parser.add_argument("--cache", default=None,
                        help="plik cache (domyślnie $STATE_DIRECTORY/cache.json lub /var/lib/appupdater/cache.json)")
    parser.add_argument("--min-age", type=int, default=60,
                        help="pomijaj pliki zmienione w ciągu ostatnich N sekund (domyślnie 60)")
    parser.add_argument("-v", "--verbose", action="store_true")
    args = parser.parse_args()

    root = Path(args.root)
    if not root.is_dir():
        log(f"Brak katalogu {root}")
        return 1
    cache_path = Path(args.cache) if args.cache else \
        Path(os.environ.get("STATE_DIRECTORY", "/var/lib/appupdater")) / "cache.json"

    cache = load_json(cache_path, {})
    index, new_cache = build_index(root, cache, args.min_age, args.verbose)

    text = json.dumps(index, ensure_ascii=False, indent=2) + "\n"
    index_path = root / "index.json"
    old = index_path.read_text(encoding="utf-8") if index_path.is_file() else None
    if text != old:
        write_atomic(index_path, text)
        log(f"Zapisano {index_path}: " + ", ".join(f"{a['name']} {a['version']}" for a in index["apps"]))
    elif args.verbose:
        log("index.json bez zmian")

    if new_cache != cache:
        try:
            cache_path.parent.mkdir(parents=True, exist_ok=True)
            write_atomic(cache_path, json.dumps(new_cache, indent=1), 0o600)
        except OSError as e:
            log(f"Nie udało się zapisać cache {cache_path}: {e}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
