package org.bukkit.event.player;
import java.net.InetAddress;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.event.Event;
import org.bukkit.event.HandlerList;
public class AsyncPlayerPreLoginEvent extends Event {
  public Result getLoginResult() { throw null; }
  public void disallow(Result result, Component message) { throw null; }
  public String getName() { throw null; }
  public InetAddress getAddress() { throw null; }
  public UUID getUniqueId() { throw null; }
  public com.destroystokyo.paper.profile.PlayerProfile getPlayerProfile() { throw null; }
  public void setPlayerProfile(com.destroystokyo.paper.profile.PlayerProfile profile) { throw null; }
  public io.papermc.paper.connection.PlayerLoginConnection getConnection() { throw null; }
  public HandlerList getHandlers() { throw null; }
  public enum Result { ALLOWED, KICK_FULL, KICK_BANNED, KICK_WHITELIST, KICK_OTHER }
  public InetAddress getRawAddress() { throw null; }
}
