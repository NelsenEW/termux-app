package com.termux.app.debug;

import android.graphics.Canvas;
import android.graphics.HardwareRenderer;
import android.graphics.PixelFormat;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import android.media.Image;
import android.media.ImageReader;
import android.os.Looper;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import com.termux.view.CompletedFrame;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

public final class SynchronizedFrameProbe {
    private static final int WIDTH = 160, HEIGHT = 80;

    public static void main(String[] args) throws Exception {
        if (Looper.getMainLooper() == null) Looper.prepareMainLooper();
        CompletedFrame view = new CompletedFrame();
        TerminalOutput output = new TerminalOutput() {
            public void write(byte[] b, int o, int n) {}
            public void titleChanged(String a, String b) {}
            public void onCopyTextToClipboard(String s) {}
            public void onPasteTextFromClipboard() {}
            public void onBell() {}
            public void onColorsChanged() {}
        };
        TerminalEmulator terminal = new TerminalEmulator(output, 16, 4, 10, 20, 100, null);
        ImageReader reader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 3);
        RenderNode node = new RenderNode("Completed-frame probe");
        node.setPosition(0, 0, WIDTH, HEIGHT);
        HardwareRenderer renderer = new HardwareRenderer();
        renderer.setSurface(reader.getSurface());
        renderer.setContentRoot(node);
        try {
            append(terminal, "\033[?25l\033[41m\033[2J");
            long before = draw(terminal, view, node, renderer, reader, 0xffff0000);
            append(terminal, "\033[?2026h\033[44m\033[2J");
            long partial = draw(terminal, view, node, renderer, reader, 0xff0000ff);
            append(terminal, "\033[?2026l");
            long after = draw(terminal, view, node, renderer, reader, 0xff0000ff);
            boolean ok = before == partial && before != after;
            System.out.println("{\"hardware_canvas\":true,\"before\":" + before +
                ",\"partial\":" + partial + ",\"after\":" + after + ",\"ok\":" + ok + "}");
            if (!ok) throw new IllegalStateException("Partial frame was presented");
        } finally {
            renderer.destroy(); reader.close();
        }
        System.exit(0);
    }

    private static void append(TerminalEmulator terminal, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        terminal.append(bytes, bytes.length);
    }

    private static long draw(TerminalEmulator terminal, CompletedFrame view, RenderNode node,
                             HardwareRenderer renderer, ImageReader reader, int color) throws Exception {
        RecordingCanvas canvas = node.beginRecording(WIDTH, HEIGHT);
        if (!canvas.isHardwareAccelerated()) throw new IllegalStateException("GPU canvas required");
        view.draw(canvas, WIDTH, HEIGHT, terminal.isSynchronizedOutputActive(), frame -> frame.drawColor(color));
        node.endRecording();
        int result = renderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
        if (result != 0) throw new IllegalStateException("GPU present failed: " + result);
        Image image = null;
        for (int i = 0; i < 50 && image == null; i++) {
            image = reader.acquireLatestImage();
            if (image == null) Thread.sleep(10);
        }
        if (image == null) throw new IllegalStateException("No rendered image");
        try {
            Image.Plane plane = image.getPlanes()[0];
            ByteBuffer pixels = plane.getBuffer();
            long hash = 1125899906842597L;
            for (int y = 0; y < HEIGHT; y++)
                for (int x = 0; x < WIDTH * 4; x++) hash = hash * 31 + pixels.get(y * plane.getRowStride() + x);
            return hash;
        } finally { image.close(); }
    }
}
