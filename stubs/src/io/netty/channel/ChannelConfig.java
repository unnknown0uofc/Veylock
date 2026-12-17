package io.netty.channel;
public interface ChannelConfig {
  boolean isAutoRead();
  ChannelConfig setAutoRead(boolean autoRead);
}
