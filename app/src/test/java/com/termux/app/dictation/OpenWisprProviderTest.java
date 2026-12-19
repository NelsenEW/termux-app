package com.termux.app.dictation;

import android.app.Application;
import com.termux.app.TermuxActivity;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class OpenWisprProviderTest {
    @Test public void freshInstallUsesOpenWisprWithoutCloudAccount() throws Exception {
        TermuxActivity activity = Robolectric.buildActivity(TermuxActivity.class).get();
        activity.getSharedPreferences("kitty-dictation", 0).edit().clear().commit();
        KittyDictation dictation = new KittyDictation(activity);
        try {
            java.lang.reflect.Method selected = KittyDictation.class.getDeclaredMethod("usesOpenWispr");
            selected.setAccessible(true);
            assertEquals(true, selected.invoke(dictation));
            activity.getSharedPreferences("kitty-dictation", 0).edit().putBoolean("openwispr", false).commit();
            assertEquals(false, selected.invoke(dictation));
        } finally { dictation.close(); }
    }

    @Test public void canceledOperationDoesNotBindOrRequireInstalledProvider() throws Exception {
        OpenWisprTranscriber transcriber = new OpenWisprTranscriber();
        try {
            transcriber.prepare(RuntimeEnvironment.getApplication(), () -> true);
            fail("Canceled operation must not prepare the provider");
        } catch (java.io.IOException expected) {
            assertEquals("Local dictation was canceled", expected.getMessage());
        } finally { transcriber.cancel(); }
    }
}
