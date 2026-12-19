# v156 DECSET 1004 Focus Reporting hotfix (2026-12-19)

Termux Kitty (`com.termyx`) parsed DECSET 1004 (`DECSET_BIT_SEND_FOCUS_EVENTS = 0x100`) in
`TerminalEmulator`, but never emitted `\033[I` (focus-in) or `\033[O` (focus-out). Combined with
`tmux` continuously pushing status-bar ticks and agent redraws over Tailscale SSH, a backgrounded
phone session kept the LTE modem and `proot` awake continuously.

Fix:
- `TerminalEmulator.sendFocusEvent(boolean focused)`: when DECSET 1004 is set, writes `\033[I` or
  `\033[O` to `mSession`.
- `TermuxTerminalSessionActivityClient`:
  - `onStop()`: sends focus-out (`\033[O`) to all running sessions in `TermuxService`.
  - `onResume()`: sends focus-in (`\033[I`) to the current session.
  - `setCurrentSession()`: sends focus-out to the previous session and focus-in to the new session
    when visible.

Built on top of `~/Projects/termux-app-hotfix-v156-bytequeue.apk` (so the ByteQueue ANR fix is
preserved), patching only `classes15.dex` (`TerminalEmulator`) and `classes22.dex`
(`TermuxTerminalSessionActivityClient`), zipaligned and re-signed with the Termux Kitty key
(cert SHA-256 `130e8130…eddd`).
APK: `~/Projects/termux-app-hotfix-v156-focus.apk` (outside the repo; not committed).
