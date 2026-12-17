package net.kyori.adventure.text;
public interface Component extends ComponentLike {
  static TextComponent empty() { throw null; }
  static TextComponent text(String content) { throw null; }
}
