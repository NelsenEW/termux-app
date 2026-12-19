package com.termux.shared.termux.shell;

import com.termux.shared.termux.TermuxConstants;
import java.io.File;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import org.junit.Test;
import static org.junit.Assert.*;

public class NativeBrowserLaunchTest {
    @Test public void launchesPhysicalShellAndPreservesUrlArguments() {
        String physical = new File(TermuxConstants.TERMUX_FILES_DIR_PATH).getParent();
        TermuxCompatibility.Launch launch = TermuxCompatibility.nativeBrowser(
            "/data/data/com.termux/files/home/.local/bin/terminal-browser-local",
            "/data/data/com.termux/files/home",
            new String[]{"terminal-browser-local", "https://example.com/?q=com.termux", "--no-merge"},
            new String[]{"HOME=/data/data/com.termux/files/home",
                "LD_PRELOAD=/data/data/com.termux/files/usr/lib/libtermux-exec.so",
                "PROOT_LOADER=/old/loader", "PROOT_NO_SECCOMP=1", "TERM=xterm-kitty"});
        assertEquals(physical + "/files/usr/bin/sh", launch.executable);
        assertEquals(physical + "/files/home", launch.cwd);
        assertArrayEquals(new String[]{launch.executable,
            physical + "/files/home/.local/bin/terminal-browser-local",
            "https://example.com/?q=com.termux", "--no-merge"}, launch.arguments);
        Map<String, String> env = new HashMap<>();
        for (String item : launch.environment) {
            int i = item.indexOf('='); env.put(item.substring(0, i), item.substring(i + 1));
        }
        assertEquals(physical + "/files/usr", env.get("PYTHONHOME"));
        assertEquals(physical + "/files/usr/lib", env.get("LD_LIBRARY_PATH"));
        assertEquals("xterm-kitty", env.get("TERM"));
        assertFalse(env.containsKey("LD_PRELOAD"));
        assertFalse(env.containsKey("PROOT_LOADER"));
        assertFalse(env.containsKey("PROOT_NO_SECCOMP"));
    }
}
