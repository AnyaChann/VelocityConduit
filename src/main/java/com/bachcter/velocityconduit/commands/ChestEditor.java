package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.MenuAction;
import com.bachcter.velocityconduit.actions.MenuSlots;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.game.GameTable;
import com.bachcter.velocityconduit.game.ItemLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;

/**
 * M44c: a menu is changed on the menu itself. The chest shows it as its players see it, with a few words of the editor below
 * each item; where the player's own items are otherwise lie items to take and, in the lowest row, the tools. Whatever is
 * picked up hangs on the mouse until it is put down. Every press changes the draft, as a button in the chat does; a press on
 * a menu that has been changed elsewhere since only shows what is there now.
 */
final class ChestEditor {
   private static final int TAKEN = 27, ALL = MenuLook.MAX_ROWS * MenuLook.WIDTH;
   /** As many as the chest and the three rows below it hold. */
   private static final int LISTED = ALL + TAKEN;
   private static final int WIDEST = 260, MOST = 64;
   private static final TextColor NOTE = ChatPage.DIM;
   /** What menus are made of most; the first ones their game knows are laid out. */
   private static final List<String> SHELF = List.of(
      "gray_stained_glass_pane", "black_stained_glass_pane", "light_blue_stained_glass_pane", "lime_stained_glass_pane", "red_stained_glass_pane", "compass", "player_head", "book", "paper",
      "clock", "nether_star", "ender_pearl", "emerald", "diamond", "gold_ingot", "diamond_sword", "bow", "iron_pickaxe",
      "grass_block", "red_bed", "chest", "oak_door", "name_tag", "bell", "experience_bottle", "barrier", "arrow",
      "golden_apple", "filled_map", "writable_book", "firework_rocket", "note_block", "shield", "bread", "apple", "cake", "torch", "tnt", "beacon", "enchanted_book", "redstone_torch", "lime_dye", "red_dye", "stick", "snowball",
      "iron_sword", "golden_sword", "diamond_chestplate", "fishing_rod", "feather", "string", "egg", "bone", "sugar", "slime_ball");
   private static final String EDGE = "light_blue_stained_glass_pane";

   /** One menu on somebody's screen, and what they are about to do with it. */
   private static final class Open {
      private final CommandSource source;
      /** The page of the action in the chat. */
      private final ChatScreens.Screen at;
      /** What hangs on the mouse: a new item, or the one from this slot. */
      private String held;
      private int from = -1;
      /** All the items are shown to choose from: for this empty slot, for that item of the menu, or for the mouse. */
      private boolean choosing;
      private int slot = -1, piece = -1, page = 1;
      private String looking = "";
      private List<String> items;
      private Object before;
      private Ears ears;

      private Open(CommandSource source, ChatScreens.Screen at) {
         this.source = source;
         this.at = at;
      }

      private void free() {
         this.held = null;
         this.from = -1;
      }

      private void choose(int slot, int piece) {
         this.choosing = true;
         this.slot = slot;
         this.piece = piece;
         this.page = 1;
      }
   }

   private final class Ears implements MenuLook.Ears {
      private final Open open;

      private Ears(Open open) {
         this.open = open;
      }

      // on the player's own thread: it only hands on

      @Override
      public void clicked(int slot, MenuLook.Click how) {
         ChestEditor.this.work(this.open, () -> {
            if (this.open.ears == this) {
               ChestEditor.this.clicked(this.open, slot, how);
            }
         });
      }

      @Override
      public void closed(boolean byHand) {
         ChestEditor.this.work(this.open, () -> {
            if (byHand && this.open.ears == this) {
               this.open.ears = null;
               ChestEditor.this.leave(this.open, this.open.at);
            }
         });
      }
   }

   /** What the menu is made of now. */
   private record Menu(ChatSheet sheet, EditorBrowser.ActionRow row, int rows, List<Object> items, Object all) {
      Map<?, ?> item(int index) {
         return this.items.get(index) instanceof Map<?, ?> item ? item : Map.of();
      }

      MenuSlots slots(int index) {
         return MenuSlots.read(this.item(index).get("slot"), this.rows);
      }

      /** Which items lie in a slot, the one that is seen first. */
      List<Integer> in(int slot) {
         List<Integer> there = new ArrayList<>(), fills = new ArrayList<>();
         for (int index = 0; index < this.items.size(); index++) {
            MenuSlots slots = this.slots(index);
            if (slots.slots().contains(slot)) {
               (slots.fills() ? fills : there).add(index);
            }
         }
         return there.isEmpty() ? fills : there;
      }
   }

   private final EditorCommand owner;
   private final Map<UUID, Open> open = new ConcurrentHashMap<>();

   ChestEditor(EditorCommand owner) {
      this.owner = owner;
   }

   private Glass glass() {
      return this.owner.windows.glass;
   }

   void forget(UUID actor) {
      this.open.remove(actor);
   }

   private void work(Open open, Runnable task) {
      ActionSequence.Scheduler work = this.owner.windows.work;
      (work == null ? ActionSequence.proxyScheduler() : work).schedule(0L, () -> {
         synchronized (open) {
            try {
               task.run();
            } catch (ChatSheet.Gone gone) {
               this.leave(open, open.at); // the page says so
            } catch (EditorService.EditorPermissionException denied) {
               this.close(open);
               this.owner.error(open.source, Messages.render(open.source, denied));
            }
         }
      });
   }

   // ---- opening and leaving -------------------------------------------------------------------------------

   int open(CommandSource source, ChatScreens.Screen at) {
      Open open = new Open(source, at);
      ChatSheet sheet = new ChatSheet(this.owner, source, at);
      if (!sheet.edit || !this.glass().chests(source)) {
         return this.owner.screens.open(source, at);
      }
      this.open.put(this.owner.actor(source).id(), open);
      this.work(open, () -> this.show(open));
      return 1;
   }

   /** The chest that was open last, with the items that are called so. */
   int find(CommandSource source, String words) {
      Open open = this.open.get(this.owner.actor(source).id());
      if (open == null) {
         return this.owner.screens.refused(source, Messages.tr(source, "chat.window.gone"));
      }
      this.work(open, () -> {
         open.looking = words;
         open.choosing = true;
         open.page = 1;
         this.show(open);
      });
      return 1;
   }

   /** From the chest to a page in the chat. */
   private void leave(Open open, ChatScreens.Screen page) {
      this.close(open);
      open.free();
      open.choosing = false;
      this.owner.screens.open(open.source, page);
   }

   private void close(Open open) {
      Ears ears = open.ears;
      open.ears = null;
      if (ears != null) {
         this.glass().close(open.source, ears);
      }
   }

   private Menu read(Open open) {
      ChatSheet sheet = new ChatSheet(this.owner, open.source, open.at);
      if (sheet.entry == null) {
         throw new ChatSheet.Gone(null);
      }
      EditorBrowser.ActionRow row = ActionScreens.row(sheet, open.at.slot(), open.at.index());
      if (!row.type().equals("menu")) {
         throw new ChatSheet.Gone(null);
      }
      return new Menu(sheet, row, PieceScreens.rows(row), PieceScreens.all(row, PieceScreens.ITEMS), this.owner.browser.written(sheet.actor, open.at.kind(), open.at.name(), ""));
   }

   private void show(Open open) {
      Menu menu = this.read(open);
      open.before = menu.all();
      MenuLook look = open.choosing ? this.choosing(open, menu) : this.look(open, menu);
      if (open.ears != null) {
         this.glass().change(open.source, look, open.ears);
         return;
      }
      open.ears = new Ears(open);
      if (!this.glass().chest(open.source, look, open.ears)) {
         open.ears = null;
         this.owner.screens.open(open.source, open.at);
      }
   }

   /** Asks for something in a window; the chest is there again when it is done or left. */
   private void ask(Open open, ChatWindows.Form form) {
      open.ears = null; // the window takes the place of the chest
      this.owner.windows.open(open.source, open.at, new ChatWindows.Form(form.title(), form.notes(), form.inputs(), form.looks(), form.more(), form.done(), () -> this.work(open, () -> this.show(open))));
   }

   private boolean asks(Open open) {
      return this.owner.windows.has(open.source);
   }

   // ---- what it looks like ----------------------------------------------------------------------------------

   private static Component shown(String text) {
      try {
         return MessageFormatParser.deserialize(text);
      } catch (RuntimeException unreadable) {
         return Component.text(text);
      }
   }

   private static String written(Object value, String between) {
      return value == null ? "" : value instanceof List<?> list ? String.join(between, list.stream().map(String::valueOf).toList()) : String.valueOf(value);
   }

   private static ItemLook thing(List<String> names, int amount, Component name, List<Component> lines) {
      return new ItemLook(names, amount, name, lines, false, null, 0);
   }

   private ItemLook tool(ChatSheet sheet, List<String> names, int amount, String key, TextColor colour, String about) {
      return thing(names, amount, Component.text(sheet.tr("chat.chest." + key), colour), lines(about));
   }

   private static List<Component> lines(String... notes) {
      List<Component> lines = new ArrayList<>();
      for (String note : notes) {
         ChatPage.wrap(note, WIDEST, 4).forEach(line -> lines.add(Component.text(line, NOTE)));
      }
      return lines;
   }

   /** An item as a player sees it. @param notes what the editor says below it */
   private ItemLook item(Open open, Map<?, ?> item, List<Component> notes) {
      List<String> names = Arrays.stream(written(item.get("item"), ",").split(",")).map(GameTable::plainName).filter(name -> !name.isEmpty()).toList();
      String amount = written(item.get("amount"), "").trim(), name = item.get("name") == null ? null : written(item.get("name"), " "), lines = written(item.get("lines"), "\n");
      boolean empty = names.contains("air");
      List<Component> below = new ArrayList<>();
      if (!lines.isEmpty()) {
         lines.lines().forEach(line -> below.add(shown(line)));
      }
      below.addAll(notes);
      Component title = empty ? Component.text(Messages.tr(open.source, "ui.menu.air"), ChatPage.QUIET) : name == null || name.isBlank() && !notes.isEmpty() ? null : shown(name);
      ItemLook.Head head = item.get("head") == null ? null : MenuAction.head(written(item.get("head"), "").trim(), open.source instanceof Player player ? player : null);
      return new ItemLook(empty || names.isEmpty() ? List.of("barrier") : names, amount.matches("\\d{1,3}") ? Integer.parseInt(amount) : 1, title, below, Boolean.parseBoolean(written(item.get("glint"), "")), head,
         written(item.get("model"), "").matches("\\d{1,9}") ? Integer.parseInt(written(item.get("model"), "")) : 0);
   }

   private MenuLook look(Open open, Menu menu) {
      ChatSheet sheet = menu.sheet();
      boolean holds = open.held != null || open.from >= 0;
      Map<Integer, ItemLook> items = new HashMap<>();
      for (int slot = 0; slot < menu.rows() * MenuLook.WIDTH; slot++) {
         List<Integer> there = menu.in(slot);
         if (!there.isEmpty() && slot != open.from) {
            items.put(slot, this.item(open, menu.item(there.get(0)), this.notes(open, menu, there, holds)));
         }
      }

      Map<Integer, ItemLook> tray = new HashMap<>();
      List<String> shelf = this.shelf(open);
      for (int at = 0; at < shelf.size(); at++) {
         tray.put(at, thing(List.of(shelf.get(at)), 1, null, lines(sheet.tr("chat.chest.take"))));
      }
      Tool[] tools = Tool.values();
      for (int at = 0; at < tools.length; at++) {
         tray.put(TAKEN + at, this.tool(open, menu, tools[at]));
      }
      ItemLook hand = open.held != null ? thing(List.of(open.held), 1, null, List.of()) : open.from < 0 || menu.in(open.from).isEmpty() ? null : this.item(open, menu.item(menu.in(open.from).get(0)), List.of());
      return new MenuLook(shown(menu.row().fields().getOrDefault("title", "")), menu.rows(), items, tray, hand);
   }

   private List<Component> notes(Open open, Menu menu, List<Integer> there, boolean holds) {
      ChatSheet sheet = menu.sheet();
      Map<?, ?> item = menu.item(there.get(0));
      List<Component> notes = new ArrayList<>(List.of(Component.empty()));
      if (holds) {
         notes.addAll(lines(sheet.tr(open.from >= 0 ? menu.slots(there.get(0)).fills() ? "chat.chest.cover" : "chat.chest.swap" : "chat.chest.picture")));
         return notes;
      }
      int count = item.get("actions") instanceof List<?> list ? list.size() : 0;
      notes.add(Component.text(count == 0 ? sheet.tr("chat.chest.nothing") : sheet.tr("chat.page.piece.clicked") + ": " + sheet.count("chat.page.actions", count), count == 0 ? NOTE : ChatPage.GOOD));
      String when = item.get("if") == null ? "" : sheet.words.conditions(item.get("if"));
      if (!when.isEmpty()) {
         notes.addAll(lines(sheet.tr("chat.chest.onlyIf", "conditions", when)));
      }
      if (menu.slots(there.get(0)).fills()) {
         notes.addAll(lines(sheet.tr("chat.chest.fills")));
      }
      if (there.size() > 1) {
         notes.addAll(lines(sheet.tr("chat.chest.more", "count", there.size())));
      }
      notes.addAll(lines(sheet.tr("chat.chest.hint")));
      return notes;
   }

   private List<String> shelf(Open open) {
      return SHELF.stream().filter(name -> this.glass().item(open.source, name)).limit(TAKEN).toList();
   }

   /** The lowest row, from the left. */
   private enum Tool {
      DONE, UNDO, TITLE, MORE_ROWS, LESS_ROWS, EDGE, ITEMS, LOOK, AWAY
   }

   private ItemLook tool(Open open, Menu menu, Tool tool) {
      ChatSheet sheet = menu.sheet();
      int changes = sheet.pending == null ? 0 : sheet.pending.count();
      return switch (tool) {
         case DONE -> this.tool(sheet, List.of("lime_dye", "emerald"), 1, "done", ChatPage.GOOD, changes == 0 ? sheet.tr("chat.page.unchanged") : sheet.count("chat.page.changes", changes) + ". " + sheet.tr("chat.chest.doneHover"));
         case UNDO -> this.tool(sheet, List.of("arrow"), 1, "undo", ChatPage.WARN, sheet.tr("chat.page.undoHover"));
         case TITLE -> this.tool(sheet, List.of("name_tag", "paper"), 1, "title", ChatPage.VALUE, sheet.tr("chat.chest.titleHover"));
         case MORE_ROWS -> this.tool(sheet, List.of("chest"), menu.rows(), "moreRows", ChatPage.VALUE, sheet.tr("chat.chest.rows", "count", menu.rows()));
         case LESS_ROWS -> this.tool(sheet, List.of("barrier"), 1, "lessRows", ChatPage.VALUE, sheet.tr("chat.chest.lessHover"));
         case EDGE -> this.tool(sheet, List.of(ChestEditor.EDGE), 1, edge(menu) < 0 ? "border" : "noBorder", ChatPage.VALUE, sheet.tr("chat.chest.borderHover"));
         case ITEMS -> this.tool(sheet, List.of("compass"), 1, "items", ChatPage.VALUE, sheet.tr("chat.chest.itemsHover"));
         case LOOK -> this.tool(sheet, List.of("spyglass", "ender_pearl"), 1, "look", ChatPage.ACT, sheet.tr("chat.chest.lookHover"));
         case AWAY -> this.tool(sheet, List.of("tnt"), 1, "away", ChatPage.BAD, sheet.tr("chat.chest.awayHover"));
      };
   }

   private static int edge(Menu menu) {
      for (int index = 0; index < menu.items().size(); index++) {
         if (written(menu.item(index).get("slot"), ",").trim().equalsIgnoreCase(MenuSlots.BORDER)) {
            return index;
         }
      }
      return -1;
   }

   // ---- all the items there are ------------------------------------------------------------------------------

   private static final int BACK = TAKEN, FIND = TAKEN + 2, BEFORE = TAKEN + 4, PAGE = TAKEN + 5, NEXT = TAKEN + 6;

   private static String plain(String text) {
      return Normalizer.normalize(text.replace('\u0111', 'd').replace('\u0110', 'D'), Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT);
   }

   /** What their game knows and what is looked for, also by the words their language has for some of it. */
   private List<String> found(Open open) {
      if (open.items == null) {
         open.items = GameTable.itemSpans().keySet().stream().filter(name -> !name.equals("air") && this.glass().item(open.source, name)).toList();
      }
      String text = " " + plain(open.looking).replace('_', ' ').trim() + " ";
      if (text.isBlank()) {
         return open.items;
      }

      Map<String, String> known = new LinkedHashMap<>();
      Arrays.stream(Messages.tr(open.source, "ui.menu.itemWords").split(",")).map(pair -> pair.split("=", 2)).filter(pair -> pair.length == 2).sorted((one, two) -> two[0].trim().length() - one[0].trim().length())
         .forEach(pair -> known.putIfAbsent(plain(pair[0].trim()), pair[1].trim()));
      for (Map.Entry<String, String> word : known.entrySet()) {
         text = text.replace(" " + word.getKey() + " ", " " + word.getValue().replace(' ', '_') + " ");
      }
      List<String> words = Arrays.stream(text.trim().split("\\s+")).toList();
      String whole = String.join("_", words);
      return open.items.stream().filter(name -> words.stream().allMatch(name::contains))
         .sorted(java.util.Comparator.comparingInt(name -> name.equals(whole) ? 0 : name.startsWith(words.get(0)) ? 1 : ("_" + name).contains("_" + words.get(0)) ? 2 : 3)).toList();
   }

   private MenuLook choosing(Open open, Menu menu) {
      ChatSheet sheet = menu.sheet();
      List<String> found = this.found(open);
      int pages = Math.max(1, (found.size() + LISTED - 1) / LISTED);
      open.page = Math.max(1, Math.min(pages, open.page));
      Map<Integer, ItemLook> items = new HashMap<>(), tray = new HashMap<>();
      List<Component> take = lines(sheet.tr(open.piece >= 0 ? "chat.chest.takePicture" : open.slot >= 0 ? "chat.chest.takeSlot" : "chat.chest.take", "slot", open.slot + 1));
      for (int at = 0; at < LISTED && (open.page - 1) * LISTED + at < found.size(); at++) {
         (at < ALL ? items : tray).put(at < ALL ? at : at - ALL, thing(List.of(found.get((open.page - 1) * LISTED + at)), 1, null, take));
      }
      tray.put(BACK, this.tool(sheet, List.of("barrier"), 1, "back", ChatPage.BAD, sheet.tr("chat.chest.backHover")));
      tray.put(FIND, this.tool(sheet, List.of("compass"), 1, "find", ChatPage.ACT, open.looking.isBlank() ? sheet.tr("chat.chest.findHover") : sheet.tr("chat.page.found", "text", open.looking)));
      if (pages > 1) {
         tray.put(BEFORE, this.tool(sheet, List.of("arrow"), 1, "before", ChatPage.VALUE, ""));
         tray.put(PAGE, thing(List.of("paper"), open.page, Component.text(open.page + " / " + pages, ChatPage.VALUE), List.of()));
         tray.put(NEXT, this.tool(sheet, List.of("arrow"), 1, "next", ChatPage.VALUE, ""));
      }
      return new MenuLook(Component.text(sheet.tr(found.isEmpty() ? "chat.chest.noneFound" : "chat.chest.choose")), MenuLook.MAX_ROWS, items, tray, null);
   }

   private void chosen(Open open, Menu menu, int slot, MenuLook.Click how) {
      int tool = slot - ALL;
      List<String> found = this.found(open);
      int at = (open.page - 1) * LISTED + slot;
      if (tool < TAKEN) {
         if (at < found.size()) {
            this.take(open, menu, found.get(at));
         }
         return;
      }
      switch (tool) {
         case BACK -> open.choosing = false;
         case BEFORE -> open.page--;
         case NEXT -> open.page++;
         case FIND -> {
            if (!this.asks(open)) {
               this.close(open);
               this.owner.screens.told(open.source, open.at, menu.sheet().tr("chat.chest.findTyped"), ChatPage.type("[" + menu.sheet().tr("chat.chest.find") + "]", ChatPage.ACT, EditorCommand.ROOT + " chest find ", menu.sheet().tr("chat.chest.findHover")));
               return;
            }
            this.ask(open, new ChatWindows.Form(menu.sheet().tr("chat.chest.find"), List.of(menu.sheet().tr("chat.chest.findHover")), List.of(ChatWindows.field(ChatWindows.TEXT, menu.sheet().tr("chat.chest.findLabel"), open.looking, false)), null, values -> {
               this.work(open, () -> {
                  open.looking = values.getOrDefault(ChatWindows.TEXT, "").trim();
                  open.page = 1;
                  this.show(open);
               });
               return null;
            }));
            return;
         }
         default -> {
            return;
         }
      }
      this.show(open);
   }

   /** An item was chosen out of all of them. */
   private void take(Open open, Menu menu, String name) {
      open.choosing = false;
      if (open.piece >= 0) {
         int piece = open.piece;
         if (piece < menu.items().size()) {
            List<Object> items = new ArrayList<>(menu.items());
            items.set(piece, PieceScreens.put(PieceScreens.copy(menu.item(piece)), "item", name));
            if (this.change(open, menu, Map.of(PieceScreens.ITEMS, items)) && this.asks(open)) {
               this.sheet(open, this.read(open), piece);
               return;
            }
         }
      } else if (open.slot >= 0) {
         if (this.add(open, menu, open.slot, name) && this.asks(open)) {
            Menu now = this.read(open);
            this.sheet(open, now, now.items().size() - 1);
            return;
         }
      } else {
         open.held = name;
         open.from = -1;
      }
      if (open.ears != null) {
         this.show(open);
      }
   }

   // ---- what a press does -------------------------------------------------------------------------------------

   private void clicked(Open open, int slot, MenuLook.Click how) {
      Menu menu = this.read(open);
      if (!menu.all().equals(open.before)) {
         open.from = -1;
         this.show(open); // not what they saw: the next press is about what is there now
         return;
      }
      if (open.choosing) {
         this.chosen(open, menu, slot, how);
         return;
      }

      int below = slot - menu.rows() * MenuLook.WIDTH;
      if (below >= TAKEN) {
         this.use(open, menu, Tool.values()[below - TAKEN]);
         return;
      } else if (below >= 0) {
         List<String> shelf = this.shelf(open);
         if (below < shelf.size()) {
            open.held = shelf.get(below);
            open.from = -1;
         }
         this.show(open);
         return;
      }

      List<Integer> there = menu.in(slot);
      if (open.held != null || open.from >= 0) {
         this.put(open, menu, slot, there, how);
      } else if (there.isEmpty()) {
         open.choose(slot, -1);
         this.show(open);
      } else if (how == MenuLook.Click.RIGHT) {
         if (menu.slots(there.get(0)).fills()) {
            open.held = written(menu.item(there.get(0)).get("item"), ",").split(",")[0].trim(); // what fills a whole row is not picked up, one like it is
         } else {
            open.from = slot;
         }
         this.show(open);
      } else {
         this.sheet(open, menu, there.get(0));
      }
   }

   /** What hangs on the mouse goes into a slot; what lies there goes to where it came from. */
   private void put(Open open, Menu menu, int slot, List<Integer> there, MenuLook.Click how) {
      String held = open.held;
      int from = open.from;
      boolean again = held != null && how == MenuLook.Click.RIGHT; // as the game does it: one of them, and the rest stays in the hand
      if (!again) {
         open.free();
      }
      boolean done = true;
      if (from >= 0 && from != slot) {
         List<Object> items = new ArrayList<>(menu.items());
         for (int index = 0; index < items.size(); index++) {
            MenuSlots slots = menu.slots(index);
            boolean here = slots.slots().contains(slot), away = slots.slots().contains(from);
            if (!slots.fills() && here != away) {
               TreeSet<Integer> now = new TreeSet<>(slots.slots());
               now.remove(here ? slot : from);
               now.add(here ? from : slot);
               items.set(index, PieceScreens.put(PieceScreens.copy(menu.item(index)), "slot", MenuSlots.write(now)));
            }
         }
         done = this.change(open, menu, Map.of(PieceScreens.ITEMS, items));
      } else if (held != null && !there.isEmpty() && !menu.slots(there.get(0)).fills()) {
         List<Object> items = new ArrayList<>(menu.items());
         items.set(there.get(0), PieceScreens.put(PieceScreens.copy(menu.item(there.get(0))), "item", held));
         done = this.change(open, menu, Map.of(PieceScreens.ITEMS, items));
      } else if (held != null) {
         done = this.add(open, menu, slot, held);
      }
      if (done) {
         this.show(open);
      }
   }

   private boolean add(Open open, Menu menu, int slot, String name) {
      List<Object> items = new ArrayList<>(menu.items());
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("slot", slot + 1);
      item.put("item", name);
      items.add(item);
      return this.change(open, menu, Map.of(PieceScreens.ITEMS, items));
   }

   private void use(Open open, Menu menu, Tool tool) {
      ChatSheet sheet = menu.sheet();
      int rows = menu.rows();
      switch (tool) {
         case DONE -> {
            this.leave(open, open.at);
            return;
         }
         case UNDO -> {
            open.free();
            this.owner.screens.quietly(open.source, () -> this.owner.screens.step(open.source, open.at.kind(), true));
         }
         case TITLE -> {
            if (!this.asks(open)) {
               this.leave(open, open.at); // it is written there
               return;
            }
            String title = menu.row().fields().getOrDefault("title", "");
            this.ask(open, new ChatWindows.Form(sheet.tr("chat.chest.title"), List.of(sheet.tr("chat.chest.titleHover")), List.of(ChatWindows.field(ChatWindows.TEXT, sheet.tr("chat.window.lineLabel"), title, false)), ChatWindows.TEXT, values -> {
               String text = values.getOrDefault(ChatWindows.TEXT, "");
               return text.isBlank() ? sheet.tr("chat.window.needed") : this.written(open, text.equals(title) ? null : Map.of("title", text));
            }));
            return;
         }
         case MORE_ROWS -> {
            if (rows < MenuLook.MAX_ROWS && !this.change(open, menu, Map.of("rows", String.valueOf(rows + 1)))) {
               return;
            }
         }
         case LESS_ROWS -> {
            open.free();
            if (rows > 1 && !this.change(open, menu, Map.of("rows", String.valueOf(rows - 1), PieceScreens.ITEMS, this.above(menu, rows - 1)))) {
               return;
            }
         }
         case EDGE -> {
            int edge = edge(menu);
            List<Object> items = new ArrayList<>(menu.items());
            if (edge >= 0) {
               items.remove(edge);
            } else {
               Map<String, Object> item = new LinkedHashMap<>();
               item.put("slot", MenuSlots.BORDER);
               item.put("item", ChestEditor.EDGE);
               item.put("name", " ");
               items.add(item);
            }
            if (!this.change(open, menu, Map.of(PieceScreens.ITEMS, items))) {
               return;
            }
         }
         case ITEMS -> {
            open.free();
            open.choose(-1, -1);
         }
         case LOOK -> {
            this.look(open, menu.row());
            return;
         }
         case AWAY -> {
            int from = open.from;
            open.free();
            if (from >= 0 && !this.change(open, menu, Map.of(PieceScreens.ITEMS, this.without(menu, from)))) {
               return;
            }
         }
      }
      this.show(open);
   }

   /** Without what lies in the rows that go. */
   private List<Object> above(Menu menu, int rows) {
      List<Object> items = new ArrayList<>();
      for (int index = 0; index < menu.items().size(); index++) {
         MenuSlots slots = menu.slots(index);
         TreeSet<Integer> left = new TreeSet<>(slots.slots());
         left.removeIf(slot -> slot >= rows * MenuLook.WIDTH);
         if (slots.fills() || slots.wrong() != null || left.size() == slots.slots().size()) {
            items.add(menu.items().get(index));
         } else if (!left.isEmpty()) {
            items.add(PieceScreens.put(PieceScreens.copy(menu.item(index)), "slot", MenuSlots.write(left)));
         }
      }
      return items;
   }

   /** Without what is seen in a slot; what lies in several is only gone from this one. */
   private List<Object> without(Menu menu, int slot) {
      List<Object> items = new ArrayList<>(menu.items());
      int index = menu.in(slot).isEmpty() ? -1 : menu.in(slot).get(0);
      if (index >= 0) {
         TreeSet<Integer> left = new TreeSet<>(menu.slots(index).slots());
         left.remove(slot);
         if (left.isEmpty() || menu.slots(index).fills()) {
            items.remove(index);
         } else {
            items.set(index, PieceScreens.put(PieceScreens.copy(menu.item(index)), "slot", MenuSlots.write(left)));
         }
      }
      return items;
   }

   // ---- into the draft ---------------------------------------------------------------------------------------

   private EditorCommand.OperationSupplier editing(Open open, Map<String, Object> fields) {
      ChatScreens.Screen at = open.at;
      return () -> this.owner.browser.editAction(this.owner.actor(open.source), at.kind(), at.name(), at.part(), at.slot(), at.index(), null, fields);
   }

   /** @return false when it is refused: then the page in the chat says why, and the chest is gone */
   private boolean change(Open open, Menu menu, Map<String, Object> fields) {
      if (this.owner.screens.quietly(open.source, () -> this.owner.screens.edited(open.source, this.editing(open, fields))) == null) {
         return true;
      }
      this.close(open);
      open.free();
      this.owner.screens.edited(open.source, this.editing(open, fields));
      return false;
   }

   /** What was written in a window goes in, and the chest comes back. @return why not, for the window */
   private String written(Open open, Map<String, Object> fields) {
      String refusal = fields == null ? null : this.owner.screens.quietly(open.source, () -> this.owner.screens.edited(open.source, this.editing(open, fields)));
      if (refusal == null) {
         this.work(open, () -> this.show(open));
      }
      return refusal;
   }

   // ---- one item ----------------------------------------------------------------------------------------------

   private ChatScreens.Screen page(Open open, int index) {
      return open.at.page("piece").in(open.at.slot(), open.at.index()).with(PieceScreens.ITEMS + "." + (index + 1));
   }

   /** All of an item in one window; where the game has none, its page in the chat. */
   private void sheet(Open open, Menu menu, int index) {
      ChatSheet sheet = menu.sheet();
      if (!this.asks(open)) {
         this.leave(open, this.page(open, index));
         return;
      }

      Map<?, ?> item = menu.item(index);
      String slots = written(item.get("slot"), ", "), amount = written(item.get("amount"), "").trim();
      List<DialogLook.Input> inputs = new ArrayList<>();
      inputs.add(ChatWindows.field("name", PieceScreens.label(sheet, "name"), written(item.get("name"), " "), false));
      inputs.add(ChatWindows.field("lines", PieceScreens.label(sheet, "lines"), written(item.get("lines"), "\n"), true));
      inputs.add(ChatWindows.field("slot", PieceScreens.label(sheet, "slot"), slots, false));
      inputs.add(amount.isEmpty() || amount.matches("[1-9]|[1-5]\\d|6[0-4]")
         ? new DialogLook.Range("amount", ChatWindows.words(PieceScreens.label(sheet, "amount"), ChatPage.VALUE), 1, MOST, 1, amount.isEmpty() ? 1 : Integer.parseInt(amount))
         : ChatWindows.field("amount", PieceScreens.label(sheet, "amount"), amount, false));
      inputs.add(new DialogLook.Switch("glint", ChatWindows.words(PieceScreens.label(sheet, "glint"), ChatPage.VALUE), Boolean.parseBoolean(written(item.get("glint"), ""))));

      int count = item.get("actions") instanceof List<?> list ? list.size() : 0;
      List<ChatWindows.Extra> more = new ArrayList<>();
      more.add(new ChatWindows.Extra(sheet.tr("chat.page.piece.clicked") + " · " + count, sheet.tr("chat.page.openList"), values -> this.then(open, index, values, () -> {
         this.leave(open, open.at.page("acts").in(ChatSheet.inside(open.at.slot(), open.at.index(), PieceScreens.ITEMS + "." + (index + 1) + ".actions"), -1));
      })));
      more.add(new ChatWindows.Extra(sheet.tr("chat.chest.another"), sheet.tr("chat.chest.anotherHover"), values -> this.then(open, index, values, () -> {
         open.choose(-1, index);
         this.show(open);
      })));
      List<Integer> here = menu.slots(index).slots().isEmpty() ? List.of() : menu.in(menu.slots(index).slots().iterator().next());
      if (here.size() > 1 && here.contains(index)) {
         int next = here.get((here.indexOf(index) + 1) % here.size());
         more.add(new ChatWindows.Extra(sheet.tr("chat.chest.nextHere"), sheet.tr("chat.chest.nextHereHover"), values -> this.then(open, index, values, () -> this.sheet(open, this.read(open), next))));
      }
      more.add(new ChatWindows.Extra(sheet.tr("chat.page.more"), sheet.tr("chat.chest.settingsHover"), values -> this.then(open, index, values, () -> this.leave(open, this.page(open, index)))));
      more.add(new ChatWindows.Extra(sheet.tr("chat.chest.remove"), sheet.tr("chat.page.deletePartAbout"), values -> {
         List<Object> items = new ArrayList<>(this.read(open).items());
         items.remove(index);
         return this.written(open, Map.of(PieceScreens.ITEMS, items));
      }));
      String when = item.get("if") == null ? "" : sheet.words.conditions(item.get("if"));
      this.ask(open, new ChatWindows.Form(sheet.tr("chat.chest.itemAt", "slot", slots), when.isEmpty() ? List.of() : List.of(sheet.tr("chat.chest.onlyIf", "conditions", when)), inputs, null, more, values -> this.then(open, index, values, () -> this.show(open)), null));
   }

   /** Writes what is in the window, and goes on from there. @return why it is refused */
   private String then(Open open, int index, Map<String, String> values, Runnable next) {
      Menu menu = this.read(open);
      if (index >= menu.items().size()) {
         return menu.sheet().tr("chat.window.gone");
      }
      Map<String, Object> before = PieceScreens.copy(menu.item(index)), now = before;
      for (Map.Entry<String, String> one : values.entrySet()) {
         String key = one.getKey(), text = one.getValue(), old = written(before.get(key), key.equals("lines") ? "\n" : key.equals("slot") ? ", " : " ");
         if (text.equals(old) || key.equals("amount") && text.equals("1") && old.isEmpty() || key.equals("glint") && text.equals("false") && !Boolean.parseBoolean(old)) {
            continue;
         }
         if (key.equals("slot")) {
            MenuSlots slots = MenuSlots.read(text, menu.rows());
            if (slots.wrong() != null || text.isBlank()) {
               return Messages.render(open.source, Text.of("diag.actionParser.itemSlot", "raw", text));
            }
         }
         // a name of one space says that there shall be none, an empty one that the game's own stands there
         boolean away = text.isEmpty() || key.equals("amount") && text.equals("1") || key.equals("glint") && text.equals("false") || text.isBlank() && !key.equals("name");
         now = PieceScreens.with(PieceScreens.ITEMS, now, key, away ? null : text);
      }

      if (!now.equals(before)) {
         List<Object> items = new ArrayList<>(menu.items());
         items.set(index, now);
         String refusal = this.owner.screens.quietly(open.source, () -> this.owner.screens.edited(open.source, this.editing(open, Map.of(PieceScreens.ITEMS, items))));
         if (refusal != null) {
            return refusal;
         }
      }
      this.work(open, next);
      return null;
   }

   // ---- as the players see it -----------------------------------------------------------------------------------

   private void look(Open open, EditorBrowser.ActionRow row) {
      Map<String, Object> fields = new LinkedHashMap<>(row.fields());
      fields.remove("type");
      fields.putAll(row.pieces());
      fields.putAll(row.conditions());
      ShowPlan plan;
      try {
         plan = this.owner.browser.showing(this.owner.actor(open.source), List.of(new ActionLists.Entry(row.type(), fields, -1)));
      } catch (ShowPlan.NotShown why) {
         this.close(open);
         this.owner.screens.refused(open.source, Messages.render(open.source, why.text()));
         return;
      }
      open.free();
      open.ears = null;
      if (plan.steps().isEmpty() || !(plan.steps().get(0).action() instanceof MenuAction menu)
         || !this.glass().look(open.source, menu, plan.valuesFor(open.source instanceof Player player ? player.getUsername() : ""), () -> this.work(open, () -> {
            if (open.ears == null && (!(open.source instanceof Player player) || player.isActive())) {
               this.show(open);
            }
         }))) {
         this.show(open);
      }
   }
}
