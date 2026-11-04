package com.termux.app.dictation;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

final class AndroidPcmCapture implements Runnable {
    interface Listener { void complete(byte[] pcm, Exception error, boolean canceled); }
    private final Listener listener;
    private volatile boolean stopRequested, canceled;
    private AudioRecord recorder;
    private volatile int capturedBytes;

    AndroidPcmCapture(Listener listener) { this.listener = listener; }

    int seconds() { return capturedBytes / 32000; }

    synchronized void stop(boolean discard) {
        canceled |= discard;
        stopRequested = true;
        if (recorder != null && recorder.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
            try { recorder.stop(); } catch (IllegalStateException ignored) { }
        }
    }

    @Override public void run() {
        ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        Exception failure = null;
        try {
            int minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (minimum <= 0) throw new IOException("This device cannot record 16 kHz audio");
            synchronized (this) {
                if (!stopRequested) {
                    recorder = new AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(minimum, 64000));
                    if (recorder.getState() != AudioRecord.STATE_INITIALIZED) throw new IOException("The microphone is unavailable");
                    recorder.startRecording();
                    if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING)
                        throw new IOException("The microphone could not start recording");
                }
            }
            byte[] buffer = new byte[6400];
            long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(120);
            while (!stopRequested && capturedBytes < 32000 * 120 && System.nanoTime() < deadline) {
                int count = recorder.read(buffer, 0, Math.min(buffer.length, 32000 * 120 - capturedBytes));
                if (count < 0 && !stopRequested) throw new IOException("Microphone capture failed (" + count + ")");
                if (count > 0) { pcm.write(buffer, 0, count); capturedBytes += count; }
                else if (!stopRequested) Thread.sleep(10);
            }
        } catch (Exception error) { if (!stopRequested) failure = error; }
        finally {
            synchronized (this) {
                if (recorder != null) {
                    try { recorder.stop(); } catch (IllegalStateException ignored) { }
                    recorder.release();
                    recorder = null;
                }
            }
        }
        listener.complete(canceled ? new byte[0] : pcm.toByteArray(), failure, canceled);
    }
}
