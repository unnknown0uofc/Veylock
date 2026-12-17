package org.bukkit.event.block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class BlockPlaceEvent extends BlockEvent implements Cancellable {
  public Player getPlayer() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public HandlerList getHandlers() { throw null; }
}
