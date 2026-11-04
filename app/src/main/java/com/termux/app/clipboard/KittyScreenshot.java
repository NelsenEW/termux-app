package com.termux.app.clipboard;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import com.termux.app.TermuxActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** Copies only this focused app window; no global screen or keyboard access. */
public final class KittyScreenshot {
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean COPYING = new AtomicBoolean();
    private KittyScreenshot() {}

    public static void copy(TermuxActivity activity) {
        if (!activity.isVisible() || !activity.hasWindowFocus() ||
                !activity.getTerminalView().hasFocus() || !COPYING.compareAndSet(false, true)) return;
        final Bitmap image;
        try {
            image = snapshot(activity.getWindow().getDecorView());
        } catch (Exception | OutOfMemoryError error) {
            COPYING.set(false);
            activity.showToast("Could not capture the Termux window", true);
            return;
        }
        IO.execute(() -> {
            try {
                Uri uri = save(activity, image);
                MAIN.post(() -> {
                    try {
                        ClipboardManager clipboard = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
                        ClipData clip=ClipData.newUri(activity.getContentResolver(), "Termux screenshot", uri);
                        clipboard.setPrimaryClip(clip);
                        KittyClipboardHistory.get(activity).remember(clip);
                        activity.showToast("Termux screenshot copied", false);
                    } catch (Exception error) {
                        activity.showToast("Could not copy the Termux screenshot", true);
                    } finally { COPYING.set(false); }
                });
            } catch (Exception error) {
                COPYING.set(false);
                MAIN.post(() -> activity.showToast("Could not save the Termux screenshot", true));
            } finally { image.recycle(); }
        });
    }

    static Bitmap snapshot(View view) throws IOException {
        if (view.getWidth() <= 0 || view.getHeight() <= 0) throw new IOException("Window has no size");
        Bitmap bitmap = Bitmap.createBitmap(view.getWidth(), view.getHeight(), Bitmap.Config.ARGB_8888);
        try { view.draw(new Canvas(bitmap)); return bitmap; }
        catch (RuntimeException | Error error) { bitmap.recycle(); throw error; }
    }

    static Uri save(Context context, Bitmap image) throws IOException {
        File file = new File(KittyClipboardProvider.directory(context), "screenshot-" + UUID.randomUUID() + ".png");
        try {
            try (FileOutputStream output = new FileOutputStream(file)) {
                if (!image.compress(Bitmap.CompressFormat.PNG, 100, output)) throw new IOException("PNG encoding failed");
            }
            return KittyClipboardProvider.uri(context, file, "image/png");
        } catch (IOException | RuntimeException error) {
            file.delete(); throw error;
        }
    }
}
