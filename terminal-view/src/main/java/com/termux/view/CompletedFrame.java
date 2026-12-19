package com.termux.view;

import android.graphics.Canvas;
import android.graphics.RecordingCanvas;
import android.graphics.RenderNode;
import java.util.function.Consumer;

public final class CompletedFrame {
    private RenderNode frame;

    @android.annotation.TargetApi(29)
    public void draw(Canvas canvas, int width, int height, boolean synchronizedOutput,
                     Consumer<Canvas> render) {
        if (frame == null) frame = new RenderNode("KittyCompletedFrame");
        if (!synchronizedOutput || !frame.hasDisplayList()) {
            frame.setPosition(0, 0, width, height);
            RecordingCanvas recording = frame.beginRecording(width, height);
            try { render.accept(recording); }
            finally { frame.endRecording(); }
        }
        canvas.drawRenderNode(frame);
    }
}
