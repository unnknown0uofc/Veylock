package com.velocitypowered.api.event;
import java.util.Optional;
import net.kyori.adventure.text.Component;
public interface ResultedEvent<R extends ResultedEvent.Result> {
  R getResult();
  void setResult(R result);
  interface Result { boolean isAllowed(); }
  final class ComponentResult implements Result {
    public boolean isAllowed() { throw null; }
    public Optional<Component> getReasonComponent() { throw null; }
    public static ComponentResult allowed() { throw null; }
    public static ComponentResult denied(Component reason) { throw null; }
  }
}
