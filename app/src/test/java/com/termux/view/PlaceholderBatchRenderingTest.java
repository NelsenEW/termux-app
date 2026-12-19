package com.termux.view;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import com.termux.terminal.KittyPlaceholder;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalOutput;
import com.termux.terminal.TextStyle;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PlaceholderBatchRenderingTest {
    private static class CountCanvas extends Canvas {
        int bitmapDraws;
        StringBuilder regions = new StringBuilder();
        CountCanvas(Bitmap bitmap) { super(bitmap); }
        @Override public void drawBitmap(Bitmap bitmap, Rect src, RectF dst, Paint paint) {
            bitmapDraws++;
            regions.append(getClipBounds()).append(';');
            super.drawBitmap(bitmap, src, dst, paint);
        }
    }

    private static void send(TerminalEmulator terminal, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        terminal.append(bytes, bytes.length);
    }

    private TerminalEmulator terminal(TerminalRenderer renderer) {
        TerminalOutput output = new TerminalOutput() {
            public void write(byte[] b, int o, int n) {}
            public void titleChanged(String a, String b) {}
            public void onCopyTextToClipboard(String s) {}
            public void onPasteTextFromClipboard() {}
            public void onBell() {}
            public void onColorsChanged() {}
        };
        TerminalEmulator terminal = new TerminalEmulator(output, 30, 2,
            Math.max(1, (int) renderer.mFontWidth), renderer.mFontLineSpacing, 100, null);
        byte[] rgba = new byte[60 * 4 * 4];
        for (int i = 0; i < rgba.length; i += 4) {
            rgba[i] = (byte) (i % 251);
            rgba[i + 1] = (byte) 80;
            rgba[i + 2] = (byte) 140;
            rgba[i + 3] = (byte) 255;
        }
        send(terminal, "\033_Ga=T,f=32,s=60,v=4,i=302,U=1,c=30,r=2,q=2;" +
            Base64.getEncoder().encodeToString(rgba) + "\033\\\033[?25l");
        for (int row = 0; row < 2; row++) {
            StringBuilder line = new StringBuilder("\033[" + (row + 1) + ";1H\033[38;2;0;1;46m");
            for (int col = 0; col < 30; col++) {
                line.appendCodePoint(KittyPlaceholder.CODE_POINT);
                if (col == 0) line.appendCodePoint(row == 0 ? 0x305 : 0x30d);
            }
            send(terminal, line.toString());
        }
        return terminal;
    }

    @Test public void fullImageUsesOneBitmapDrawPerRow() {
        TerminalRenderer renderer = new TerminalRenderer(16, Typeface.MONOSPACE);
        TerminalEmulator terminal = terminal(renderer);
        Bitmap bitmap = Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888);
        CountCanvas canvas = new CountCanvas(bitmap);
        renderer.render(terminal, canvas, 0, -1, -1, -1, -1);
        assertEquals("60 placeholder cells should use two bitmap draws", 2, canvas.bitmapDraws);
    }

    @Test public void textAndBackgroundChangesSplitRuns() {
        TerminalRenderer renderer = new TerminalRenderer(16, Typeface.MONOSPACE);
        TerminalEmulator terminal = terminal(renderer);
        send(terminal, "\033[1;16HX");
        // A placeholder after ordinary text needs explicit coordinates again.
        send(terminal, "\033[1;17H" + new String(Character.toChars(KittyPlaceholder.CODE_POINT)) +
            "\u0305\u035b");
        send(terminal, "\033[2;16H\033[48;2;30;40;50m" +
            new String(Character.toChars(KittyPlaceholder.CODE_POINT)) + "\u030d\u0357");
        CountCanvas canvas = new CountCanvas(Bitmap.createBitmap(400, 100, Bitmap.Config.ARGB_8888));
        renderer.render(terminal, canvas, 0, -1, -1, -1, -1);
        assertEquals(canvas.regions.toString() + " backgrounds=" +
            TextStyle.decodeBackColor(terminal.getScreen().getStyleAt(1, 14)) + "," +
            TextStyle.decodeBackColor(terminal.getScreen().getStyleAt(1, 15)) + "," +
            TextStyle.decodeBackColor(terminal.getScreen().getStyleAt(1, 16)), 5, canvas.bitmapDraws);
    }

    @Test public void batchedPixelsMatchClippedImageGeometry() {
        TerminalRenderer renderer = new TerminalRenderer(16, Typeface.MONOSPACE);
        TerminalEmulator terminal = terminal(renderer);
        KittyPlaceholder placement = terminal.getKittyPlaceholder(302);
        assertNotNull(placement);
        Bitmap cells = Bitmap.createBitmap(300, 40, Bitmap.Config.ARGB_8888);
        Bitmap batch = Bitmap.createBitmap(300, 40, Bitmap.Config.ARGB_8888);
        Canvas reference = new Canvas(cells), actual = new Canvas(batch);
        int[] colors = new int[60 * 4];
        for (int i = 0; i < colors.length; i++)
            colors[i] = 0xff000000 | (((i * 4) % 251) << 16) | (80 << 8) | 140;
        Bitmap source = Bitmap.createBitmap(colors, 60, 4, Bitmap.Config.ARGB_8888);
        reference.clipRect(30, 0, 270, 20);
        reference.drawBitmap(source, new Rect(0, 0, 60, 4), new RectF(0, 0, 300, 20),
            new Paint(Paint.FILTER_BITMAP_FLAG));
        for (int row = 0; row < 2; row++) {
            placement.drawCells(actual, 30, row * 10, 10, 10, row, 3, 24);
        }
        int[] expected = new int[300 * 40], result = new int[300 * 40];
        cells.getPixels(expected, 0, 300, 0, 0, 300, 40);
        batch.getPixels(result, 0, 300, 0, 0, 300, 40);
        assertArrayEquals(expected, result);
    }
}
