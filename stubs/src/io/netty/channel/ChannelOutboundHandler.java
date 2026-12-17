package io.netty.channel;
public interface ChannelOutboundHandler extends ChannelHandler {
  void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception;
}
