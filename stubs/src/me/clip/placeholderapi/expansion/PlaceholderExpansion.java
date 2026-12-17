package me.clip.placeholderapi.expansion;
import me.clip.placeholderapi.PlaceholderHook;
public abstract class PlaceholderExpansion extends PlaceholderHook {
  public abstract String getIdentifier();
  public abstract String getAuthor();
  public abstract String getVersion();
  public boolean persist() { throw null; }
  public boolean register() { throw null; }
}
