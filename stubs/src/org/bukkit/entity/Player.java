package org.bukkit.entity;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageRecipient;
public interface Player extends HumanEntity, OfflinePlayer, PluginMessageRecipient {
  void kick(Component message);
  void hidePlayer(Plugin plugin, Player player);
  void showPlayer(Plugin plugin, Player player);
  Locale locale();
  java.net.InetSocketAddress getAddress();
  io.papermc.paper.connection.PlayerGameConnection getConnection();
  boolean performCommand(String command);
  void updateCommands();
  void updateInventory();
  boolean isOp();
}
