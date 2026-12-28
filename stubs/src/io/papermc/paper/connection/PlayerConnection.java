package io.papermc.paper.connection;
import java.net.InetSocketAddress;
import java.net.SocketAddress;
public interface PlayerConnection {
  SocketAddress getAddress();
  InetSocketAddress getClientAddress();
  void disconnect(net.kyori.adventure.text.Component reason);
  boolean isConnected();
}
