package org.bukkit.event.entity;
import org.bukkit.entity.Entity;
import org.bukkit.event.Cancellable;
import org.bukkit.event.HandlerList;
public class EntityTargetEvent extends EntityEvent implements Cancellable {
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
  public Entity getTarget() { throw null; }
  public HandlerList getHandlers() { throw null; }
}
