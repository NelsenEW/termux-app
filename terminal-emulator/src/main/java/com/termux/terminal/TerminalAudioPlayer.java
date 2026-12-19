package com.termux.terminal;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

final class TerminalAudioPlayer {
    private final Consumer<String> reply;
    private final AtomicInteger pending = new AtomicInteger();
    private final HandlerThread thread = new HandlerThread("KittyOpus");
    private final Handler handler;
    private MediaCodec decoder;
    private AudioTrack track;
    private int streamId;
    private int channels;
    private long lastTimestamp = -1;
    private long clock;
    private int prefillBytes;
    private volatile long writtenBytes;
    private volatile boolean closed;

    TerminalAudioPlayer(Consumer<String> reply) {
        this.reply = reply;
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    static boolean supported() {
        try {
            return new MediaCodecList(MediaCodecList.REGULAR_CODECS).findDecoderForFormat(
                MediaFormat.createAudioFormat("audio/opus", 48000, 2)) != null;
        } catch (RuntimeException e) { return false; }
    }

    void accept(String command, boolean visible) {
        if (closed) return;
        final TerminalAudioPacket packet;
        try { packet = new TerminalAudioPacket(command); }
        catch (IllegalArgumentException e) { return; }
        if (packet.action.equals("q")) {
            reply.accept("\033_Aa=q,i=" + packet.id + ";" + (supported()
                ? "OK;V=1,r=48000,c=1|2,s=opus/raw" : "ENOTSUP") + "\033\\");
            return;
        }
        if (!visible || packet.action.equals("d") || packet.action.equals("p")) {
            handler.removeCallbacksAndMessages(null);
            pending.set(0);
            handler.post(this::release);
            return;
        }
        if (!packet.action.equals("t") || packet.payload.length == 0) return;
        if (pending.incrementAndGet() > 24) {
            pending.decrementAndGet();
            return;
        }
        handler.post(() -> {
            try { decode(packet); }
            catch (Exception e) {
                android.util.Log.e("KittyAudio", "Opus playback failed", e);
                release();
            } finally { pending.updateAndGet(value -> Math.max(0, value - 1)); }
        });
    }

    private void start(TerminalAudioPacket packet) throws Exception {
        int count = packet.integer("c", 2);
        if (packet.integer("r", 48000) != 48000 || count < 1 || count > 2 ||
            !"opus/raw".equals(packet.fields.get("s")))
            throw new IllegalArgumentException("unsupported audio format");
        release();
        channels = count;
        MediaFormat format = MediaFormat.createAudioFormat("audio/opus", 48000, channels);
        ByteBuffer head = ByteBuffer.allocate(19).order(ByteOrder.LITTLE_ENDIAN);
        head.put(new byte[]{'O','p','u','s','H','e','a','d',1,(byte) channels});
        head.putShort((short) 0).putInt(48000).putShort((short) 0).put((byte) 0).flip();
        format.setByteBuffer("csd-0", head);
        ByteBuffer delay = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        delay.putLong(0).flip();
        ByteBuffer preroll = ByteBuffer.allocate(8).order(ByteOrder.nativeOrder());
        preroll.putLong(80000000).flip();
        format.setByteBuffer("csd-1", delay);
        format.setByteBuffer("csd-2", preroll);
        decoder = MediaCodec.createDecoderByType("audio/opus");
        decoder.configure(format, null, null, 0);
        decoder.start();
        int mask = channels == 2 ? AudioFormat.CHANNEL_OUT_STEREO : AudioFormat.CHANNEL_OUT_MONO;
        int buffer = Math.max(AudioTrack.getMinBufferSize(48000, mask, AudioFormat.ENCODING_PCM_16BIT), 48000 * channels * 2 / 5);
        track = new AudioTrack.Builder()
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
            .setAudioFormat(new AudioFormat.Builder().setSampleRate(48000).setChannelMask(mask)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setBufferSizeInBytes(buffer).setTransferMode(AudioTrack.MODE_STREAM).build();
        if (track.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("audio output unavailable");
        prefillBytes = Math.max(20, Math.min(200, packet.integer("B", 150))) * 48 * channels * 2;
        writtenBytes = 0;
        streamId = packet.id;
        clock = SystemClock.elapsedRealtime() - packet.timestamp();
        android.util.Log.i("KittyAudio", "Opus stream " + streamId + " started, channels=" + channels);
    }

    private void decode(TerminalAudioPacket packet) throws Exception {
        if (closed) return;
        if (packet.fields.containsKey("s") && (decoder == null || packet.id != streamId || packet.timestamp() <= lastTimestamp)) start(packet);
        if (decoder == null || packet.id != streamId) return;
        long timestamp = packet.timestamp();
        if (timestamp <= lastTimestamp || timestamp < SystemClock.elapsedRealtime() - clock - 500) return;
        long gap = lastTimestamp < 0 ? 0 : timestamp - lastTimestamp - 20;
        if (gap > 0 && gap <= 200) {
            byte[] silence = new byte[(int) gap * 48 * channels * 2];
            writePcm(silence);
        }
        lastTimestamp = timestamp;
        int input = decoder.dequeueInputBuffer(10000);
        if (input < 0) return;
        ByteBuffer buffer = decoder.getInputBuffer(input);
        buffer.clear();
        buffer.put(packet.payload);
        decoder.queueInputBuffer(input, 0, packet.payload.length, timestamp * 1000, 0);
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int output;
        while ((output = decoder.dequeueOutputBuffer(info, 10000)) >= 0) {
            ByteBuffer pcm = decoder.getOutputBuffer(output);
            pcm.position(info.offset).limit(info.offset + info.size);
            byte[] bytes = new byte[info.size];
            pcm.get(bytes);
            decoder.releaseOutputBuffer(output, false);
            writePcm(bytes);
            if (writtenBytes / (48000 * channels * 2) != (writtenBytes - bytes.length) / (48000 * channels * 2))
                android.util.Log.d("KittyAudio", "stream=" + streamId + " pcm_bytes=" + writtenBytes);
        }
    }

    private void writePcm(byte[] bytes) {
        int offset = 0;
        while (offset < bytes.length) {
            int written = track.write(bytes, offset, Math.min(3840, bytes.length - offset));
            if (written <= 0) throw new IllegalStateException("audio write failed " + written);
            offset += written;
            writtenBytes += written;
            if (track.getPlayState() != AudioTrack.PLAYSTATE_PLAYING && writtenBytes >= prefillBytes)
                track.play();
        }
    }

    private void release() {
        if (decoder != null) {
            try { decoder.stop(); } catch (RuntimeException ignored) {}
            decoder.release();
            decoder = null;
        }
        if (track != null) {
            track.pause(); track.flush(); track.release(); track = null;
        }
        streamId = 0;
        lastTimestamp = -1;
    }

    void close() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        handler.post(() -> { release(); thread.quitSafely(); });
    }

    long getWrittenBytes() { return writtenBytes; }
}
