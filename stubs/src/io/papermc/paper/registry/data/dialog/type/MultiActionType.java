package io.papermc.paper.registry.data.dialog.type;
public interface MultiActionType extends DialogType {
  interface Builder {
    Builder columns(int columns);
    MultiActionType build();
  }
}
