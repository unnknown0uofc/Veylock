package io.papermc.paper.event.player;
import io.papermc.paper.connection.PlayerCommonConnection;
import io.papermc.paper.dialog.DialogResponseView;
import net.kyori.adventure.key.Key;
import org.bukkit.event.HandlerList;
public abstract class PlayerCustomClickEvent extends org.bukkit.event.Event {
  public final Key getIdentifier() { throw null; }
  public abstract DialogResponseView getDialogResponseView();
  public final PlayerCommonConnection getCommonConnection() { throw null; }
  public HandlerList getHandlers() { throw null; }
}
