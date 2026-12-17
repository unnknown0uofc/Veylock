package org.bukkit.event.block;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
public class BlockBreakEvent extends BlockExpEvent implements Cancellable {
  public Player getPlayer() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
}
