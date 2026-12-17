package org.bukkit.plugin.java;
import java.io.File;
import java.io.InputStream;
import java.util.logging.Logger;
import org.bukkit.Server;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.PluginBase;
public abstract class JavaPlugin extends PluginBase {
  public JavaPlugin() { }
  public final File getDataFolder() { throw null; }
  public final Server getServer() { throw null; }
  public final boolean isEnabled() { throw null; }
  public InputStream getResource(String filename) { throw null; }
  protected final ClassLoader getClassLoader() { throw null; }
  public PluginCommand getCommand(String name) { throw null; }
  public void onDisable() { }
  public void onEnable() { }
  public Logger getLogger() { throw null; }
}
