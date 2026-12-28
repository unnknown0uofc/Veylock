// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.common;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.LoginMethod;
import com.unknownofc.veylock.core.crypto.Hmac;
import com.unknownofc.veylock.core.util.ExpiringMap;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.UUID;

public final class BridgeProtocol {
    public static final String CHANNEL = "veylock:main";
    private static final byte VERSION = 1;
    private static final byte TYPE_STATE = 1;
    private static final byte TYPE_REQUEST = 2;
    private static final long MAX_SKEW_MS = 120_000;

    public record State(UUID uuid, boolean authenticated, AccountType type, LoginMethod method, String name, boolean fresh, String stage) {
    }

    private final Hmac hmac;
    private final SecureRandom random = new SecureRandom();
    private final ExpiringMap<Long, Boolean> seenNonces = new ExpiringMap<>(100_000);

    public BridgeProtocol(Hmac hmac) {
        this.hmac = hmac;
    }

    public byte[] encodeState(State s) {
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream(96);
            DataOutputStream out = new DataOutputStream(bos);
            out.writeByte(VERSION);
            out.writeByte(TYPE_STATE);
            out.writeLong(System.currentTimeMillis());
            out.writeLong(random.nextLong());
            out.writeLong(s.uuid.getMostSignificantBits());
            out.writeLong(s.uuid.getLeastSignificantBits());
            out.writeBoolean(s.authenticated);
            out.writeByte(s.type == null ? -1 : s.type.ordinal());
            out.writeByte(s.method == null ? -1 : s.method.ordinal());
            out.writeUTF(s.name == null ? "" : s.name);
            out.writeBoolean(s.fresh);
            out.writeUTF(s.stage == null ? "login" : s.stage);
            out.flush();
            byte[] body = bos.toByteArray();
            byte[] sig = hmac.sign(body, 0, body.length);
            byte[] all = Arrays.copyOf(body, body.length + sig.length);
            System.arraycopy(sig, 0, all, body.length, sig.length);
            return all;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public State decodeState(byte[] data) {
        if (data == null || data.length < 2 + Hmac.LENGTH || data[0] != VERSION || data[1] != TYPE_STATE) return null;
        int bodyLen = data.length - Hmac.LENGTH;
        byte[] sig = Arrays.copyOfRange(data, bodyLen, data.length);
        if (!hmac.verify(data, 0, bodyLen, sig)) return null;
        try {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(data, 2, bodyLen - 2));
            long ts = in.readLong();
            long nonce = in.readLong();
            if (Math.abs(System.currentTimeMillis() - ts) > MAX_SKEW_MS) return null;
            synchronized (seenNonces) {
                if (seenNonces.containsKey(nonce)) return null;
                seenNonces.put(nonce, Boolean.TRUE, MAX_SKEW_MS * 2);
            }
            UUID uuid = new UUID(in.readLong(), in.readLong());
            boolean auth = in.readBoolean();
            int t = in.readByte();
            int m = in.readByte();
            String name = in.readUTF();
            AccountType type = t >= 0 && t < AccountType.values().length ? AccountType.values()[t] : null;
            LoginMethod method = m >= 0 && m < LoginMethod.values().length ? LoginMethod.values()[m] : null;
            boolean fresh = in.available() > 0 && in.readBoolean();
            String stage = in.available() > 0 ? in.readUTF() : "login";
            return new State(uuid, auth, type, method, name, fresh, stage);
        } catch (IOException e) {
            return null;
        }
    }

    public static byte[] encodeRequest(UUID uuid) {
        byte[] b = new byte[18];
        b[0] = VERSION;
        b[1] = TYPE_REQUEST;
        long m = uuid.getMostSignificantBits(), l = uuid.getLeastSignificantBits();
        for (int i = 0; i < 8; i++) {
            b[2 + i] = (byte) (m >>> (56 - 8 * i));
            b[10 + i] = (byte) (l >>> (56 - 8 * i));
        }
        return b;
    }

    public static UUID decodeRequest(byte[] b) {
        if (b == null || b.length != 18 || b[0] != VERSION || b[1] != TYPE_REQUEST) return null;
        long m = 0, l = 0;
        for (int i = 0; i < 8; i++) {
            m = (m << 8) | (b[2 + i] & 0xff);
            l = (l << 8) | (b[10 + i] & 0xff);
        }
        return new UUID(m, l);
    }

    public void cleanup() {
        seenNonces.cleanup();
    }
}
