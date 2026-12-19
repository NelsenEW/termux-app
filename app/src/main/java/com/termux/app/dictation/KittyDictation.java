package com.termux.app.dictation;

import android.Manifest;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import com.termux.app.TermuxActivity;
import com.termux.terminal.TerminalSession;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class KittyDictation {
    public static final int MICROPHONE_REQUEST = 14324;
    private enum State { IDLE, CONNECTING, RECORDING, STOPPING, TRANSCRIBING, READY, SIGNING_IN }
    private final TermuxActivity activity;
    private final WisprAccount account;
    private final WisprTranscriber transcriber = new WisprTranscriber();
    private final OpenWisprTranscriber local = new OpenWisprTranscriber();
    private boolean localOperation;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private volatile long operation;
    private volatile boolean closed;
    private boolean escapeDown;
    private State state = State.IDLE;
    private TerminalSession target;
    private AndroidPcmCapture capture;
    private byte[] retryAudio;
    private DictationResult pendingResult;
    private String deferredError;
    private PopupWindow popup;
    private TextView status;
    private Button finish;

    public KittyDictation(TermuxActivity activity) { this.activity = activity; account = new WisprAccount(activity); }

    public void toggle() {
        if (state == State.RECORDING) { stopRecording(); return; }
        if (state == State.READY) { showTranscript(); return; }
        if (state != State.IDLE) { activity.showToast("Dictation is already in progress", false); return; }
        TerminalSession session = activity.getCurrentSession();
        if (session == null || !session.isRunning()) { activity.showToast("Open a running terminal first", false); return; }
        localOperation = usesOpenWispr();
        if (!localOperation && !account.hasSession()) { wisprSettings(); return; }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE_REQUEST);
            return;
        }
        target = session;
        state = State.CONNECTING;
        long id = ++operation;
        showStatus(localOperation ? "Connecting to OpenWispr…" : "Connecting to Wispr…");
        worker.execute(() -> {
            try {
                if (localOperation) local.prepare(activity, () -> !current(id));
                else account.credentials();
                main.post(() -> {
                    if (!current(id)) return;
                    if (!canUseTarget()) { cancel(); activity.showToast("Return to the original terminal to dictate", true); return; }
                    beginRecording(id);
                });
            } catch (Exception error) { main.post(() -> fail(id, message(error))); }
        });
    }

    private boolean current(long id) { return !closed && operation == id; }

    private boolean canUseTarget() {
        return target != null && target.isRunning() && activity.getCurrentSession() == target &&
            target.getEmulator() != null && activity.isVisible() && activity.hasWindowFocus() &&
            activity.getTerminalView().hasFocus() && !activity.getTerminalView().isSelectingText();
    }

    private void beginRecording(long id) {
        state = State.RECORDING;
        capture = new AndroidPcmCapture((pcm, error, canceled) -> main.post(() -> {
            if (!current(id)) return;
            capture = null;
            if (canceled) { cancel(); return; }
            if (error != null) { fail(id, message(error)); return; }
            if (pcm.length < 8000) { if (localOperation) cancel(); else fail(id, "Recording was too short. Please try again"); return; }
            retryAudio = pcm;
            transcribe(id);
        }));
        showStatus("Listening · press your dictation shortcut to finish");
        worker.execute(capture);
        updateTimer(id);
    }

    private void updateTimer(long id) {
        if (!current(id) || state != State.RECORDING || capture == null) return;
        if (status != null) status.setText("Listening · " + capture.seconds() + "s / 120s");
        main.postDelayed(() -> updateTimer(id), 500);
    }

    private void stopRecording() {
        state = State.STOPPING;
        showStatus("Finishing recording…");
        if (capture != null) capture.stop(false);
    }

    private void transcribe(long id) {
        state = State.TRANSCRIBING;
        showStatus(localOperation ? "Transcribing on device with OpenWispr…" : "Transcribing with Wispr…");
        byte[] pcm = retryAudio;
        worker.execute(() -> {
            try {
                String text;
                if (localOperation) {
                    text = local.transcribe(pcm, () -> !current(id));
                } else {
                    WisprAccount.Credentials credentials = account.credentials();
                    if (!current(id)) return;
                    text = transcriber.transcribe(credentials.userId, credentials.accessToken, pcm, () -> !current(id));
                }
                main.post(() -> {
                    if (!current(id)) return;
                    pendingResult = new DictationResult(target, text);
                    retryAudio = null;
                    if (pendingResult.text().isEmpty()) { if (localOperation) cancel(); else fail(id, "Wispr returned no usable text"); return; }
                    state = State.READY;
                    if (!insertIfFocused()) showStatus("Transcript ready · return to the original terminal");
                });
            } catch (Exception error) { main.post(() -> fail(id, message(error))); }
        });
    }

    public boolean insertIfFocused() {
        if (state != State.READY || !canUseTarget()) return false;
        if (pendingResult == null || !pendingResult.insert(activity.getCurrentSession(), true)) return false;
        pendingResult = null;
        target = null;
        state = State.IDLE;
        hideStatus();
        return true;
    }

    private void showTranscript() {
        EditText editor = new EditText(activity);
        editor.setMinLines(3);
        editor.setText(pendingResult.text());
        new AlertDialog.Builder(activity).setTitle(localOperation ? "OpenWispr transcript" : "Wispr transcript").setView(editor)
            .setPositiveButton("Insert", (dialog, which) -> {
                if (pendingResult != null) pendingResult.update(editor.getText().toString());
                main.postDelayed(() -> {
                    if (!insertIfFocused()) activity.showToast("Select the terminal where dictation started, then press the dictation shortcut", true);
                }, 100);
            }).setNegativeButton("Discard", (dialog, which) -> cancel()).show();
    }

    private void fail(long id, String error) {
        if (!current(id)) return;
        state = State.IDLE;
        if (localOperation) local.cancel();
        hideStatus();
        if (!activity.isVisible()) {
            retryAudio = null;
            deferredError = error;
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle(localOperation ? "OpenWispr dictation" : "Wispr dictation").setMessage(error)
            .setNegativeButton("Close", (d, w) -> cancel())
            .setNeutralButton("Settings", (d, w) -> { cancel(); settings(); });
        if (retryAudio != null && !localOperation) dialog.setPositiveButton("Retry", (d, w) -> {
            state = State.TRANSCRIBING;
            transcribe(++operation);
        });
        dialog.setOnCancelListener(d -> cancel()).show();
    }

    private boolean usesOpenWispr() {
        return activity.getSharedPreferences("kitty-dictation", 0).getBoolean("openwispr", true);
    }

    public void settings() {
        new AlertDialog.Builder(activity).setTitle("Ctrl+Alt+Space · dictation provider")
            .setSingleChoiceItems(new String[]{"OpenWispr · on device", "Wispr · cloud account"}, usesOpenWispr() ? 0 : 1,
                (dialog, which) -> {
                    cancel();
                    activity.getSharedPreferences("kitty-dictation", 0).edit().putBoolean("openwispr", which == 0).apply();
                    dialog.dismiss();
                    if (which == 1) wisprSettings();
                })
            .setNegativeButton("Close", null).show();
    }

    private void wisprSettings() {
        String message = account.hasSession() ? "Saved Wispr sign-in:\n" + account.accountDetails()
            + "\n\nQuota: unavailable in Kitty. Account usage and remaining allowance are not fetched."
            + "\n\nDictation sends audio to Wispr using this account."
            : "Sign in to your Wispr account in the browser. Then return to Kitty and press your dictation shortcut. Audio is sent to Wispr for transcription.";
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity).setTitle("Wispr dictation").setMessage(message)
            .setPositiveButton("Sign in", (d, w) -> signIn()).setNegativeButton("Close", null);
        if (account.hasSession()) dialog.setNeutralButton("Sign out", (d, w) -> { cancel(); account.signOut(); activity.showToast("Signed out of Wispr in Kitty", false); });
        dialog.show();
    }

    private void signIn() {
        cancel();
        state = State.SIGNING_IN;
        long id = ++operation;
        WisprAccount.Login login = account.beginLogin();
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(login.url)));
        } catch (Exception error) { fail(id, "Open a browser to sign in to Wispr"); return; }
        worker.execute(() -> {
            try {
                account.completeLogin(login, () -> !current(id));
                main.post(() -> {
                    if (!current(id)) return;
                    state = State.IDLE;
                    hideStatus();
                    activity.showToast("Wispr connected. Return to Kitty and press your dictation shortcut", true);
                });
            } catch (Exception error) { main.post(() -> fail(id, message(error))); }
        });
    }

    public boolean key(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_ESCAPE) return false;
        if (event.getAction() == KeyEvent.ACTION_UP && escapeDown) { escapeDown = false; return true; }
        if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && state == State.IDLE) escapeDown = false;
        if (event.getAction() == KeyEvent.ACTION_DOWN && escapeDown && event.getRepeatCount() > 0) return true;
        if (event.getAction() == KeyEvent.ACTION_DOWN && state != State.IDLE) {
            escapeDown = true;
            cancel();
            return true;
        }
        return false;
    }

    public void cancel() {
        operation++;
        if (capture != null) capture.stop(true);
        capture = null;
        transcriber.cancel();
        local.cancel();
        retryAudio = null;
        pendingResult = null;
        deferredError = null;
        target = null;
        state = State.IDLE;
        hideStatus();
    }

    public void onStop() {
        if (state == State.RECORDING || state == State.CONNECTING || state == State.STOPPING) cancel();
        hideStatus();
    }

    public void onResume() {
        if (deferredError != null) {
            String error = deferredError;
            deferredError = null;
            fail(operation, error);
            return;
        }
        if (state == State.SIGNING_IN) showStatus("Waiting for Wispr to confirm sign-in…");
        else if (state == State.TRANSCRIBING) showStatus(localOperation ? "Transcribing on device with OpenWispr…" : "Transcribing with Wispr…");
        else if (state == State.READY && !insertIfFocused()) showStatus("Transcript ready · press your dictation shortcut");
    }

    public void close() { cancel(); closed = true; worker.shutdownNow(); main.removeCallbacksAndMessages(null); }

    private void showStatus(String text) {
        if (!activity.isVisible() || activity.getTerminalView().getWindowToken() == null) return;
        if (popup == null) {
            int padding = (int) (12 * activity.getResources().getDisplayMetrics().density);
            LinearLayout box = new LinearLayout(activity);
            box.setPadding(padding, padding, padding, padding);
            box.setOrientation(LinearLayout.VERTICAL);
            status = new TextView(activity);
            status.setTextColor(Color.WHITE);
            box.addView(status);
            LinearLayout buttons = new LinearLayout(activity);
            finish = new Button(activity);
            finish.setOnClickListener(v -> { if (state == State.READY) showTranscript(); else if (state == State.RECORDING) stopRecording(); });
            buttons.addView(finish);
            Button cancel = new Button(activity);
            cancel.setText("Cancel");
            cancel.setOnClickListener(v -> cancel());
            buttons.addView(cancel);
            box.addView(buttons);
            popup = new PopupWindow(box, -2, -2, false);
            popup.setBackgroundDrawable(new ColorDrawable(0xee202020));
            popup.setElevation(padding);
            popup.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        }
        status.setText(text);
        finish.setText(state == State.READY ? "View transcript" : "Finish");
        finish.setVisibility(state == State.RECORDING || state == State.READY ? View.VISIBLE : View.GONE);
        if (!popup.isShowing()) popup.showAtLocation(activity.getTerminalView(), Gravity.BOTTOM | Gravity.RIGHT, 12, 24);
    }

    private void hideStatus() { if (popup != null) popup.dismiss(); }

    private static String message(Exception error) {
        if (error instanceof SecurityException) return "Microphone permission is required for dictation";
        String message = error.getMessage();
        return message == null || message.length() > 300 ? "Wispr dictation failed. Please try again" : message;
    }
}
