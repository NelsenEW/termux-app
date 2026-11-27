package com.termux.terminal;
import java.util.concurrent.atomic.AtomicLong;
public class Stress {
  public static void main(String[] a) throws Exception {
    int rounds = Integer.parseInt(a[0]); int stalls = 0; boolean interleave = false;
    for (int r = 0; r < rounds; r++) {
      final ByteQueue q = new ByteQueue(4096);
      final AtomicLong got = new AtomicLong();
      final byte[] big = new byte[5500]; java.util.Arrays.fill(big, (byte)'B');
      final byte[] key = new byte[]{'k'};
      final int N = 200;
      final boolean[] inter = {false};
      Thread reader = new Thread(() -> { byte[] b = new byte[4096]; int run=0; while (true) { int n = q.read(b, true); if (n < 0) return;
        for (int i=0;i<n;i++){ if (b[i]=='B') run++; else { if (run%5500!=0) inter[0]=true; run=0; } } got.addAndGet(n);} });
      Thread clip = new Thread(() -> { for (int i=0;i<N;i++) q.write(big,0,big.length); });
      Thread ui = new Thread(() -> { for (int i=0;i<N*20;i++) q.write(key,0,1); });
      reader.setDaemon(true); clip.setDaemon(true); ui.setDaemon(true);
      reader.start(); clip.start(); ui.start();
      long want = (long)N*5500 + N*20; long t0 = System.currentTimeMillis();
      while (got.get() < want && System.currentTimeMillis()-t0 < 3000) Thread.sleep(5);
      if (got.get() < want) stalls++;
      if (inter[0]) interleave = true;
      q.close();
    }
    System.out.println("rounds="+rounds+" deadlocked="+stalls+" keystroke-inside-packet="+interleave);
  }
}
