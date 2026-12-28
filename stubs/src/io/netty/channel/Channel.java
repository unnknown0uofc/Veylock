package io.netty.channel;
import io.netty.util.AttributeMap;
import java.net.SocketAddress;
public interface Channel extends AttributeMap, ChannelOutboundInvoker, Comparable<Channel> {
  ChannelConfig config();
  boolean isActive();
  SocketAddress remoteAddress();
  ChannelPipeline pipeline();
  EventLoop eventLoop();
  Channel read();
}
