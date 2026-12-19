package com.termux.terminal;

public class TerminalAudioEscapeTest extends TerminalTestCase {
    public void testFragmentedAudioDoesNotPrintOrCorruptText() {
        withTerminalSized(20, 3);
        String command = "a=t,i=5,s=opus/raw,r=48000,c=2,T=0;/P/+";
        for (char value : ("before\033_A" + command + "\033\\after").toCharArray())
            enterString(String.valueOf(value));
        assertEquals(1, mOutput.audioCommands.size());
        assertEquals(command, mOutput.audioCommands.get(0));
        assertLinesAre("beforeafter         ", "                    ", "                    ");
    }

    public void testAudioCanBeInterleavedWithSynchronizedGraphicsFrame() {
        withTerminalSized(20, 3);
        enterString("\033[?2026h\033_Aa=q,i=2;\033\\hello\033[?2026l");
        assertEquals("a=q,i=2;", mOutput.audioCommands.get(0));
        assertFalse(mTerminal.isSynchronizedOutputActive());
        assertLinesAre("hello               ", "                    ", "                    ");
    }
}
