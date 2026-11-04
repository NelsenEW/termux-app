#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
BASE=/data/data/com.termyx/files/home/.local/share/terminal-browser-local
GLIBC=/data/data/com.termyx/files/usr/glibc
LOADER="$GLIBC/lib/ld-linux-aarch64.so.1"
python3 - "$BASE" <<'CHECK'
import os, sys
from pathlib import Path
base = Path(sys.argv[1]).resolve()
for process in Path('/proc').glob('[0-9]*'):
    try:
        executable = Path(os.readlink(process / 'exe')).resolve()
    except (OSError, RuntimeError):
        continue
    if executable.is_relative_to(base / 'app'):
        raise SystemExit('A local browser process is running; refusing ELF changes')
CHECK
patch() { env -u LD_PRELOAD LD_LIBRARY_PATH="$GLIBC/lib" "$LOADER" "$GLIBC/bin/patchelf" "$@"; }
LIBS="\$ORIGIN:$BASE/runtime/lib:$BASE/ubuntu/usr/lib/aarch64-linux-gnu:$GLIBC/lib"
for binary in pixel chrome_crashpad_handler; do
  patch --set-interpreter "$LOADER" "$BASE/app/electron/$binary"
  patch --remove-rpath "$BASE/app/electron/$binary"
  patch --force-rpath --set-rpath "$LIBS" "$BASE/app/electron/$binary"
done
patch --remove-rpath "$BASE/ubuntu/usr/lib/aarch64-linux-gnu/libpulse.so.0"
patch --force-rpath --set-rpath "\$ORIGIN/pulseaudio:\$ORIGIN:$GLIBC/lib" "$BASE/ubuntu/usr/lib/aarch64-linux-gnu/libpulse.so.0"

patch --set-interpreter "$LOADER" "$BASE/app/agent-browser/bin/agent-browser"
patch --force-rpath --set-rpath "$BASE/runtime/lib:$BASE/ubuntu/usr/lib/aarch64-linux-gnu:$GLIBC/lib" "$BASE/app/agent-browser/bin/agent-browser"
