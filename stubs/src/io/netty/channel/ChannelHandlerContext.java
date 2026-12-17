package io.netty.channel;
import io.netty.util.AttributeMap;
import io.netty.util.concurrent.EventExecutor;
public interface ChannelHandlerContext extends AttributeMap, ChannelInboundInvoker, ChannelOutboundInvoker {
  Channel channel();
  EventExecutor executor();
  String name();
  ChannelHandler handler();
  ChannelHandlerContext fireChannelActive();
  ChannelHandlerContext fireChannelInactive();
  ChannelHandlerContext fireChannelRead(Object msg);
  ChannelPipeline pipeline();
}
