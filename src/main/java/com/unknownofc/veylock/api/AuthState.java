// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.api;

public enum AuthState {
    AUTHENTICATED,
    NEED_LOGIN,
    NEED_REGISTER,
    NEED_SECOND_FACTOR,
    NEED_SECOND_FACTOR_SETUP
}
