package org.bukkit;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.scheduler.BukkitScheduler;
public interface Server {
  PluginManager getPluginManager();
  BukkitScheduler getScheduler();
  Messenger getMessenger();
}
