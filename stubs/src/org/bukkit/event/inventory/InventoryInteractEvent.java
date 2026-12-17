package org.bukkit.event.inventory;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.Cancellable;
public abstract class InventoryInteractEvent extends InventoryEvent implements Cancellable {
  public HumanEntity getWhoClicked() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean toCancel) { throw null; }
}
