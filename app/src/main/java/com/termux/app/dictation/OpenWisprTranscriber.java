package com.termux.app.dictation;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.*;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/** Sends PCM through a file descriptor to our authenticated, local OpenWispr service. */
public final class OpenWisprTranscriber {
    private static final String PACKAGE = "dev.nelsen.openwispr";
    private static final String SERVICE = "com.voicerewriter.TerminalTranscriptionService";
    private volatile Connection active;

    @SuppressWarnings("deprecation")
    private static void verify(Context context) throws Exception {
        android.content.pm.PackageInfo info;
        try { info = context.getPackageManager().getPackageInfo(PACKAGE, PackageManager.GET_SIGNATURES); }
        catch (PackageManager.NameNotFoundException error) { throw new IOException("Install OpenWispr Personal phone.5 or newer first"); }
        boolean trusted = false;
        if (info.signatures != null) for (android.content.pm.Signature signature : info.signatures) {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(signature.toByteArray());
            StringBuilder hex = new StringBuilder();
            for (byte value : digest) hex.append(String.format(java.util.Locale.ROOT, "%02x", value & 255));
            trusted |= hex.toString().equals("c30db0ef47655977f50fabf4071c6274dd4ca6d37e74f98d36b7882d13d100ae") ||
                hex.toString().equals("a9d979dc4651725f869d656f454c85a3d033bac5b9cbf768297c7cc0f83224ea");
        }
        if (!trusted) throw new IOException("OpenWispr Personal signing certificate does not match");
    }

    public void prepare(Context context, BooleanSupplier canceled) throws Exception {
        cancel();
        if (canceled.getAsBoolean()) throw new IOException("Local dictation was canceled");
        verify(context);
        Connection connection = new Connection(context.getApplicationContext());
        active = connection;
        connection.bound = connection.context.bindService(new Intent().setComponent(new ComponentName(PACKAGE, SERVICE)),
            connection, Context.BIND_AUTO_CREATE);
        if (connection.canceled && connection.bound) { connection.context.unbindService(connection); connection.bound = false; }
        if (!connection.bound) { cancel(); throw new IOException("Update OpenWispr Personal to phone.5 or newer"); }
        await(connection.connected, connection, canceled, 20);
        if (connection.failure != null) throw new IOException(connection.failure);
        connection.send(1, null);
    }

    public String transcribe(byte[] pcm, BooleanSupplier canceled) throws Exception {
        Connection connection = active;
        if (connection == null || connection.canceled) throw new IOException("Local dictation was canceled");
        if (pcm.length == 0 || pcm.length > 3_840_000 || (pcm.length & 1) != 0)
            throw new IOException("Expected at most 120 seconds of PCM16 audio");
        File file = File.createTempFile("openwispr-", ".pcm", connection.context.getCacheDir());
        try {
            try (FileOutputStream output = new FileOutputStream(file)) { output.write(pcm); }
            try (ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)) {
                file.delete();
                connection.send(2, descriptor);
            }
            await(connection.completed, connection, canceled, 120);
            if (connection.failure != null) throw new IOException(connection.failure);
            return connection.text == null ? "" : connection.text;
        } finally {
            file.delete();
            connection.close();
            if (active == connection) active = null;
        }
    }

    private static void await(CountDownLatch latch, Connection connection, BooleanSupplier canceled, int seconds) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds);
        while (!latch.await(100, TimeUnit.MILLISECONDS)) {
            if (connection.canceled || canceled.getAsBoolean()) throw new IOException("Local dictation was canceled");
            if (System.nanoTime() >= deadline) throw new IOException("OpenWispr did not respond in time");
        }
        if (connection.canceled || canceled.getAsBoolean()) throw new IOException("Local dictation was canceled");
    }

    public void cancel() { Connection connection = active; active = null; if (connection != null) connection.close(); }

    private static final class Connection implements ServiceConnection {
        final Context context;
        final CountDownLatch connected = new CountDownLatch(1), completed = new CountDownLatch(1);
        volatile Messenger service;
        volatile boolean canceled, bound;
        volatile String text, failure;
        final Messenger reply = new Messenger(new Handler(Looper.getMainLooper(), message -> {
            if (message.getData().getLong("id") != 1 || canceled) return true;
            if (message.what == 101) { text = message.getData().getString("value", ""); completed.countDown(); }
            if (message.what == 102) { failure = message.getData().getString("value", "Local transcription failed"); completed.countDown(); }
            return true;
        }));
        Connection(Context context) { this.context = context; }
        public void onServiceConnected(ComponentName name, IBinder binder) {
            if (!canceled) service = new Messenger(binder);
            connected.countDown();
        }
        public void onServiceDisconnected(ComponentName name) { fail("OpenWispr service disconnected"); }
        public void onBindingDied(ComponentName name) { fail("OpenWispr was updated; try dictation again"); }
        public void onNullBinding(ComponentName name) { fail("OpenWispr refused the connection"); }
        void fail(String message) { failure = message; connected.countDown(); completed.countDown(); }
        void send(int what, ParcelFileDescriptor descriptor) throws IOException {
            Messenger remote = service;
            if (remote == null || canceled) throw new IOException("OpenWispr service is unavailable");
            Message message = Message.obtain(null, what);
            message.replyTo = reply;
            Bundle data = new Bundle(); data.putLong("id", 1);
            if (descriptor != null) data.putParcelable("pcm", descriptor);
            message.setData(data);
            try { remote.send(message); } catch (RemoteException error) { throw new IOException("OpenWispr service disconnected", error); }
        }
        synchronized void close() {
            if (canceled) return;
            try { send(3, null); } catch (IOException ignored) { }
            canceled = true;
            connected.countDown(); completed.countDown();
            if (bound) { bound = false; try { context.unbindService(this); } catch (IllegalArgumentException ignored) { } }
        }
    }
}
