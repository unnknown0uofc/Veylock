package com.velocitypowered.api.proxy;
public interface ConnectionRequestBuilder {
  void fireAndForget();
  java.util.concurrent.CompletableFuture<Result> connect();
  interface Result {
    default boolean isSuccessful() { throw null; }
  }
}
