#!/data/data/com.termux/files/usr/bin/bash
# Pinned local browser for com.termyx. Never replaces desktop/SSH browser profiles.
set -euo pipefail
SETUP_SOURCE="$(cd -- "$(dirname -- "$0")" && pwd)"
BASE="$HOME/.local/share/terminal-browser-local"
HELPERS=(install-glibc.sh install-ubuntu.sh prepare-runtime.py patch-elf.sh patch-cli.py legacy-tty.py terminal-browser-local)
if [ "${1:-}" = --check-source ]; then
  for required in bash python3 node; do command -v "$required" >/dev/null || { echo "Missing $required" >&2; exit 1; }; done
  for helper in "${HELPERS[@]}"; do test -f "$SETUP_SOURCE/$helper" || { echo "Missing $helper" >&2; exit 1; }; done
  for helper in setup-local-browser.sh install-glibc.sh install-ubuntu.sh patch-elf.sh terminal-browser-local; do bash -n "$SETUP_SOURCE/$helper"; done
  python3 - "$SETUP_SOURCE" <<'PY'
from pathlib import Path
import sys
base=Path(sys.argv[1])
for name in ['prepare-runtime.py','patch-cli.py','legacy-tty.py']:
    compile((base/name).read_text(),str(base/name),'exec')
PY
  for script in "$SETUP_SOURCE"/surfingkeys/scripts/*.mjs "$SETUP_SOURCE"/surfingkeys/scripts/*.js "$SETUP_SOURCE"/surfingkeys/scripts/*.cjs; do node --check "$script"; done
  node "$SETUP_SOURCE/surfingkeys/scripts/verify-vendor.mjs"
  echo 'Local browser source checks passed'
  exit 0
fi
if [ "${1:-}" = --check ]; then
  test -x "$HOME/.local/bin/terminal-browser-local" || { echo 'Local browser is not installed' >&2; exit 1; }
  exec "$HOME/.local/bin/terminal-browser-local" --check
fi
if [ "$#" -ne 0 ]; then echo 'Usage: setup-local-browser.sh [--check-source|--check]' >&2; exit 1; fi
if [ ! -d /data/data/com.termyx/files/usr ] || [ ! "${HOME:-/missing}" -ef /data/data/com.termyx/files/home ] || [ ! "${PREFIX:-/missing}" -ef /data/data/com.termyx/files/usr ]; then echo 'This runtime requires the com.termyx Termux Kitty app' >&2; exit 1; fi
export LD_LIBRARY_PATH="$PREFIX/lib"
export PATH="$PREFIX/bin:$PATH"
case "$(uname -m)" in aarch64|arm64) ;; *) echo 'ARM64 phone required' >&2; exit 1;; esac
if [ -x "$BASE/app/electron/pixel" ]; then
  echo 'Local browser exists; refusing to overwrite its runtime. Use --check.'
  exit 0
fi
for required in curl tar xz dpkg-deb sha256sum python3 node; do command -v "$required" >/dev/null || { echo "Install required Termux command: $required" >&2; exit 1; }; done
for helper in "${HELPERS[@]}"; do test -f "$SETUP_SOURCE/$helper" || { echo "Missing helper: $helper" >&2; exit 1; }; done
node "$SETUP_SOURCE/surfingkeys/scripts/verify-vendor.mjs"
mkdir -p "$BASE/source" "$BASE/downloads" "$BASE/app" "$HOME/.local/bin" "$PREFIX/etc/apt/sources.list.d"
if [ "$SETUP_SOURCE" != "$BASE/source" ]; then
  for helper in "${HELPERS[@]}"; do cp "$SETUP_SOURCE/$helper" "$BASE/source/$helper"; done
  mkdir -p "$BASE/source/surfingkeys"
  cp -R "$SETUP_SOURCE/surfingkeys/." "$BASE/source/surfingkeys/"
fi
ARCHIVE="$BASE/downloads/terminal-browser-linux-arm64.tar.gz"
curl -fL --retry 3 'https://github.com/RchrdAriza/terminal-browser-termux/releases/download/v0.13.4-termux.3/terminal-browser-linux-arm64.tar.gz' -o "$ARCHIVE"
echo "1dd3a7870d1e6f87e0f73f00cd634f4f23c9f795276e01c4ba0bc46d17e26994  $ARCHIVE" | sha256sum -c -
tar -xzf "$ARCHIVE" -C "$BASE/app" --strip-components 1
if [ ! -f "$PREFIX/etc/apt/sources.list.d/glibc.list" ]; then pkg install -y glibc-repo; fi
bash "$BASE/source/install-glibc.sh"
bash "$BASE/source/install-ubuntu.sh"
python3 "$BASE/source/prepare-runtime.py"
bash "$BASE/source/patch-elf.sh"
python3 "$BASE/source/patch-cli.py"
node "$BASE/source/surfingkeys/scripts/patch-local.mjs" "$BASE/app"
install -m 755 "$BASE/source/terminal-browser-local" "$HOME/.local/bin/terminal-browser-local"
"$HOME/.local/bin/terminal-browser-local" --check
printf '%s\n' 'Local browser with Surfingkeys ready: terminal-browser-local open https://example.com.'
