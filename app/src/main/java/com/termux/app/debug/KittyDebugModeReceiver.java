package com.termux.app.debug;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Not exported: only Kitty's own UID, including its terminal commands, can invoke this. */
public final class KittyDebugModeReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !(context.getPackageName() + ".SET_DEBUG_MODE").equals(intent.getAction())) return;
        try {
            String mode = intent.getStringExtra("mode");
            String result;
            if ("status".equals(mode)) result = KittyDebugModes.status(context);
            else if ("banking".equals(mode)) result = KittyDebugModes.apply(context, false);
            else if ("developer".equals(mode)) result = KittyDebugModes.apply(context, true);
            else throw new IllegalArgumentException("Use banking, developer or status");
            setResultCode(Activity.RESULT_OK);
            setResultData(result);
        } catch (Exception error) {
            setResultCode(Activity.RESULT_CANCELED);
            setResultData(error.getMessage());
        }
    }
}
