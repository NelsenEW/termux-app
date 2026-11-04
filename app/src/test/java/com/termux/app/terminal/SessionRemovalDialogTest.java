package com.termux.app.terminal;

import android.app.AlertDialog;
import android.app.Application;
import android.content.DialogInterface;
import com.termux.app.TermuxActivity;
import com.termux.terminal.TerminalSession;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class SessionRemovalDialogTest {
    private RecordingClient client;
    private TerminalSession selected;

    private static class RecordingClient extends TermuxTerminalSessionActivityClient {
        TerminalSession closed;
        RecordingClient(TermuxActivity activity) { super(activity); }
        @Override public void closeSession(TerminalSession session) { closed = session; }
        @Override public void termuxSessionListNotifyUpdated() {}
    }

    @Before public void prepare() {
        TermuxActivity activity = Robolectric.buildActivity(TermuxActivity.class).get();
        activity.setTheme(android.R.style.Theme_Material);
        client = new RecordingClient(activity);
        selected = new TerminalSession("/bin/sh", "/", new String[0], new String[0], 100, client);
        selected.mSessionName = "selected SSH session";
    }

    private AlertDialog openConfirmation() {
        client.renameSession(selected);
        AlertDialog rename = ShadowAlertDialog.getLatestAlertDialog();
        assertEquals("Remove session", rename.getButton(DialogInterface.BUTTON_NEUTRAL).getText().toString());
        rename.getButton(DialogInterface.BUTTON_NEUTRAL).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertNull(client.closed);
        return ShadowAlertDialog.getLatestAlertDialog();
    }

    @Test public void removeRequiresConfirmationAndTargetsSelectedSession() {
        AlertDialog confirmation = openConfirmation();
        assertTrue(org.robolectric.Shadows.shadowOf(confirmation).getMessage().toString().contains(selected.mSessionName));
        confirmation.getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertSame(selected, client.closed);
    }

    @Test public void cancelKeepsSessionAndItsName() {
        openConfirmation().getButton(DialogInterface.BUTTON_NEGATIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertNull(client.closed);
        assertEquals("selected SSH session", selected.mSessionName);
    }

    @Test public void setStillRenamesWithoutRemoving() {
        client.renameSession(selected);
        ShadowAlertDialog.getLatestAlertDialog().getButton(DialogInterface.BUTTON_POSITIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertEquals("selected SSH session", selected.mSessionName);
        assertNull(client.closed);
    }
}
