package com.termux.app.dictation;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class WisprProtocolTest {
    private byte[] hex(String text) {
        byte[] bytes = new byte[text.length() / 2];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) Integer.parseInt(text.substring(i * 2, i * 2 + 2), 16);
        return bytes;
    }

    @Test public void pcmPacketsAndCommitMatchRecoveredWireContract() {
        List<byte[]> requests = WisprProtocol.requests("user", hex("0100ff7f"));
        assertArrayEquals(hex("1a080a060a040100ff7f"), requests.get(1));
        assertArrayEquals(hex("2001"), requests.get(2));
        String init = new String(requests.get(0), StandardCharsets.ISO_8859_1);
        assertTrue(init.contains("Kitty Wispr Bridge"));
        assertFalse(new String(requests.get(1), StandardCharsets.ISO_8859_1).contains("RIFF"));
    }

    @Test public void audioSplitsAtOneSecondBoundaries() {
        List<byte[]> requests = WisprProtocol.requests("user", new byte[32002]);
        assertEquals(4, requests.size());
        assertArrayEquals(hex("1a060a040a020000"), requests.get(2));
    }

    @Test public void emptyOddAndOversizedAudioAreRejected() {
        for (byte[] pcm : new byte[][]{new byte[0], new byte[3], new byte[32000 * 120 + 2]}) {
            try { WisprProtocol.requests("user", pcm); fail(); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void plaintextAndErrorStatusArePreserved() {
        WisprProtocol.Response result = WisprProtocol.response(hex("0a0b0a07120568656c6c6f2801"));
        assertEquals("hello", result.text);
        assertEquals(1, result.status);
        assertTrue(result.hasResult);
        assertEquals(2, WisprProtocol.response(hex("0a0b0a0712056c696d69742802")).status);
    }

    @Test public void partialStateAndHeartbeatAreNotFinalTranscripts() {
        WisprProtocol.Response partial = WisprProtocol.response(hex("12091a070a056472616674"));
        assertEquals("draft", partial.text);
        assertFalse(partial.hasResult);
        assertFalse(WisprProtocol.response(hex("22070d000000401001")).hasResult);
    }

    @Test public void htmlIsNeverInsertedAsText() {
        assertEquals("", WisprProtocol.response(hex("0a0b0a070a0568656c6c6f2801")).text);
    }

    @Test public void malformedResponsesAreRejected() {
        for (String message : new String[]{"0a0578", "00", "ffffffffffffffffffffff", "0d00", "0a0a0a061204ffffffff2801"}) {
            try { WisprProtocol.response(hex(message)); fail(message); }
            catch (IllegalArgumentException expected) { }
        }
    }

    @Test public void terminalTextCannotSubmitOrInjectEscapeControls() {
        assertEquals("hello world safe", WisprProtocol.terminalText("hello\r\nworld\t\u001b\u0000safe\n"));
        assertEquals("你好 世界", WisprProtocol.terminalText("你好\u2028世界"));
    }
}
