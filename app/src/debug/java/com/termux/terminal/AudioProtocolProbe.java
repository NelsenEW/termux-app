package com.termux.terminal;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;

public final class AudioProtocolProbe {
    public static void main(String[] args) throws Exception {
        TerminalAudioPlayer player = new TerminalAudioPlayer(System.out::println);
        player.accept("a=q,i=991;", true);
        String data = new String(Files.readAllBytes(Paths.get(args[0])), StandardCharsets.US_ASCII);
        int packets = 0;
        for (String sequence : data.split("\033\\\\")) {
            if (!sequence.startsWith("\033_A")) continue;
            player.accept(sequence.substring(3), true);
            packets++;
            Thread.sleep(20);
        }
        Thread.sleep(500);
        long written = player.getWrittenBytes();
        System.out.println("{\"packets\":" + packets + ",\"pcm_bytes\":" + written + "}");
        player.close();
        Thread.sleep(200);
        System.exit(written > 0 ? 0 : 1);
    }
}
