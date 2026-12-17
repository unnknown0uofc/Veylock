package com.velocitypowered.api.event.command;
import java.util.Optional;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.ResultedEvent;
public final class CommandExecuteEvent implements ResultedEvent<CommandExecuteEvent.CommandResult> {
  public CommandSource getCommandSource() { throw null; }
  public String getCommand() { throw null; }
  public CommandResult getResult() { throw null; }
  public void setResult(CommandResult result) { throw null; }
  public static final class CommandResult implements ResultedEvent.Result {
    public Optional<String> getCommand() { throw null; }
    public boolean isForwardToServer() { throw null; }
    public boolean isAllowed() { throw null; }
    public static CommandResult allowed() { throw null; }
    public static CommandResult denied() { throw null; }
  }
}
