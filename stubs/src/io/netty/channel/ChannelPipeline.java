package io.netty.channel;
import java.util.List;
import java.util.Map;
public interface ChannelPipeline extends ChannelInboundInvoker, ChannelOutboundInvoker, Iterable<Map.Entry<String, ChannelHandler>> {
  ChannelPipeline addLast(String name, ChannelHandler handler);
  ChannelPipeline addBefore(String baseName, String name, ChannelHandler handler);
  ChannelPipeline remove(ChannelHandler handler);
  ChannelHandler get(String name);
  ChannelHandlerContext context(String name);
  List<String> names();
}
