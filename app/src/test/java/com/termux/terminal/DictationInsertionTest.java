package com.termux.terminal;

import android.app.Application;
import com.termux.app.dictation.DictationResult;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class DictationInsertionTest {
    private TerminalSession target, other;

    private TerminalSession session() {
        TerminalSessionClient client = (TerminalSessionClient) Proxy.newProxyInstance(
            TerminalSessionClient.class.getClassLoader(), new Class<?>[]{TerminalSessionClient.class},
            (proxy, method, args) -> {
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class) return 0;
                return null;
            });
        TerminalSession session = new TerminalSession("/bin/sh", "/", new String[0], new String[0], 100, client);
        session.mShellPid = 1;
        session.mEmulator = new TerminalEmulator(session, 10, 5, 2, 2, 100, client);
        return session;
    }

    @Before public void setup() { target = session(); other = session(); }

    @Test public void changedSessionOrLostFocusRetainsResultWithoutWriting() {
        DictationResult result = new DictationResult(target, "hello");
        assertFalse(result.insert(other, true));
        assertFalse(result.insert(target, false));
        assertEquals("hello", result.text());
        byte[] buffer = new byte[100];
        assertEquals(0, target.mTerminalToProcessIOQueue.read(buffer, false));
        assertEquals(0, other.mTerminalToProcessIOQueue.read(buffer, false));
    }

    @Test public void insertWritesOnlySanitizedTextAndCannotRepeat() {
        DictationResult result = new DictationResult(target, "hello\nworld\r\n");
        assertTrue(result.insert(target, true));
        byte[] buffer = new byte[100];
        int count = target.mTerminalToProcessIOQueue.read(buffer, false);
        assertEquals("hello world", new String(buffer, 0, count, StandardCharsets.UTF_8));
        assertFalse(result.insert(target, true));
    }

    @Test public void closedSessionCannotReceiveTranscript() {
        DictationResult result = new DictationResult(target, "hello");
        target.mShellPid = -1;
        assertFalse(result.insert(target, true));
        assertEquals("hello", result.text());
    }
}
