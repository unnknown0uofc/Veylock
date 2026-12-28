package io.papermc.paper.dialog;
import io.papermc.paper.registry.RegistryBuilderFactory;
import io.papermc.paper.registry.data.dialog.DialogRegistryEntry;
import java.util.function.Consumer;
public interface Dialog extends org.bukkit.Keyed, net.kyori.adventure.dialog.DialogLike {
  static Dialog create(Consumer<RegistryBuilderFactory<Dialog, ? extends DialogRegistryEntry.Builder>> value) { throw null; }
}
