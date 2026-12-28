// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.bukkit;

import io.netty.channel.Channel;

import java.net.InetAddress;
import java.util.UUID;

public interface LoginAccess {
    boolean usesAuthentication() throws ReflectiveOperationException;

    void setUsesAuthentication(boolean value) throws ReflectiveOperationException;

    boolean isHello(Object msg);

    String helloName(Object hello) throws ReflectiveOperationException;

    UUID helloProfileId(Object hello) throws ReflectiveOperationException;

    int keyRequestKind(Object msg);

    Object loginListener(Object connection);

    String loginState(Object listener);

    InetAddress remoteIp(Object connection, Channel channel);

    String host(Object connection);

    String describe();
}
