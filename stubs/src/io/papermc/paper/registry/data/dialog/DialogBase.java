package io.papermc.paper.registry.data.dialog;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import java.util.List;
import net.kyori.adventure.text.Component;
public interface DialogBase {
  static Builder builder(Component title) { throw null; }
  enum DialogAfterAction { CLOSE, NONE, WAIT_FOR_RESPONSE }
  interface Builder {
    Builder canCloseWithEscape(boolean value);
    Builder pause(boolean value);
    Builder afterAction(DialogAfterAction value);
    Builder body(List<? extends DialogBody> body);
    Builder inputs(List<? extends DialogInput> inputs);
    DialogBase build();
  }
}
