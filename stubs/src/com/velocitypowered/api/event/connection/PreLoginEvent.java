package com.velocitypowered.api.event.connection;
import java.util.Optional;
import java.util.UUID;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.proxy.InboundConnection;
import net.kyori.adventure.text.Component;
public final class PreLoginEvent implements ResultedEvent<PreLoginEvent.PreLoginComponentResult> {
  public InboundConnection getConnection() { throw null; }
  public String getUsername() { throw null; }
  public UUID getUniqueId() { throw null; }
  public PreLoginComponentResult getResult() { throw null; }
  public void setResult(PreLoginComponentResult result) { throw null; }
  public static final class PreLoginComponentResult implements ResultedEvent.Result {
    public boolean isAllowed() { throw null; }
    public Optional<Component> getReasonComponent() { throw null; }
    public boolean isOnlineModeAllowed() { throw null; }
    public boolean isForceOfflineMode() { throw null; }
    public static PreLoginComponentResult allowed() { throw null; }
    public static PreLoginComponentResult forceOnlineMode() { throw null; }
    public static PreLoginComponentResult forceOfflineMode() { throw null; }
    public static PreLoginComponentResult denied(Component reason) { throw null; }
  }
}
