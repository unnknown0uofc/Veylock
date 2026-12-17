// Copyright (c) 2026 unknown (https://unknownofc.com/)
// SPDX-License-Identifier: GPL-3.0-only
package com.unknownofc.veylock.paper.api;

import com.unknownofc.veylock.api.AccountType;
import com.unknownofc.veylock.api.LoginMethod;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;

public final class VeylockLoginEvent extends Event {
    private static final HandlerList HANDLERS = new HandlerList();

    private final Player player;
    private final AccountType accountType;
    private final LoginMethod loginMethod;

    public VeylockLoginEvent(Player player, AccountType accountType, LoginMethod loginMethod) {
        super(false);
        this.player = player;
        this.accountType = accountType;
        this.loginMethod = loginMethod;
    }

    public Player getPlayer() {
        return player;
    }

    public AccountType getAccountType() {
        return accountType;
    }

    public LoginMethod getLoginMethod() {
        return loginMethod;
    }

    @Override
    public HandlerList getHandlers() {
        return HANDLERS;
    }

    public static HandlerList getHandlerList() {
        return HANDLERS;
    }
}
