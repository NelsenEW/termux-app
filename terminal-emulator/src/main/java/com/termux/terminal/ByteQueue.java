package com.termux.terminal;

/**
 * A circular byte buffer.
 *
 * Termux Kitty fix (v156 hotfix): the upstream class assumed one producer and one consumer and
 * used notify(). Termux Kitty writes to the terminal-to-process queue from more than one thread
 * (UI thread for keys/IME and the OSC 5522 clipboard thread for image replies). With notify(),
 * a wake-up could reach the other waiting writer instead of the reader, leaving every thread
 * waiting forever: the UI thread froze and Android raised an ANR.
 *
 * Fixes: notifyAll() everywhere, and a separate write lock so each write() call is atomic with
 * respect to other writers (keystrokes can no longer be interleaved inside an OSC 5522 packet).
 */
final class ByteQueue {

    private final byte[] mBuffer;
    private int mHead;
    private int mStoredBytes;
    private boolean mOpen = true;
    private final Object mWriteLock = new Object();

    public ByteQueue(int size) {
        mBuffer = new byte[size];
    }

    public synchronized void close() {
        mOpen = false;
        notifyAll();
    }

    public synchronized int read(byte[] buffer, boolean block) {
        while (mStoredBytes == 0 && mOpen) {
            if (block) {
                try {
                    wait();
                } catch (InterruptedException e) {
                    // Ignore.
                }
            } else {
                return 0;
            }
        }
        if (!mOpen) return -1;

        int totalRead = 0;
        int bufferLength = mBuffer.length;
        boolean wasFull = bufferLength == mStoredBytes;
        int length = buffer.length;
        int offset = 0;
        while (length > 0 && mStoredBytes > 0) {
            int oneRun = Math.min(bufferLength - mHead, mStoredBytes);
            int bytesToCopy = Math.min(length, oneRun);
            System.arraycopy(mBuffer, mHead, buffer, offset, bytesToCopy);
            mHead += bytesToCopy;
            if (mHead >= bufferLength) mHead = 0;
            mStoredBytes -= bytesToCopy;
            length -= bytesToCopy;
            offset += bytesToCopy;
            totalRead += bytesToCopy;
        }
        if (wasFull) notifyAll();
        return totalRead;
    }

    /**
     * Attempt to write the specified portion of the provided buffer to the queue.
     * <p/>
     * Returns whether the output was totally written, false if it was closed before.
     */
    public boolean write(byte[] buffer, int offset, int lengthToWrite) {
        if (lengthToWrite + offset > buffer.length) {
            throw new IllegalArgumentException("length + offset > buffer.length");
        } else if (lengthToWrite <= 0) {
            throw new IllegalArgumentException("length <= 0");
        }

        final int bufferLength = mBuffer.length;

        synchronized (mWriteLock) {
            synchronized (this) {
                while (lengthToWrite > 0) {
                    while (bufferLength == mStoredBytes && mOpen) {
                        try {
                            wait();
                        } catch (InterruptedException e) {
                            // Ignore.
                        }
                    }
                    if (!mOpen) return false;
                    final boolean wasEmpty = mStoredBytes == 0;
                    int bytesToWriteBeforeWaiting = Math.min(lengthToWrite, bufferLength - mStoredBytes);
                    lengthToWrite -= bytesToWriteBeforeWaiting;

                    while (bytesToWriteBeforeWaiting > 0) {
                        int tail = mHead + mStoredBytes;
                        int oneRun;
                        if (tail >= bufferLength) {
                            tail = tail - bufferLength;
                            oneRun = mHead - tail;
                        } else {
                            oneRun = bufferLength - tail;
                        }
                        int bytesToCopy = Math.min(oneRun, bytesToWriteBeforeWaiting);
                        System.arraycopy(buffer, offset, mBuffer, tail, bytesToCopy);
                        offset += bytesToCopy;
                        bytesToWriteBeforeWaiting -= bytesToCopy;
                        mStoredBytes += bytesToCopy;
                    }
                    if (wasEmpty) notifyAll();
                }
            }
        }
        return true;
    }
}
