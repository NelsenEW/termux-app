# Local terminal-browser in Termux Kitty

Kitty v153 can open a browser inside a dedicated local terminal with **Ctrl+Alt+B**.
**Ctrl+Alt+Shift+B** opens the binding editor. Existing `~/.termux/kitty.conf`
files are preserved; adopt these bindings and reload with Ctrl+Alt+R:

```text
bind ctrl+alt+b browser.open
bind ctrl+alt+shift+b config.edit
```

The browser runs Chromium locally on the phone. This setup targets the ARM64
`com.termyx` app and physical `/data/data/com.termyx/files` paths. The launcher is
`~/.local/bin/terminal-browser-local`; the shortcut selects an existing terminal
launched with that executable or creates one named Browser.

## Install

Run these commands from a checkout of this repository inside Termux Kitty:

```sh
pkg install python nodejs curl xz-utils
bash scripts/terminal-browser-local/setup-local-browser.sh --check-source
bash scripts/terminal-browser-local/setup-local-browser.sh
```

Node 22.13 or newer is required for TypeScript stripping. The installer downloads
[pinned terminal-browser v0.13.4-termux.3](https://github.com/RchrdAriza/terminal-browser-termux/releases/tag/v0.13.4-termux.3)
and verifies archive SHA-256
`1dd3a7870d1e6f87e0f73f00cd634f4f23c9f795276e01c4ba0bc46d17e26994`.
It installs glibc dependencies through the Termux glibc package repository and
fetches missing ARM64 libraries from Ubuntu Noble over HTTPS, checking each
package against its package-index SHA-256. These libraries are extracted under
the browser directory. Android's own libc is unchanged.

The installer creates `~/.local/share/terminal-browser-local/` with isolated
`app`, `source`, `runtime`, `ubuntu`, configuration, cache and browser data.
It patches the downloaded runtime for this app's physical package paths, writes
font configuration using Android's system fonts, and installs the launcher.
An existing runtime is left in place; rerunning setup does not overwrite or
upgrade it. The ELF patch helper also refuses changes while a local browser
process is running. There is no global process shutdown or Chrome profile import.

To check the installed runtime without changing it:

```sh
bash scripts/terminal-browser-local/setup-local-browser.sh --check
```

Before installing v153, the browser can be opened from an ordinary local terminal:

```sh
terminal-browser-local open https://example.com
```

## Surfingkeys

The helpers bundle the stock Surfingkeys **1.19.2** distribution, its MIT license,
and hashes for all **275 files** in `surfingkeys/provenance.json`. The original
copy came through an existing private fork; installation does not access that
fork or require GitHub credentials. Preparation adds Electron API shims and a
local authenticated bridge for browser tabs. Runtime bridge credentials are
created inside the private browser data directory.

At daemon startup, the browser reads an existing personal profile from
`~/.config/surfingkeys/surfingkeys.js`. Set
`TERMINAL_BROWSER_SURFINGKEYS_CONFIG` in the launcher's environment to use another
local file. Profiles are never copied into this repository or overwritten by
setup. With no profile file, the bundled default settings apply, with `gt` mapped
to the tab chooser. A changed profile takes effect on the next browser daemon
start; keep open work before restarting it.

| Keys | Action |
| --- | --- |
| `j`, `k` | Scroll down and up |
| `gg`, `G` | Go to the top and bottom |
| `f` | Show link hints |
| `/` | Find on the page |
| `i` | Focus an input |
| `gt` or `T` | Show the tab chooser |
| `E`, `R` | Previous and next tab |
| Escape | Cancel hints, find, insert mode or the tab chooser |

Personal profiles can change these mappings or exclude particular sites.
Electron does not provide every Chrome extension API; browsing, scrolling,
hints, find and tab navigation are the validated subset.

## Input and rendering

The installed Android terminal sends legacy Escape and does not report key
releases. A small PTY relay converts an isolated Escape byte after 35 ms into
an explicit Escape event. Other CSI sequences, Alt chords and UTF-8 pass through;
terminal size changes and termination signals are forwarded. Serialized Chromium
keyboard dispatch supplies key releases and directs input into Surfingkeys'
focused iframe.

Actual terminal input tests confirmed one `j` scrolls 70 pixels and stops,
Escape removes hints, closes find and the tab chooser, and exits insert mode
without typing subsequent navigation keys into an input. The relay regression
check covers UTF-8, Alt and CSI transparency, Escape, resize and signal cleanup:

```sh
python3 scripts/terminal-browser-local/relay-check.py
```

This is an experimental Linux compatibility runtime. The current port runs
Chromium with `--no-sandbox` and `--disable-gpu`; Android's Adreno GPU is not
accelerated by this setup. Local browsing removes the SSH transport from the
page-rendering path. Sustained video frame rate and GPU acceleration have not
been verified. [Electron's offscreen rendering documentation](https://www.electronjs.org/docs/latest/tutorial/offscreen-rendering)
describes the rendering and pixel-copy tradeoffs.

The source check is safe to run on a workstation with Bash, Python 3 and Node:
it checks helper syntax and every vendored file hash. No APK, runtime binary,
personal profile, credential, browser history or generated extension instance
is tracked here. Do not run individual patch helpers against a live browser;
use the setup entry point for a fresh installation.
