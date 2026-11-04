package com.termux.app.shortcuts;

import android.app.Application;
import android.view.KeyEvent;
import com.termux.view.TerminalView;
import com.termux.view.TerminalViewClient;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class KittyShortcutInputTest {
    @Test public void pickerShortcutIsConsumedBeforeInputMethodPasteCanHandleIt() {
        List<KittyKeyBindings.Action> actions = new ArrayList<>();
        KittyShortcutDispatcher dispatcher = new KittyShortcutDispatcher(
            new KittyKeyBindings(new File("unused.conf")), actions::add);
        TerminalView view = new TerminalView(RuntimeEnvironment.getApplication(), null);
        TerminalViewClient client = (TerminalViewClient) Proxy.newProxyInstance(
            TerminalViewClient.class.getClassLoader(), new Class<?>[]{TerminalViewClient.class},
            (proxy, method, args) -> {
                if (method.getName().equals("onKeyPreIme")) return dispatcher.handle((KeyEvent) args[0], true);
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == float.class) return 1f;
                return null;
            });
        view.setTerminalViewClient(client);
        KeyEvent down = new KeyEvent(10, 10, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_V, 0,
            KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON);
        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_V, down));
        assertEquals(java.util.Collections.singletonList(KittyKeyBindings.Action.CLIPBOARD_OPEN), actions);
        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_V,
            new KeyEvent(10, 11, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_V, 0)));
        assertFalse(view.onKeyPreIme(KeyEvent.KEYCODE_Z,
            new KeyEvent(20, 20, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0)));
    }
    @Test public void browserShortcutIsConsumedBeforeForegroundTerminalInput() {
        List<KittyKeyBindings.Action> actions = new ArrayList<>();
        KittyShortcutDispatcher dispatcher = new KittyShortcutDispatcher(
            new KittyKeyBindings(new File("unused.conf")), actions::add);
        TerminalView view = new TerminalView(RuntimeEnvironment.getApplication(), null);
        TerminalViewClient client = (TerminalViewClient) Proxy.newProxyInstance(
            TerminalViewClient.class.getClassLoader(), new Class<?>[]{TerminalViewClient.class},
            (proxy, method, args) -> {
                if (method.getName().equals("onKeyPreIme")) return dispatcher.handle((KeyEvent) args[0], true);
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == float.class) return 1f;
                return null;
            });
        view.setTerminalViewClient(client);
        KeyEvent down = new KeyEvent(10, 10, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_B, 0,
            KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON);
        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_B, down));
        assertEquals(java.util.Collections.singletonList(KittyKeyBindings.Action.BROWSER_OPEN), actions);
        assertTrue(view.onKeyPreIme(KeyEvent.KEYCODE_B,
            new KeyEvent(10, 11, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_B, 0)));
        assertFalse(view.onKeyPreIme(KeyEvent.KEYCODE_Z,
            new KeyEvent(20, 20, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_Z, 0)));
    }
}
