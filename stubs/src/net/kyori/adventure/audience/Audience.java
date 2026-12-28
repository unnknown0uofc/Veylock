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
  default void sendActionBar(Component message) { throw null; }
  default void playSound(net.kyori.adventure.sound.Sound sound) { throw null; }
  default void showDialog(net.kyori.adventure.dialog.DialogLike dialog) { throw null; }
  default void closeDialog() { throw null; }
}
