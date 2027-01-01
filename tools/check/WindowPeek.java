package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.game.ItemLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.velocitypowered.api.command.CommandSource;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** M44c, for the checks: the screen of a player who uses the chat editor, with what is open on it and ways to press it. */
public final class WindowPeek implements Glass {
   public boolean dialogs = true, chests = true;
   public DialogLook dialog;
   public MenuLook chest;
   public int opened;
   private DialogLook.Ears hears;
   private MenuLook.Ears touches;
   private final EditorCommand editor;

   private WindowPeek(EditorCommand editor) {
      this.editor = editor;
   }

   public static WindowPeek on(EditorCommand editor) {
      WindowPeek screen = new WindowPeek(editor);
      editor.windows.glass = screen;
      editor.windows.work = (millis, task) -> task.run();
      return screen;
   }

   // ---- a dialog

   public static String plain(Component text) {
      return text == null ? "" : PlainTextComponentSerializer.plainText().serialize(text);
   }

   /** All that can be read in it. */
   public String words() {
      if (this.dialog == null) {
         return "";
      }
      StringBuilder out = new StringBuilder(plain(this.dialog.title()));
      for (DialogLook.Part part : this.dialog.parts()) {
         out.append('\n').append(part instanceof DialogLook.Text text ? plain(text.text()) : part instanceof DialogLook.Button button ? "[" + plain(button.label()) + "]"
            : part instanceof DialogLook.Input input ? "<" + input.name() + "=" + input.start() + ">" : "");
      }
      return out.toString();
   }

   public List<DialogLook.Input> inputs() {
      return this.dialog == null ? List.of() : this.dialog.parts().stream().filter(DialogLook.Input.class::isInstance).map(DialogLook.Input.class::cast).toList();
   }

   public List<String> buttons() {
      return this.dialog == null ? List.of() : this.dialog.parts().stream().filter(DialogLook.Button.class::isInstance).map(one -> plain(((DialogLook.Button)one).label())).toList();
   }

   /** Writes into the fields and presses a button; the window is gone with it, as in the game. */
   public void press(String label, String... typed) {
      int at = this.buttons().indexOf(label);
      if (at < 0) {
         throw new IllegalStateException("no [" + label + "] in: " + this.words());
      }
      Map<String, String> sent = new LinkedHashMap<>();
      this.inputs().forEach(input -> sent.put(input.name(), input.start()));
      for (int one = 0; one < typed.length; one += 2) {
         String name = typed[one], value = typed[one + 1];
         DialogLook.Input input = this.inputs().stream().filter(any -> any.name().equals(name)).findFirst().orElseThrow(() -> new IllegalStateException("no field " + name + " in: " + this.words()));
         sent.put(name, input.fit(value));
      }
      DialogLook.Ears ears = this.hears;
      this.dialog = null;
      this.hears = null;
      ears.pressed(at, sent);
   }

   // ---- a chest

   public void click(int slot, MenuLook.Click how) {
      if (this.touches == null) {
         throw new IllegalStateException("no chest is open");
      }
      this.touches.clicked(slot, how);
   }

   /** The player closes it. */
   public void leave() {
      MenuLook.Ears ears = this.touches;
      this.chest = null;
      this.touches = null;
      if (ears != null) {
         ears.closed(true);
      }
   }

   public ItemLook item(int slot) {
      return this.chest == null ? null : slot < this.chest.slots() ? this.chest.items().get(slot) : this.chest.tray() == null ? null : this.chest.tray().get(slot - this.chest.slots());
   }

   /** What stands on an item and below its name. */
   public String says(int slot) {
      ItemLook item = this.item(slot);
      return item == null ? "" : item.names().get(0) + ": " + plain(item.name()) + String.join("", item.lines().stream().map(line -> "\n" + plain(line)).toList());
   }

   /** The first slot whose item says this; -1 when there is none. */
   public int find(String words) {
      for (int slot = 0; this.chest != null && slot < this.chest.slots() + MenuLook.TRAY; slot++) {
         if (this.says(slot).contains(words)) {
            return slot;
         }
      }
      return -1;
   }

   // ---- what the editor asks of it

   @Override
   public boolean dialogs(CommandSource source) {
      return this.dialogs;
   }

   @Override
   public boolean chests(CommandSource source) {
      return this.chests;
   }

   @Override
   public boolean item(CommandSource source, String name) {
      return true;
   }

   @Override
   public boolean dialog(CommandSource source, DialogLook look, DialogLook.Ears ears) {
      this.gone();
      this.dialog = look;
      this.hears = ears;
      this.opened++;
      return true;
   }

   @Override
   public boolean chest(CommandSource source, MenuLook look, MenuLook.Ears ears) {
      this.gone();
      this.dialog = null;
      this.hears = null;
      this.chest = look;
      this.touches = ears;
      return true;
   }

   /** Something else takes the place of a chest. */
   private void gone() {
      MenuLook.Ears before = this.touches;
      this.chest = null;
      this.touches = null;
      if (before != null) {
         before.closed(false);
      }
   }

   @Override
   public void change(CommandSource source, MenuLook look, MenuLook.Ears ears) {
      if (this.touches == ears) {
         this.chest = look;
      }
   }

   @Override
   public void close(CommandSource source, MenuLook.Ears ears) {
      if (this.touches == ears) {
         this.gone();
      }
   }

   /** The last menu that was shown as its players see it. */
   public com.bachcter.velocityconduit.actions.MenuAction looked;

   @Override
   public boolean look(CommandSource source, com.bachcter.velocityconduit.actions.MenuAction menu, java.util.function.Function<String, String> values, Runnable closed) {
      this.gone();
      this.looked = menu;
      closed.run();
      return true;
   }

   @Override
   public String toString() {
      return "screen of " + this.editor;
   }
}
