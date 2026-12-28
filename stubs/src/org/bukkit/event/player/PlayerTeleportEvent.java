package org.bukkit.event.player;
import org.bukkit.Location;
import org.bukkit.event.HandlerList;
public class PlayerTeleportEvent extends PlayerMoveEvent {
  public TeleportCause getCause() { throw null; }
  public Location getTo() { throw null; }
  public HandlerList getHandlers() { throw null; }
  public enum TeleportCause { ENDER_PEARL, COMMAND, PLUGIN, NETHER_PORTAL, END_PORTAL, SPECTATE, END_GATEWAY, CONSUMABLE_EFFECT, DISMOUNT, EXIT_BED, UNKNOWN }
}
