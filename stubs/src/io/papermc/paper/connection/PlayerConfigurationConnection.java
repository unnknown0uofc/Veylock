package io.papermc.paper.connection;
public interface PlayerConfigurationConnection extends PlayerCommonConnection {
  net.kyori.adventure.audience.Audience getAudience();
  com.destroystokyo.paper.profile.PlayerProfile getProfile();
}
