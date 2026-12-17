package org.bukkit.plugin;
import org.bukkit.event.Event;
import org.bukkit.event.Listener;
public interface PluginManager {
  Plugin getPlugin(String name);
  void callEvent(Event event);
  void registerEvents(Listener listener, Plugin plugin);
}
