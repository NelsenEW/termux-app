package com.termux.app.clipboard;

import android.app.Application;
import android.content.ClipData;
import android.content.Context;
import android.net.Uri;
import android.os.PersistableBundle;
import java.io.File;
import java.nio.file.Files;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowContentResolver;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,application=Application.class)
public class KittyClipboardHistoryTest {
    private Context context;
    private KittyClipboardHistory history;
    private KittyClipboardProvider provider;
    @Before public void prepare() {
        context=RuntimeEnvironment.getApplication();
        history=new KittyClipboardHistory(context); history.clear(); history.setPaused(false);
        provider=Robolectric.buildContentProvider(KittyClipboardProvider.class).create().get();
        ShadowContentResolver.registerProviderInternal(context.getPackageName()+".clipboard",provider);
    }
    @Test public void copySurvivesReopeningAndPreservesHtml() throws Exception {
        history.record(ClipData.newHtmlText("Test","one","<b>one</b>"));
        KittyClipboardHistory reopened=new KittyClipboardHistory(context);
        ClipData restored=reopened.entries().get(0).clip(context);
        assertEquals("one",restored.getItemAt(0).getText());
        assertEquals("<b>one</b>",restored.getItemAt(0).getHtmlText());
    }
    /** MediaStore stand-in: two screenshots, the second one unreadable. */
    public static class Screenshots extends android.content.ContentProvider {
        static final byte[] PNG={(byte)137,80,78,71,13,10,26,10,9};
        static String[] args;
        @Override public boolean onCreate(){return true;}
        @Override public android.database.Cursor query(Uri u,String[] p,String w,String[] a,String o){
            args=a;
            android.database.MatrixCursor rows=new android.database.MatrixCursor(new String[]{"_id","mime_type"});
            for(long id:new long[]{8,7}) if(id>Long.parseLong(a[0])) rows.addRow(new Object[]{id,"image/png"});
            return rows;
        }
        @Override public String getType(Uri u){return "image/png";}
        @Override public android.os.ParcelFileDescriptor openFile(Uri u,String m) throws java.io.FileNotFoundException {
            if(u.getLastPathSegment().equals("8")) throw new java.io.FileNotFoundException();
            try { File f=File.createTempFile("shot",".png"); Files.write(f.toPath(),PNG);
                return android.os.ParcelFileDescriptor.open(f,android.os.ParcelFileDescriptor.MODE_READ_ONLY); }
            catch(java.io.IOException e){throw new java.io.FileNotFoundException();}
        }
        @Override public Uri insert(Uri u,android.content.ContentValues v){return null;}
        @Override public int delete(Uri u,String w,String[] a){return 0;}
        @Override public int update(Uri u,android.content.ContentValues v,String w,String[] a){return 0;}
    }
    @Test public void missedScreenshotIsImportedOnceBelowTheCurrentClip() throws Exception {
        ShadowContentResolver.registerProviderInternal("media",Robolectric.buildContentProvider(Screenshots.class).create("media").get());
        history.importScreenshots(System.currentTimeMillis());
        history.record(ClipData.newPlainText("Willow","dictated later"));
        assertEquals(2,history.entries().size());
        assertEquals("dictated later",history.entries().get(0).text);
        assertTrue(history.entries().get(1).image());
        long id=history.entries().get(1).id; history.remove(id);
        history.importScreenshots(System.currentTimeMillis());
        assertEquals("8",Screenshots.args[0]);
        assertEquals("deleted entry must not come back",1,history.entries().size());
    }
    @Test public void repeatedCopyMovesToFrontWithoutDuplicates() throws Exception {
        history.record(ClipData.newPlainText("Test","first"));
        history.record(ClipData.newPlainText("Test","second"));
        history.record(ClipData.newPlainText("Test","first"));
        assertEquals(2,history.entries().size());
        assertEquals("first",history.entries().get(0).text);
    }
    @Test public void oldestItemsAreEvictedAtLimit() throws Exception {
        for(int i=0;i<KittyClipboardHistory.MAX_ITEMS+4;i++) history.record(ClipData.newPlainText("Test","item"+i));
        assertEquals(100,history.entries().size());
        assertEquals("item103",history.entries().get(0).text);
        assertEquals("item4",history.entries().get(99).text);
    }
    @Test public void sensitiveCopyNeverEntersHistory() throws Exception {
        ClipData clip=ClipData.newPlainText("Test","private");
        PersistableBundle extras=new PersistableBundle();extras.putBoolean("android.content.extra.IS_SENSITIVE",true);
        clip.getDescription().setExtras(extras);history.record(clip);
        assertTrue(history.entries().isEmpty());
    }
    @Test public void imageOwnsItsBytesAfterOriginalDisappears() throws Exception {
        byte[] bytes=new byte[]{(byte)137,80,78,71,13,10,26,10,7};
        File original=new File(KittyClipboardProvider.directory(context),"history-source.png");
        Files.write(original.toPath(),bytes);
        Uri source=KittyClipboardProvider.uri(context,original,"image/png");
        history.record(new ClipData("Test",new String[]{"image/png"},new ClipData.Item(source)));
        original.delete();
        KittyClipboardHistory.Entry entry=new KittyClipboardHistory(context).entries().get(0);
        Uri saved=entry.clip(context).getItemAt(0).getUri();
        assertEquals("history",saved.getPathSegments().get(0));
        try(java.io.InputStream input=context.getContentResolver().openInputStream(saved)) {
            byte[] actual=new byte[bytes.length];assertEquals(bytes.length,input.read(actual));assertArrayEquals(bytes,actual);
        }
        history.clear();
        assertFalse(new File(KittyClipboardHistory.directory(context),entry.file).exists());
        assertTrue(history.entries().isEmpty());
    }
    @Test public void largeOscTextUriRestoresTextInsteadOfPastingUri() throws Exception {
        String value=new String(new char[40000]).replace('\0','x');
        File source=new File(KittyClipboardProvider.directory(context),"large-text.bin");
        Files.write(source.toPath(),value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        Uri uri=KittyClipboardProvider.uri(context,source,"text/plain");
        history.record(new ClipData("Test",new String[]{"text/plain"},new ClipData.Item(uri)));
        assertEquals(value,history.entries().get(0).clip(context).getItemAt(0).getText());
    }
    @Test public void multiItemOscClipRetainsTextAndBinaryItems() throws Exception {
        File source=new File(KittyClipboardProvider.directory(context),"multi.png");Files.write(source.toPath(),new byte[]{1,2,3});
        Uri uri=KittyClipboardProvider.uri(context,source,"image/png");
        ClipData clip=new ClipData("Test",new String[]{"text/plain","image/png"},new ClipData.Item("caption"));
        clip.addItem(new ClipData.Item(uri));history.record(clip);
        assertEquals(2,history.entries().size());
        assertEquals("image/png",history.entries().get(0).mime);
        assertEquals("caption",history.entries().get(1).text);
    }
    @Test public void oversizedTextDoesNotEvictExistingHistory() throws Exception {
        history.record(ClipData.newPlainText("Test","keep"));
        history.record(ClipData.newPlainText("Test",new String(new char[KittyClipboardHistory.MAX_TEXT_BYTES+1])));
        assertEquals(1,history.entries().size());assertEquals("keep",history.entries().get(0).text);
    }
    @Test public void providerRejectsHistoryTraversalAndMetadata() throws Exception {
        for(String path:new String[]{"history/../kitty-clipboard-history.db","history/test.mime","history/nested/file"}) {
            try { provider.openFile(Uri.parse("content://"+context.getPackageName()+".clipboard/"+path),"r");fail(path); }
            catch(java.io.FileNotFoundException expected) {}
        }
    }
    @Test public void streamedOsc5522WriteCanBeRecalledAfterClipboardChanges() throws Exception {
        com.termux.terminal.TerminalSession session=new com.termux.terminal.TerminalSession("","",new String[0],new String[0],2000,null);
        KittyClipboardWrite write=new KittyClipboardWrite(context,session,new KittyClipboardProtocol.Packet("type=write:id=history_test"));
        String encoded=KittyClipboardProtocol.encode("OSC5522 snapshot");
        String prefix="type=wdata:mime="+KittyClipboardProtocol.encode("text/plain")+";";
        assertFalse(write.accept(new KittyClipboardProtocol.Packet(prefix+encoded.substring(0,7))));
        assertFalse(write.accept(new KittyClipboardProtocol.Packet(prefix+encoded.substring(7))));
        assertTrue(write.accept(new KittyClipboardProtocol.Packet("type=wdata")));
        android.content.ClipboardManager manager=(android.content.ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
        manager.setPrimaryClip(write.finish());history.record(manager.getPrimaryClip());
        manager.setPrimaryClip(ClipData.newPlainText("Test","replacement"));
        assertEquals("OSC5522 snapshot",new KittyClipboardHistory(context).entries().get(0).clip(context).getItemAt(0).getText());
    }

    @Test public void favouritesSurviveRestartAndEviction() throws Exception {
        history.record(ClipData.newPlainText("Test","pinned"));long id=history.entries().get(0).id;history.pin(id);
        for(int i=0;i<105;i++)history.record(ClipData.newPlainText("Test","new"+i));
        KittyClipboardHistory reopened=new KittyClipboardHistory(context);
        assertEquals(100,reopened.entries().size());
        assertTrue(reopened.entries().stream().anyMatch(item->item.id==id && item.pinned));
    }
    @Test public void pauseStopsRecordingUntilResumed() throws Exception {
        history.setPaused(true);history.record(ClipData.newPlainText("Test","skip"));assertTrue(history.entries().isEmpty());
        history.setPaused(false);history.record(ClipData.newPlainText("Test","keep"));assertEquals("keep",history.entries().get(0).text);
    }
    @Test public void version148HistoryMigratesWithoutLosingText() throws Exception {
        android.content.ContextWrapper legacy=new android.content.ContextWrapper(context) {
            @Override public android.database.sqlite.SQLiteDatabase openOrCreateDatabase(String name,int mode,android.database.sqlite.SQLiteDatabase.CursorFactory factory) {
                return super.openOrCreateDatabase("legacy-"+name,mode,factory);
            }
        };
        android.database.sqlite.SQLiteDatabase db=legacy.openOrCreateDatabase("kitty-clipboard-history.db",0,null);
        db.execSQL("CREATE TABLE clips (id INTEGER PRIMARY KEY AUTOINCREMENT,hash TEXT UNIQUE NOT NULL,text TEXT,html TEXT,mime TEXT,file TEXT,bytes INTEGER NOT NULL,time INTEGER NOT NULL)");
        db.execSQL("INSERT INTO clips(hash,text,bytes,time) VALUES('hash','previous copy',13,1)");db.close();
        KittyClipboardHistory migrated=new KittyClipboardHistory(legacy);
        assertEquals("previous copy",migrated.entries().get(0).text);assertFalse(migrated.entries().get(0).pinned);
        migrated.pin(migrated.entries().get(0).id);assertTrue(migrated.entries().get(0).pinned);
    }

}
