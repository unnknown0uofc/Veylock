package org.bukkit.event.inventory;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class InventoryOpenEvent extends InventoryEvent implements Cancellable {
  public final HumanEntity getPlayer() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public HandlerList getHandlers() { throw null; }
}
