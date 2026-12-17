package com.velocitypowered.api.command;
import java.util.List;
import java.util.concurrent.CompletableFuture;
public interface InvocableCommand<I extends CommandInvocation<?>> extends Command {
  void execute(I invocation);
  default List<String> suggest(I invocation) { throw null; }
  default CompletableFuture<List<String>> suggestAsync(I invocation) { throw null; }
  default boolean hasPermission(I invocation) { throw null; }
}
