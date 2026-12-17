package com.velocitypowered.api.event.player;
import java.util.Optional;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.RegisteredServer;
public final class ServerPreConnectEvent implements ResultedEvent<ServerPreConnectEvent.ServerResult> {
  public Player getPlayer() { throw null; }
  public ServerResult getResult() { throw null; }
  public void setResult(ServerResult result) { throw null; }
  public RegisteredServer getOriginalServer() { throw null; }
  public RegisteredServer getPreviousServer() { throw null; }
  public static class ServerResult implements ResultedEvent.Result {
    public boolean isAllowed() { throw null; }
    public Optional<RegisteredServer> getServer() { throw null; }
    public static ServerResult denied() { throw null; }
    public static ServerResult allowed(RegisteredServer server) { throw null; }
  }
}
