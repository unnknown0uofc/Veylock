package com.velocitypowered.api.event.connection;
import com.velocitypowered.api.proxy.Player;
public final class DisconnectEvent {
  public Player getPlayer() { throw null; }
  public LoginStatus getLoginStatus() { throw null; }
  public enum LoginStatus { SUCCESSFUL_LOGIN, CONFLICTING_LOGIN, CANCELLED_BY_USER, CANCELLED_BY_PROXY, CANCELLED_BY_USER_BEFORE_COMPLETE, PRE_SERVER_JOIN }
}
