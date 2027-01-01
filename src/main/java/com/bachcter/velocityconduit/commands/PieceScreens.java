package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.MenuSlots;
import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.commands.ChatSheet.Setting;
import com.bachcter.velocityconduit.commands.ChatSheet.Way;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.FieldCodec;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.i18n.Text;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** M44c: one item of a menu or one part of a dialog: what it is made of, and the changes of it. */
final class PieceScreens {
   static final String ITEMS = "items", PARTS = "parts";
   /** What a dialog can be made of, as one would look for it. */
   private static final List<String> KINDS = List.of("text", "button", "field", "choice", "switch", "range");
   private static final Pattern NAMED = Pattern.compile("(items|parts)\\.(\\d{1,4})(?:\\.([a-z_]+))?");

   /** {@code items.3}, or one thing of it: {@code items.3.if}. */
   record Named(String group, int number, String key) {
      static Named of(String text) {
         Matcher found = text == null ? null : NAMED.matcher(text);
         return found != null && found.matches() ? new Named(found.group(1), Integer.parseInt(found.group(2)), found.group(3) == null ? "" : found.group(3)) : null;
      }

      String piece() {
         return this.group + "." + this.number;
      }
   }

   /**
    * One thing of a piece.
    *
    * @param word  what it is called in the language files
    * @param looks whether a player sees its text with colours
    */
   private record Known(String key, String word, FieldKind kind, boolean looks, boolean required) {
      Known(String key, FieldKind kind) {
         this(key, key, kind, false, false);
      }
   }

   private static final List<Known> ITEM = List.of(
      new Known("slot", "slot", FieldKind.STRING, false, true), new Known("item", "item", FieldKind.STRING, false, true), new Known("name", "name", FieldKind.STRING, true, false),
      new Known("lines", "lines", FieldKind.MULTILINE_TEXT, true, false), new Known("amount", FieldKind.STRING), new Known("glint", FieldKind.BOOLEAN), new Known("if", FieldKind.CONDITION_TREE),
      new Known("click", FieldKind.STRING), new Known("close", FieldKind.BOOLEAN), new Known("head", FieldKind.STRING), new Known("model", FieldKind.NUMBER));
   private static final Map<String, List<Known>> PART = Map.of(
      "text", List.of(new Known("text", "text", FieldKind.MULTILINE_TEXT, true, true)),
      "button", List.of(new Known("button", "button", FieldKind.STRING, true, true), new Known("tip", "tip", FieldKind.MULTILINE_TEXT, true, false)),
      "field", List.of(called("field"), labelled(), new Known("start", FieldKind.MULTILINE_TEXT), new Known("long", FieldKind.NUMBER), new Known("lines", "tall", FieldKind.NUMBER, false, false)),
      "switch", List.of(called("switch"), labelled(), new Known("on", FieldKind.BOOLEAN)),
      "range", List.of(called("range"), labelled(), new Known("from", FieldKind.NUMBER), new Known("to", FieldKind.NUMBER), new Known("step", FieldKind.NUMBER), new Known("start", FieldKind.NUMBER)),
      "choice", List.of(called("choice"), labelled(), new Known("options", "options", FieldKind.MULTILINE_TEXT, false, true), new Known("start", FieldKind.STRING)));

   private PieceScreens() {
   }

   private static Known called(String kind) {
      return new Known(kind, "value", FieldKind.STRING, false, true);
   }

   private static Known labelled() {
      return new Known("label", "label", FieldKind.STRING, true, false);
   }

   private static List<Known> known(String group, Map<?, ?> piece) {
      return group.equals(ITEMS) ? ITEM : PART.getOrDefault(ChatBox.kindOf(piece), List.of());
   }

   /** What the pieces of an action stand in, {@code items} or {@code parts}; null when it has none. */
   static String group(EditorBrowser browser, String type) {
      return ActionSchema.fieldsOf(browser.registries().actions(), type).stream().filter(field -> field.kind() == FieldKind.PIECES).findFirst().map(field -> field.key()).orElse(null);
   }

   /** Those of an action, to change: what is not one is left out of the page but not out of the file. */
   static List<Object> all(EditorBrowser.ActionRow row, String group) {
      return new ArrayList<>(row.pieces().get(group) instanceof List<?> list ? list : List.of());
   }

   static Map<String, Object> find(EditorBrowser.ActionRow row, Named named) {
      List<Object> all = all(row, named.group());
      if (named.number() < 1 || named.number() > all.size() || !(all.get(named.number() - 1) instanceof Map<?, ?> piece)) {
         throw new ChatSheet.Gone(Text.of("chat.page.noField", "field", named.piece()));
      }
      return copy(piece);
   }

   static Map<String, Object> copy(Map<?, ?> piece) {
      Map<String, Object> out = new LinkedHashMap<>();
      piece.forEach((key, value) -> out.put(String.valueOf(key), value));
      return out;
   }

   // ---- changing one ----------------------------------------------------------------------------------------

   /** The piece with something else in it; {@code text} null takes it out. */
   static Map<String, Object> with(String group, Map<String, Object> piece, String key, String text) {
      Known known = known(group, piece).stream().filter(one -> one.key().equals(key)).findFirst().orElseThrow(() -> new EditorBrowser.EditorOperationException(Text.of("chat.page.noField", "field", key)));
      Map<String, Object> out = new LinkedHashMap<>(piece);
      if (text == null) {
         out.remove(key);
         return out;
      }

      Object value = text;
      if (known.kind() == FieldKind.MULTILINE_TEXT) {
         value = FieldCodec.encode(key, known.kind(), piece.get(key), text).orElse(piece.get(key));
      } else if (known.kind() == FieldKind.BOOLEAN) {
         Boolean flag = com.bachcter.velocityconduit.util.CommandValidator.toBoolean(text);
         value = flag == null ? text : flag;
      } else if (known.kind() == FieldKind.NUMBER || key.equals("slot") || key.equals("amount")) {
         value = number(text.trim());
      }
      return put(out, key, value);
   }

   /** What it does stays the last thing one reads. */
   static Map<String, Object> put(Map<String, Object> piece, String key, Object value) {
      if (piece.containsKey(key) || !piece.containsKey("actions")) {
         piece.put(key, value);
         return piece;
      }
      Map<String, Object> out = new LinkedHashMap<>();
      piece.forEach((name, old) -> {
         if (name.equals("actions")) {
            out.put(key, value);
         }
         out.put(name, old);
      });
      return out;
   }

   private static Object number(String text) {
      return text.matches("-?\\d{1,9}") ? Integer.valueOf(text) : text.matches("-?\\d{1,9}\\.\\d{1,9}") ? Double.valueOf(text) : text;
   }

   /** The first slot nothing lies in, as it is written; the last one when all are taken. */
   static int free(List<Object> items, int rows) {
      Set<Integer> taken = new TreeSet<>();
      for (Object one : items) {
         if (one instanceof Map<?, ?> item) {
            MenuSlots slots = MenuSlots.read(item.get("slot"), rows);
            if (!slots.fills()) {
               taken.addAll(slots.slots());
            }
         }
      }
      int slot = 0;
      while (slot < rows * MenuLook.WIDTH - 1 && taken.contains(slot)) {
         slot++;
      }
      return slot + 1;
   }

   static int rows(EditorBrowser.ActionRow row) {
      String rows = row.fields().getOrDefault("rows", "").trim();
      return rows.matches("[1-6]") ? Integer.parseInt(rows) : 3;
   }

   /** A new part of a dialog; its words and, for a choice, a line for each thing there is to choose. */
   static Map<String, Object> part(ChatSheet sheet, List<Object> there, String kind, String typed) {
      String[] lines = typed.strip().split("\n", 2);
      if (!KINDS.contains(kind)) {
         throw new EditorBrowser.EditorOperationException(Text.of("chat.page.noField", "field", kind));
      }
      if (lines[0].isBlank()) {
         throw new EditorBrowser.EditorOperationException(Text.of("chat.window.needed"));
      }

      Map<String, Object> out = new LinkedHashMap<>();
      if (kind.equals("text") || kind.equals("button")) {
         out.put(kind, typed.strip());
         return out;
      }
      Set<String> taken = new java.util.HashSet<>();
      there.forEach(one -> KINDS.stream().filter(name -> one instanceof Map<?, ?> part && part.containsKey(name)).forEach(name -> taken.add(String.valueOf(((Map<?, ?>)one).get(name)).toLowerCase(Locale.ROOT))));
      String word = value(ChatBox.plain(lines[0])), name = word.isEmpty() ? kind : word;
      for (int more = 2; taken.contains(name); more++) {
         name = (word.isEmpty() ? kind : word) + "_" + more;
      }
      out.put(kind, name);
      out.put("label", lines[0].strip());
      if (kind.equals("choice")) {
         out.put("options", lines.length > 1 && !lines[1].isBlank() ? lines[1].strip().lines().map(String::strip).filter(line -> !line.isEmpty()).toList() : List.of(sheet.tr("chat.page.yes"), sheet.tr("chat.page.no")));
      }
      return out;
   }

   /** What the actions know an answer by, out of the words before it: {@code what_is_it}. */
   private static String value(String words) {
      String plain = Normalizer.normalize(words.replace('\u0111', 'd').replace('\u0110', 'D'), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_|_$", "");
      int end = plain.length() > 24 ? plain.lastIndexOf('_', 24) : -1;
      return end > 0 ? plain.substring(0, end) : plain.length() > 24 ? plain.substring(0, 24) : plain;
   }

   // ---- the page --------------------------------------------------------------------------------------------

   private static String base(ChatSheet sheet, String verb) {
      return ChatSheet.ROOT + " action " + verb + " " + sheet.list(sheet.at.slot()) + " " + sheet.at.index() + " ";
   }

   static String page(ChatSheet sheet, String slot, int index, String piece) {
      return ChatSheet.ROOT + " action part " + sheet.list(slot) + " " + index + " " + piece;
   }

   static Way way(ChatSheet sheet, Named named) {
      String change = base(sheet, "branch"), number = " " + named.number() + " ";
      return new Way(change + "set" + number, false, change + "unset" + number, base(sheet, "choose") + named.piece() + ".", base(sheet, "if") + named.piece() + ".");
   }

   static String label(ChatSheet sheet, String word) {
      return word.equals("if") ? sheet.words.field("if") : sheet.tr("chat.page.piece." + word);
   }

   static List<Setting> settings(ChatSheet sheet, EditorBrowser.ActionRow row, Named named) {
      Map<String, Object> piece = find(row, named);
      List<Object> place = ChatSheet.with(sheet.place(sheet.at.slot()), row.index(), named.group(), named.number() - 1);
      List<Setting> all = new ArrayList<>();
      for (Known one : known(named.group(), piece)) {
         List<Object> here = ChatSheet.with(place, one.key());
         if (one.kind() == FieldKind.CONDITION_TREE) {
            all.add(sheet.conditions(one.key(), piece.get(one.key()), false, here));
            continue;
         }

         Object written = piece.get(one.key());
         FieldOffer offer = one.key().equals("click") ? FieldOffer.of("any", sheet.tr("chat.page.piece.clicks.any"), "left", sheet.tr("chat.page.piece.clicks.left"), "right", sheet.tr("chat.page.piece.clicks.right"), "shift", sheet.tr("chat.page.piece.clicks.shift")) : FieldOffer.NONE;
         boolean listed = written instanceof List<?>, mapped = written instanceof Map<?, ?>;
         String typed = written == null ? "" : mapped ? null : listed ? String.join(one.kind() == FieldKind.MULTILINE_TEXT ? "\n" : ", ", ((List<?>)written).stream().map(String::valueOf).toList()) : String.valueOf(written);
         String shown = mapped ? String.join(", ", ((Map<?, ?>)written).values().stream().map(ChatBox::plain).toList()) : typed.isEmpty() ? "" : one.key().equals("options") ? typed.replace("\n", ", ") : sheet.words.value(one.key(), one.kind(), offer, typed);
         all.add(new Setting(one.key(), label(sheet, one.word()), sheet.tr("chat.page.piece.why." + one.word()), one.kind(), offer, shown, typed, one.required(), mapped ? base(sheet, "show").stripTrailing() : null, here, one.looks()));
      }
      return all;
   }

   static void piece(ChatSheet sheet) {
      Named named = Named.of(sheet.at.extra());
      EditorBrowser.ActionRow row = ActionScreens.row(sheet, sheet.at.slot(), sheet.at.index());
      if (named == null) {
         throw new ChatSheet.Gone(null);
      }

      Map<String, Object> piece = find(row, named);
      List<Setting> settings = settings(sheet, row, named);
      sheet.crumbs(sheet.words.piece(named.group(), named.number(), piece), sheet.self()[0], sheet.home(), sheet.words.action(row.type()), base(sheet, "show").stripTrailing());
      if (sheet.edit) {
         sheet.page.head().right(ChatPage.run(sheet.tr("chat.page.copy"), ChatPage.ACT, base(sheet, "branch") + "copy " + named.number(), sheet.tr("chat.page.piece.copyHover")), ChatPage.text("   ", ChatPage.QUIET),
            ChatPage.run(sheet.tr("chat.page.delete"), ChatPage.BAD, base(sheet, "branch") + "delete " + named.number(), sheet.tr("chat.page.deleteHover")));
      }
      sheet.page.line();

      Way way = way(sheet, named);
      List<Setting> free = new ArrayList<>();
      for (Setting one : settings) {
         if (one.looks() && one.kind() == FieldKind.MULTILINE_TEXT && one.set()) {
            ActionScreens.text(sheet, one, way, one.typed());
         } else if (one.set() || one.required()) {
            sheet.page.add(one.looks() && one.set() ? ActionScreens.look(sheet, one, way, one.typed()) : sheet.row(one, way));
         } else {
            free.add(one);
         }
      }

      List<String> kept = piece.keySet().stream().filter(key -> !key.equals("actions") && settings.stream().noneMatch(one -> one.key().equals(key))).toList();
      if (!kept.isEmpty()) {
         sheet.page.add(ChatPage.node(ChatPage.giving(sheet.tr("chat.page.kept", "fields", String.join(", ", kept)), ChatPage.DIM)));
      }
      if (ChatBox.pressed(named.group(), piece)) {
         int count = piece.get("actions") instanceof List<?> list ? list.size() : 0;
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.piece.clicked"), ChatPage.DIM)).at(ChatPage.VALUES, ChatPage.run(count == 0 ? sheet.tr("chat.page.piece.nothing") + " ›" : sheet.count("chat.page.actions", count) + " ›", ChatPage.ACT,
            ChatSheet.ROOT + " actions " + sheet.list(ChatSheet.inside(sheet.at.slot(), row.index(), named.piece() + ".actions")), sheet.tr("chat.page.openList"))));
      }
      if (sheet.edit && !free.isEmpty()) {
         sheet.page.line();
         sheet.page.add(sheet.addsAll(free, way));
      }
      sheet.page.close();
      List<Bit> feet = new ArrayList<>(List.of(sheet.button("chat.page.done", base(sheet, "show").stripTrailing(), "chat.page.doneHover")));
      chest(sheet, named.group()).ifPresent(feet::add);
      sheet.feet(feet.toArray(Bit[]::new));
   }

   /** The button for the menu as a chest, where it can be changed that way. */
   static java.util.Optional<Bit> chest(ChatSheet sheet, String group) {
      return sheet.edit && ITEMS.equals(group) && sheet.owner.windows.glass.chests(sheet.source) ? java.util.Optional.of(sheet.button("chat.chest.open", base(sheet, "chest").stripTrailing(), "chat.chest.openHover")) : java.util.Optional.empty();
   }

   /** What can be put into it: an item, or one of the kinds a dialog has. */
   static Row adds(ChatSheet sheet, String group) {
      String add = base(sheet, "branch") + "add";
      if (group.equals(ITEMS)) {
         return ChatPage.node(ChatPage.run("+ " + sheet.tr("chat.page.piece.addItem"), ChatPage.ACT, add, sheet.tr("chat.page.piece.addItemHover")));
      }

      Row row = ChatPage.node(ChatPage.text(sheet.tr("chat.page.add") + " ", ChatPage.DIM));
      boolean first = true;
      for (String kind : KINDS) {
         if (!first) {
            row.add(ChatPage.text(" · ", ChatPage.DIM));
         }
         first = false;
         String line = add + " " + kind + " ", about = sheet.tr("chat.page.piece.about." + kind);
         boolean words = kind.equals("text") || kind.equals("button");
         row.add(sheet.write(ChatPage.text(word(sheet, kind), ChatPage.ACT), line, "", about, () -> {
            List<DialogLook.Input> inputs = new ArrayList<>(List.of(ChatWindows.field(ChatWindows.TEXT, sheet.tr(kind.equals("button") ? "chat.page.piece.button" : words ? "chat.window.linesLabel" : "chat.page.piece.label"), "", kind.equals("text"))));
            if (kind.equals("choice")) {
               inputs.add(ChatWindows.field("options", sheet.tr("chat.page.piece.options"), "", true));
            }
            return new ChatWindows.Form(ChatWords.upper(word(sheet, kind)), List.of(about), inputs, ChatWindows.TEXT, values -> {
               String text = values.getOrDefault(ChatWindows.TEXT, "").strip();
               return text.isEmpty() ? sheet.tr("chat.window.needed") : sheet.owner.run(sheet.source, line + text + (kind.equals("choice") ? "\n" + values.getOrDefault("options", "") : ""));
            });
         }));
      }
      return row;
   }

   static String word(ChatSheet sheet, String kind) {
      return sheet.tr("chat.editor.piece." + kind);
   }
}
