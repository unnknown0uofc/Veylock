package io.papermc.paper.event.player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.player.PlayerEvent;
public abstract class AbstractChatEvent extends PlayerEvent implements Cancellable {
  public final boolean isCancelled() { throw null; }
  public final void setCancelled(boolean cancel) { throw null; }
}
