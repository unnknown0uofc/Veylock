package org.bukkit;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
public interface Server extends net.kyori.adventure.audience.ForwardingAudience {
  PluginManager getPluginManager();
  BukkitScheduler getScheduler();
  Messenger getMessenger();
}
