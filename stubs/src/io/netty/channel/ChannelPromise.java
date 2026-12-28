package io.netty.channel;
import io.netty.util.concurrent.Promise;
public interface ChannelPromise extends ChannelFuture, Promise<Void> {   boolean trySuccess();
}
