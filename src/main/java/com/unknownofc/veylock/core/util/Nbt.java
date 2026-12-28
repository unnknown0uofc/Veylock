// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.core.util;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Nbt {
    private static final int END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6, BYTES = 7, STRING = 8, LIST = 9, COMPOUND = 10, INTS = 11, LONGS = 12;
    private static final int MAX_DEPTH = 32;

    private Nbt() {
    }

    public static byte[] write(Map<String, Object> root) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream(512);
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(COMPOUND);
            payload(out, root);
            out.flush();
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static int type(Object v) {
        if (v instanceof Boolean || v instanceof Byte) return BYTE;
        if (v instanceof Integer) return INT;
        if (v instanceof Long) return LONG;
        if (v instanceof Float) return FLOAT;
        if (v instanceof Double) return DOUBLE;
        if (v instanceof String) return STRING;
        if (v instanceof List) return LIST;
        if (v instanceof Map) return COMPOUND;
        throw new IllegalArgumentException("no tag for " + v);
    }

    private static void payload(DataOutputStream out, Object v) throws IOException {
        if (v instanceof Boolean b) out.writeByte(b ? 1 : 0);
        else if (v instanceof Byte b) out.writeByte(b);
        else if (v instanceof Integer i) out.writeInt(i);
        else if (v instanceof Long l) out.writeLong(l);
        else if (v instanceof Float f) out.writeFloat(f);
        else if (v instanceof Double d) out.writeDouble(d);
        else if (v instanceof String s) out.writeUTF(s);
        else if (v instanceof List<?> list) {
            int type = list.isEmpty() ? END : type(list.get(0));
            out.writeByte(type);
            out.writeInt(list.size());
            for (Object o : list) {
                if (type(o) != type) throw new IllegalArgumentException("mixed list");
                payload(out, o);
            }
        } else if (v instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> e : map.entrySet()) {
                if (e.getValue() == null) continue;
                out.writeByte(type(e.getValue()));
                out.writeUTF(String.valueOf(e.getKey()));
                payload(out, e.getValue());
            }
            out.writeByte(END);
        } else throw new IllegalArgumentException("no tag for " + v);
    }

    public static Map<String, Object> read(DataInputStream in) throws IOException {
        int type = in.readUnsignedByte();
        if (type == END) return Map.of();
        if (type != COMPOUND) throw new IOException("not a compound");
        return Json.object((Map<?, ?>) value(in, COMPOUND, 0));
    }

    private static Object value(DataInputStream in, int type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("too deep");
        switch (type) {
            case BYTE:
                return in.readByte();
            case SHORT:
                return (int) in.readShort();
            case INT:
                return in.readInt();
            case LONG:
                return in.readLong();
            case FLOAT:
                return in.readFloat();
            case DOUBLE:
                return in.readDouble();
            case STRING:
                return in.readUTF();
            case BYTES:
                skip(in, 1);
                return null;
            case INTS:
                skip(in, 4);
                return null;
            case LONGS:
                skip(in, 8);
                return null;
            case LIST: {
                int inner = in.readUnsignedByte();
                int size = in.readInt();
                if (size < 0 || size > in.available() || inner == END && size > 0) throw new IOException("bad list");
                List<Object> out = new ArrayList<>(Math.min(size, 64));
                for (int i = 0; i < size; i++) out.add(value(in, inner, depth + 1));
                return out;
            }
            case COMPOUND: {
                Map<String, Object> out = new LinkedHashMap<>();
                int t;
                while ((t = in.readUnsignedByte()) != END) {
                    String name = in.readUTF();
                    out.put(name, value(in, t, depth + 1));
                }
                return out;
            }
            default:
                throw new IOException("unknown tag " + type);
        }
    }

    private static void skip(DataInputStream in, int width) throws IOException {
        int size = in.readInt();
        if (size < 0 || (long) size * width > in.available()) throw new IOException("bad array");
        in.skipBytes(size * width);
    }
}
