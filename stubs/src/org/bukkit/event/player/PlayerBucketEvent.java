package org.bukkit.event.player;
import org.bukkit.event.Cancellable;
public abstract class PlayerBucketEvent extends PlayerEvent implements Cancellable {
  public boolean isCancelled() { throw null; }
  public void setCancelled(boolean cancel) { throw null; }
}
