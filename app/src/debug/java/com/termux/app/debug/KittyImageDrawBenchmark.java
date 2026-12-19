package com.termux.app.debug;

import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import com.termux.terminal.KittyPlaceholder;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.json.JSONObject;

/** Standalone on-device GPU benchmark; does not attach to or modify a user's terminal. */
public final class KittyImageDrawBenchmark {
    private static final int COLS = 180, ROWS = 50, WIDTH = 1800, HEIGHT = 900;

    public static void main(String[] args) throws Exception {
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        TerminalOutput output = new TerminalOutput() {
            public void write(byte[] b, int o, int n) {}
            public void titleChanged(String a, String b) {}
            public void onCopyTextToClipboard(String s) {}
            public void onPasteTextFromClipboard() {}
            public void onBell() {}
            public void onColorsChanged() {}
        };
        TerminalEmulator terminal = new TerminalEmulator(output, COLS, ROWS, 10, 18, 100, null);
        byte[] rgba = new byte[WIDTH * HEIGHT * 4];
        for (int i = 0; i < rgba.length; i += 4) {
            rgba[i] = 40; rgba[i + 1] = 90; rgba[i + 2] = (byte) 160; rgba[i + 3] = (byte) 255;
        }
        byte[] command = ("\033_Ga=T,f=32,s=" + WIDTH + ",v=" + HEIGHT +
            ",i=302,U=1,c=" + COLS + ",r=" + ROWS + ",q=2;" +
            Base64.getEncoder().encodeToString(rgba) + "\033\\").getBytes(StandardCharsets.UTF_8);
        terminal.append(command, command.length);
        KittyPlaceholder placement = terminal.getKittyPlaceholder(302);
        if (placement == null) throw new IllegalStateException("Image setup failed");
        HandlerThread drain = new HandlerThread("benchmark-images");
        drain.start();
        ImageReader reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 3);
        reader.setOnImageAvailableListener(r -> {
            Image image = r.acquireLatestImage();
            if (image != null) image.close();
        }, new Handler(drain.getLooper()));
        RenderNode node = new RenderNode("Kitty image benchmark");
        node.setPosition(0, 0, WIDTH, HEIGHT);
        HardwareRenderer renderer = new HardwareRenderer();
        renderer.setName("Kitty image benchmark");
        renderer.setSurface(reader.getSurface());
        renderer.setContentRoot(node);
        JSONObject result = new JSONObject();
        try {
            result.put("per_cell", measure(placement, node, renderer, false));
            result.put("batched", measure(placement, node, renderer, true));
            System.out.println(result.toString());
        } finally {
            renderer.destroy();
            reader.close();
            drain.quitSafely();
        }
    }

    private static JSONObject measure(KittyPlaceholder image, RenderNode node,
                                      HardwareRenderer renderer, boolean batch) throws Exception {
        long recordNanos = 0, elapsedNanos = 0;
        int frames = 30, result = 0, presented = 0, dropped = 0;
        boolean hardware = false;
        for (int frame = -5; frame < frames; frame++) {
            long start = System.nanoTime();
            RecordingCanvas canvas = node.beginRecording(WIDTH, HEIGHT);
            hardware = canvas.isHardwareAccelerated();
            if (!hardware) throw new IllegalStateException("Hardware canvas required");
            for (int row = 0; row < ROWS; row++) {
                if (batch) image.drawCells(canvas, 0, row * 18, 10, 18, row, 0, COLS);
                else for (int col = 0; col < COLS; col++)
                    image.drawCell(canvas, col * 10, row * 18, 10, 18, row, col);
            }
            node.endRecording();
            long recorded = System.nanoTime();
            result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
            if (frame >= 0) {
                recordNanos += recorded - start;
                elapsedNanos += System.nanoTime() - start;
                if (result == 0) presented++;
                if ((result & 8) != 0) dropped++;
            }
            // Let the ImageReader drain between requests instead of benchmarking buffer starvation.
            java.util.concurrent.locks.LockSupport.parkNanos(
                Math.max(0, 16666667L - (System.nanoTime() - start)));
        }
        return new JSONObject().put("hardware_canvas", hardware).put("frames", frames)
            .put("draws_per_frame", batch ? ROWS : ROWS * COLS)
            .put("record_ms_per_frame", recordNanos / (frames * 1000000.0))
            .put("render_ms_per_frame", elapsedNanos / (frames * 1000000.0))
            .put("sync_ok_frames", presented).put("sync_dropped_frames", dropped)
            .put("last_sync_result", result);
    }
}
