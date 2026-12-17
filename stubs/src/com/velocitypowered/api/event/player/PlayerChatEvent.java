package com.velocitypowered.api.event.player;
import java.util.Optional;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.proxy.Player;
public final class PlayerChatEvent implements ResultedEvent<PlayerChatEvent.ChatResult> {
  public Player getPlayer() { throw null; }
  public String getMessage() { throw null; }
  public ChatResult getResult() { throw null; }
  public void setResult(ChatResult result) { throw null; }
  public static final class ChatResult implements ResultedEvent.Result {
    public Optional<String> getMessage() { throw null; }
    public boolean isAllowed() { throw null; }
    public static ChatResult allowed() { throw null; }
    public static ChatResult denied() { throw null; }
  }
}
