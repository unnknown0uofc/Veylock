package io.papermc.paper.connection;
public interface PlayerCommonConnection extends WritablePlayerCookieConnection, ReadablePlayerCookieConnection {
  <T> T getClientOption(com.destroystokyo.paper.ClientOption<T> option);
}
