package com.termux.app.clipboard;

import android.app.Application;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import java.io.File;
import java.nio.file.Files;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = Application.class)
public class KittyScreenshotTest {
    @Test public void captureUsesOnlySuppliedWindowBounds() throws Exception {
        View view=new View(RuntimeEnvironment.getApplication());
        view.setBackgroundColor(Color.BLUE);view.layout(0,0,320,180);
        Bitmap image=KittyScreenshot.snapshot(view);
        try { assertEquals(320,image.getWidth());assertEquals(180,image.getHeight()); }
        finally { image.recycle(); }
    }
    @Test public void clipboardImageIsARealPngInPrivateProviderStorage() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        Bitmap image=Bitmap.createBitmap(7,5,Bitmap.Config.ARGB_8888);
        Uri uri;
        try { uri=KittyScreenshot.save(context,image); }
        finally { image.recycle(); }
        assertEquals("content",uri.getScheme());
        assertEquals(context.getPackageName()+".clipboard",uri.getAuthority());
        assertEquals("image/png",uri.getQueryParameter("mime"));
        File file=new File(KittyClipboardProvider.directory(context),uri.getLastPathSegment());
        byte[] encoded=Files.readAllBytes(file.toPath());
        assertArrayEquals(new byte[]{(byte)137,80,78,71,13,10,26,10},java.util.Arrays.copyOf(encoded,8));
        Bitmap restored=BitmapFactory.decodeByteArray(encoded,0,encoded.length);
        try { assertNotNull(restored);assertEquals(7,restored.getWidth());assertEquals(5,restored.getHeight()); }
        finally { if(restored!=null)restored.recycle(); }
    }
    @Test public void unlaidOutWindowIsRejectedInsteadOfCopyingEmptyImage() throws Exception {
        try { KittyScreenshot.snapshot(new View(RuntimeEnvironment.getApplication()));fail(); }
        catch(java.io.IOException expected) { assertTrue(expected.getMessage().contains("size")); }
    }
}
