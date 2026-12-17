package org.bukkit.event.player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class PlayerKickEvent extends PlayerEvent implements Cancellable {
  public Cause getCause() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public HandlerList getHandlers() { throw null; }
  public enum Cause { FLYING_PLAYER }
}
