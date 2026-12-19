package com.termux.terminal;

import java.util.HashMap;
import java.util.Map;
import java.util.Base64;

public final class TerminalAudioPacket {
    public final Map<String, String> fields = new HashMap<>();
    public final byte[] payload;
    public final String action;
    public final int id;

    public TerminalAudioPacket(String command) {
        if (command.length() > 8192) throw new IllegalArgumentException("audio packet too large");
        String[] parts = command.split(";", 2);
        for (String field : parts[0].split(",")) {
            String[] pair = field.split("=", 2);
            if (pair.length != 2 || fields.put(pair[0], pair[1]) != null)
                throw new IllegalArgumentException("invalid audio control data");
        }
        action = fields.getOrDefault("a", "t");
        id = integer("i", 0);
        if (id <= 0) throw new IllegalArgumentException("invalid audio stream id");
        payload = parts.length == 2 && !parts[1].isEmpty() ? Base64.getDecoder().decode(parts[1]) : new byte[0];
        if (payload.length > 4096) throw new IllegalArgumentException("audio payload too large");
    }

    public int integer(String key, int fallback) {
        String value = fields.get(key);
        return value == null ? fallback : Integer.parseInt(value);
    }

    public long timestamp() {
        String value = fields.get("T");
        if (value == null) throw new IllegalArgumentException("audio timestamp required");
        long timestamp = Long.parseLong(value);
        if (timestamp < 0) throw new IllegalArgumentException("negative audio timestamp");
        return timestamp;
    }
}
