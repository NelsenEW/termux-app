package com.termux.app.shortcuts;

import android.util.AtomicFile;
import android.view.KeyEvent;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

public final class KittyKeyBindings {
    public enum Action {
        DEVELOPER_MODE("device.developer_mode"), BANKING_MODE("device.banking_mode"),
        BROWSER_OPEN("browser.open"), CLIPBOARD_OPEN("clipboard.open"), CLIPBOARD_PASTE("clipboard.paste"), SCREENSHOT_COPY("screenshot.copy"),
        DICTATION_TOGGLE("dictation.toggle"), DICTATION_SETTINGS("dictation.settings"), CONFIG_RELOAD("config.reload"), CONFIG_EDIT("config.edit"),
        SESSION_NEW("session.new"), SESSION_NEXT("session.next"), SESSION_PREVIOUS("session.previous"),
        SESSION_RENAME("session.rename"), SESSION_CLOSE("session.close"),
        SESSION_1("session.1"), SESSION_2("session.2"), SESSION_3("session.3"),
        SESSION_4("session.4"), SESSION_5("session.5"), SESSION_6("session.6"),
        SESSION_7("session.7"), SESSION_8("session.8"), SESSION_9("session.9"),
        KEYBOARD_TOGGLE("keyboard.toggle"), TOOLBAR_TOGGLE("toolbar.toggle"),
        SIDEBAR_OPEN("sidebar.open"), SIDEBAR_CLOSE("sidebar.close"), URLS_OPEN("urls.open"),
        FONT_INCREASE("font.increase"), FONT_DECREASE("font.decrease"), TERMINAL_MENU("terminal.menu");

        public final String name;
        Action(String name) { this.name = name; }

        static Action fromName(String name) {
            for (Action action : values()) if (action.name.equals(name)) return action;
            throw new IllegalArgumentException("Unknown action: " + name);
        }
    }

    public static final String DEFAULT_CONFIG =
        "# Kitty shortcuts. This file replaces the default bindings.\n" +
        "# Edit locally, then press Ctrl+Alt+R or run kitty-reload-settings.\n" +
        "# Remove a line to let that combination reach the terminal/tmux.\n" +
        "# Dictation defaults to OpenWispr Personal; choose a provider with dictation.settings.\n" +
        "bind print screenshot.copy\n" +
        "bind alt+print screenshot.copy\n" +
        "bind ctrl+alt+v clipboard.open\n" +
        "bind ctrl+shift+v clipboard.paste\n" +
        "bind ctrl+alt+space dictation.toggle\n" +
        "bind ctrl+alt+shift+space dictation.settings\n" +
        "bind ctrl+alt+r config.reload\n" +
        "bind ctrl+alt+b browser.open\n" +
        "bind ctrl+alt+shift+b config.edit\n" +
        "bind ctrl+shift+w session.close\n" +
        "bind ctrl+alt+c session.new\n" +
        "bind ctrl+alt+n session.next\n" +
        "bind ctrl+alt+p session.previous\n" +
        "bind ctrl+alt+down session.next\n" +
        "bind ctrl+alt+up session.previous\n" +
        "bind ctrl+alt+shift+r session.rename\n" +
        "bind ctrl+alt+k keyboard.toggle\n" +
        "bind ctrl+alt+q toolbar.toggle\n" +
        "bind ctrl+alt+right sidebar.open\n" +
        "bind ctrl+alt+left sidebar.close\n" +
        "bind ctrl+alt+u urls.open\n" +
        "bind ctrl+alt+m terminal.menu\n" +
        "bind ctrl+alt+shift+equals font.increase\n" +
        "bind ctrl+alt+minus font.decrease\n" +
        "bind ctrl+alt+1 session.1\n" +
        "bind ctrl+alt+2 session.2\n" +
        "bind ctrl+alt+3 session.3\n" +
        "bind ctrl+alt+4 session.4\n" +
        "bind ctrl+alt+5 session.5\n" +
        "bind ctrl+alt+6 session.6\n" +
        "bind ctrl+alt+7 session.7\n" +
        "bind ctrl+alt+8 session.8\n" +
        "bind ctrl+alt+9 session.9\n";

    private static final int MAX_LENGTH = 65536;
    private static final int MODIFIERS = KeyEvent.META_CTRL_ON | KeyEvent.META_ALT_ON |
        KeyEvent.META_SHIFT_ON | KeyEvent.META_META_ON;
    private final File file;
    private Map<Long, Action> bindings = parse(DEFAULT_CONFIG);

    public KittyKeyBindings(File file) { this.file = file; }
    public File file() { return file; }

    public static Map<Long, Action> parse(String text) {
        if (text.length() > MAX_LENGTH) throw new IllegalArgumentException("Configuration exceeds 64 KiB");
        Map<Long, Action> result = new LinkedHashMap<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].split("#", 2)[0].trim();
            if (line.isEmpty()) continue;
            try {
                String[] parts = line.split("\\s+");
                if (parts.length != 3 || !parts[0].equals("bind"))
                    throw new IllegalArgumentException("Expected: bind ctrl+alt+key action");
                long chord = chord(parts[1]);
                if (result.containsKey(chord)) throw new IllegalArgumentException("Duplicate key combination: " + parts[1]);
                result.put(chord, Action.fromName(parts[2]));
            } catch (IllegalArgumentException error) {
                throw new IllegalArgumentException("Line " + (i + 1) + ": " + error.getMessage());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public static long chord(String text) {
        String[] tokens = text.toLowerCase(Locale.ROOT).split("\\+", -1);
        int modifiers = 0;
        for (int i = 0; i < tokens.length - 1; i++) {
            int modifier;
            switch (tokens[i]) {
                case "ctrl": case "control": modifier = KeyEvent.META_CTRL_ON; break;
                case "alt": modifier = KeyEvent.META_ALT_ON; break;
                case "shift": modifier = KeyEvent.META_SHIFT_ON; break;
                case "super": case "meta": modifier = KeyEvent.META_META_ON; break;
                default: throw new IllegalArgumentException("Unknown modifier: " + tokens[i]);
            }
            if ((modifiers & modifier) != 0) throw new IllegalArgumentException("Repeated modifier: " + tokens[i]);
            modifiers |= modifier;
        }
        String key = tokens[tokens.length - 1].toUpperCase(Locale.ROOT);
        if (key.equals("PRINT") || key.equals("PRINTSCREEN")) key = "SYSRQ";
        if ((modifiers & ~KeyEvent.META_SHIFT_ON) == 0 && !key.equals("SYSRQ"))
            throw new IllegalArgumentException("Include Ctrl, Alt or Meta");
        if (key.equals("UP") || key.equals("DOWN") || key.equals("LEFT") || key.equals("RIGHT")) key = "DPAD_" + key;
        int code;
        try { code = KeyEvent.class.getField("KEYCODE_" + key).getInt(null); }
        catch (ReflectiveOperationException error) {
            throw new IllegalArgumentException("Unknown key: " + key);
        }
        if (code == KeyEvent.KEYCODE_UNKNOWN || KeyEvent.isModifierKey(code))
            throw new IllegalArgumentException("Unknown or modifier-only key: " + key);
        return identity(code, modifiers);
    }

    private static long identity(int keyCode, int metaState) {
        int modifiers = KeyEvent.normalizeMetaState(metaState) & MODIFIERS;
        return ((long) keyCode << 32) | modifiers;
    }

    public Action action(KeyEvent event) {
        return bindings.get(identity(event.getKeyCode(), event.getMetaState()));
    }

    public String read() throws IOException {
        AtomicFile atomic = new AtomicFile(file);
        if (!file.exists() && !new File(file + ".bak").exists()) return DEFAULT_CONFIG;
        StringBuilder text = new StringBuilder();
        try (FileInputStream stream = atomic.openRead();
             InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            char[] buffer = new char[4096];
            int count;
            while ((count = reader.read(buffer)) != -1) {
                if (text.length() + count > MAX_LENGTH) throw new IOException("Configuration exceeds 64 KiB");
                text.append(buffer, 0, count);
            }
        }
        return text.toString();
    }

    public void reload() throws IOException {
        String text = read();
        Map<Long, Action> candidate = parse(text);
        if (!file.exists()) write(text);
        bindings = candidate;
    }

    public void save(String text) throws IOException {
        Map<Long, Action> candidate = parse(text);
        write(text);
        bindings = candidate;
    }

    private void write(String text) throws IOException {
        File directory = file.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Cannot create " + directory);
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream stream = null;
        try {
            stream = atomic.startWrite();
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(stream);
        } catch (IOException error) {
            atomic.failWrite(stream);
            throw error;
        }
    }
}
