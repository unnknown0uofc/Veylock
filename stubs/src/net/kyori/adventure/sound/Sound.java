package net.kyori.adventure.sound;
import net.kyori.adventure.key.Key;
public interface Sound {
  static Sound sound(Key name, Source source, float volume, float pitch) { throw null; }
  enum Source { MASTER, MUSIC, RECORD, WEATHER, BLOCK, HOSTILE, NEUTRAL, PLAYER, AMBIENT, VOICE, UI }
}
