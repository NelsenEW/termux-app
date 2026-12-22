package com.termux.app.clipboard;

import android.content.ClipData;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.PersistableBundle;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Private, bounded snapshots of clipboard items used by Kitty. No background app capture. */
public final class KittyClipboardHistory {
    static final int MAX_ITEMS = 100;
    static final long MAX_BYTES = 64L * 1024 * 1024;
    static final int MAX_TEXT_BYTES = 512 * 1024;
    static final int MAX_SCREENSHOTS = 10;
    static final long SCREENSHOT_WINDOW_MS = 24L * 60 * 60 * 1000;
    static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private static KittyClipboardHistory instance;
    private final Context context;
    private final SQLiteDatabase database;

    public static synchronized KittyClipboardHistory get(Context context) {
        if (instance == null) instance = new KittyClipboardHistory(context.getApplicationContext());
        return instance;
    }
    KittyClipboardHistory(Context context) {
        this.context = context;
        database = context.openOrCreateDatabase("kitty-clipboard-history.db", Context.MODE_PRIVATE, null);
        database.execSQL("CREATE TABLE IF NOT EXISTS clips (id INTEGER PRIMARY KEY AUTOINCREMENT, hash TEXT UNIQUE NOT NULL, text TEXT, html TEXT, mime TEXT, file TEXT, bytes INTEGER NOT NULL, time INTEGER NOT NULL, pinned INTEGER NOT NULL DEFAULT 0)");
        boolean pinned=false;
        try (Cursor columns=database.rawQuery("PRAGMA table_info(clips)",null)) {
            while(columns.moveToNext()) if("pinned".equals(columns.getString(1))) pinned=true;
        }
        if(!pinned) database.execSQL("ALTER TABLE clips ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0");
    }
    public boolean paused() { return context.getSharedPreferences("kitty-clipboard",Context.MODE_PRIVATE).getBoolean("paused",false); }
    public void setPaused(boolean paused) { context.getSharedPreferences("kitty-clipboard",Context.MODE_PRIVATE).edit().putBoolean("paused",paused).apply(); }
    synchronized void pin(long id) { database.execSQL("UPDATE clips SET pinned=1-pinned WHERE id=?",new Object[]{id}); }
    static File directory(Context context) {
        File directory = new File(context.getFilesDir(), "kitty-clipboard-history");
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IllegalStateException("Clipboard history unavailable");
        return directory;
    }
    public void remember(ClipData clip) {
        if (clip == null) return;
        // ClipData is a snapshot; no clipboard access is attempted on the worker thread.
        IO.execute(() -> {
            try { record(clip); }
            catch (Exception error) { android.util.Log.w("KittyClipboardHistory", "Could not save clipboard item"); }
        });
    }
    /**
     * Save screenshots taken since the last look. The clipboard listener only runs while Termux has focus, so
     * a screenshot replaced by a later copy (dictation, another app) would otherwise never reach this history.
     */
    public void rememberScreenshots() {
        IO.execute(() -> {
            try { importScreenshots(System.currentTimeMillis()); }
            catch (Exception error) { android.util.Log.w("KittyClipboardHistory", "Could not import screenshots"); }
        });
    }
    synchronized void importScreenshots(long now) throws Exception {
        android.content.SharedPreferences prefs = context.getSharedPreferences("kitty-clipboard",Context.MODE_PRIVATE);
        long last = prefs.getLong("screenshot-id", 0), newest = last;
        List<ClipData> found = new ArrayList<>();
        Uri images = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        try (Cursor rows = context.getContentResolver().query(images, new String[]{"_id","mime_type"},
                "_id>? AND date_added>? AND _size>0 AND _data LIKE '%/Screenshot%'",
                new String[]{String.valueOf(last), String.valueOf((now - SCREENSHOT_WINDOW_MS)/1000)}, "_id DESC")) {
            while (rows != null && rows.moveToNext() && found.size() < MAX_SCREENSHOTS) {
                long id = rows.getLong(0);
                newest = Math.max(newest, id);
                found.add(0, new ClipData("Screenshot", new String[]{rows.getString(1)},
                    new ClipData.Item(android.content.ContentUris.withAppendedId(images, id))));
            }
        }
        for (ClipData clip : found) {
            // One deleted or unreadable screenshot must not block the others.
            try { record(clip); } catch (Exception error) { android.util.Log.w("KittyClipboardHistory", "Skipped a screenshot"); }
        }
        if (newest != last) prefs.edit().putLong("screenshot-id", newest).apply();
    }
    synchronized void record(ClipData clip) throws Exception {
        if (paused() || clip == null || clip.getItemCount() == 0) return;
        PersistableBundle extras = clip.getDescription().getExtras();
        if (extras != null && extras.getBoolean("android.content.extra.IS_SENSITIVE", false)) return;
        for (int i=0; i<Math.min(clip.getItemCount(),16); i++) recordItem(clip,clip.getItemAt(i));
    }
    private void recordItem(ClipData clip, ClipData.Item item) throws Exception {
        String text = item.getText() == null ? null : item.getText().toString();
        String html = item.getHtmlText();
        byte[] plain = text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
        byte[] rich = html == null ? new byte[0] : html.getBytes(StandardCharsets.UTF_8);
        if (plain.length + rich.length > MAX_TEXT_BYTES) return;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(plain); digest.update((byte)0); digest.update(rich); digest.update((byte)0);
        String mime = null;
        File file = null;
        long size = plain.length + rich.length;
        boolean committed = false;
        try {
            Uri source = item.getUri();
            if (source != null && "content".equals(source.getScheme())) {
                mime = context.getContentResolver().getType(source);
                if (mime == null && clip.getDescription().getMimeTypeCount() == 1)
                    mime = clip.getDescription().getMimeType(0);
                if (mime == null || !KittyClipboardProtocol.validMime(mime) || mime.contains("*")) return;
                if ("text/plain".equals(mime) && text == null) {
                    java.io.ByteArrayOutputStream content=new java.io.ByteArrayOutputStream();
                    try (InputStream input=context.getContentResolver().openInputStream(source)) {
                        if (input == null) return;
                        byte[] buffer=new byte[8192]; int count;
                        while ((count=input.read(buffer))!=-1) {
                            if (content.size()+count>MAX_TEXT_BYTES) return;
                            content.write(buffer,0,count);
                        }
                    }
                    recordItem(ClipData.newPlainText("Terminal",new String(content.toByteArray(),StandardCharsets.UTF_8)),
                        new ClipData.Item(new String(content.toByteArray(),StandardCharsets.UTF_8)));
                    return;
                }
                digest.update(mime.getBytes(StandardCharsets.UTF_8)); digest.update((byte)0);
                file = new File(directory(context), UUID.randomUUID().toString());
                try (InputStream input = context.getContentResolver().openInputStream(source);
                     FileOutputStream output = new FileOutputStream(file)) {
                    if (input == null) throw new IOException("Clipboard item unavailable");
                    byte[] buffer = new byte[8192]; int count;
                    while ((count = input.read(buffer)) != -1) {
                        if(paused())throw new IOException("Clipboard history paused");
                        size += count;
                        if (size > MAX_BYTES) throw new IOException("Clipboard item too large");
                        digest.update(buffer, 0, count); output.write(buffer, 0, count);
                    }
                }
            }
            if (file == null && text == null && html == null) return;
            if(paused())return;
            StringBuilder hash = new StringBuilder();
            for (byte value : digest.digest()) hash.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            String fingerprint = hash.toString();
            try (Cursor found = database.rawQuery("SELECT id FROM clips WHERE hash=?", new String[]{fingerprint})) {
                if (found.moveToFirst()) {
                    // Move duplicates to the front without copying their owned file again.
                    database.execSQL("UPDATE clips SET time=? WHERE hash=?", new Object[]{nextTime(), fingerprint});
                    return;
                }
            }
            android.content.ContentValues values = new android.content.ContentValues();
            values.put("hash", fingerprint); values.put("text", text); values.put("html", html);
            values.put("mime", mime); values.put("file", file == null ? null : file.getName());
            values.put("bytes", size); values.put("time", nextTime());
            if (database.insertOrThrow("clips", null, values) == -1) throw new IOException("History write failed");
            committed = true;
            trim();
        } finally { if (!committed && file != null) file.delete(); }
    }
    private long nextTime() {
        try (Cursor row=database.rawQuery("SELECT COALESCE(MAX(time),0) FROM clips",null)) {
            row.moveToFirst(); return Math.max(System.currentTimeMillis(),row.getLong(0)+1);
        }
    }
    private void trim() {
        int count = 0; long bytes = 0;
        List<Long> expired = new ArrayList<>();
        try (Cursor rows = database.rawQuery("SELECT id,bytes FROM clips ORDER BY pinned DESC,time DESC,id DESC", null)) {
            while (rows.moveToNext()) {
                count++; bytes += rows.getLong(1);
                if (count > MAX_ITEMS || bytes > MAX_BYTES) expired.add(rows.getLong(0));
            }
        }
        for (long id : expired) remove(id);
    }
    synchronized void remove(long id) {
        try (Cursor row = database.rawQuery("SELECT file FROM clips WHERE id=?", new String[]{String.valueOf(id)})) {
            if (row.moveToFirst() && !row.isNull(0)) deleteFile(row.getString(0));
        }
        database.delete("clips", "id=?", new String[]{String.valueOf(id)});
    }
    private void deleteFile(String name) {
        new File(directory(context), name).delete();
        new File(directory(context), name + ".mime").delete();
    }
    public synchronized void clear() {
        // Only history-owned files are removed, never live clipboard/paste cache files.
        try (Cursor rows = database.rawQuery("SELECT file FROM clips WHERE file IS NOT NULL", null)) {
            while (rows.moveToNext()) deleteFile(rows.getString(0));
        }
        database.delete("clips", null, null);
    }
    public synchronized List<Entry> entries() {
        List<Entry> result = new ArrayList<>();
        try (Cursor rows = database.rawQuery("SELECT id,text,html,mime,file,time,pinned FROM clips ORDER BY time DESC,id DESC", null)) {
            while (rows.moveToNext()) result.add(new Entry(rows.getLong(0), rows.getString(1), rows.getString(2),
                rows.getString(3), rows.getString(4), rows.getLong(5), rows.getInt(6)!=0));
        }
        return result;
    }
    public static final class Entry {
        public final long id, time;
        public final boolean pinned;
        public final String text, html, mime, file;
        Entry(long id, String text, String html, String mime, String file, long time, boolean pinned) {
            this.pinned=pinned; this.id=id; this.text=text; this.html=html; this.mime=mime; this.file=file; this.time=time;
        }
        public boolean image() { return mime!=null && mime.startsWith("image/"); }
        public String kind() { return image()?"image":text!=null && text.matches("(?s)https?://.*")?"link":"text"; }
        public String label() {
            String title = text == null ? (mime == null ? "Clipboard item" : mime) : text.replaceAll("\\s+", " ").trim();
            if (title.length() > 160) title = title.substring(0,160) + "…";
            return title.isEmpty() ? "Empty text" : title;
        }
        ClipData clip(Context context) throws IOException {
            Uri uri = file == null ? null : KittyClipboardProvider.uri(context, new File(directory(context),file),mime);
            String[] types = uri == null ? (html == null ? new String[]{"text/plain"} : new String[]{"text/plain","text/html"})
                : text == null ? new String[]{mime} : new String[]{"text/plain",mime};
            return new ClipData("Kitty history", types, new ClipData.Item(text,html,null,uri));
        }
    }
}
