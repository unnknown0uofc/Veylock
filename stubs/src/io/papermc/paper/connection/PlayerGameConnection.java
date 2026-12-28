package io.papermc.paper.connection;
public interface PlayerGameConnection extends PlayerCommonConnection {
  org.bukkit.entity.Player getPlayer();
}
