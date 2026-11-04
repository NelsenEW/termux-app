from pathlib import Path
base=Path(__file__).resolve().parent.parent
lib=Path('/data/data/com.termyx/files/usr/glibc/lib/libc.so.6')
out=base/'runtime/lib/libc.so.6'
out.parent.mkdir(parents=True,exist_ok=True)
temporary=out.with_suffix('.local-new.so.6')
temporary.write_bytes(lib.read_bytes().replace(b'/data/data/com.termux/',b'/data/data/com.termyx/'))
temporary.chmod(0o755)
temporary.replace(out)

(base/'runtime/fonts.conf').write_text('<?xml version="1.0"?><!DOCTYPE fontconfig SYSTEM "fonts.dtd"><fontconfig><dir>/system/fonts</dir><dir>/data/data/com.termyx/files/usr/glibc/share/fonts</dir><cachedir>/data/data/com.termyx/files/home/.local/share/terminal-browser-local/cache/fontconfig</cachedir></fontconfig>')
