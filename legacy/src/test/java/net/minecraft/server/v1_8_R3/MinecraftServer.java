// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package net.minecraft.server.v1_8_R3;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;

public class MinecraftServer {
    public final CraftOnline server = new CraftOnline();
    private final boolean reads;
    private boolean onlineMode;
    private final KeyPair keys;
    private ServerConnection connection;

    public MinecraftServer(boolean readsCraftServer, boolean withKeys) throws NoSuchAlgorithmException {
        reads = readsCraftServer;
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(1024);
        keys = withKeys ? generator.generateKeyPair() : null;
    }

    public boolean getOnlineMode() {
        return reads ? server.getOnlineMode() : onlineMode;
    }

    public void setOnlineMode(boolean on) {
        onlineMode = on;
    }

    public ServerConnection connection() {
        if (connection == null) connection = new ServerConnection(this);
        return connection;
    }
}
