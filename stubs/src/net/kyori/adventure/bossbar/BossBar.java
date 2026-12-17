package net.kyori.adventure.bossbar;
import net.kyori.adventure.text.Component;
public interface BossBar {
  static BossBar bossBar(Component name, float progress, Color color, Overlay overlay) { throw null; }
  BossBar name(Component name);
  BossBar progress(float progress);
  enum Color { BLUE }
  enum Overlay { PROGRESS }
}
