package io.netty.channel;
public interface ChannelOutboundInvoker {
  ChannelFuture close();
  ChannelFuture write(Object msg, ChannelPromise promise);
}
