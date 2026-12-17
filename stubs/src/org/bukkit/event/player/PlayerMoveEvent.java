package org.bukkit.event.player;
import org.bukkit.Location;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class PlayerMoveEvent extends PlayerEvent implements Cancellable {
  public Location getFrom() { throw null; }
  public Location getTo() { throw null; }
  public void setTo(Location to) { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public HandlerList getHandlers() { throw null; }
}
