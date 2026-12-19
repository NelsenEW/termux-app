package com.termux.terminal;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28, application=Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class PixelFrameFileTest {
    private Path root;
    private TerminalEmulator terminal;
    private ByteArrayOutputStream replies;

    @Before public void setup() throws Exception {
        root = Files.createTempDirectory("kitty-pixel-buffers-").toRealPath();
        replies = new ByteArrayOutputStream();
        TerminalSessionClient client = (TerminalSessionClient) Proxy.newProxyInstance(
            TerminalSessionClient.class.getClassLoader(), new Class[]{TerminalSessionClient.class},
            (proxy, method, args) -> {
                if (method.getName().equals("getKittyImageFileDirectory")) return root.toFile();
                if (method.getReturnType() == boolean.class) return false;
                if (method.getReturnType() == int.class || method.getReturnType() == Integer.class) return 0;
                return null;
            });
        TerminalOutput output = new TerminalOutput() {
            public void write(byte[] b, int o, int n) { replies.write(b, o, n); }
            public void titleChanged(String a, String b) {}
            public void onCopyTextToClipboard(String s) {}
            public void onPasteTextFromClipboard() {}
            public void onBell() {}
            public void onColorsChanged() {}
        };
        terminal = new TerminalEmulator(output, 10, 5, 2, 2, 100, client);
    }

    @After public void cleanup() throws Exception {
        try (java.util.stream.Stream<Path> files = Files.walk(root)) {
            files.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private String send(String control, Path path) {
        replies.reset();
        String command = "\033_G" + control + ";" + Base64.getEncoder().encodeToString(
            path.toString().getBytes(StandardCharsets.UTF_8)) + "\033\\";
        byte[] bytes = command.getBytes(StandardCharsets.UTF_8);
        terminal.append(bytes, bytes.length);
        return replies.toString();
    }

    @Test public void fileProbeAcceptsPixelBufferAndLeavesItReusable() throws Exception {
        Path frame = root.resolve("terminal-browser-123-1-0-5.rgba");
        Files.write(frame, new byte[]{(byte) 255, 0, 0, (byte) 255});
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300", frame).contains("OK"));
        assertTrue(Files.exists(frame));
    }

    @Test public void reusedBufferAndFrameEditUpdateVisiblePixels() throws Exception {
        Path frame = root.resolve("terminal-browser-123-1-0-0.rgba");
        Files.write(frame, new byte[]{(byte) 255, 0, 0, (byte) 255});
        assertTrue(send("a=T,t=f,f=32,s=1,v=1,i=302,U=1,c=1,r=1", frame).contains("OK"));
        KittyPlaceholder placement = terminal.getKittyPlaceholder(302);
        Files.write(frame, new byte[]{0, (byte) 255, 0, (byte) 255});
        assertTrue(send("a=f,t=f,f=32,s=1,v=1,i=302,r=1,X=1", frame).contains("OK"));
        assertSame(placement, terminal.getKittyPlaceholder(302));
        Bitmap bitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        placement.drawCell(new Canvas(bitmap), 0, 0, 2, 2, 0, 0);
        assertEquals(0xff00ff00, bitmap.getPixel(0, 0));
    }

    @Test public void temporaryPatchIsConsumedAndRemoved() throws Exception {
        Path frame = root.resolve("tty-graphics-protocol-px-123-1-9.rgba");
        Files.write(frame, new byte[]{0, 0, (byte) 255, (byte) 255});
        assertTrue(send("a=q,t=t,f=32,s=1,v=1,i=300", frame).contains("OK"));
        assertFalse(Files.exists(frame));
    }

    @Test public void rejectsUnrelatedFilesSymlinksAndShortBuffers() throws Exception {
        Path secret = root.resolve("unrelated.rgba");
        Files.write(secret, new byte[]{0, 0, 0, 0});
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300", secret).contains("EINVAL"));
        Path link = root.resolve("terminal-browser-123-1-0-0.rgba");
        Files.createSymbolicLink(link, secret);
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300", link).contains("EINVAL"));
        Files.delete(link);
        Files.write(link, new byte[]{0, 0, 0});
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300", link).contains("EBADDATA"));
    }

    @Test public void fileSizeAndOffsetAreValidated() throws Exception {
        Path frame = root.resolve("terminal-browser-123-1-0-0.rgba");
        Files.write(frame, new byte[]{0, 0, 0, 0, 0, 0, (byte) 255, (byte) 255});
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300,O=4,S=4", frame).contains("OK"));
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300,O=5,S=4", frame).contains("EBADDATA"));
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300,S=8", frame).contains("EINVAL"));
    }

    @Test public void acceptsDirectoryAliasesLikeAndroidDataPaths() throws Exception {
        Path frame = root.resolve("terminal-browser-123-1-0-0.rgba");
        Files.write(frame, new byte[]{0, 0, 0, (byte) 255});
        Path alias = root.resolve("buffer-alias");
        Files.createSymbolicLink(alias, root);
        assertTrue(send("a=q,t=f,f=32,s=1,v=1,i=300", alias.resolve(frame.getFileName())).contains("OK"));
    }
}
