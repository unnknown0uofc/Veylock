package com.velocitypowered.api.proxy;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;
import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.proxy.config.ProxyConfig;
import com.velocitypowered.api.proxy.messages.ChannelRegistrar;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.scheduler.Scheduler;
import net.kyori.adventure.audience.Audience;
public interface ProxyServer extends Audience {
  Optional<Player> getPlayer(String username);
  Optional<Player> getPlayer(UUID uuid);
  Collection<Player> getAllPlayers();
  int getPlayerCount();
  Optional<RegisteredServer> getServer(String name);
  CommandManager getCommandManager();
  Scheduler getScheduler();
  ChannelRegistrar getChannelRegistrar();
  ProxyConfig getConfiguration();
}
