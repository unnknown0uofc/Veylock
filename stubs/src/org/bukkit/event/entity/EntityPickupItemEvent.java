package org.bukkit.event.entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class EntityPickupItemEvent extends EntityEvent implements Cancellable {
  public LivingEntity getEntity() { throw null; }
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public HandlerList getHandlers() { throw null; }
}
