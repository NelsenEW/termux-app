package com.termux.app.shortcuts;

import android.app.Application;
import android.view.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class KittyKeyBindingsTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();
    private File file;
    private KittyKeyBindings bindings;
    private List<KittyKeyBindings.Action> actions;
    private KittyShortcutDispatcher dispatcher;
    private final int ctrlAlt = KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON;

    @Before public void setup() throws Exception {
        file = new File(temporary.getRoot(), ".termux/kitty.conf");
        bindings = new KittyKeyBindings(file);
        bindings.reload();
        actions = new ArrayList<>();
        dispatcher = new KittyShortcutDispatcher(bindings, actions::add);
    }

    private KeyEvent key(long time, int action, int code, int repeat, int meta) {
        return new KeyEvent(time, time + repeat, action, code, repeat, meta, 3, 0);
    }

    @Test public void browserAndBindingEditorHaveSeparateDefaults() {
        assertEquals(KittyKeyBindings.Action.BROWSER_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_B, 0, ctrlAlt)));
        assertEquals(KittyKeyBindings.Action.CONFIG_EDIT,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_B, 0, ctrlAlt | KeyEvent.META_SHIFT_ON)));
        assertTrue(dispatcher.handle(key(2, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_B, 0, ctrlAlt), true));
        assertTrue(dispatcher.handle(key(2, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_B, 0, 0), true));
        assertEquals(java.util.Collections.singletonList(KittyKeyBindings.Action.BROWSER_OPEN), actions);
    }

    @Test public void defaultsOpenPickerAndKeepPasteSeparate() {
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt)));
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_PASTE,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_ON | KeyEvent.META_SHIFT_ON)));
        assertNull(bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt | KeyEvent.META_SHIFT_ON)));
        assertNull(bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, KeyEvent.META_META_ON)));
    }

    @Test public void dedicatedPrintKeyCopiesScreenshotAndConsumesHeldKeyOnlyOnce() {
        KeyEvent down=key(70,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SYSRQ,0,0);
        assertTrue(dispatcher.handle(down,true));
        assertTrue(dispatcher.handle(down,true));
        assertTrue(dispatcher.handle(key(70,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_SYSRQ,1,0),true));
        assertTrue(dispatcher.handle(key(70,KeyEvent.ACTION_UP,KeyEvent.KEYCODE_SYSRQ,0,0),true));
        assertEquals(java.util.Collections.singletonList(KittyKeyBindings.Action.SCREENSHOT_COPY),actions);
        assertEquals(KittyKeyBindings.Action.SCREENSHOT_COPY,
            bindings.action(key(80,0,KeyEvent.KEYCODE_SYSRQ,0,KeyEvent.META_ALT_ON)));
        assertNull(bindings.action(key(90,0,KeyEvent.KEYCODE_SYSRQ,0,KeyEvent.META_CTRL_ON)));
    }

    @Test public void printAliasesCanBeRemovedWithoutSwallowingTheSystemKey() throws Exception {
        assertEquals(KittyKeyBindings.chord("print"),KittyKeyBindings.chord("sysrq"));
        assertEquals(KittyKeyBindings.chord("alt+printscreen"),KittyKeyBindings.chord("alt+sysrq"));
        bindings.save("# no shortcuts\n");
        assertFalse(dispatcher.handle(key(100,0,KeyEvent.KEYCODE_SYSRQ,0,0),true));
    }

    @Test public void sidedModifiersAndCapsLockDoNotChangeMatching() {
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN, bindings.action(key(1, 0,
            KeyEvent.KEYCODE_V, 0, KeyEvent.META_CTRL_LEFT_ON | KeyEvent.META_ALT_RIGHT_ON | KeyEvent.META_CAPS_LOCK_ON)));
    }

    @Test public void reloadReplacesOldBindingsWithoutRestartingDispatcher() throws Exception {
        bindings.save("bind ctrl+alt+d clipboard.open\n");
        assertFalse(dispatcher.handle(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), true));
        assertTrue(dispatcher.handle(key(2, 0, KeyEvent.KEYCODE_D, 0, ctrlAlt), true));
        Files.write(file.toPath(), "bind ctrl+alt+d clipboard.paste\n".getBytes(StandardCharsets.UTF_8));
        bindings.reload();
        dispatcher.handle(key(2, 1, KeyEvent.KEYCODE_D, 0, 0), true);
        dispatcher.handle(key(3, 0, KeyEvent.KEYCODE_D, 0, ctrlAlt), true);
        assertEquals(java.util.Arrays.asList(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            KittyKeyBindings.Action.CLIPBOARD_PASTE), actions);
    }

    @Test public void invalidReloadPreservesAllPreviouslyWorkingBindings() throws Exception {
        Files.write(file.toPath(), ("bind ctrl+alt+d clipboard.paste\n" +
            "bind ctrl+alt+v misspelled.action\n").getBytes(StandardCharsets.UTF_8));
        try { bindings.reload(); fail("Expected invalid configuration"); }
        catch (IllegalArgumentException error) { assertTrue(error.getMessage().startsWith("Line 2:")); }
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt)));
        assertNull(bindings.action(key(1, 0, KeyEvent.KEYCODE_D, 0, ctrlAlt)));
    }

    @Test public void editorRejectsInvalidSaveBeforeChangingFileOrActiveBindings() throws Exception {
        byte[] before = Files.readAllBytes(file.toPath());
        try { bindings.save("bind ctrl+alt+v nonexistent\n"); fail(); }
        catch (IllegalArgumentException expected) { }
        assertArrayEquals(before, Files.readAllBytes(file.toPath()));
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt)));
    }

    @Test public void parserRejectsDuplicateChordsEvenWhenModifierOrderDiffers() {
        try { KittyKeyBindings.parse("bind ctrl+alt+v clipboard.open\nbind alt+ctrl+v clipboard.paste"); fail(); }
        catch (IllegalArgumentException error) { assertTrue(error.getMessage().contains("Duplicate")); }
    }

    @Test public void parserRejectsTyposAndOrdinaryTyping() {
        for (String chord : new String[]{"v", "shift+v", "ctrl+wat+v", "ctrl+ctrl+v", "ctrl+alt+", "ctrl+ctrl_left"}) {
            try { KittyKeyBindings.parse("bind " + chord + " clipboard.open"); fail(chord); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void commentsEmptyFileAndNamedKeysAreSupported() throws Exception {
        bindings.save("# intentionally let every key reach tmux\n");
        assertFalse(dispatcher.handle(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), true));
        bindings.save("bind control+alt+f12 clipboard.open # comment\n");
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_F12, 0, ctrlAlt)));
    }

    @Test public void heldKeyAndDuplicateDeliveryOnlyRunOneAction() {
        KeyEvent down = key(100, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt);
        assertTrue(dispatcher.handle(down, true));
        assertTrue(dispatcher.handle(down, true));
        assertTrue(dispatcher.handle(key(100, 0, KeyEvent.KEYCODE_V, 1, ctrlAlt), true));
        assertTrue(dispatcher.handle(key(100, 0, KeyEvent.KEYCODE_V, 2, 0), true));
        assertTrue(dispatcher.handle(key(100, 1, KeyEvent.KEYCODE_V, 0, 0), true));
        assertEquals(1, actions.size());
    }

    @Test public void keyUpIsConsumedAfterReloadOrDisablingShortcuts() throws Exception {
        dispatcher.handle(key(100, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), true);
        bindings.save("");
        assertTrue(dispatcher.handle(key(100, 1, KeyEvent.KEYCODE_V, 0, 0), false));
        assertFalse(dispatcher.handle(key(101, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), false));
    }

    @Test public void returningFromPickerWithLostKeyUpAllowsNextPress() {
        assertTrue(dispatcher.handle(key(100, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), true));
        assertTrue(dispatcher.handle(key(200, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), true));
        assertEquals(2, actions.size());
    }

    @Test public void unboundAndDisabledKeysPassThroughWithoutActions() {
        assertFalse(dispatcher.handle(key(1, 0, KeyEvent.KEYCODE_Z, 0, ctrlAlt), true));
        assertFalse(dispatcher.handle(key(2, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt), false));
        assertFalse(dispatcher.handle(key(2, 1, KeyEvent.KEYCODE_V, 0, ctrlAlt), false));
        assertTrue(actions.isEmpty());
    }

    @Test public void aRepeatArrivingAfterFocusChangeDoesNotStartDictation() {
        assertTrue(dispatcher.handle(key(1, 0, KeyEvent.KEYCODE_SPACE, 3, ctrlAlt), true));
        assertTrue(actions.isEmpty());
    }

    @Test public void oversizedConfigurationIsRejectedWithoutLosingBindings() throws Exception {
        byte[] large = new byte[65537];
        java.util.Arrays.fill(large, (byte)' ');
        Files.write(file.toPath(), large);
        try { bindings.reload(); fail(); }
        catch (java.io.IOException expected) { }
        assertEquals(KittyKeyBindings.Action.CLIPBOARD_OPEN,
            bindings.action(key(1, 0, KeyEvent.KEYCODE_V, 0, ctrlAlt)));
    }
}
