// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.mod;

import io.netty.channel.Channel;

public interface VeylockConnection {
    LoginState veylock$state();

    Channel veylock$channel();
}
