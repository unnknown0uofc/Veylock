// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import net.minecraftforge.fml.common.Mod;
import org.apache.commons.lang3.tuple.Pair;

import java.util.function.BiPredicate;
import java.util.function.Supplier;

@Mod("veylock")
public final class ForgeEntry {
    public ForgeEntry() {
        try {
            Class<?> point = Class.forName("net.minecraftforge.fml.ExtensionPoint");
            Class<?> context = Class.forName("net.minecraftforge.fml.ModLoadingContext");
            String serverOnly = (String) Class.forName("net.minecraftforge.fml.network.FMLNetworkConstants").getField("IGNORESERVERONLY").get(null);
            Supplier<String> version = () -> serverOnly;
            BiPredicate<String, Boolean> any = (remote, network) -> true;
            Supplier<Object> test = () -> Pair.of(version, any);
            context.getMethod("registerExtensionPoint", point, Supplier.class).invoke(context.getMethod("get").invoke(null), point.getField("DISPLAYTEST").get(null), test);
        } catch (ReflectiveOperationException | RuntimeException e) {
            VeylockMod.LOG.fine("The server list check was not changed: " + e);
        }
    }
}
