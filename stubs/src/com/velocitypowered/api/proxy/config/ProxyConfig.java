package com.velocitypowered.api.proxy.config;
import java.util.List;
public interface ProxyConfig {
  boolean isOnlineMode();
  List<String> getAttemptConnectionOrder();
}
