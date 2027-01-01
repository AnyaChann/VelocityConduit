package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.commands.ChatSheet.Setting;
import com.bachcter.velocityconduit.commands.ChatSheet.Way;
import com.bachcter.velocityconduit.editor.ActionPlace;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;

/** M44b: a list of actions, one action, and what can be added to a list. */
final class ActionScreens {
   private static final int TEXT_ROWS = 5;
   private static final Pattern INSIDE = Pattern.compile("(.*?)\\.(\\d+)\\.((?:(?:branches|items|parts)\\.\\d+\\.)?[a-z_-]+)");
   /** What most lists begin with. */
   private static final List<String> OFTEN = List.of("message", "title", "sound", "delay", "connect", "actionbar");
   /** The actions by what they are for, as Weditor groups them; one that is in none of them stands in the last. */
   private static final Map<String, List<String>> GROUPS = groups();

   private ActionScreens() {
   }

   private static Map<String, List<String>> groups() {
      Map<String, List<String>> all = new LinkedHashMap<>();
      all.put("show", List.of("message", "title", "actionbar", "bossbar", "sound", "animation", "broadcast", "tablist", "resource_pack", "server_links", "suggestions", "stop_sound", "clear_title", "clear_bossbar",
         "clear_chat", "motd", "menu", "dialog", "sidebar", "book", "close_menu", "clear_sidebar"));
      all.put("move", List.of("connect", "kick", "transfer", "add_server", "remove_server"));
      all.put("decide", List.of("delay", "choose", "random", "repeat", "for_each", "wait_for", "stop"));
      all.put("remember", List.of("set_var", "set_global", "set_cookie", "log"));
      all.put("tell", List.of("server_command", "console_command", "player_command", "run_trigger", "run_random", "plugin_message"));
      return all;
   }

   /** The action a list inside one belongs to: the list that is in, its place there, and which of its lists it is. */
   record Around(String slot, int index, String path) {
   }

   static Around around(String slot) {
      Matcher found = slot == null ? null : INSIDE.matcher(slot);
      return found != null && found.matches() ? new Around(found.group(1).equals("actions") ? null : found.group(1), Integer.parseInt(found.group(2)) - 1, found.group(3)) : null;
   }

   private static EditorBrowser.ActionList list(ChatSheet sheet, String slot) {
      EditorBrowser.View view = sheet.browser.actionListAt(sheet.actor, sheet.at.kind(), sheet.at.name(), sheet.at.part(), slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         throw new ChatSheet.Gone(view instanceof EditorBrowser.Failure failure ? failure.text() : null);
      }
      if (slot == null && sheet.at.kind() == DraftTarget.Kind.COMMAND && !list.commandType().isBlank()
         && !sheet.browser.registries().commands().has(list.commandType(), CommandTypeRegistry.Capability.ACTION_LIST)) {
         throw new ChatSheet.Gone(Text.of("chat.page.noActions", "type", sheet.words.commandType(list.commandType())));
      }
      return list;
   }

   static EditorBrowser.ActionRow row(ChatSheet sheet, String slot, int index) {
      List<EditorBrowser.ActionRow> rows = list(sheet, slot).entries();
      if (index < 0 || index >= rows.size()) {
         throw new ChatSheet.Gone(Text.of("chat.editor.actions.noSuch", "name", sheet.at.name(), "number", index + 1));
      }
      return rows.get(index);
   }

   /** What a list is for: "if on lobby", "when it fails", "in slot 11". */
   private static String title(ChatSheet sheet, String slot) {
      Around around = around(slot);
      if (around == null) {
         return slot == null ? sheet.tr("chat.page.does") : sheet.words.list(slot, "");
      }

      EditorBrowser.ActionRow row = row(sheet, around.slot(), around.index());
      return row.parts().stream().filter(part -> part.path().equals(around.path())).findFirst().map(part -> sheet.words.part(row, part)).orElseGet(() -> {
         ActionPlace.Turn last = lastTurn(slot);
         Object pieces = last.group() == null ? null : row.pieces().get(last.group());
         return pieces instanceof List<?> all && last.branch() < all.size() && all.get(last.branch()) instanceof Map<?, ?> piece ? sheet.words.piece(last.group(), last.branch() + 1, piece) : sheet.words.list(last.key(), row.type());
      });
   }

   private static ActionPlace.Turn lastTurn(String slot) {
      List<ActionPlace.Turn> way = ActionPlace.of(slot).way();
      return way.get(way.size() - 1);
   }

   /** The way to a list: the definition, and the action it stands in. */
   private static String[] way(ChatSheet sheet, String slot, boolean own) {
      List<String> way = new ArrayList<>(List.of(sheet.self()));
      Around around = around(slot);
      if (around != null) {
         way.add(sheet.words.action(row(sheet, around.slot(), around.index()).type()));
         way.add(ChatSheet.ROOT + " action show " + sheet.list(around.slot()) + " " + around.index());
      }
      if (own && slot != null) {
         way.add(title(sheet, slot));
         way.add(ChatSheet.ROOT + " actions " + sheet.list(slot));
      }
      // as much as fits: the definition and the last step
      return way.size() > 4 ? new String[] {way.get(0), way.get(1), way.get(way.size() - 2), way.get(way.size() - 1)} : way.toArray(String[]::new);
   }

   // ---- a list ---------------------------------------------------------------------------------------------

   static void acts(ChatSheet sheet) {
      String slot = sheet.at.slot();
      EditorBrowser.ActionList list = list(sheet, slot);
      sheet.crumbs(title(sheet, slot), way(sheet, slot, false));
      sheet.page.line();
      if (list.entries().isEmpty()) {
         sheet.page.add(ChatPage.beside().at(ChatSheet.LIST, ChatPage.text(sheet.tr("chat.page.nothingYet"), ChatPage.DIM)));
      }
      sheet.actions(list.entries(), slot, sheet.edit);
      if (sheet.edit) {
         sheet.page.add(sheet.addAction(slot));
      }
      sheet.page.close();
      Around around = around(slot);
      sheet.feet(sheet.button("chat.page.done", around == null ? sheet.home() : ChatSheet.ROOT + " action show " + sheet.list(around.slot()) + " " + around.index(), "chat.page.doneHover"));
   }

   // ---- one action -----------------------------------------------------------------------------------------

   /** What can be set for it; the lists inside it stand below as rows of their own. */
   private static List<Setting> settings(ChatSheet sheet, EditorBrowser.ActionRow row) {
      List<Object> place = ChatSheet.with(sheet.place(sheet.at.slot()), row.index());
      List<Setting> all = new ArrayList<>();
      for (ActionTypeRegistry.Field field : ActionStepRoutes.allFields(sheet.browser, row.type())) {
         String key = field.key();
         List<Object> here = ChatSheet.with(place, key);
         if (field.kind() == FieldKind.CONDITION_TREE) {
            all.add(sheet.conditions(key, row.conditions().get(key), field.required(), here));
         } else {
            String stored = row.fields().getOrDefault(key, "");
            FieldOffer offer = List.of("server", "servers").contains(key) && field.offer().live().isEmpty() ? FieldOffer.SERVERS : field.offer();
            all.add(sheet.setting(key, field.help(), field.kind(), offer, stored, stored, field.required(), here).looking(field.formatted()));
         }
      }
      return all;
   }

   private static String base(ChatSheet sheet, String verb) {
      return ChatSheet.ROOT + " action " + verb + " " + sheet.list(sheet.at.slot()) + " " + sheet.at.index();
   }

   static void act(ChatSheet sheet) {
      String slot = sheet.at.slot();
      EditorBrowser.ActionRow row = row(sheet, slot, sheet.at.index());
      sheet.crumbs(sheet.tr("chat.page.actionNumber", "number", row.index() + 1), way(sheet, slot, true));
      if (sheet.edit) {
         sheet.page.head().right(ChatPage.run(sheet.tr("chat.page.copy"), ChatPage.ACT, base(sheet, "copy"), sheet.tr("chat.editor.actions.copyHover")), ChatPage.text("   ", ChatPage.QUIET),
            ChatPage.run(sheet.tr("chat.page.delete"), ChatPage.BAD, base(sheet, "delete"), sheet.tr("chat.page.deleteHover")));
      }
      sheet.page.line();
      sheet.page.add(ChatPage.node(ChatPage.bold(sheet.words.action(row.type()), ChatPage.VALUE), ChatPage.text("  ", ChatPage.DIM), ChatPage.giving(sheet.words.actionHelp(row.type()), ChatPage.DIM)));
      sheet.page.line();

      Way way = sheet.way(slot, row.index());
      List<Setting> free = new ArrayList<>();
      String main = row.textFields().isEmpty() ? "" : row.textFields().get(0);
      for (Setting one : settings(sheet, row)) {
         if (one.key().equals(main) && one.kind() == FieldKind.MULTILINE_TEXT && one.set()) {
            text(sheet, one, way, row.fields().get(main));
         } else if (one.set() || one.required()) {
            sheet.page.add(row.textFields().contains(one.key()) && one.set() ? look(sheet, one, way, row.fields().get(one.key())) : sheet.row(one, way));
         } else {
            free.add(one);
         }
      }

      List<String> known = settings(sheet, row).stream().map(Setting::key).toList();
      List<String> kept = row.fields().keySet().stream().filter(key -> !known.contains(key) && !key.equals("type")).toList();
      if (!kept.isEmpty()) {
         sheet.page.add(ChatPage.node(ChatPage.giving(sheet.tr("chat.page.kept", "fields", String.join(", ", kept)), ChatPage.DIM)));
      }
      String group = PieceScreens.group(sheet.browser, row.type());
      pieces(sheet, row);
      if (group != null && sheet.edit) {
         sheet.page.add(PieceScreens.adds(sheet, group));
      }
      branches(sheet, row, free);
      if (sheet.edit && !free.isEmpty()) {
         sheet.page.line();
         sheet.page.add(sheet.adds(free, way, base(sheet, "fields")));
      } else {
         sheet.page.close();
      }
      List<Bit> feet = new ArrayList<>(List.of(sheet.button("chat.page.done", done(sheet), "chat.page.doneHover")));
      PieceScreens.chest(sheet, group).ifPresent(feet::add);
      sheet.feet(feet.toArray(Bit[]::new));
   }

   private static String done(ChatSheet sheet) {
      return sheet.at.slot() == null ? sheet.home() : ChatSheet.ROOT + " actions " + sheet.list(sheet.at.slot());
   }

   /** The text of an action as the player will see it. */
   static void text(ChatSheet sheet, Setting one, Way way, String stored) {
      Row head = ChatPage.node(ChatPage.tip(ChatPage.text(sheet.at.page().equals("piece") ? one.label() : sheet.tr("chat.page.willSee"), ChatPage.DIM), one.why()));
      sheet.mark(head, one.place());
      if (sheet.edit) {
         head.right(sheet.typed(ChatPage.text("✎ " + sheet.tr("chat.page.editText"), ChatPage.ACT), one, way, ""));
      }
      sheet.page.add(head);
      Component looks = looks(stored);
      if (looks == null) {
         sheet.page.add(ChatPage.beside().at(14, ChatPage.giving(stored, ChatPage.VALUE)));
         return;
      }
      ChatPage.looks(looks, ChatPage.WIDE - 20, TEXT_ROWS).forEach(line -> sheet.page.add(ChatPage.beside().at(14, new Bit(line))));
   }

   /** A short text of an action beside its name, as it looks. */
   static Row look(ChatSheet sheet, Setting one, Way way, String stored) {
      Component looks = looks(stored);
      if (looks == null) {
         return sheet.row(one, way);
      }

      Bit value = new Bit(ChatPage.looks(looks, ChatPage.WIDE - ChatPage.VALUES - 24, 1).get(0));
      Row row = ChatPage.node(ChatPage.tip(ChatPage.text(one.label(), ChatPage.DIM), one.why())).at(ChatPage.VALUES, sheet.act(value, one, way));
      sheet.mark(row, one.place());
      return sheet.edit && !one.required() ? row.right(ChatPage.run("✕", ChatPage.BAD, way.without(one.key()), sheet.tr("chat.page.unsetHover", "what", one.label()))) : row;
   }

   static Component looks(String stored) {
      try {
         Component shown = com.bachcter.velocityconduit.util.MessageFormatParser.deserialize(stored);
         return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(shown).isBlank() ? null : Component.text().color(ChatPage.VALUE).append(shown).build();
      } catch (RuntimeException unreadable) {
         return null;
      }
   }

   /** The items of a menu and the parts of a dialog, each with what a press on it does. */
   private static void pieces(ChatSheet sheet, EditorBrowser.ActionRow row) {
      List<Object> place = ChatSheet.with(sheet.place(sheet.at.slot()), row.index());
      for (Map.Entry<String, Object> group : row.pieces().entrySet()) {
         List<?> pieces = group.getValue() instanceof List<?> list ? list : List.of();
         boolean items = group.getKey().equals("items");
         for (int at = 0; at < pieces.size(); at++) {
            if (!(pieces.get(at) instanceof Map<?, ?> piece)) {
               continue;
            }

            int count = piece.get("actions") instanceof List<?> list ? list.size() : 0;
            String open = ChatSheet.ROOT + " actions " + sheet.list(ChatSheet.inside(sheet.at.slot(), row.index(), group.getKey() + "." + (at + 1) + ".actions"));
            Row line = ChatPage.node(ChatPage.run(ChatPage.giving(sheet.words.piece(group.getKey(), at + 1, piece), ChatPage.VALUE), PieceScreens.page(sheet, sheet.at.slot(), row.index(), group.getKey() + "." + (at + 1)),
               sheet.tr(sheet.edit ? "chat.page.changeHover" : "chat.button.show")));
            if (ChatBox.pressed(group.getKey(), piece)) {
               line.add(ChatPage.text("  ", ChatPage.DIM), ChatPage.run(count == 0 ? "+" : sheet.count("chat.page.actions", count) + " ›", ChatPage.ACT, open, sheet.tr(count == 0 ? "chat.page.piece.addClick" : "chat.page.openList")));
            }
            sheet.mark(line, ChatSheet.with(place, group.getKey(), at));
            String change = base(sheet, "branch") + " ";
            if (sheet.edit && items) {
               line.right(ChatPage.run("✕", ChatPage.BAD, change + "delete " + (at + 1), sheet.tr("chat.page.deleteHover")));
            } else if (sheet.edit) {
               sides(sheet, line, at, pieces.size(), change);
            }
            sheet.page.add(line);
         }
      }
   }

   private static void sides(ChatSheet sheet, Row row, int at, int count, String change) {
      Bit gap = ChatPage.text(" ", ChatPage.QUIET);
      row.right(
         at > 0 ? ChatPage.run("↑", ChatPage.ACT, change + "up " + (at + 1), sheet.tr("chat.page.upHover")) : ChatPage.text("↑", ChatPage.OFF), gap,
         at + 1 < count ? ChatPage.run("↓", ChatPage.ACT, change + "down " + (at + 1), sheet.tr("chat.page.downHover")) : ChatPage.text("↓", ChatPage.OFF), gap,
         count > 1 ? ChatPage.run("✕", ChatPage.BAD, change + "delete " + (at + 1), sheet.tr("chat.page.deleteHover")) : ChatPage.text("✕", ChatPage.OFF));
   }

   /** The lists of actions inside it; one it can do without and does not have goes to what can be added. */
   private static void branches(ChatSheet sheet, EditorBrowser.ActionRow row, List<Setting> free) {
      List<Object> place = ChatSheet.with(sheet.place(sheet.at.slot()), row.index());
      List<EditorBrowser.RowPart> lists = row.parts().stream().filter(part -> !row.pieces().containsKey(part.key())).toList();
      int branches = (int)lists.stream().filter(part -> part.number() > 0).count();
      String change = base(sheet, "branch") + " ";
      boolean added = branches == 0 || !sheet.edit;
      for (EditorBrowser.RowPart part : lists) {
         String slot = sheet.list(ChatSheet.inside(sheet.at.slot(), row.index(), part));
         String open = ChatSheet.ROOT + " actions " + slot;
         String words = sheet.words.part(row, part);
         if (part.number() == 0 && !added) {
            sheet.page.add(add(sheet, change));
            added = true;
         }
         if (part.number() == 0 && !part.there()) {
            free.add(new Setting(part.key(), words, "", FieldKind.ORDERED_LIST, FieldOffer.NONE, "", null, false, ChatSheet.ROOT + " add " + slot, ChatSheet.with(place, part.key())));
            continue;
         }

         Bit name = ChatPage.giving(words, part.number() > 0 && sheet.edit ? ChatPage.ACT : ChatPage.VALUE);
         if (part.number() > 0 && sheet.edit) {
            name = part.conditions() != null ? ChatPage.run(name, base(sheet, "if") + " branches." + part.number(), sheet.tr("chat.page.changeIfHover"))
               : sheet.write(name, change + "weight " + part.number() + " ", part.weight() == null ? "" : part.weight(), sheet.tr("chat.editor.branch.weightHover"), () -> sheet.form(words, List.of(), ChatWindows.field(ChatWindows.TEXT,
                  sheet.tr("chat.editor.branch.weightHover"), part.weight() == null ? "" : part.weight(), false), null, null, value -> change + "weight " + part.number() + " " + value));
         }
         Row line = ChatPage.node(name, ChatPage.text("  ", ChatPage.DIM), ChatPage.run(sheet.count("chat.page.actions", part.rows().size()) + " ›", ChatPage.ACT, open, sheet.tr("chat.page.openList")));
         sheet.mark(line, part.number() > 0 ? ChatSheet.with(place, part.key(), part.number() - 1) : ChatSheet.with(place, part.key()));
         if (sheet.edit && part.number() > 0) {
            sides(sheet, line, part.number() - 1, branches, change);
         }
         sheet.page.add(line);
      }
      if (!added) {
         sheet.page.add(add(sheet, change));
      }
   }

   private static Row add(ChatSheet sheet, String change) {
      return ChatPage.node(ChatPage.run("+ " + sheet.tr("chat.page.addBranch"), ChatPage.ACT, change + "add", sheet.tr("chat.editor.branch.addHover")));
   }

   /** Everything that can be set for it, with when one would want it. */
   static void fields(ChatSheet sheet) {
      EditorBrowser.ActionRow row = row(sheet, sheet.at.slot(), sheet.at.index());
      sheet.crumbs(sheet.tr("chat.page.more"), sheet.self()[0], sheet.home(), sheet.words.action(row.type()), base(sheet, "show"));
      sheet.page.line();
      Way way = sheet.way(sheet.at.slot(), row.index());
      for (Setting one : settings(sheet, row)) {
         Row line = ChatPage.node(sheet.act(ChatPage.text(ChatPage.cut(one.label(), 126), one.set() ? ChatPage.VALUE : ChatPage.ACT), one, way)).at(130, ChatPage.giving(one.set() ? one.shown() : one.why(), one.set() ? ChatPage.GOOD : ChatPage.DIM));
         sheet.page.add(one.set() ? sheet.mark(line, one.place()) : line);
      }
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", base(sheet, "show"), "chat.page.doneHover"));
   }

   /** @return whether several can be chosen */
   static boolean choose(ChatSheet sheet) {
      EditorBrowser.ActionRow row = row(sheet, sheet.at.slot(), sheet.at.index());
      PieceScreens.Named named = PieceScreens.Named.of(sheet.at.extra());
      if (named != null) {
         Setting one = PieceScreens.settings(sheet, row, named).stream().filter(setting -> setting.key().equals(named.key()) && setting.chosen()).findFirst().orElseThrow(() -> new ChatSheet.Gone(Text.of("chat.page.noField", "field", named.key())));
         String back = PieceScreens.page(sheet, sheet.at.slot(), row.index(), named.piece());
         sheet.crumbs(one.label(), sheet.self()[0], sheet.home(), sheet.words.piece(named.group(), named.number(), PieceScreens.find(row, named)), back);
         return DefinitionScreens.choose(sheet, one, PieceScreens.way(sheet, named), back);
      }
      Setting one = settings(sheet, row).stream().filter(setting -> setting.key().equals(sheet.at.extra())).findFirst().orElseThrow(() -> new ChatSheet.Gone(Text.of("chat.page.noField", "field", sheet.at.extra())));
      sheet.crumbs(one.label(), sheet.self()[0], sheet.home(), sheet.words.action(row.type()), base(sheet, "show"));
      return DefinitionScreens.choose(sheet, one, sheet.way(sheet.at.slot(), row.index()), base(sheet, "show"));
   }

   // ---- adding ---------------------------------------------------------------------------------------------

   /**
    * The field a text belongs to that is typed without saying where it goes: the first that has to be there, or else the first
    * text a player sees. Null when an action needs none, or more than one.
    */
   static ActionTypeRegistry.Field main(EditorBrowser browser, String type) {
      List<ActionTypeRegistry.Field> fields = ActionStepRoutes.allFields(browser, type);
      List<ActionTypeRegistry.Field> required = fields.stream().filter(field -> field.required() && field.kind() != FieldKind.CONDITION_TREE).toList();
      return required.size() == 1 ? required.get(0) : required.isEmpty() ? fields.stream().filter(ActionTypeRegistry.Field::formatted).findFirst().orElse(null) : null;
   }

   static void add(ChatSheet sheet) {
      String slot = sheet.at.slot();
      EditorBrowser.ActionList list = list(sheet, slot);
      if (!sheet.edit) {
         throw new ChatSheet.Gone(Text.of("chat.editor.readOnlyCommand"));
      }

      String command = ChatSheet.ROOT + " add " + sheet.list(slot);
      String asked = sheet.at.extra();
      if (list.types().contains(asked)) {
         values(sheet, asked, command);
         return;
      }

      Map<String, List<String>> groups = new LinkedHashMap<>();
      List<String> rest = new ArrayList<>(list.types());
      GROUPS.forEach((group, types) -> {
         List<String> here = types.stream().filter(rest::remove).toList();
         if (!here.isEmpty()) {
            groups.put(group, here);
         }
      });
      if (!rest.isEmpty()) {
         groups.put("other", rest);
      }

      sheet.crumbs(sheet.tr("chat.page.addAction"), way(sheet, slot, true));
      sheet.page.line();
      if (!groups.containsKey(asked)) {
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("ui.pick.often"), ChatPage.DIM)));
         List<String> often = OFTEN.stream().filter(list.types()::contains).toList();
         sheet.grid((often.isEmpty() ? list.types().stream().limit(6).toList() : often).stream().map(type -> choice(sheet, type)).toList());
         sheet.page.line();
      }
      groups.forEach((group, types) -> {
         boolean open = group.equals(asked);
         sheet.page.add(sheet.group(sheet.tr("ui.pick.group." + group), types.size(), open, command + (open ? "" : " " + group)));
         if (open) {
            sheet.grid(types.stream().map(type -> choice(sheet, type)).toList());
         }
      });
      sheet.page.close();
      sheet.feet(sheet.button("chat.page.done", done(sheet), "chat.page.doneHover"));
   }

   private static boolean chosen(ActionTypeRegistry.Field main) {
      return main != null && main.required() && (!main.offer().live().isEmpty() || !main.offer().options().isEmpty() || List.of("server", "trigger", "triggers").contains(main.key()));
   }

   private static Bit choice(ChatSheet sheet, String type) {
      String add = ChatSheet.ROOT + " action add " + sheet.list(sheet.at.slot()) + " " + type;
      String about = sheet.words.actionHelp(type);
      List<ActionTypeRegistry.Field> required = ActionStepRoutes.allFields(sheet.browser, type).stream().filter(field -> field.required() && field.kind() != FieldKind.CONDITION_TREE).toList();
      ActionTypeRegistry.Field main = main(sheet.browser, type);
      if (chosen(main)) {
         return sheet.choice(sheet.words.action(type), about, ChatSheet.ROOT + " add " + sheet.list(sheet.at.slot()) + " " + type, null);
      }
      if (main != null) {
         return sheet.choice(sheet.words.action(type), about + "\n" + sheet.tr("chat.page.thenType", "what", ChatWords.lower(sheet.words.field(main.key()))), add + " ", () -> form(sheet, type, add, List.of(main)));
      }
      return required.isEmpty() ? sheet.choice(sheet.words.action(type), about, add, null)
         : sheet.choice(sheet.words.action(type), about + "\n" + sheet.tr("chat.page.thenFields", "fields", String.join(" ", required.stream().map(field -> field.key() + "=…").toList())), add + " " + required.get(0).key() + "=", () -> form(sheet, type, add, required));
   }

   /** The window for a new action: what has to be there, or the text it is about. */
   private static ChatWindows.Form form(ChatSheet sheet, String type, String add, List<ActionTypeRegistry.Field> fields) {
      List<DialogLook.Input> inputs = new ArrayList<>();
      for (ActionTypeRegistry.Field field : fields) {
         inputs.add(ChatWindows.field(field.key(), sheet.words.field(field.key()), "", field.kind() == FieldKind.MULTILINE_TEXT));
      }
      List<String> notes = new ArrayList<>(List.of(sheet.words.actionHelp(type)));
      if (fields.size() == 1) {
         notes.add(sheet.words.why(fields.get(0).key(), fields.get(0).help()));
      }
      String looks = fields.stream().filter(ActionTypeRegistry.Field::formatted).map(ActionTypeRegistry.Field::key).findFirst().orElse(null);
      return new ChatWindows.Form(sheet.words.action(type), notes, inputs, looks, values -> {
         StringBuilder line = new StringBuilder(add);
         for (ActionTypeRegistry.Field field : fields) {
            String value = values.getOrDefault(field.key(), "");
            if (value.isBlank()) {
               return sheet.tr("chat.window.neededField", "field", sheet.words.field(field.key()));
            }
            line.append(' ').append(field.key()).append("=\"").append(value.replace("\\", "\\\\").replace("\"", "\\\"")).append('"');
         }
         String refusal = sheet.owner.run(sheet.source, line.toString());
         if (refusal == null && type.equals("menu") && sheet.owner.windows.glass.chests(sheet.source)) { // what it is made of comes next, on the menu itself
            sheet.owner.chests.open(sheet.source, sheet.at.page("act").in(sheet.at.slot(), list(sheet, sheet.at.slot()).entries().size() - 1));
         }
         return refusal;
      });
   }

   /** What a new action is about, to choose from: the servers, the triggers, who it is for. */
   private static void values(ChatSheet sheet, String type, String command) {
      ActionTypeRegistry.Field main = main(sheet.browser, type);
      if (main == null) {
         throw new ChatSheet.Gone(null);
      }

      FieldOffer offer = main.key().equals("server") && main.offer().live().isEmpty() ? FieldOffer.SERVERS : main.offer();
      Setting one = sheet.setting(main.key(), main.help(), FieldKind.STRING, offer, "", "", true, List.of());
      sheet.crumbs(sheet.words.action(type), sheet.self()[0], sheet.home(), sheet.tr("chat.page.addAction"), command);
      String add = ChatSheet.ROOT + " action add " + sheet.list(sheet.at.slot()) + " " + type + " ";
      DefinitionScreens.choose(sheet, one, new Way(add, true, null, null, null), command);
   }
}
