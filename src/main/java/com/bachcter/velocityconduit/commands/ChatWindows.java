package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.state.Notes;
import com.velocitypowered.api.command.CommandSource;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/**
 * M44c: what is typed goes into a window of the game where the game has them (1.21.6 and newer): several lines, with the text
 * that is there now and a look at what a player will see. An answer does what the typed command does, so whoever may not do one
 * may not do the other. A window belongs to the definition as it was when it was opened: when that has changed since, what was
 * typed stays in the window and is not written over the change.
 */
final class ChatWindows {
   /** The game's own answer may hold no more. */
   static final int LONGEST = 10_000;
   private static final int SHORT = 1_000;
   private static final int WIDE = 300;
   private static final int LINES = 200;
   private static final int SEEN = 9;
   private static final String NOTE = "editor-windows/";
   /** The name of the one thing most windows ask for. */
   static final String TEXT = "text";

   /** What becomes of what was typed. */
   interface Done {
      /** @return why it is refused, or null when it is done: then the window does not come back */
      String run(Map<String, String> values);
   }

   /** One more button. */
   record Extra(String label, String tip, Done does) {
   }

   /**
    * What a window asks for.
    *
    * @param notes     what stands above the fields
    * @param looks     the field whose text a player will see, or null
    * @param cancelled what happens when nothing is to be changed; null when the page in the chat is still there
    */
   record Form(String title, List<String> notes, List<DialogLook.Input> inputs, String looks, List<Extra> more, Done done, Runnable cancelled) {
      Form(String title, List<String> notes, List<DialogLook.Input> inputs, String looks, Done done) {
         this(title, notes, inputs, looks, List.of(), done, null);
      }
   }

   private final EditorCommand owner;
   private final Map<UUID, Boolean> off = new ConcurrentHashMap<>();
   /** Checks look through a glass of their own and do everything at once. */
   Glass glass = Glass.GAME;
   ActionSequence.Scheduler work;

   ChatWindows(EditorCommand owner) {
      this.owner = owner;
   }

   // ---- whether there are any

   /** Whether what somebody types goes into windows. */
   boolean has(CommandSource source) {
      return this.glass.dialogs(source) && !this.isOff(source);
   }

   boolean isOff(CommandSource source) {
      return this.off.computeIfAbsent(this.owner.actor(source).id(), id -> {
         try {
            return notes() != null && notes().read(NOTE + id) != null;
         } catch (IOException unknown) {
            return false;
         }
      });
   }

   void off(CommandSource source, boolean isOff) {
      UUID id = this.owner.actor(source).id();
      this.off.put(id, isOff);
      try {
         if (notes() != null) {
            notes().write(NOTE + id, isOff ? "off" : null);
         }
      } catch (IOException notKept) {
         this.owner.debug("editor windows: the choice of " + id + " holds until the proxy stops: " + notKept.getMessage());
      }
   }

   void forget(UUID actor) {
      this.off.remove(actor);
   }

   private static Notes notes() {
      return VelocityConduit.instance == null || VelocityConduit.instance.getDataDirectory() == null ? null : Notes.of(VelocityConduit.instance.getDataDirectory());
   }

   /** Whether a window gives this text back as it is: the game drops some letters, and there is an end to what it sends. */
   static boolean holds(String text) {
      return text.length() <= LONGEST && text.chars().noneMatch(c -> c < ' ' && c != '\n' || c == 127 || c == '\u00a7');
   }

   // ---- what stands in one

   /** A field to write in, several lines high where there can be several. */
   static DialogLook.Field field(String name, String label, String value, boolean lines) {
      boolean several = lines || value.indexOf('\n') >= 0;
      return new DialogLook.Field(name, words(label, ChatPage.QUIET), value, Math.max(several ? LONGEST : SHORT, value.length()), several ? LINES : 1, several ? SEEN : 1, WIDE);
   }

   static Component words(String text, TextColor colour) {
      return Component.text(text, colour);
   }

   // ---- opening and answering

   /** Opens it. {@code at} is the page it was opened from: what that is about must not change behind its back. */
   void open(CommandSource source, ChatScreens.Screen at, Form form) {
      this.show(source, at, form, Map.of(), null, false, this.now(source, at));
   }

   /** What the definition holds, to see later whether somebody has changed it. */
   private Object now(CommandSource source, ChatScreens.Screen at) {
      return at.name().isEmpty() ? "" : this.owner.browser.written(this.owner.actor(source), at.kind(), at.name(), "");
   }

   private void show(CommandSource source, ChatScreens.Screen at, Form form, Map<String, String> typed, String said, boolean looking, Object before) {
      List<DialogLook.Part> parts = new ArrayList<>();
      if (said != null) {
         parts.add(new DialogLook.Text(words(said, ChatPage.BAD), WIDE));
      }
      if (looking) {
         Component looks = ActionScreens.looks(typed.getOrDefault(form.looks(), ""));
         parts.add(new DialogLook.Text(words(this.tr(source, "chat.page.willSee"), ChatPage.DIM), WIDE));
         parts.add(new DialogLook.Text(looks == null ? words(this.tr(source, "chat.window.nothingToSee"), ChatPage.DIM) : looks, WIDE));
      } else {
         form.notes().stream().filter(note -> !note.isBlank()).forEach(note -> parts.add(new DialogLook.Text(words(note, ChatPage.DIM), WIDE)));
      }
      for (DialogLook.Input input : form.inputs()) {
         parts.add(typed.containsKey(input.name()) ? with(input, typed.get(input.name())) : input);
      }

      List<java.util.function.Consumer<Map<String, String>>> does = new ArrayList<>();
      parts.add(button(this.tr(source, "chat.page.done"), ChatPage.GOOD, null));
      does.add(values -> this.answered(source, at, form, form.done(), values, before));
      if (form.looks() != null) {
         parts.add(button(this.tr(source, "chat.window.look"), ChatPage.ACT, this.tr(source, "chat.window.lookHover")));
         does.add(values -> this.show(source, at, form, values, null, true, before));
      }
      for (Extra extra : form.more()) {
         parts.add(button(extra.label(), ChatPage.VALUE, extra.tip()));
         does.add(values -> this.answered(source, at, form, extra.does(), values, before));
      }
      parts.add(button(this.tr(source, "chat.window.cancel"), ChatPage.QUIET, null));
      does.add(values -> {
         if (form.cancelled() != null) {
            form.cancelled().run();
         }
      });

      DialogLook look = new DialogLook(words(form.title(), ChatPage.VALUE), parts, form.cancelled() == null);
      this.glass.dialog(source, look, (button, values) -> {
         if (button < does.size()) { // on the connection's own thread: it only hands on
            (this.work == null ? ActionSequence.proxyScheduler() : this.work).schedule(0L, () -> does.get(button).accept(new LinkedHashMap<>(values)));
         }
      });
   }

   private static DialogLook.Button button(String label, TextColor colour, String tip) {
      return new DialogLook.Button(words(label, colour), tip == null || tip.isBlank() ? null : words(tip, ChatPage.QUIET));
   }

   private void answered(CommandSource source, ChatScreens.Screen at, Form form, Done done, Map<String, String> values, Object before) {
      try {
         Object now = this.now(source, at);
         if (!now.equals(before)) {
            this.show(source, at, form, values, this.tr(source, "chat.window.changed", "name", at.name()), false, now);
            return;
         }

         String refusal = done.run(values);
         if (refusal != null) {
            this.show(source, at, form, values, refusal, false, this.now(source, at));
         }
      } catch (EditorService.EditorPermissionException denied) {
         this.owner.error(source, Messages.render(source, denied));
      }
   }

   /** The same field with something else in it. */
   private static DialogLook.Input with(DialogLook.Input input, String value) {
      if (input instanceof DialogLook.Field field) {
         return new DialogLook.Field(field.name(), field.label(), field.fit(value), field.most(), field.lines(), field.tall(), field.wide());
      }
      if (input instanceof DialogLook.Switch toggle) {
         return new DialogLook.Switch(toggle.name(), toggle.label(), value.equals("true"));
      }
      if (input instanceof DialogLook.Range range) {
         return new DialogLook.Range(range.name(), range.label(), range.low(), range.high(), range.step(), Double.parseDouble(range.fit(value)));
      }
      DialogLook.Choice choice = (DialogLook.Choice)input;
      return new DialogLook.Choice(choice.name(), choice.label(), choice.options(), choice.fit(value));
   }

   private String tr(CommandSource source, String key, Object... params) {
      return Messages.tr(source, key, params);
   }
}
