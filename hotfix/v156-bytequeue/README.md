# v156 ByteQueue ANR hotfix (2026-11-27)

Termux Kitty froze ("isn't responding", 9 ANRs 2026-11-13..27) during OSC 5522 image pastes.
All ANR traces: UI thread + KittyClipboard reply thread blocked in `ByteQueue.write`,
TermSessionOutputWriter blocked in `ByteQueue.read` on the SAME queue → lost wake-up.

Cause: upstream ByteQueue is single-producer/single-consumer and uses `notify()`. Kitty writes to
the terminal→process queue from two threads (UI keys/IME + OSC 5522 clipboard replies). A writer's
`notify()` can wake the other writer instead of the reader → all three wait forever.

Fix: `notifyAll()` + a write lock so each `write()` is atomic (no keystrokes inside an OSC packet).

JVM stress (`ByteQueueStress.java`, 2 writers + 1 reader, 4 KB queue, 100 rounds):
old = 95/100 deadlocked + keystrokes interleaved into packets; new = 0/100, no interleave.

The installed v156 has no matching source tree, so the hotfix APK is the v156 APK with only
`classes15.dex` replaced (only ByteQueue.smali differs), re-signed with the Termux Kitty key
(cert SHA-256 130e8130…eddd, from foodlink-pc2 ~/.local/share/termux-native-kitty/132/).
APK: ~/Projects/termux-app-hotfix-v156-bytequeue.apk (outside the repo; not committed).
