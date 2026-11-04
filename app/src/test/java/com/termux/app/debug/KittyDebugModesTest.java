package com.termux.app.debug;

import android.Manifest;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.provider.Settings;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class KittyDebugModesTest {
    private Application context;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        Shadows.shadowOf(context).grantPermissions(Manifest.permission.WRITE_SECURE_SETTINGS);
    }
    private int usb() { return Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0); }
    private int wireless() { return Settings.Global.getInt(context.getContentResolver(), "adb_wifi_enabled", 0); }

    @Test public void bankingStopsBothTransportsAndDeveloperCanRestartWithoutAdb() {
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
        Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 1);
        KittyDebugModes.apply(context, false);
        assertEquals(0, usb()); assertEquals(0, wireless());
        KittyDebugModes.apply(context, true);
        assertEquals(1, usb()); assertEquals(0, wireless());
    }

    @Test public void missingPermissionDoesNotPartiallyChangeSettings() {
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 1);
        Settings.Global.putInt(context.getContentResolver(), "adb_wifi_enabled", 1);
        Shadows.shadowOf(context).denyPermissions(Manifest.permission.WRITE_SECURE_SETTINGS);
        try { KittyDebugModes.apply(context, false); fail(); }
        catch (SecurityException expected) { assertTrue(expected.getMessage().contains("One-time setup")); }
        assertEquals(1, usb()); assertEquals(1, wireless());
    }

    @Test public void unrelatedBroadcastCannotEnableDebugging() {
        Settings.Global.putInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0);
        new KittyDebugModeReceiver().onReceive(context, new Intent("unrelated").putExtra("mode", "developer"));
        assertEquals(0, usb());
    }

    @Test public void modeReceiverIsNotExportedToOtherApps() throws Exception {
        assertFalse(context.getPackageManager().getReceiverInfo(
            new ComponentName(context, KittyDebugModeReceiver.class), 0).exported);
    }
}
