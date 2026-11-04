package com.termux.app.debug;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;
import android.widget.Toast;

/** User-controlled system debugging settings. No privileged daemon is needed after setup. */
public final class KittyDebugModes {
    private static final String WIRELESS = "adb_wifi_enabled";
    private KittyDebugModes() {}

    public static boolean permitted(Context context) {
        return context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    public static String status(Context context) {
        return "USB debugging: " + (Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1 ? "on" : "off")
            + "\nWireless debugging: " + (Settings.Global.getInt(context.getContentResolver(), WIRELESS, 0) == 1 ? "on" : "off");
    }

    public static String apply(Context context, boolean developer) {
        if (!permitted(context)) throw new SecurityException("One-time setup required: adb shell pm grant "
            + context.getPackageName() + " android.permission.WRITE_SECURE_SETTINGS");
        // These calls run as Kitty, so stopping adbd cannot kill the mode switch itself.
        if (!developer && !Settings.Global.putInt(context.getContentResolver(), WIRELESS, 0))
            throw new IllegalStateException("Android did not turn Wireless debugging off");
        if (!Settings.Global.putInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, developer ? 1 : 0))
            throw new IllegalStateException("Android did not change USB debugging");
        if (Settings.Global.getInt(context.getContentResolver(), Settings.Global.ADB_ENABLED, 0) != (developer ? 1 : 0)
                || (!developer && Settings.Global.getInt(context.getContentResolver(), WIRELESS, 0) != 0))
            throw new IllegalStateException("Android did not retain the requested debugging settings");
        return status(context);
    }

    public static void applyAndAnnounce(Context context, boolean developer) {
        try { Toast.makeText(context, apply(context, developer), Toast.LENGTH_LONG).show(); }
        catch (Exception error) { Toast.makeText(context, error.getMessage(), Toast.LENGTH_LONG).show(); }
    }

    public static void show(Activity activity) {
        String message = status(activity)
            + "\n\nBanking mode turns both debugging switches off and stops privileged agents."
            + " Developer mode turns USB debugging on. TCP ADB needs initial setup again after a phone reboot.";
        if (!permitted(activity)) message += "\n\nOne-time permission setup is required before switching modes.";
        new AlertDialog.Builder(activity).setTitle("Developer / banking mode").setMessage(message)
            .setPositiveButton("Banking mode", (d, w) -> applyAndAnnounce(activity, false))
            .setNeutralButton("Developer mode", (d, w) -> applyAndAnnounce(activity, true))
            .setNegativeButton("Close", null).show();
    }
}
