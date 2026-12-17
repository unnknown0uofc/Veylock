package net.kyori.adventure.text.minimessage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.ComponentSerializer;
public interface MiniMessage extends ComponentSerializer<Component, Component, String> {
  static MiniMessage miniMessage() { throw null; }
}
