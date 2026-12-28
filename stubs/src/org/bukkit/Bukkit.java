package org.bukkit;
import java.util.Collection;
import java.util.UUID;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.scheduler.BukkitScheduler;
public final class Bukkit {
  public static Collection<? extends Player> getOnlinePlayers() { throw null; }
  public static String getMinecraftVersion() { throw null; }
  public static boolean getOnlineMode() { throw null; }
  public static Server getServer() { throw null; }
  public static Player getPlayer(UUID id) { throw null; }
  public static PluginManager getPluginManager() { throw null; }
  public static BukkitScheduler getScheduler() { throw null; }
  public static boolean isPrimaryThread() { throw null; }
  public static com.destroystokyo.paper.profile.PlayerProfile createProfileExact(UUID uuid, String name) { throw null; }
  public static World getWorld(String name) { throw null; }
  public static World getWorld(UUID uid) { throw null; }
  public static boolean dispatchCommand(org.bukkit.command.CommandSender sender, String command) { throw null; }
  public static org.bukkit.command.ConsoleCommandSender getConsoleSender() { throw null; }
  public static ServerLinks getServerLinks() { throw null; }
  public static io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler getGlobalRegionScheduler() { throw null; }
  public static boolean isOwnedByCurrentRegion(org.bukkit.entity.Entity entity) { throw null; }
}
