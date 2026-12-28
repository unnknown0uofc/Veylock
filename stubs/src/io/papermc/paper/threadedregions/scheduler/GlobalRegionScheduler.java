package io.papermc.paper.threadedregions.scheduler;
import java.util.function.Consumer;
import org.bukkit.plugin.Plugin;
public interface GlobalRegionScheduler {
  void execute(Plugin plugin, Runnable task);
  ScheduledTask runAtFixedRate(Plugin plugin, Consumer<ScheduledTask> task, long delay, long period);
}
