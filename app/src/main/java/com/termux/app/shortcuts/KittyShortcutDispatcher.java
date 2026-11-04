package com.termux.app.shortcuts;

import android.view.KeyEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

public final class KittyShortcutDispatcher {
    private final KittyKeyBindings bindings;
    private final Consumer<KittyKeyBindings.Action> execute;
    private final Map<Long, Long> pressed = new HashMap<>();

    public KittyShortcutDispatcher(KittyKeyBindings bindings, Consumer<KittyKeyBindings.Action> execute) {
        this.bindings = bindings;
        this.execute = execute;
    }

    public boolean handle(KeyEvent event, boolean enabled) {
        long key = ((long) event.getDeviceId() << 32) | (event.getKeyCode() & 0xffffffffL);
        if (event.getAction() == KeyEvent.ACTION_UP) return pressed.remove(key) != null;
        if (event.getAction() != KeyEvent.ACTION_DOWN) return false;
        Long downTime = pressed.get(key);
        if (downTime != null && (event.getRepeatCount() > 0 || downTime == event.getDownTime())) return true;
        pressed.remove(key);
        if (!enabled) return false;
        KittyKeyBindings.Action action = bindings.action(event);
        if (action == null) return false;
        pressed.put(key, event.getDownTime());
        if (event.getRepeatCount() == 0) execute.accept(action);
        return true;
    }
}
