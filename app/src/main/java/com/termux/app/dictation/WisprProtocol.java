package com.termux.app.dictation;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class WisprProtocol {
    private WisprProtocol() {}

    public static List<byte[]> requests(String userId, byte[] pcm) {
        if (userId == null || userId.isEmpty()) throw new IllegalArgumentException("Sign in to Wispr first");
        if (pcm.length == 0 || pcm.length % 2 != 0 || pcm.length > 16000 * 2 * 120)
            throw new IllegalArgumentException("Recording must contain 16 kHz mono PCM16, up to two minutes");
        String id = UUID.randomUUID().toString();
        byte[] version = join(integer(1, 0), integer(2, 1), integer(3, 0));
        byte[] client = join(string(1, "Kitty Wispr Bridge"), integer(2, 6), bytes(3, version));
        byte[] metadata = join(string(1, userId), string(2, id), string(3, id),
            integer(4, 1), integer(5, 1), bytes(6, client));
        byte[] preferences = bytes(2, new byte[]{1});
        List<byte[]> result = new ArrayList<>();
        result.add(bytes(1, join(bytes(1, metadata), bytes(2, preferences), bytes(3, new byte[0]))));
        for (int offset = 0; offset < pcm.length; offset += 32000) {
            byte[] packet = java.util.Arrays.copyOfRange(pcm, offset, Math.min(offset + 32000, pcm.length));
            result.add(bytes(3, bytes(1, bytes(1, packet))));
        }
        result.add(integer(4, 1));
        return result;
    }

    public static final class Response {
        public String text = "";
        public int status;
        public boolean hasResult;
    }

    public static Response response(byte[] data) {
        Response result = new Response();
        String raw = "", formatted = "";
        for (Field field : fields(data)) {
            if (field.wire != 2) continue;
            if (field.number == 1) {
                result.hasResult = true;
                for (Field value : fields(field.bytes)) {
                    if (value.number == 5 && value.wire == 0) result.status = (int) value.integer;
                    if (value.number == 1 && value.wire == 2) {
                        for (Field output : fields(value.bytes))
                            if (output.number == 2 && output.wire == 2) result.text = utf8(output.bytes);
                    }
                }
            } else if (field.number == 2) {
                for (Field value : fields(field.bytes)) {
                    if (value.wire != 2 || (value.number != 2 && value.number != 3)) continue;
                    for (Field text : fields(value.bytes)) {
                        if (text.number == 1 && text.wire == 2) {
                            if (value.number == 2) raw = utf8(text.bytes);
                            else formatted = utf8(text.bytes);
                        }
                    }
                }
            }
        }
        if (result.text.isEmpty()) result.text = formatted.isEmpty() ? raw : formatted;
        return result;
    }

    public static String terminalText(String text) {
        return text.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}]+", " ").trim();
    }

    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException error) { throw new IllegalArgumentException("Invalid transcript encoding"); }
    }

    private static byte[] string(int number, String value) { return bytes(number, value.getBytes(StandardCharsets.UTF_8)); }
    private static byte[] integer(int number, long value) { return join(varint(number << 3), varint(value)); }
    private static byte[] bytes(int number, byte[] value) {
        return join(varint((number << 3) | 2), varint(value.length), value);
    }
    private static byte[] varint(long value) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        do {
            int next = (int) (value & 127);
            value >>>= 7;
            out.write(value == 0 ? next : next | 128);
        } while (value != 0);
        return out.toByteArray();
    }
    private static byte[] join(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) out.write(part, 0, part.length);
        return out.toByteArray();
    }
    private static final class Field {
        int number, wire;
        long integer;
        byte[] bytes;
    }
    private static long readVarint(byte[] data, int[] position) {
        long result = 0;
        for (int i = 0; i < 10; i++) {
            if (position[0] >= data.length) throw new IllegalArgumentException("Truncated transcription response");
            int next = data[position[0]++] & 255;
            if (i == 9 && next > 1) throw new IllegalArgumentException("Invalid transcription integer");
            result |= (long) (next & 127) << (i * 7);
            if (next < 128) return result;
        }
        throw new IllegalArgumentException("Invalid transcription integer");
    }
    private static List<Field> fields(byte[] data) {
        List<Field> fields = new ArrayList<>();
        int[] position = {0};
        while (position[0] < data.length) {
            long tag = readVarint(data, position);
            if (tag <= 0 || (tag >>> 3) >= (1L << 29)) throw new IllegalArgumentException("Invalid transcription field");
            Field field = new Field();
            field.number = (int) (tag >>> 3);
            field.wire = (int) (tag & 7);
            if (field.number == 0) throw new IllegalArgumentException("Invalid transcription field");
            if (field.wire == 0) field.integer = readVarint(data, position);
            else {
                long length;
                if (field.wire == 2) length = readVarint(data, position);
                else if (field.wire == 1) length = 8;
                else if (field.wire == 5) length = 4;
                else throw new IllegalArgumentException("Unsupported transcription field");
                if (length < 0 || length > data.length - position[0]) throw new IllegalArgumentException("Truncated transcription field");
                field.bytes = java.util.Arrays.copyOfRange(data, position[0], position[0] + (int) length);
                position[0] += (int) length;
            }
            fields.add(field);
        }
        return fields;
    }
}
