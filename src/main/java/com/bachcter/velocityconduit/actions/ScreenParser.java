package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.actions.ActionParser.ActionLocation;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.game.BookLook;
import com.bachcter.velocityconduit.game.GameTable;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.i18n.Hint;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** M43f: the actions that put something of our own on the player's screen: their fields, and how they are read. */
final class ScreenParser {
   static final String ITEMS = "items";
   static final String PARTS = "parts";
   static final String ON_CLOSE = "on_close";
   /** Written for a place that stays empty, also where {@code rest} would fill it. */
   private static final String NOTHING = "air";
   private static final Set<ActionTypeRegistry.Scope> EVERYWHERE = EnumSet.allOf(ActionTypeRegistry.Scope.class);
   /** What an item opens runs for one player who clicks, so there has to be one. */
   private static final Set<ActionTypeRegistry.Scope> WITH_PLAYER = EnumSet.of(ActionTypeRegistry.Scope.COMMAND, ActionTypeRegistry.Scope.TRIGGER);
   private static final Set<String> ITEM_KEYS = Set.of("slot", "item", "amount", "name", "lines", "glint", "head", "model", ActionTypeRegistry.IF, "click", "close", FlowParser.ACTIONS);
   private static final List<String> PART_KINDS = List.of("text", "field", "switch", "range", "choice", "button");
   private static final Map<String, Set<String>> PART_KEYS = Map.of(
      "text", Set.of(), "button", Set.of("tip", FlowParser.ACTIONS), "field", Set.of("label", "start", "long", "lines"), "switch", Set.of("label", "on"),
      "range", Set.of("label", "from", "to", "step", "start"), "choice", Set.of("label", "options", "start"));
   private static final Pattern SPAN = Pattern.compile("(\\d{1,3})\\s*(?:-|\\.\\.)\\s*(\\d{1,3})");
   private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,64}");
   private static final long ONE_SECOND = 1_000L;
   /** One tick of the game. */
   private static final long LEAST_REFRESH = 50L;
   /** The game's own answer to a dialog may hold no more. */
   private static final int LONGEST_FIELD = 10_000;
   private static final int MOST_LINES = 55;
   private static final int SIDEBAR_LINES = 15;

   private ScreenParser() {
   }

   static void register(ActionTypeRegistry.Builder builder) {
      FieldOffer busy = FieldOffer.of("replace", "This one is shown", "skip", "The server's stays");
      builder.add(new ActionTypeRegistry.Type("menu", WITH_PLAYER,
         List.of(
            ActionTypeRegistry.Field.required("title", "the text at the top").playerText(),
            ActionTypeRegistry.Field.optional("rows", "how many rows of nine slots, 1 to 6 (default 3)").of(FieldKind.NUMBER),
            ActionTypeRegistry.Field.required(ITEMS, "each with slot, item, name, lines and actions; also amount, glint, head, if, click and close").of(FieldKind.PIECES),
            ActionTypeRegistry.Field.optional("refresh", "how often the values in it are read again, e.g. 5s, or never (default 1s)"),
            ActionTypeRegistry.Field.optional("if-busy", "when the server has a menu open there: replace (default) or skip").offering(busy),
            ActionTypeRegistry.Field.optional(ActionTypeRegistry.WAIT, "the next action waits until the menu is closed (true or false; default false)").of(FieldKind.BOOLEAN),
            ActionTypeRegistry.Field.optional(ON_CLOSE, "actions that run when the player closes it without a click").of(FieldKind.ACTIONS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> menu(fields, parameters, proxyWide, at, problems)).withPreview("menu", false)
         .shown("Menu", "Opens a chest with items to click. Each item can have actions, and conditions that say who sees it.")
         .withExample("- type: menu\n  title: \"<gold>Where to?\"\n  rows: 3\n  items:\n    - slot: 12\n      item: diamond_sword\n      name: \"<aqua>Survival\"\n      lines: \"<gray>%proxy_server_online:survival% online\"\n      actions:\n        - type: connect\n          server: survival"));
      builder.add(new ActionTypeRegistry.Type("close_menu", EVERYWHERE, List.of(),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> new CloseMenuAction()).withPreview("menu", false)
         .shown("Close the menu", "Closes the menu, dialog or book the player has open, also one of the server.")
         .withExample("- type: close_menu").addressed());
      builder.add(new ActionTypeRegistry.Type("dialog", WITH_PLAYER,
         List.of(
            ActionTypeRegistry.Field.required("title", "the text at the top").playerText(),
            ActionTypeRegistry.Field.required(PARTS, "each one of text, field, switch, range, choice or button; a button has actions, which know what is in the fields").of(FieldKind.PIECES),
            ActionTypeRegistry.Field.optional("esc", "whether the Esc key closes it (true or false; default true)").of(FieldKind.BOOLEAN)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> dialog(fields, parameters, proxyWide, at, problems)).withPreview("menu", false)
         .shown("Dialog", "Opens a window with texts, fields to fill in and buttons (Minecraft 1.21.6 and newer; older games get the texts and buttons in chat).")
         .withExample("- type: dialog\n  title: \"<gold>Report a problem\"\n  parts:\n    - text: \"What happened on %server_name%?\"\n    - field: what\n      label: \"What is it?\"\n    - button: \"<green>Send\"\n      actions:\n        - type: message\n          message: \"<green>Thank you! We read: <white>%what%\""));
      builder.add(new ActionTypeRegistry.Type("sidebar", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("title", "the text above the lines").playerText(),
            ActionTypeRegistry.Field.required("lines", "the lines, at most 15 (placeholders allowed: they stay up to date)").of(FieldKind.MULTILINE_TEXT).playerText(),
            ActionTypeRegistry.Field.optional("refresh", "how often the values in it are read again, e.g. 5s, or never (default 1s)"),
            ActionTypeRegistry.Field.optional("duration", "how long it stays, e.g. 30s (default: until clear_sidebar or the player leaves)").inSummary(),
            ActionTypeRegistry.Field.optional("if-busy", "when the server shows a sidebar there: replace (default) or skip").offering(busy)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> sidebar(fields, parameters, at, problems)).withPreview("sidebar", false)
         .shown("Sidebar", "Shows lines at the right side of the player's screen. They stay when the player changes servers.")
         .withExample("- type: sidebar\n  title: \"<gold><bold>MY NETWORK\"\n  lines:\n    - \"\"\n    - \"<gray>You are on: <green>%server_name%\"\n    - \"<gray>Online: <aqua>%proxy_total_players%\"\n    - \"\"\n    - \"<gold>play.example.com\"").addressed());
      builder.add(new ActionTypeRegistry.Type("clear_sidebar", EVERYWHERE, List.of(),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> new ClearSidebarAction()).withPreview("sidebar", false)
         .shown("Take the sidebar away", "Removes the sidebar of VelocityConduit. The one of the server comes back.")
         .withExample("- type: clear_sidebar").addressed());
      builder.add(new ActionTypeRegistry.Type("book", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.required("text", "what stands in it; a line with only --- begins a new page").of(FieldKind.MULTILINE_TEXT).playerText()),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> book(fields, parameters, at, problems)).withPreview("book", false)
         .shown("Book", "Opens a book on the player's screen. Nobody gets it: it is only shown.")
         .withExample("- type: book\n  text:\n    - \"<dark_blue><bold>Rules\"\n    - \"\"\n    - \"1. Be kind.\"\n    - \"---\"\n    - \"2. No cheating.\"").addressed());
   }

   // ---- menus

   private static Action menu(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      String title = ActionParser.requiredText(fields, "title", false, at, problems);
      int rows = whole(fields, "rows", 3, 1, MenuLook.MAX_ROWS, at, problems);
      long refresh = refresh(fields, at, problems);
      boolean givesWay = givesWay(fields, at, problems);
      Boolean waits = ActionParser.bool(fields, ActionTypeRegistry.WAIT, at, problems);
      CommandValidator.warnUnknownPlaceholders(title, parameters, "title", at.where(), problems);
      List<MenuAction.Item> items = new ArrayList<>();
      int number = 0;
      for (Map<String, Object> one : pieces(fields, ITEMS, at, problems)) {
         MenuAction.Item item = item(one, ++number, rows, parameters, proxyWide, at, problems);
         if (item != null) {
            items.add(item);
         }
      }
      ActionSequence onClose = list(fields.get(ON_CLOSE), ON_CLOSE, ON_CLOSE, parameters, at, problems);
      return problems.errors() > errors ? null : new MenuAction(title, rows, items, refresh, givesWay, Boolean.TRUE.equals(waits), onClose, parameters);
   }

   private static MenuAction.Item item(Map<String, Object> one, int number, int rows, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      ActionLocation place = piece(at, ITEMS, "item", number);
      int errors = problems.errors();
      ActionParser.warnUnknown(one, ITEM_KEYS, Set.of("slot", "item"), place, problems);
      Set<Integer> slots = new LinkedHashSet<>();
      boolean fills = slots(one.get("slot"), rows, slots, place, problems);
      List<String> names = names(one, place, problems);
      String amount = ActionParser.optionalText(one, "amount", place, problems);
      if (amount != null && amount.indexOf('%') < 0 && !amount.trim().matches("0*[1-9]\\d?")) {
         invalid("amount", Text.of("diag.actionParser.itemAmount", "raw", amount), place, problems);
      }

      String name = text(one, "name", place, problems), lines = text(one, "lines", place, problems), head = ActionParser.optionalText(one, "head", place, problems);
      for (String key : List.of("name", "lines", "amount", "head")) {
         CommandValidator.warnUnknownPlaceholders(joined(one.get(key)), parameters, key, place.where(), problems);
      }

      Boolean glint = ActionParser.bool(one, "glint", place, problems);
      int model = (int)ActionParser.decimal(one, "model", 0, 0, Integer.MAX_VALUE, place, problems);
      ActionCheck check = ActionParser.check(one, ActionTypeRegistry.IF, proxyWide, place, problems);
      MenuLook.Click click = click(one, place, problems);
      Boolean close = one.get("close") == null ? Boolean.TRUE : ActionParser.bool(one, "close", place, problems);
      ActionSequence actions = list(one.get(FlowParser.ACTIONS), ITEMS + "." + number + "." + FlowParser.ACTIONS, "item " + number, FlowParser.with(parameters, MenuAction.VALUES), at, problems);
      return problems.errors() > errors ? null : new MenuAction.Item(
         List.copyOf(slots), fills, names, amount == null ? "1" : amount, name, lines == null ? List.of() : List.of(lines.split("\n", -1)), glint, head, model, one.get(ActionTypeRegistry.IF) == null ? null : check, click,
         close, actions);
   }

   private static MenuLook.Click click(Map<String, Object> one, ActionLocation place, Problems problems) {
      String text = ActionParser.optionalText(one, "click", place, problems);
      if (text == null || text.equalsIgnoreCase("any")) {
         return null;
      }

      for (MenuLook.Click how : List.of(MenuLook.Click.LEFT, MenuLook.Click.RIGHT, MenuLook.Click.SHIFT)) {
         if (how.name().equalsIgnoreCase(text)) {
            return how;
         }
      }
      invalid("click", Text.of("diag.actionParser.invalidValidValues", "key", "click", "raw", text, "valid", "any, left, right, shift"), place, problems);
      return null;
   }

   /** Reads {@code 12}, {@code 10-17}, {@code "1, 3, 5"}, a list of those, {@code border} or {@code rest}. @return whether it only fills what is free */
   private static boolean slots(Object raw, int rows, Set<Integer> slots, ActionLocation place, Problems problems) {
      if (raw == null) {
         problems.error(place.where(), Text.of("diag.actionParser.missingRequiredField", "key", "slot"), place.diagnostic(Diagnostic.Codes.FIELD_MISSING, "slot"));
         return false;
      }

      int most = rows * MenuLook.WIDTH;
      boolean fills = false;
      Set<Integer> outside = new LinkedHashSet<>();
      for (Object one : raw instanceof List<?> list ? list : List.of((Object[])String.valueOf(raw).split(","))) {
         String text = String.valueOf(one).trim().toLowerCase(Locale.ROOT);
         Matcher span = SPAN.matcher(text);
         int from, to;
         if (text.equals("border") || text.equals("rest")) {
            fills = true;
            for (int slot = 0; slot < most; slot++) {
               int column = slot % MenuLook.WIDTH, row = slot / MenuLook.WIDTH;
               if (text.equals("rest") || row == 0 || row == rows - 1 || column == 0 || column == MenuLook.WIDTH - 1) {
                  slots.add(slot);
               }
            }
            continue;
         } else if (span.matches()) {
            from = Integer.parseInt(span.group(1));
            to = Integer.parseInt(span.group(2));
         } else if (text.matches("\\d{1,3}")) {
            from = to = Integer.parseInt(text);
         } else {
            from = 0;
            to = 0;
         }

         if (from < 1 || to < from) {
            invalid("slot", Text.of("diag.actionParser.itemSlot", "raw", text), place, problems);
            return false;
         }
         for (int slot = from; slot <= to; slot++) {
            if (slot <= most) {
               slots.add(slot - 1);
            } else {
               outside.add(slot);
            }
         }
      }

      if (!outside.isEmpty()) {
         problems.warn(place.where(), Text.of("diag.actionParser.itemOutside", "slot", outside.iterator().next(), "rows", rows, "max", most), place.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "slot"));
      }
      return fills;
   }

   private static List<String> names(Map<String, Object> one, ActionLocation place, Problems problems) {
      Object raw = one.get("item");
      List<String> names = new ArrayList<>();
      for (Object given : raw instanceof List<?> list ? list : raw == null ? List.of() : List.of((Object[])String.valueOf(raw).split(","))) {
         String name = GameTable.plainName(String.valueOf(given));
         if (!name.isEmpty()) {
            names.add(name);
            if (!name.equals(NOTHING) && !GameTable.everyItem().contains(name)) {
               problems.warn(place.where(), Text.of("diag.actionParser.itemUnknown", "item", name, "hint", Hint.of(name, GameTable.everyItem(), "diag.hint.label.items")),
                  place.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "item"));
            }
         }
      }
      if (names.isEmpty()) {
         problems.error(place.where(), Text.of("diag.actionParser.missingRequiredField", "key", "item"), place.diagnostic(Diagnostic.Codes.FIELD_MISSING, "item"));
      }
      return names;
   }

   // ---- dialogs

   private static Action dialog(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      String title = ActionParser.requiredText(fields, "title", false, at, problems);
      CommandValidator.warnUnknownPlaceholders(title, parameters, "title", at.where(), problems);
      Boolean esc = fields.get("esc") == null ? Boolean.TRUE : ActionParser.bool(fields, "esc", at, problems);
      List<Map<String, Object>> given = pieces(fields, PARTS, at, problems);
      List<CommandParameter> values = new ArrayList<>();
      Set<String> names = new HashSet<>();
      for (int number = 1; number <= given.size(); number++) {
         Map<String, Object> one = given.get(number - 1);
         String kind = kind(one);
         if (kind != null && !kind.equals("text") && !kind.equals("button")) {
            String name = ActionParser.scalar(one.get(kind));
            ActionLocation place = piece(at, PARTS, "part", number);
            if (name == null || !NAME.matcher(name).matches()) {
               invalid(kind, Text.of("diag.actionParser.partName", "raw", one.get(kind)), place, problems);
            } else if (ExecutionContext.isProxyValue(name)) {
               invalid(kind, Text.of("diag.actionParser.partNameTaken", "name", name), place, problems);
            } else if (!names.add(name.toLowerCase(Locale.ROOT))) {
               invalid(kind, Text.of("diag.actionParser.partNameTwice", "name", name), place, problems);
            } else {
               // what a player writes may be any text; the others can only be what they offer
               values.add(new CommandParameter(name, kind.equals("field") ? "greedy_string" : "word"));
            }
         }
      }

      List<DialogAction.Piece> pieces = new ArrayList<>();
      List<CommandParameter> inside = FlowParser.with(parameters, values);
      for (int number = 1; number <= given.size(); number++) {
         DialogAction.Piece piece = part(given.get(number - 1), number, parameters, inside, at, problems);
         if (piece != null) {
            pieces.add(piece);
         }
      }

      if (problems.errors() == errors && !values.isEmpty() && pieces.stream().noneMatch(DialogAction.Piece::isButton)) {
         problems.warn(at.where(), Text.of("diag.actionParser.dialogNoButton"), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, PARTS));
      }
      return problems.errors() > errors ? null : new DialogAction(title, pieces, esc, parameters);
   }

   private static String kind(Map<String, Object> one) {
      return PART_KINDS.stream().filter(one::containsKey).findFirst().orElse(null);
   }

   private static DialogAction.Piece part(Map<String, Object> one, int number, List<CommandParameter> parameters, List<CommandParameter> inside, ActionLocation at, Problems problems) {
      ActionLocation place = piece(at, PARTS, "part", number);
      int errors = problems.errors();
      String kind = kind(one);
      if (kind == null) {
         String near = one.keySet().stream().findFirst().orElse("");
         problems.error(place.where(), Text.of("diag.actionParser.partKind", "hint", Hint.of(near, PART_KINDS, "diag.hint.label.values")), place.diagnostic(Diagnostic.Codes.FIELD_MISSING, null));
         return null;
      }

      Set<String> allowed = new HashSet<>(PART_KEYS.get(kind));
      allowed.add(kind);
      ActionParser.warnUnknown(one, allowed, Set.of(), place, problems);
      String words = kind.equals("text") || kind.equals("button") ? kind : "label", tip = text(one, "tip", place, problems);
      String label = text(one, words, place, problems);
      if (label == null) {
         label = words.equals("label") ? ActionParser.scalar(one.get(kind)) : "";
      }
      for (String key : List.of(words, "tip", "start")) {
         CommandValidator.warnUnknownPlaceholders(joined(one.get(key)), parameters, key, place.where(), problems);
      }

      String name = words.equals("label") ? ActionParser.scalar(one.get(kind)) : null, start = one.get("start") == null ? null : joined(one.get("start"));
      Map<String, String> options = null;
      List<Double> numbers = null;
      ActionSequence actions = null;
      switch (kind) {
         case "button" -> actions = list(one.get(FlowParser.ACTIONS), PARTS + "." + number + "." + FlowParser.ACTIONS, "part " + number, inside, at, problems);
         case "field" -> numbers = List.of((double)whole(one, "long", 256, 1, LONGEST_FIELD, place, problems), (double)whole(one, "lines", 1, 1, MOST_LINES, place, problems));
         case "switch" -> start = String.valueOf(Boolean.TRUE.equals(ActionParser.bool(one, "on", place, problems)));
         case "range" -> {
            double low = ActionParser.decimal(one, "from", 0, -1e9, 1e9, place, problems), high = ActionParser.decimal(one, "to", 10, -1e9, 1e9, place, problems);
            double step = ActionParser.decimal(one, "step", 1, 1e-6, 1e9, place, problems), begin = ActionParser.decimal(one, "start", low, -1e9, 1e9, place, problems);
            if (high <= low || begin < low || begin > high) {
               invalid(high <= low ? "to" : "start", Text.of("diag.actionParser.partRange", "from", plain(low), "to", plain(high)), place, problems);
            }
            numbers = List.of(low, high, step);
            start = String.valueOf(begin);
         }
         case "choice" -> {
            options = options(one.get("options"), place, problems);
            if (options.isEmpty()) {
               problems.error(place.where(), Text.of("diag.actionParser.partOptions"), place.diagnostic(Diagnostic.Codes.FIELD_MISSING, "options"));
            } else if (start == null || !options.containsKey(start)) {
               if (start != null) {
                  problems.warn(place.where(), Text.of("diag.actionParser.partStart", "raw", start, "valid", String.join(", ", options.keySet())), place.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "start"));
               }
               start = options.keySet().iterator().next();
            }
         }
         default -> {
            // a text is only that
         }
      }
      return problems.errors() > errors ? null : new DialogAction.Piece(kind, name, label, tip, start, options, numbers, actions);
   }

   /** Each line one thing to choose: its value is what one reads there; or a map with the values in front. */
   private static Map<String, String> options(Object raw, ActionLocation place, Problems problems) {
      Map<String, String> options = new LinkedHashMap<>();
      Map<String, Object> named = raw instanceof List<?> ? null : ActionParser.asFields(raw);
      if (named != null) {
         named.forEach((id, shown) -> options.put(id, String.valueOf(shown)));
      } else {
         for (Object one : raw instanceof List<?> list ? list : raw == null ? List.of() : List.of((Object[])String.valueOf(raw).split("\n"))) {
            String shown = String.valueOf(one).trim();
            if (!shown.isEmpty() && format(shown, "options", place, problems)) {
               options.putIfAbsent(PlainTextComponentSerializer.plainText().serialize(Usefuls.serializeColours(shown)), shown);
            }
         }
      }
      return options;
   }

   // ---- sidebars and books

   private static Action sidebar(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      String title = ActionParser.requiredText(fields, "title", false, at, problems), text = text(fields, "lines", at, problems);
      if (text == null) {
         problems.error(at.where(), Text.of("diag.actionParser.missingRequiredField", "key", "lines"), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "lines"));
         return null;
      }

      List<String> lines = List.of(text.split("\n", -1));
      if (lines.size() > SIDEBAR_LINES) {
         problems.warn(at.where(), Text.of("diag.actionParser.sidebarLines", "count", lines.size(), "max", SIDEBAR_LINES), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "lines"));
         lines = lines.subList(0, SIDEBAR_LINES);
      }
      CommandValidator.warnUnknownPlaceholders(title, parameters, "title", at.where(), problems);
      CommandValidator.warnUnknownPlaceholders(text, parameters, "lines", at.where(), problems);
      long refresh = refresh(fields, at, problems);
      Duration duration = fields.get("duration") == null ? Duration.ZERO : ActionParser.duration(fields.get("duration"), "duration", at, problems);
      boolean givesWay = givesWay(fields, at, problems);
      problems.readsGame(true); // a server can have one of its own there: it has to be known, for it comes back when this one goes
      return problems.errors() > errors ? null : new SidebarAction(title, lines, refresh, duration.toMillis(), givesWay, at.kind() + " " + at.inside().label() + " " + at.path(), parameters);
   }

   private static Action book(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String text = ActionParser.requiredText(fields, "text", true, at, problems);
      if (text == null) {
         return null;
      }

      problems.readsGame(false);
      CommandValidator.warnUnknownPlaceholders(text, parameters, "text", at.where(), problems);
      List<String> pages = new ArrayList<>(List.of(text.split("(?m)^[ \\t]*---[ \\t]*$\\n?", -1)));
      pages.replaceAll(page -> page.endsWith("\n") ? page.substring(0, page.length() - 1) : page);
      if (pages.size() > BookLook.MAX_PAGES) {
         problems.warn(at.where(), Text.of("diag.actionParser.bookPages", "count", pages.size(), "max", BookLook.MAX_PAGES), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "text"));
      }
      return new BookAction(pages, parameters);
   }

   // ---- what they share

   private static ActionLocation piece(ActionLocation at, String key, String prose, int number) {
      return new ActionLocation(at.where() + " > " + prose + " " + number, number, at.kind(), at.path(key), at.inside());
   }

   /** The entries of a field as maps; none after reporting what is wrong. */
   private static List<Map<String, Object>> pieces(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      List<Map<String, Object>> all = new ArrayList<>();
      if (!(raw instanceof List<?> list) || list.isEmpty()) {
         if (!(raw instanceof List<?>)) {
            problems.error(at.where(), Text.of("diag.actionParser.pieces", "key", key), at.diagnostic(raw == null ? Diagnostic.Codes.FIELD_MISSING : Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         }
         return all;
      }

      for (Object one : list) {
         Map<String, Object> piece = ActionParser.asFields(one);
         if (piece == null) {
            problems.error(at.where(), Text.of("diag.actionParser.pieces", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key + "." + (all.size() + 1)));
            return all;
         }
         all.add(piece);
      }
      if (all.size() > ActionParser.MAX_BRANCHES) {
         problems.error(at.where(), Text.of("diag.actionParser.tooManyPieces", "key", key, "count", all.size(), "max", ActionParser.MAX_BRANCHES), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         return List.of();
      }
      return all;
   }

   /** A list of actions that runs when something is pressed; null when there is nothing in it. */
   private static ActionSequence list(Object raw, String key, String prose, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      ActionSequence list = ActionParser.inner(raw, key, prose, false, parameters, Boolean.FALSE, false, at, problems);
      return list == null || list.steps().isEmpty() ? null : list;
   }

   /** One line of text or several, empty ones too, with its format looked at; null when it is not there. A blank one is kept: it stands for nothing. */
   private static String text(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return null;
      }

      if (raw instanceof Map || raw instanceof dev.dejvokep.boostedyaml.block.implementation.Section) {
         problems.error(at.where(), Text.of("diag.actionParser.fieldText", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_NOT_TEXT, key));
         return null;
      }

      String text = joined(raw);
      return format(text, key, at, problems) ? text : null;
   }

   private static String joined(Object raw) {
      return raw == null ? "" : raw instanceof List<?> list ? list.stream().map(one -> one == null ? "" : String.valueOf(one)).collect(Collectors.joining("\n")) : String.valueOf(raw);
   }

   private static boolean format(String text, String key, ActionLocation at, Problems problems) {
      MessageFormatParser.Detection detection = MessageFormatParser.detect(text);
      if (!detection.valid()) {
         invalid(key, detection.text(), at, problems);
      }
      return detection.valid();
   }

   private static int whole(Map<String, Object> fields, String key, int fallback, int min, int max, ActionLocation at, Problems problems) {
      double value = ActionParser.decimal(fields, key, fallback, min, max, at, problems);
      if (value != Math.rint(value)) {
         invalid(key, Text.of("diag.actionParser.wholeNumber", "key", key, "min", min, "max", max, "raw", fields.get(key)), at, problems);
      }
      return (int)value;
   }

   /** Milliseconds; 0 for never. */
   private static long refresh(Map<String, Object> fields, ActionLocation at, Problems problems) {
      Object raw = fields.get("refresh");
      if (raw == null) {
         return ONE_SECOND;
      }

      if ("never".equalsIgnoreCase(ActionParser.scalar(raw))) {
         return 0L;
      }

      Duration given = ActionParser.duration(raw, "refresh", at, problems);
      if (given != null && given.toMillis() < LEAST_REFRESH) {
         invalid("refresh", Text.of("diag.actionParser.refreshShort", "min", DurationParser.write(LEAST_REFRESH)), at, problems);
      }
      return given == null ? 0L : given.toMillis();
   }

   private static boolean givesWay(Map<String, Object> fields, ActionLocation at, Problems problems) {
      String text = ActionParser.optionalText(fields, "if-busy", at, problems);
      if (text != null && !text.equalsIgnoreCase("replace") && !text.equalsIgnoreCase("skip")) {
         invalid("if-busy", Text.of("diag.actionParser.invalidValidValues", "key", "if-busy", "raw", text, "valid", "replace, skip"), at, problems);
      }
      boolean gives = "skip".equalsIgnoreCase(text);
      problems.readsGame(gives); // what the server shows is only known of those it was read along for
      return gives;
   }

   private static String plain(double number) {
      return new java.math.BigDecimal(String.valueOf(number)).stripTrailingZeros().toPlainString();
   }

   private static void invalid(String key, Text text, ActionLocation at, Problems problems) {
      problems.error(at.where(), text, at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
   }
}
