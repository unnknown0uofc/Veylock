package net.kyori.adventure.audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.title.Title;
public interface Audience {
  default void sendMessage(Component message) { throw null; }
  default void showTitle(Title title) { throw null; }
  default void clearTitle() { throw null; }
  default void showBossBar(BossBar bar) { throw null; }
  default void hideBossBar(BossBar bar) { throw null; }
}
