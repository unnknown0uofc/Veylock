package com.velocitypowered.api.proxy;
import java.net.InetSocketAddress;
public interface InboundConnection {
  InetSocketAddress getRemoteAddress();
  boolean isActive();
  com.velocitypowered.api.network.ProtocolVersion getProtocolVersion();
  java.util.Optional<InetSocketAddress> getVirtualHost();
}
