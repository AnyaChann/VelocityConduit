package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.editor.ActionPlace;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftChanges;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;

/** M44b: one page of the chat editor while it is drawn: whose it is, what it is about, and the rows many pages share. */
final class ChatSheet {
   static final String ROOT = EditorCommand.ROOT;
   /** The widest a name further up may stand in the heading. */
   private static final int CRUMB = 88;
   /** Where the actions of a list stand. */
   static final int LIST = 10;

   /** What a page is about is not there (any more). */
   static final class Gone extends RuntimeException {
      private final transient Text text;

      Gone(Text text) {
         super(text == null ? "" : text.english(), null, false, false);
         this.text = text;
      }

      Text text() {
         return this.text;
      }
   }

   final EditorCommand owner;
   final CommandSource source;
   final EditorActor actor;
   final EditorBrowser browser;
   final ChatWords words;
   final ChatScreens.Screen at;
   final ChatPage page = new ChatPage();
   final boolean mayEdit;
   /** Of the definition the page is about; null on the others. */
   final DefinitionEntry entry;
   final EditorBrowser.Pending pending;
   final boolean edit;
   /** M44c: what can be written from this page, by the line that would do it without a window. */
   final Map<String, Supplier<ChatWindows.Form>> asks = new LinkedHashMap<>();

   ChatSheet(EditorCommand owner, CommandSource source, ChatScreens.Screen at) {
      this.owner = owner;
      this.source = source;
      this.actor = owner.actor(source);
      this.browser = owner.browser;
      this.words = new ChatWords(source, this.browser);
      this.at = at;
      this.mayEdit = EditorPermission.canEdit(this.actor);
      this.entry = at.name().isEmpty() ? null : this.browser.entry(this.actor, at.kind(), at.name()).orElse(null);
      this.pending = at.name().isEmpty() ? null : this.browser.pending(this.actor, at.kind(), at.name());
      this.edit = this.mayEdit && TargetPolicy.writable(this.entry);
   }

   String tr(String key, Object... params) {
      return this.words.tr(key, params);
   }

   /** So many of something: one of them is not many. */
   String count(String key, int count) {
      return this.words.count(key, count);
   }

   // ---- commands --------------------------------------------------------------------------------------------

   String kind() {
      return EditorCommand.singular(this.at.kind());
   }

   /** The definition and the part of it as they are typed. */
   String ref() {
      return EditorCommand.ref(this.at.name(), this.at.part());
   }

   /** The page of the definition or the part. */
   String home() {
      return ROOT + " show " + this.kind() + " " + this.ref();
   }

   /** {@code command.actions.2.branches.1.actions warp+set}: a list of actions as the commands for it take it. */
   String list(String slot) {
      return ActionStepRoutes.actionKindText(this.at.kind(), slot) + " " + this.ref();
   }

   /** How a field is changed from here. */
   record Way(String set, boolean pair, String unset, String choose, String when) {
      String line(String key) {
         return this.set + key + (this.pair ? "=" : " ");
      }

      String value(String key, String value) {
         return this.line(key) + (this.pair ? ChatBox.quoted(value) : value);
      }

      String without(String key) {
         return this.pair ? this.line(key) : this.unset + key;
      }
   }

   Way way() {
      return this.at.kind() == DraftTarget.Kind.COMMAND
         ? new Way(ROOT + " set command " + this.ref() + " ", false, ROOT + " unset command " + this.ref() + " ", ROOT + " choose command " + this.ref() + " ", ROOT + " if command " + this.ref() + " ")
         : new Way(ROOT + " trigger " + this.at.name() + " set ", false, ROOT + " trigger " + this.at.name() + " unset ", ROOT + " choose trigger " + this.at.name() + " ", ROOT + " if trigger " + this.at.name() + " ");
   }

   Way way(String slot, int index) {
      String action = this.list(slot) + " " + index + " ";
      return new Way(ROOT + " action edit " + action, true, null, ROOT + " action choose " + action, ROOT + " action if " + action);
   }

   // ---- what is changed ----------------------------------------------------------------------------------

   /** The way to the part the page is about, as changes name it. */
   List<Object> place() {
      List<Object> place = new ArrayList<>();
      String part = this.at.part();
      int hash = part.indexOf('#');
      String names = hash < 0 ? part : part.substring(0, hash);
      for (String name : names.isEmpty() ? new String[0] : names.split("/")) {
         place.add("subcommands");
         place.add(name);
      }
      if (hash >= 0) {
         place.add("usages");
         place.add(Integer.parseInt(part.substring(hash + 1)) - 1);
      }
      return place;
   }

   List<Object> place(String slot) {
      List<Object> place = this.place();
      ActionPlace list = ActionPlace.of(slot);
      place.add(list.slot() == null || list.slot().isEmpty() ? "actions" : list.slot());
      for (ActionPlace.Turn turn : list.way()) {
         place.add(turn.index());
         if (turn.group() != null) {
            place.add(turn.group());
            place.add(turn.branch());
         }
         place.add(turn.key());
      }
      return place;
   }

   static List<Object> with(List<Object> place, Object... more) {
      List<Object> out = new ArrayList<>(place);
      out.addAll(List.of(more));
      return out;
   }

   /** The mark of what is not as in the file. */
   Row mark(Row row, List<Object> place) {
      return this.pending != null && DraftChanges.touches(this.pending.changes(), place) ? row.add(ChatPage.tip(ChatPage.text("  ●", ChatPage.WARN), this.tr("chat.page.changed"))) : row;
   }

   // ---- heading and buttons ----------------------------------------------------------------------------

   /** Where one is: the way there, each with its page, and the page itself. */
   ChatSheet crumbs(String here, String... way) {
      Row head = this.page.head();
      for (int at = 0; at < way.length; at += 2) {
         head.add(at == 0 ? ChatPage.text("‹ ", ChatPage.QUIET) : ChatPage.text(" › ", ChatPage.DIM));
         head.add(ChatPage.run(ChatPage.cut(way[at], CRUMB), ChatPage.QUIET, way[at + 1], this.tr("chat.page.backTo", "name", way[at])));
      }
      if (way.length > 0) {
         head.add(ChatPage.text(" › ", ChatPage.DIM));
      }
      head.add(ChatPage.title(here, way.length > 2 ? 120 : 170));
      return this;
   }

   /** To the definition, and for a part of a command to what it stands below. */
   String[] above() {
      String kinds = EditorCommand.kindTitle(this.source, this.at.kind());
      String list = ROOT + " " + EditorCommand.pluralPath(this.at.kind());
      if (this.at.part().isEmpty()) {
         return new String[] {kinds, list};
      }
      String up = ChatScreens.above(this.at.part());
      return new String[] {"/" + this.at.name() + (up.isEmpty() ? "" : " " + up.replace('/', ' ')), ROOT + " show " + this.kind() + " " + EditorCommand.ref(this.at.name(), up)};
   }

   /** What the page of the definition or the part is called, and its command. */
   String[] self() {
      return new String[] {this.title(), this.home()};
   }

   String title() {
      String part = this.at.part();
      if (part.isEmpty()) {
         return this.at.name();
      }
      int hash = part.indexOf('#');
      String names = (hash < 0 ? part : part.substring(0, hash)).replace('/', ' ');
      return "/" + this.at.name() + (names.isEmpty() ? "" : " " + names) + (hash < 0 ? "" : " · " + this.tr("chat.page.usageNumber", "number", part.substring(hash + 1)));
   }

   Bit button(String key, String command, String hoverKey, Object... params) {
      return ChatPage.button(this.tr(key), ChatPage.ACT, command, this.tr(hoverKey, params));
   }

   /** Weditor at the definition the page is about. */
   String weditorAt() {
      return "/velocityconduit weditor" + (this.at.name().isEmpty() ? "" : " at " + this.kind() + " " + this.at.name());
   }

   Bit weditor() {
      return this.button("chat.page.weditor", "/velocityconduit weditor", "chat.page.weditorHover");
   }

   /** Below each page of a definition: what can be done here, and what is not saved. */
   ChatSheet feet(Bit... here) {
      Row foot = this.page.foot();
      boolean first = true;
      for (Bit one : here) {
         if (!first) {
            foot.add(ChatPage.text(" ", ChatPage.QUIET));
         }
         foot.add(one);
         first = false;
      }

      if (this.pending == null) {
         if (!first) {
            foot.add(ChatPage.text(" ", ChatPage.QUIET));
         }
         foot.add(this.weditor()).right(ChatPage.text(this.tr(this.edit ? "chat.page.unchanged" : "chat.page.readOnly"), ChatPage.DIM));
         return this;
      }

      String review = ROOT + " review " + this.kind();
      Bit gap = ChatPage.text(" ", ChatPage.QUIET);
      foot.right(ChatPage.run(this.count("chat.page.changes", this.pending.count()) + "  ", ChatPage.WARN, review, this.tr("chat.page.changesHover")),
         ChatPage.button(this.tr("chat.page.save"), ChatPage.GOOD, review, this.tr("chat.page.saveHover")), gap,
         this.button("chat.page.undo", ROOT + " undo " + this.kind(), "chat.page.undoHover"), gap,
         ChatPage.button(this.tr("chat.page.drop"), ChatPage.BAD, ROOT + " cancel " + this.pending.session().cancelToken(), this.tr("chat.page.dropHover")));
      return this;
   }

   // ---- writing ---------------------------------------------------------------------------------------------

   /**
    * Something to be typed: in a window of the game where it has them, else in the chat box behind {@code line}. A text the box
    * cannot hold is said so, with the way to Weditor.
    *
    * @param now what stands there, as it is typed behind the line; empty when there is nothing
    */
   Bit write(Bit bit, String line, String now, String about, Supplier<ChatWindows.Form> form) {
      String why = about.isEmpty() ? "" : about + "\n";
      boolean window = this.owner.windows.has(this.source);
      if (!window && (now.isEmpty() || ChatBox.fits(line, now))) {
         return ChatPage.type(bit, line + now, why + ChatBox.hint(this.source, line, now, now.isEmpty()));
      }

      String key = line.substring(ROOT.length()).trim();
      this.asks.put(key, form);
      return ChatPage.run(bit, ROOT + " write " + key, why + this.tr(window ? "chat.window.hover" : "chat.editor.form.tooLongHover"));
   }

   /** As {@link #write}, for one line of text that is new. */
   Bit write(Bit bit, String line, String title, String label, String about) {
      return this.write(bit, line, "", about, () -> this.form(title, List.of(), ChatWindows.field(ChatWindows.TEXT, label, "", false), null, null, value -> line + value));
   }

   /**
    * A window for one thing.
    *
    * @param without the command that takes it away, run when nothing is left in the field; null when something has to be there
    */
   ChatWindows.Form form(String title, List<String> notes, DialogLook.Field field, String looks, String without, UnaryOperator<String> line) {
      return new ChatWindows.Form(title, notes, List.of(field), looks, values -> {
         String value = values.getOrDefault(field.name(), "");
         if (value.isBlank()) {
            return field.start().isBlank() && without != null ? null : without != null ? this.owner.run(this.source, without) : this.tr("chat.window.needed");
         }
         return value.equals(field.start()) ? null : this.owner.run(this.source, line.apply(value));
      });
   }

   // ---- settings --------------------------------------------------------------------------------------------

   /**
    * One thing that can be set.
    *
    * @param why   when one would want it
    * @param shown its value in words; empty when it is not set
    * @param typed its value as it is typed; null when that is not possible
    * @param open  the command of a page of its own, or null
    */
   record Setting(String key, String label, String why, FieldKind kind, FieldOffer offer, String shown, String typed, boolean required, String open, List<Object> place, boolean looks) {
      Setting(String key, String label, String why, FieldKind kind, FieldOffer offer, String shown, String typed, boolean required, String open, List<Object> place) {
         this(key, label, why, kind, offer, shown, typed, required, open, place, false);
      }

      /** A text that a player sees with its colours. */
      Setting looking(boolean looks) {
         return new Setting(this.key, this.label, this.why, this.kind, this.offer, this.shown, this.typed, this.required, this.open, this.place, looks);
      }

      boolean set() {
         return !this.shown.isEmpty();
      }

      /** Whether there is something to choose from. */
      boolean chosen() {
         return !this.offer.live().isEmpty() || !this.offer.options().isEmpty() || CHOSEN.contains(this.key);
      }
   }

   /** Settings that have a page to choose from although no field says so. */
   static final List<String> CHOSEN = List.of("type", "on", "then", "trigger", "triggers", "days", "pack_status");

   Setting setting(String key, String help, FieldKind kind, FieldOffer offer, String stored, String typed, boolean required, List<Object> place) {
      String line = stored == null ? "" : stored;
      return new Setting(key, this.words.field(key), this.words.why(key, help), kind, offer == null ? FieldOffer.NONE : offer, line.isEmpty() ? "" : this.words.value(key, kind, offer, line), typed, required, null, place);
   }

   /** A setting that is a page of its own, as a list of actions is. */
   Setting opens(String key, String shown, String command, List<Object> place) {
      return new Setting(key, this.words.field(key), this.words.why(key, ""), FieldKind.ORDERED_LIST, FieldOffer.NONE, shown, null, false, command, place);
   }

   Setting conditions(String key, Object written, boolean required, List<Object> place) {
      return new Setting(key, this.words.field(key), this.words.why(key, ""), FieldKind.CONDITION_TREE, FieldOffer.NONE, this.words.conditions(written), null, required, null, place);
   }

   /** What a click on a setting does. */
   Bit act(Bit bit, Setting one, Way way) {
      if (!this.edit) {
         return one.open() != null ? ChatPage.run(bit, one.open(), one.why()) : ChatPage.tip(bit, one.why());
      }

      String why = one.why().isEmpty() ? "" : one.why() + "\n";
      if (one.open() != null) {
         return ChatPage.run(bit, one.open(), why + this.tr("chat.editor.form.openHover"));
      }
      if (one.kind() == FieldKind.CONDITION_TREE) {
         return ChatPage.run(bit, way.when() + one.key(), why + this.tr("chat.page.changeHover"));
      }
      if (one.kind() == FieldKind.BOOLEAN) {
         boolean to = one.set() ? !one.typed().equalsIgnoreCase("true") : !one.why().toLowerCase(Locale.ROOT).contains("default true") && !STANDS.contains(one.key());
         return ChatPage.run(bit, way.value(one.key(), String.valueOf(to)), why + this.tr(one.set() ? "chat.page.toggleHover" : "chat.page.turnOnHover"));
      }
      if (one.chosen()) {
         return ChatPage.run(bit, way.choose() + one.key(), why + this.tr("chat.page.chooseHover"));
      }
      return this.typed(bit, one, way, why);
   }

   /** What is on unless one says otherwise: to add it is to switch it off. */
   private static final List<String> STANDS = List.of("esc", "close");

   Bit typed(Bit bit, Setting one, Way way, String why) {
      String now = one.typed() == null ? "" : one.typed();
      return this.write(bit, way.line(one.key()), way.pair() && !now.isEmpty() ? ChatBox.quoted(now) : now, why.stripTrailing(), () -> this.form(one, way));
   }

   /** The window for a setting. */
   private ChatWindows.Form form(Setting one, Way way) {
      String now = one.typed() == null ? "" : one.typed();
      String title = one.label() + (this.at.name().isEmpty() ? "" : " · " + this.title());
      String without = one.required() || way.unset() == null && !way.pair() ? null : way.without(one.key());
      Matcher time = TIME.matcher(now);
      if (WAITS.contains(one.key()) && !one.required() && (now.isEmpty() || time.matches() && Integer.parseInt(time.group(1)) <= MOST)) {
         // what most people want is a slider and a word; anything else there is stays a text
         Map<String, Component> units = new LinkedHashMap<>();
         UNITS.forEach(unit -> units.put(unit, ChatWindows.words(this.tr("chat.window.unit." + unit), ChatPage.VALUE)));
         return new ChatWindows.Form(title, List.of(one.why()), List.of(
            new DialogLook.Range("count", ChatWindows.words(this.tr("chat.window.howMuch"), ChatPage.VALUE), 0, MOST, 1, now.isEmpty() ? 5 : Integer.parseInt(time.group(1))),
            new DialogLook.Choice("unit", ChatWindows.words(this.tr("chat.window.unitLabel"), ChatPage.VALUE), units, now.isEmpty() ? "s" : time.group(2))), null, values -> {
               String value = values.get("count") + values.get("unit");
               return values.get("count").equals("0") ? now.isEmpty() ? null : this.owner.run(this.source, without) : value.equals(now) ? null : this.owner.run(this.source, way.value(one.key(), value));
            });
      }

      boolean lines = one.kind() == FieldKind.MULTILINE_TEXT;
      String label = lines || one.looks() ? this.tr(lines ? "chat.window.linesLabel" : "chat.window.lineLabel") : one.label();
      return this.form(title, List.of(one.why()), ChatWindows.field(ChatWindows.TEXT, label, now, lines), one.looks() ? ChatWindows.TEXT : null, without, value -> way.value(one.key(), value));
   }

   /** Times one thinks of as so many of something; 0 is none. */
   private static final List<String> WAITS = List.of("cooldown", "warmup"), UNITS = List.of("s", "m", "h", "d");
   private static final Pattern TIME = Pattern.compile("(\\d{1,4})\\s*([smhd])");
   private static final int MOST = 60;

   Row row(Setting one, Way way) {
      Bit value = one.set() ? ChatPage.giving(one.shown(), one.open() != null ? ChatPage.ACT : ChatPage.VALUE)
         : ChatPage.text(this.tr(one.key().equals("permission") ? "chat.page.everyone" : "chat.page.missing"), one.required() ? ChatPage.WARN : ChatPage.QUIET);
      Row row = ChatPage.node(ChatPage.tip(ChatPage.text(one.label(), ChatPage.DIM), one.why())).at(ChatPage.VALUES, this.act(value, one, way));
      this.mark(row, one.place());
      if (this.edit && one.set() && !one.required() && (one.kind() != FieldKind.ORDERED_LIST || !way.pair())) {
         row.right(ChatPage.run("✕", ChatPage.BAD, way.without(one.key()), this.tr("chat.page.unsetHover", "what", one.label())));
      }
      return row;
   }

   /** "Add cooldown · only when · and 9 more": what is not set, as much of it as there is room for. */
   Row adds(List<Setting> free, Way way, String more) {
      Row row = ChatPage.end(ChatPage.text(this.tr("chat.page.add") + " ", ChatPage.DIM));
      double used = ChatPage.wide("└ " + this.tr("chat.page.add") + " ", false);
      int shown = 0;
      for (Setting one : free) {
         String word = ChatWords.lower(one.label());
         String rest = this.tr("chat.page.moreCount", "count", free.size() - shown);
         double own = ChatPage.wide((shown == 0 ? "" : " · ") + word, false);
         boolean last = shown == free.size() - 1;
         if (used + own + (last ? 0 : ChatPage.wide(" " + rest, false)) > ChatPage.WIDE) {
            row.add(more == null ? ChatPage.text(" …", ChatPage.DIM) : ChatPage.run((shown == 0 ? "" : " ") + rest, ChatPage.ACT, more, this.tr("chat.page.moreHover")));
            return row;
         }

         if (shown > 0) {
            row.add(ChatPage.text(" · ", ChatPage.DIM));
         }
         row.add(this.act(ChatPage.text(word, ChatPage.ACT), one, way));
         used += own;
         shown++;
      }
      return row;
   }

   /** The same over as many rows as it takes. */
   List<Row> addsAll(List<Setting> free, Way way) {
      List<Row> rows = new ArrayList<>();
      Row row = ChatPage.node(ChatPage.text(this.tr("chat.page.add") + " ", ChatPage.DIM));
      double used = ChatPage.wide("└ " + this.tr("chat.page.add") + " ", false);
      boolean first = true;
      for (Setting one : free) {
         String word = ChatWords.lower(one.label());
         double own = ChatPage.wide(" · " + word, false);
         if (!first && used + own > ChatPage.WIDE) {
            rows.add(row);
            row = ChatPage.more(ADDED, this.act(ChatPage.text(word, ChatPage.ACT), one, way));
            used = ADDED + own;
            continue;
         }
         if (!first) {
            row.add(ChatPage.text(" · ", ChatPage.DIM));
         }
         row.add(this.act(ChatPage.text(word, ChatPage.ACT), one, way));
         used += own;
         first = false;
      }
      rows.add(row);
      return rows;
   }

   private static final int ADDED = 30;

   // ---- actions --------------------------------------------------------------------------------------------

   /** Behind the number of a row in a list of so many, where every row can begin on the same point. */
   static int behind(int count) {
      return LIST + (count > 9 ? 20 : 14);
   }

   /** The actions of a list, and below each that holds others where those are. */
   void actions(List<EditorBrowser.ActionRow> rows, String slot, boolean changeable) {
      String base = ROOT + " action ";
      String list = this.list(slot) + " ";
      List<Object> place = this.place(slot);
      for (EditorBrowser.ActionRow action : rows) {
         int index = action.index();
         String line = this.words.action(action);
         // a menu is changed on the menu itself where the game can show it
         boolean chest = changeable && action.type().equals("menu") && this.owner.windows.glass.chests(this.source);
         Row row = ChatPage.beside().at(LIST, ChatPage.text(String.valueOf(index + 1), ChatPage.DIM))
            .at(behind(rows.size()), ChatPage.run(this.words.action(action.type()), ChatPage.VALUE, base + (chest ? "chest " : "show ") + list + index, this.tr(chest ? "chat.chest.openHover" : changeable ? "chat.page.openAction" : "chat.button.show")));
         if (!line.isEmpty()) {
            row.add(ChatPage.text("  ", ChatPage.QUIET), ChatPage.giving(line, ChatPage.QUIET));
         }
         this.mark(row, with(place, index));
         this.page.add(changeable ? this.arrows(row, index, rows.size(), base + "move " + list + index + " ", base + "delete " + list + index) : row);
         this.inside(action, slot, rows.size());
      }
   }

   /** Up, down and away. */
   Row arrows(Row row, int index, int count, String move, String delete) {
      Bit gap = ChatPage.text(" ", ChatPage.QUIET);
      return row.right(
         index > 0 ? ChatPage.run("↑", ChatPage.ACT, move + "up", this.tr("chat.page.upHover")) : ChatPage.text("↑", ChatPage.OFF), gap,
         index + 1 < count ? ChatPage.run("↓", ChatPage.ACT, move + "down", this.tr("chat.page.downHover")) : ChatPage.text("↓", ChatPage.OFF), gap,
         ChatPage.run("✕", ChatPage.BAD, delete, this.tr("chat.page.deleteHover")));
   }

   private void inside(EditorBrowser.ActionRow action, String slot, int count) {
      List<EditorBrowser.RowPart> parts = action.parts().stream().filter(part -> part.there() && !action.pieces().containsKey(part.key())).toList();
      for (int at = 0; at < parts.size(); at++) {
         EditorBrowser.RowPart part = parts.get(at);
         String many = "  " + this.count("chat.page.actions", part.rows().size());
         Row row = ChatPage.beside().at(behind(count), ChatPage.text(at + 1 == parts.size() ? "└ " : "├ ", ChatPage.DIM));
         row.add(ChatPage.run(ChatPage.giving(this.words.part(action, part), ChatPage.ACT), ROOT + " actions " + this.list(inside(slot, action.index(), part)), this.tr("chat.page.openList")), ChatPage.text(many, ChatPage.QUIET));
         this.page.add(row);
      }
   }

   /** The list inside an action, as its commands name it. */
   static String inside(String slot, int index, EditorBrowser.RowPart part) {
      return inside(slot, index, part.path());
   }

   static String inside(String slot, int index, String path) {
      return (slot == null || slot.isEmpty() ? "actions" : slot) + "." + (index + 1) + "." + path;
   }

   Row addAction(String slot) {
      return ChatPage.beside().at(LIST, ChatPage.run("+ " + this.tr("chat.page.addAction"), ChatPage.ACT, ROOT + " add " + this.list(slot), this.tr("chat.page.addActionHover")));
   }

   // ---- choices in columns ------------------------------------------------------------------------------

   static final int COLUMNS = 3;
   private static final int COLUMN = 104;

   /** Choices, three in a row. */
   void grid(List<Bit> choices) {
      Row row = null;
      for (int at = 0; at < choices.size(); at++) {
         if (at % COLUMNS == 0) {
            row = ChatPage.beside();
            this.page.add(row);
         }
         row.at(LIST + at % COLUMNS * COLUMN, choices.get(at));
      }
   }

   /** @param form the window for what has to be typed for it; null when a press is enough */
   Bit choice(String name, String about, String command, Supplier<ChatWindows.Form> form) {
      Bit bit = ChatPage.text(ChatPage.cut(name, COLUMN - 6), ChatPage.ACT);
      String hover = ChatPage.wide(name, false) > COLUMN - 6 ? name + "\n" + about : about;
      return form == null ? ChatPage.run(bit, command, hover) : this.write(bit, command, "", hover, form);
   }

   /** The heading of a group that opens when it is pressed. */
   Row group(String name, int count, boolean open, String command) {
      return this.group(name, this.count("chat.page.kinds", count), open, command);
   }

   Row group(String name, String about, boolean open, String command) {
      return ChatPage.node(ChatPage.run((open ? "- " : "+ ") + name, open ? ChatPage.VALUE : ChatPage.ACT, command, this.tr(open ? "chat.page.closeGroup" : "chat.page.openGroup")))
         .at(150, ChatPage.text(about, ChatPage.DIM));
   }
}
