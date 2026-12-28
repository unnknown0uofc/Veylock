// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.unknownofc.veylock.common.Window;
import com.unknownofc.veylock.common.Windows;
import com.unknownofc.veylock.core.auth.AuthSession;
import com.unknownofc.veylock.core.util.Json;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.server.dialog.Dialog;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public final class Screens {
    private static final List<String> FIELDS = List.of("password", "repeat", "code", "old", "proof");

    private Screens() {
    }

    static ClientboundShowDialogPacket packet(Window window) {
        return new ClientboundShowDialogPacket(Holder.direct(Dialog.DIRECT_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(Json.write(window.json()))).getOrThrow()));
    }

    public static boolean click(Connection connection, String id, Object payload) {
        String action = Window.actionOf(id);
        if (action == null) return id.startsWith(Window.NAMESPACE + ":");
        VeylockMod m = VeylockMod.instance();
        LoginState s = VeylockMod.state(connection);
        AuthSession session = s.session;
        if (m == null || session == null) return true;
        Windows.View view = s.waiting instanceof LoginTask task && !task.passed() ? task : m.view(session);
        if (view != null) m.runtime().windows().click(session, action, values(payload), view);
        return true;
    }

    private static Map<String, String> values(Object payload) {
        Map<String, String> out = new HashMap<>();
        if (payload instanceof Optional<?> o) payload = o.orElse(null);
        if (!(payload instanceof CompoundTag tag)) return out;
        for (String f : FIELDS) {
            String v = tag.getStringOr(f, null);
            if (v != null && v.length() <= 256) out.put(f, v);
        }
        return out;
    }
}
