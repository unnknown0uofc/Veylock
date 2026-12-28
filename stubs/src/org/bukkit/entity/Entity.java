package org.bukkit.entity;
import java.util.UUID;
import org.bukkit.command.CommandSender;
public interface Entity extends CommandSender, org.bukkit.persistence.PersistentDataHolder {
  UUID getUniqueId();
  org.bukkit.Location getLocation();
  org.bukkit.World getWorld();
  boolean isInsideVehicle();
  boolean leaveVehicle();
  default java.util.concurrent.CompletableFuture<Boolean> teleportAsync(org.bukkit.Location to) { throw null; }
  io.papermc.paper.threadedregions.scheduler.EntityScheduler getScheduler();
  default java.util.concurrent.CompletableFuture<Boolean> teleportAsync(org.bukkit.Location to, org.bukkit.event.player.PlayerTeleportEvent.TeleportCause cause, io.papermc.paper.entity.TeleportFlag... flags) { throw null; }
  Entity getVehicle();
  boolean teleport(org.bukkit.Location location);
}
