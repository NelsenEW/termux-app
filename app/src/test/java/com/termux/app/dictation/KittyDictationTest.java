package com.termux.app.dictation;

import android.app.Application;
import android.view.KeyEvent;
import com.termux.app.TermuxActivity;
import java.lang.reflect.Field;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class KittyDictationTest {
    @Test public void browserBackgroundFailureIsRetainedUntilReturning() throws Exception {
        TermuxActivity activity = Robolectric.buildActivity(TermuxActivity.class).get();
        KittyDictation dictation = new KittyDictation(activity);
        try {
            java.lang.reflect.Method fail = KittyDictation.class.getDeclaredMethod("fail", long.class, String.class);
            fail.setAccessible(true);
            fail.invoke(dictation, 0L, "Sign-in save failed");
            Field deferred = KittyDictation.class.getDeclaredField("deferredError");
            deferred.setAccessible(true);
            assertEquals("Sign-in save failed", deferred.get(dictation));
            dictation.cancel();
            assertNull(deferred.get(dictation));
        } finally { dictation.close(); }
    }

    @Test public void cancelConsumesHeldEscapeUntilReleaseThenReturnsItToTerminal() throws Exception {
        TermuxActivity activity = Robolectric.buildActivity(TermuxActivity.class).get();
        KittyDictation dictation = new KittyDictation(activity);
        try {
            Field state = KittyDictation.class.getDeclaredField("state");
            state.setAccessible(true);
            for (Object value : state.getType().getEnumConstants())
                if (value.toString().equals("TRANSCRIBING")) state.set(dictation, value);
            assertTrue(dictation.key(new KeyEvent(100, 100, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 0)));
            assertTrue(dictation.key(new KeyEvent(100, 110, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 1)));
            assertFalse(dictation.key(new KeyEvent(150, 150, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 0)));
            assertFalse(dictation.key(new KeyEvent(150, 160, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 1)));
            assertFalse(dictation.key(new KeyEvent(150, 170, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ESCAPE, 0)));
            assertFalse(dictation.key(new KeyEvent(200, 200, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ESCAPE, 0)));
        } finally { dictation.close(); }
    }
}
