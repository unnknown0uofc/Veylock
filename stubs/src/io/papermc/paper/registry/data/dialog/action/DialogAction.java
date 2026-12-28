package io.papermc.paper.registry.data.dialog.action;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
public interface DialogAction {
  static CustomClickAction customClick(Key id, BinaryTagHolder additions) { throw null; }
  interface CustomClickAction extends DialogAction { }
}
