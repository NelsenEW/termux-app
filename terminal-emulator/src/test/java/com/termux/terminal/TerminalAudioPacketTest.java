package com.termux.terminal;

import java.util.Base64;
import org.junit.Test;
import static org.junit.Assert.*;

public class TerminalAudioPacketTest {
    @Test public void parsesSupportQuery() {
        TerminalAudioPacket packet = new TerminalAudioPacket("a=q,i=991;");
        assertEquals("q", packet.action);
        assertEquals(991, packet.id);
        assertEquals(0, packet.payload.length);
    }

    @Test public void parsesTimestampAndIndependentOpusPacket() {
        byte[] opus = new byte[]{(byte) 0xfc, (byte) 0xff, (byte) 0xfe};
        TerminalAudioPacket packet = new TerminalAudioPacket("a=t,i=4,s=opus/raw,r=48000,c=2,T=20;" + Base64.getEncoder().encodeToString(opus));
        assertEquals(20, packet.timestamp());
        assertEquals(48000, packet.integer("r", 0));
        assertArrayEquals(opus, packet.payload);
    }

    @Test public void rejectsMalformedOrOversizedPackets() {
        for (String command : new String[]{"a=q,i=0;", "a=q,i=-2;", "a=q,i=x;", "a=q,i=1,i=2;", "a=t,i=1;!", "a=t,i=1;" + Base64.getEncoder().encodeToString(new byte[4097])}) {
            try { new TerminalAudioPacket(command); fail(command.substring(0, Math.min(command.length(), 40))); }
            catch (IllegalArgumentException expected) {}
        }
    }

    @Test public void requiresNonnegativeTimestamp() {
        for (String command : new String[]{"i=1;", "i=1,T=-1;", "i=1,T=x;"}) {
            try { new TerminalAudioPacket(command).timestamp(); fail(command); }
            catch (IllegalArgumentException expected) {}
        }
    }
}
