package com.termux.app.dictation;

import com.termux.terminal.TerminalSession;

public final class DictationResult {
    private final TerminalSession target;
    private String text;

    public DictationResult(TerminalSession target, String transcript) {
        this.target = target;
        update(transcript);
    }

    public String text() { return text; }
    public void update(String transcript) { text = WisprProtocol.terminalText(transcript); }

    public boolean insert(TerminalSession current, boolean terminalFocused) {
        if (target == null || target != current || !terminalFocused || !target.isRunning() ||
            target.getEmulator() == null || text.isEmpty()) return false;
        target.getEmulator().paste(text);
        text = "";
        return true;
    }
}
