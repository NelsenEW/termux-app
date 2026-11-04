from hashlib import sha256
from pathlib import Path

base = Path(__file__).resolve().parent.parent
bundle = base / 'app/cli/dist/main.js'
original = bundle.read_text()
replacements = [
    ('command: ["/bin/sh", "-c", line]',
     'command: ["/data/data/com.termyx/files/usr/bin/sh", "-c", line]'),
    ('AGENT_BROWSER_SOCKET_DIR: AGENT_SOCKETS_DIR',
     'AGENT_BROWSER_SOCKET_DIR: process.env.TERMINAL_BROWSER_AGENT_SOCKET_DIR ?? AGENT_SOCKETS_DIR'),
    ('this.send({ type: "key", key: event.key, kind: "press", text: event.text, mods: event.mods ?? {} });',
     'this.send({ type: "key", key: event.key, kind: event.kind ?? "press", text: event.text, mods: event.mods ?? {} });\n          if (!event.kind) this.send({ type: "key", key: event.key, kind: "release", mods: event.mods ?? {} });'),
    ('key: external_exports.string(), text: external_exports.string().optional(), mods: Mods.optional() }),',
     'key: external_exports.string(), kind: external_exports.enum(["press", "repeat", "release"]).optional(), text: external_exports.string().optional(), mods: Mods.optional() }),'),
]
checksum = sha256(original.encode()).hexdigest()
if checksum == '6704d28b87bbc68d23d49e5a6a6754cfeb73028f274b68a882a682dcbd03e025':
    print('Pinned CLI already patched')
    raise SystemExit(0)
if checksum != 'a6f1fae9347782a3c158b6bd1e5ab7ef6a1b1aa1993c21eba39b4fc3bcbefd7a':
    raise SystemExit('CLI SHA-256 differs from pinned release; refusing patch')
patched = original
for before, after in replacements:
    if patched.count(before) != 1:
        raise SystemExit('Pinned CLI patch anchor is not unique')
    patched = patched.replace(before, after)
if sha256(patched.encode()).hexdigest() != '6704d28b87bbc68d23d49e5a6a6754cfeb73028f274b68a882a682dcbd03e025':
    raise SystemExit('Patched CLI SHA-256 differs; refusing write')
temporary = bundle.with_suffix('.local-new.js')
temporary.write_text(patched)
temporary.replace(bundle)
print('Pinned CLI patched')
