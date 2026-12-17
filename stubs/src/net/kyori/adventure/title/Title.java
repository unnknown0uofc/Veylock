package net.kyori.adventure.title;
import java.time.Duration;
import net.kyori.adventure.text.Component;
public interface Title {
  static Title title(Component title, Component subtitle, Times times) { throw null; }
  interface Times {
    static Times times(Duration fadeIn, Duration stay, Duration fadeOut) { throw null; }
  }
}
