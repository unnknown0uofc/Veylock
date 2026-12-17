package io.netty.channel;
public interface ChannelInboundInvoker {
  ChannelInboundInvoker fireChannelActive();
  ChannelInboundInvoker fireChannelInactive();
  ChannelInboundInvoker fireChannelRead(Object msg);
}
