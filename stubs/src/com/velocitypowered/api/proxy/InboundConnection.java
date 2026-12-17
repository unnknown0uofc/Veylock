package com.velocitypowered.api.proxy;
import java.net.InetSocketAddress;
public interface InboundConnection {
  InetSocketAddress getRemoteAddress();
  boolean isActive();
}
