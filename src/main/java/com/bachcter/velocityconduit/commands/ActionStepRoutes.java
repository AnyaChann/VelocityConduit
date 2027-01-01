package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.ActionFields;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.OperationRegistry;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

/**
 * The M8c command tree plus the M13F/M14 action, step and subcommand chat UI, carved out together: the tree's
 * own leaves (action, step, subcommand and friends) call straight into these handlers.
 */
final class ActionStepRoutes {
   /** An open chat shows 20 lines: what an action has set, and up to this many fields it has not. */
   private static final int EMPTY_FIELDS_IN_LINES = 8;

   /** So many ways to type a command stand in the chat; Weditor shows all. */
   private static final int WAYS_SHOWN = 12;
   /** How a text begins that says which field it is for. */
   private static final java.util.regex.Pattern LEADS = java.util.regex.Pattern.compile("\\s*[A-Za-z_-]+=");
   private static final java.util.regex.Pattern ONE_FIELD = java.util.regex.Pattern.compile("([A-Za-z_-]+)=([^\"'\\[].*)", java.util.regex.Pattern.DOTALL);
   private final EditorCommand owner;

   ActionStepRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   LiteralArgumentBuilder<CommandSource> form() {
      return LiteralArgumentBuilder.<CommandSource>literal("form")
         .then(
            this.owner.kindArg()
               .then(
                  this.owner.nameArg()
                     .executes(context -> {
                        DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
                        return kind == null ? 1 : this.form(context.getSource(), kind, EditorCommand.refName(StringArgumentType.getString(context, "name")), EditorCommand.refPart(StringArgumentType.getString(context, "name")));
                     })
               )
         );
   }

   /**
    * {@code change <kind> <name> [type] key=value ...}: several fields (and optionally the type) in ONE draft revision.
    * {@code set} stays the single-field form; the web command form saves its fields the same way.
    */
   LiteralArgumentBuilder<CommandSource> change() {
      return LiteralArgumentBuilder.<CommandSource>literal("change")
         .then(
            this.owner.kindArg()
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                           .executes(this::changeFields)
                     )
               )
         );
   }

   private int changeFields(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
      if (kind == null) {
         return 1;
      }

      ActionFields.Parsed parsed;
      try {
         parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.applyCommandForm(actor, kind, name, part, parsed.type(), coerceAll(parsed.fields())),
         EditorCommand.tr(context.getSource(), "chat.editor.op.changeFields", "count", parsed.fields().size(), "name", name)
      );
   }

   /** The chat typing rules for single-field {@code set}, applied to every value of a multi-field change. */
   private static Map<String, Object> coerceAll(Map<String, Object> fields) {
      Map<String, Object> out = new LinkedHashMap<>();
      for (Map.Entry<String, Object> entry : fields.entrySet()) {
         Object value = entry.getValue();
         out.put(entry.getKey(), value instanceof String text ? coerce(entry.getKey(), text) : value);
      }

      return out;
   }

   LiteralArgumentBuilder<CommandSource> field() {
      return LiteralArgumentBuilder.<CommandSource>literal("set")
         .then(
            this.owner.kindArg()
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                                 .executes(context -> this.fieldEdit(context, false))
                           )
                     )
               )
         );
   }

   LiteralArgumentBuilder<CommandSource> unset() {
      return LiteralArgumentBuilder.<CommandSource>literal("unset")
         .then(
            this.owner.kindArg()
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word())
                           .executes(context -> this.fieldEdit(context, true))
                     )
               )
         );
   }

   private int fieldEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context, boolean clear) {
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), StringArgumentType.getString(context, "kind"));
      if (kind == null) {
         return 1;
      }

      if (kind == DraftTarget.Kind.TRIGGER) { // what the form of a trigger does, whichever way it is typed
         CommandSource source = context.getSource();
         String field = StringArgumentType.getString(context, "field");
         return clear ? this.owner.triggerRoutes.triggerUnset(source, StringArgumentType.getString(context, "name"), field)
            : this.owner.triggerRoutes.triggerSet(source, StringArgumentType.getString(context, "name"), field, StringArgumentType.getString(context, "value"));
      }

      return this.setField(
         context.getSource(),
         this.owner.actor(context.getSource()),
         kind,
         EditorCommand.refName(StringArgumentType.getString(context, "name")),
         EditorCommand.refPart(StringArgumentType.getString(context, "name")),
         StringArgumentType.getString(context, "field"),
         clear ? null : StringArgumentType.getString(context, "value"),
         clear
      );
   }

   LiteralArgumentBuilder<CommandSource> actions() {
      return LiteralArgumentBuilder.<CommandSource>literal("actions")
         .then(
            this.owner.kindArg()
               .then(
                  this.owner.nameArg()
                     .executes(context -> {
                        String rawKind = StringArgumentType.getString(context, "kind");
                        DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
                        return kind == null ? 1 : this.actions(context.getSource(), kind, EditorCommand.refName(StringArgumentType.getString(context, "name")), EditorCommand.refPart(StringArgumentType.getString(context, "name")), slotPart(rawKind));
                     })
               )
         );
   }

   LiteralArgumentBuilder<CommandSource> action() {
      return LiteralArgumentBuilder.<CommandSource>literal("action")
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("show")
               .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(this::actionShow))))
         )
         .then(LiteralArgumentBuilder.<CommandSource>literal("fields").requires(EditorCommand::pages)
            .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(context -> this.page(context, "fields", ""))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("chest").requires(EditorCommand::pages)
            .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(context -> this.page(context, "act", ""))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("part").requires(EditorCommand::pages)
            .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(null)
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word()).executes(context -> this.page(context, "piece", "")))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("choose").requires(EditorCommand::pages)
            .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(null)
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word()).executes(context -> this.page(context, "choose", "")))))))
         .then(LiteralArgumentBuilder.<CommandSource>literal("if").requires(EditorCommand::pages)
            .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(null)
               .then(RequiredArgumentBuilder.<CommandSource, String>argument("field", StringArgumentType.word()).executes(context -> this.page(context, "if", ""))
                  .then(RequiredArgumentBuilder.<CommandSource, String>argument("change", StringArgumentType.greedyString()).executes(context -> this.page(context, "if", StringArgumentType.getString(context, "change")))))))))
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("add")
               .then(
                  this.owner.kindArg()
                     .then(
                        this.owner.nameArg()
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                                 .executes(context -> this.actionAdd(context, ""))
                                 .then(
                                    RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                                       .executes(context -> this.actionAdd(context, StringArgumentType.getString(context, "fields")))
                                 )
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("edit")
               .then(
                  this.owner.kindArg()
                     .then(
                        this.owner.nameArg()
                           .then(
                              RequiredArgumentBuilder.<CommandSource, Integer>argument("index", IntegerArgumentType.integer(0))
                                 .then(
                                    RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                       .executes(this::actionEdit)
                                 )
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("delete")
               .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(this::actionDelete))))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("branch")
               .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(null)
                  .then(RequiredArgumentBuilder.<CommandSource, String>argument("change", StringArgumentType.greedyString()).executes(this::actionBranch)))))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("copy")
               .then(this.owner.kindArg().then(this.owner.nameArg().then(this.indexArg(this::actionCopy))))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("move")
               .then(
                  this.owner.kindArg()
                     .then(
                        this.owner.nameArg()
                           .then(
                              this.indexArg(null)
                                 .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.actionMove(context, -1)))
                                 .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.actionMove(context, 1)))
                           )
                     )
               )
         );
   }

   /** A page about one action, or a change of its conditions. */
   private int page(com.mojang.brigadier.context.CommandContext<CommandSource> context, String page, String change) {
      CommandSource source = context.getSource();
      String rawKind = StringArgumentType.getString(context, "kind");
      DraftTarget.Kind kind = this.owner.parseKind(source, kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String ref = StringArgumentType.getString(context, "name");
      String field = page.equals("fields") || page.equals("act") ? "" : StringArgumentType.getString(context, "field");
      ChatScreens.Screen screen = ChatScreens.Screen.of(page, kind, EditorCommand.refName(ref), EditorCommand.refPart(ref)).in(slotPart(rawKind), IntegerArgumentType.getInteger(context, "index")).with(field);
      return page.equals("act") ? this.owner.chests.open(source, screen) : change.isEmpty() ? this.owner.screens.open(source, screen) : ConditionScreens.change(this.owner, source, screen, change);
   }

   // ---- M43d: what an action has inside it ------------------------------------------------------------

   /** {@code action branch <kind> <name> <index> add | copy N | delete N | up N | down N | weight N x | if N conditions}. */
   private int actionBranch(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String rawKind = StringArgumentType.getString(context, "kind");
      DraftTarget.Kind kind = this.owner.parseKind(source, kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      String[] words = StringArgumentType.getString(context, "change").trim().split("\\s+", 3);
      String what = words[0].toLowerCase(Locale.ROOT);
      int number = words.length > 1 && words[1].matches("\\d{1,6}") ? Integer.parseInt(words[1]) : 0;
      String rest = words.length > 2 ? words[2] : "";
      EditorBrowser.ActionRow row = this.rowAt(source, kind, name, part, slotPart(rawKind), index);
      String group = row == null ? null : PieceScreens.group(this.owner.browser, row.type());
      if (group != null) {
         return this.changePiece(source, kind, name, part, rawKind, index, row, group, what, number, what.equals("add") ? StringArgumentType.getString(context, "change").trim().substring(3).trim() : rest);
      }

      ActionLists.BranchChange change = switch (what) {
         case "add" -> new ActionLists.BranchChange("add", -1, 0, Map.of());
         case "copy" -> new ActionLists.BranchChange("copy", number - 1, 0, Map.of());
         case "delete" -> new ActionLists.BranchChange("remove", number - 1, 0, Map.of());
         case "up", "down" -> new ActionLists.BranchChange("move", number - 1, what.equals("up") ? -1 : 1, Map.of());
         case "weight" -> new ActionLists.BranchChange("set", number - 1, 0, Map.of("weight", rest));
         case "if" -> new ActionLists.BranchChange("set", number - 1, 0, Map.of("if", ChatBox.conditions(rest)));
         default -> null;
      };
      if (change == null || number == 0 && !what.equals("add")) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.branch.usage", "command", this.owner.commandRoot(source) + " action branch " + rawKind + " " + name + " " + index));
      }

      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> this.owner.browser.changeBranch(actor, kind, name, part, slotPart(rawKind), index, change),
         EditorCommand.tr(source, "chat.editor.op.changeBranch", "number", index + 1, "name", name), what.equals("delete"));
   }

   /** What can be typed for an item of a menu or a part of a dialog. */
   private static final List<String> PIECE_CHANGES = List.of("add", "copy", "set", "unset", "delete", "up", "down");

   /**
    * M44a: takes away or moves an item of a menu or a part of a dialog; M44c: {@code add [text words | field label …]},
    * {@code copy N}, {@code set N key value} and {@code unset N key}.
    */
   private int changePiece(
      CommandSource source, DraftTarget.Kind kind, String name, String part, String rawKind, int index, EditorBrowser.ActionRow row, String group, String what, int number, String rest
   ) {
      List<Object> pieces = PieceScreens.all(row, group);
      boolean adds = what.equals("add"), pages = EditorCommand.pages(source);
      int to = what.equals("up") ? number - 2 : what.equals("down") ? number : number - 1;
      if (!PIECE_CHANGES.contains(what) || !adds && (number < 1 || number > pieces.size() || to < 0 || to >= pieces.size()) || what.endsWith("set") && rest.isBlank()) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.piece.usage", "command", this.owner.commandRoot(source) + " action branch " + rawKind + " " + name + " " + index));
      }

      ChatScreens.Screen action = ChatScreens.Screen.of("act", kind, name, part).in(slotPart(rawKind), index);
      int shown = pieces.size() + 1;
      try {
         switch (what) {
            case "add" -> {
               if (group.equals(PieceScreens.ITEMS)) {
                  Map<String, Object> item = new LinkedHashMap<>();
                  item.put("slot", PieceScreens.free(pieces, PieceScreens.rows(row)));
                  item.put("item", rest.isBlank() ? "paper" : rest);
                  pieces.add(item);
               } else {
                  String[] words = rest.split("\\s", 2);
                  pieces.add(PieceScreens.part(new ChatSheet(this.owner, source, action), pieces, words[0].toLowerCase(Locale.ROOT), words.length > 1 ? words[1] : ""));
               }
            }
            case "copy" -> {
               Map<String, Object> copy = PieceScreens.copy(PieceScreens.find(row, new PieceScreens.Named(group, number, "")));
               if (group.equals(PieceScreens.ITEMS)) {
                  copy.put("slot", PieceScreens.free(pieces, PieceScreens.rows(row)));
               }
               String value = ChatBox.kindOf(copy);
               if (group.equals(PieceScreens.PARTS) && copy.containsKey("label") && !value.isEmpty()) {
                  copy.put(value, copy.get(value) + "_" + shown); // what the actions know it by has to be its own
               }
               pieces.add(copy);
            }
            case "set", "unset" -> {
               String[] words = rest.split("\\s", 2);
               PieceScreens.Named named = new PieceScreens.Named(group, number, words[0]);
               pieces.set(number - 1, PieceScreens.with(group, PieceScreens.find(row, named), words[0].toLowerCase(Locale.ROOT), what.equals("unset") ? null : words.length > 1 ? words[1] : ""));
            }
            default -> {
               Object moved = pieces.remove(number - 1);
               if (!what.equals("delete")) {
                  pieces.add(to, moved);
               }
            }
         }
      } catch (EditorBrowser.EditorOperationException refusal) {
         return this.owner.refused(source, Messages.render(source, refusal));
      } catch (ChatSheet.Gone gone) {
         return this.owner.refused(source, Messages.render(source, gone.text()));
      }

      if (pages && (adds || what.equals("copy"))) {
         this.owner.screens.next(source, action.page("piece").in(action.slot(), index).with(group + "." + shown));
      } else if (pages && what.equals("delete")) {
         this.owner.screens.next(source, action);
      }
      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> this.owner.browser.editAction(actor, kind, name, part, slotPart(rawKind), index, null, Map.of(group, pieces)),
         EditorCommand.tr(source, "chat.editor.op.editAction", "index", index + 1, "name", name), what.equals("delete"));
   }

   /** The fields of an action as typed, with its conditions read as conditions. */
   private Map<String, Object> typedFields(String type, Map<String, Object> fields) {
      Map<String, Object> out = new LinkedHashMap<>(fields);
      out.replaceAll((key, value) -> ActionSchema.kindOf(this.owner.browser.registries().actions(), type, key) != FieldKind.CONDITION_TREE ? value
         : ChatBox.conditions(value instanceof List<?> list ? String.join(",", list.stream().map(String::valueOf).toList()) : String.valueOf(value)));
      return out;
   }

   private static String conditionWords(CommandSource source, Object conditions) {
      String words = EditorBrowser.conditionWords(conditions);
      return words.isEmpty() ? EditorCommand.tr(source, "chat.editor.unset") : words;
   }

   /** What a list inside an action is, in a few words. */
   private static String partWords(CommandSource source, EditorBrowser.ActionRow row, EditorBrowser.RowPart part) {
      if (part.number() > 0) {
         return EditorCommand.tr(source, "chat.editor.branch.number", "number", part.number(), "what",
            part.conditions() != null ? conditionWords(source, part.conditions()) : EditorCommand.tr(source, "chat.editor.branch.weight", "weight", part.weight()));
      }

      return EditorCommand.tr(source, switch (part.key()) {
         case "else" -> "chat.editor.branch.else";
         case "otherwise" -> "chat.editor.branch.otherwise";
         case "on_close" -> "chat.editor.branch.closed";
         default -> row.type().equals("for_each") ? "chat.editor.branch.each" : "chat.editor.branch.turn";
      });
   }

   /** The lists inside an action, each with the command that shows it. */
   private void partLines(CommandSource source, DraftTarget.Kind kind, String name, String key, EditorBrowser.ActionRow row) {
      String root = this.owner.commandRoot(source) + " actions " + kind.name().toLowerCase(Locale.ROOT) + "." + key + "." + (row.index() + 1) + ".";
      for (Map.Entry<String, Object> group : row.pieces().entrySet()) {
         List<?> pieces = group.getValue() instanceof List<?> list ? list : List.of();
         for (int at = 0; at < pieces.size(); at++) {
            if (!(pieces.get(at) instanceof Map<?, ?> piece)) {
               continue;
            }

            Component line = Component.text("  ").append(Component.text(ChatBox.piece(source, group.getKey(), at + 1, piece), NamedTextColor.AQUA));
            if (ChatBox.pressed(group.getKey(), piece)) {
               int count = piece.get("actions") instanceof List<?> list ? list.size() : 0;
               line = line.append(Component.text(" · " + EditorCommand.tr(source, "chat.editor.branch.count", "count", count) + " ", NamedTextColor.GRAY))
                  .append(Component.text(root + group.getKey() + "." + (at + 1) + ".actions " + name, NamedTextColor.DARK_GRAY));
            }
            source.sendMessage(line);
         }
      }

      for (EditorBrowser.RowPart part : row.parts()) {
         if (!row.pieces().containsKey(part.key())) {
            source.sendMessage(Component.text("  ").append(Component.text(partWords(source, row, part), NamedTextColor.AQUA))
               .append(Component.text(" · " + EditorCommand.tr(source, "chat.editor.branch.count", "count", part.rows().size()) + " ", NamedTextColor.GRAY))
               .append(Component.text(root + part.path() + " " + name, NamedTextColor.DARK_GRAY)));
         }
      }
   }

   // ---- M13F F4.2 / F4.3: console_command steps and one-level subcommands -----------------------------

   LiteralArgumentBuilder<CommandSource> steps() {
      return LiteralArgumentBuilder.<CommandSource>literal("steps")
         .then(this.owner.nameArg().executes(context -> this.steps(context.getSource(), EditorCommand.refName(StringArgumentType.getString(context, "name")), EditorCommand.refPart(StringArgumentType.getString(context, "name")))));
   }

   LiteralArgumentBuilder<CommandSource> step() {
      return LiteralArgumentBuilder.<CommandSource>literal("step")
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("show")
               .then(this.owner.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepShow)))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("add")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                           .executes(this::stepAdd)
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("edit")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word())
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                 .executes(this::stepEdit)
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("delete")
               .then(this.owner.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepDelete)))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("copy")
               .then(this.owner.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word()).executes(this::stepCopy)))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("move")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("key", StringArgumentType.word())
                           .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.stepMove(context, -1)))
                           .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.stepMove(context, 1)))
                     )
               )
         );
   }

   private int steps(CommandSource source, String name, String part) {
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("def", DraftTarget.Kind.COMMAND, name, part));
      }

      EditorBrowser.View view = this.owner.browser.stepList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name, part);
      if (!(view instanceof EditorBrowser.StepList list)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.steps.heading", "name", list.entry().name(), "count", list.steps().size()), NamedTextColor.GOLD))
      );
      for (EditorBrowser.StepRow row : list.steps()) {
         String keeps = row.foreignFields().isEmpty() ? "" : " (" + EditorCommand.tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())) + ")";
         source.sendMessage(
            Component.text("  [" + row.key() + "] ", NamedTextColor.AQUA)
               .append(Component.text(row.fields().getOrDefault("executes-on", "?") + " / " + row.fields().getOrDefault("runs-on", "?") + ": " + row.fields().getOrDefault("command", ""), NamedTextColor.WHITE))
               .append(Component.text(keeps, NamedTextColor.DARK_GRAY))
         );
      }

      if (list.canEditHere()) {
         String root = this.owner.commandRoot(source);
         source.sendMessage(Component.text("  " + root + " step add " + list.entry().name() + " executes-on=console runs-on=velocity command=\"say hi\"", NamedTextColor.DARK_GRAY));
         source.sendMessage(Component.text("  " + root + " step edit|delete|copy|move " + list.entry().name() + " <key> ...  (" + EditorCommand.tr(source, "chat.editor.steps.keysHint") + ")", NamedTextColor.DARK_GRAY));
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      return 1;
   }

   // ---- M14: steps and subcommands as buttons ----------------------------------------------------------



   /** {@code step show <name> <key>}: one step as key: value lines with its own buttons. */
   private int stepShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String key = StringArgumentType.getString(context, "key");
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("step", DraftTarget.Kind.COMMAND, name, part).with(key));
      }

      EditorBrowser.View view = this.owner.browser.stepList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name, part);
      if (!(view instanceof EditorBrowser.StepList list)) {
         return this.owner.failure(source, view);
      }

      EditorBrowser.StepRow row = list.steps().stream().filter(one -> one.key().equals(key)).findFirst().orElse(null);
      if (row == null) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.steps.noSuch", "name", name, "key", key));
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.steps.itemHeading", "key", key, "name", name), NamedTextColor.GOLD)));
      for (String field : List.of("executes-on", "runs-on", "command")) {
         source.sendMessage(this.actionField(source, field, row.fields().getOrDefault(field, "")));
      }

      for (String foreign : row.foreignFields()) {
         source.sendMessage(Component.text("  " + foreign + " (" + EditorCommand.tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY));
      }

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " step edit|copy|delete|move " + name + " " + key + " ...", NamedTextColor.DARK_GRAY));
      }

      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.list") + "]", EditorCommand.ROOT + " steps " + name, EditorCommand.tr(source, "chat.editor.actions.backListHover")))
      );
      return 1;
   }


   /** {@code sub show <name> <child>}: one subcommand, its fields as key: value lines and its own buttons. */
   private int subShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("def", DraftTarget.Kind.COMMAND, name, child(part, child)));
      }

      EditorBrowser.View view = this.owner.browser.subcommandList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name, part);
      if (!(view instanceof EditorBrowser.SubcommandList list)) {
         return this.owner.failure(source, view);
      }

      EditorBrowser.SubcommandRow row = list.children().stream().filter(one -> one.name().equals(child)).findFirst().orElse(null);
      if (row == null) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.subs.noSuch", "name", name, "child", child));
      }

      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.subs.itemHeading", "child", child, "name", name), NamedTextColor.GOLD)));
      source.sendMessage(this.actionField(source, "type", row.type()));
      String below = child(part, child);
      EditorBrowser.CommandForm form = this.owner.browser.commandForm(this.owner.actor(source), name, below) instanceof EditorBrowser.CommandForm one ? one : null;
      for (var field : row.fields().entrySet()) {
         EditorBrowser.FormField noText = form == null ? null : form.fields().stream().filter(one -> one.key().equals(field.getKey()) && !one.kind().textEditable()).findFirst().orElse(null);
         source.sendMessage(this.actionField(source, field.getKey(), noText == null ? field.getValue() : this.formValue(source, name, below, form, noText)));
      }

      if (!row.inactive().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.subs.inactive", "fields", String.join(", ", row.inactive())), NamedTextColor.DARK_GRAY));
      }

      if (!row.foreignFields().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())), NamedTextColor.DARK_GRAY));
      }

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " sub edit|rename|delete|move " + name + " " + child + " ...", NamedTextColor.DARK_GRAY));
      }

      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.list") + "]", EditorCommand.ROOT + " subcommands " + name, EditorCommand.tr(source, "chat.editor.actions.backListHover")))
      );
      return 1;
   }

   private int stepAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(StringArgumentType.getString(context, "fields"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.addStep(actor, DraftTarget.Kind.COMMAND, name, part, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.addStep", "name", name));
   }

   private int stepEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editStep(actor, DraftTarget.Kind.COMMAND, name, part, key, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.editStep", "key", key, "name", name)
      );
   }

   private int stepDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         this.owner.screens.next(context.getSource(), ChatScreens.Screen.of("def", DraftTarget.Kind.COMMAND, name, part));
      }
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.deleteStep(actor, DraftTarget.Kind.COMMAND, name, part, key), EditorCommand.tr(context.getSource(), "chat.editor.op.deleteStep", "key", key, "name", name), true
      );
   }

   private int stepCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.copyStep(actor, DraftTarget.Kind.COMMAND, name, part, key), EditorCommand.tr(context.getSource(), "chat.editor.op.copyStep", "key", key, "name", name)
      );
   }

   private int stepMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveStep(actor, DraftTarget.Kind.COMMAND, name, part, key, delta),
         EditorCommand.tr(context.getSource(), delta < 0 ? "chat.editor.op.moveStepUp" : "chat.editor.op.moveStepDown", "key", key, "name", name)
      );
   }

   LiteralArgumentBuilder<CommandSource> subcommands() {
      return LiteralArgumentBuilder.<CommandSource>literal("subcommands")
         .then(this.owner.nameArg().executes(context -> this.subcommands(context.getSource(), EditorCommand.refName(StringArgumentType.getString(context, "name")), EditorCommand.refPart(StringArgumentType.getString(context, "name")))));
   }

   LiteralArgumentBuilder<CommandSource> subcommand() {
      return LiteralArgumentBuilder.<CommandSource>literal("sub")
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("show")
               .then(this.owner.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word()).executes(this::subShow)))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("add")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                           .executes(this::subStart)
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                                 .then(
                                    RequiredArgumentBuilder.<CommandSource, String>argument("fields", StringArgumentType.greedyString())
                                       .executes(this::subAdd)
                                 )
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("edit")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                           .then(
                              RequiredArgumentBuilder.<CommandSource, String>argument("changes", StringArgumentType.greedyString())
                                 .executes(this::subEdit)
                           )
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("delete")
               .then(this.owner.nameArg().then(RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word()).executes(this::subDelete)))
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("rename")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                           .then(RequiredArgumentBuilder.<CommandSource, String>argument("to", StringArgumentType.word()).executes(this::subRename))
                     )
               )
         )
         .then(
            LiteralArgumentBuilder.<CommandSource>literal("move")
               .then(
                  this.owner.nameArg()
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("child", StringArgumentType.word())
                           .then(LiteralArgumentBuilder.<CommandSource>literal("up").executes(context -> this.subMove(context, -1)))
                           .then(LiteralArgumentBuilder.<CommandSource>literal("down").executes(context -> this.subMove(context, 1)))
                     )
               )
         );
   }

   private int subcommands(CommandSource source, String name, String part) {
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("ways", DraftTarget.Kind.COMMAND, name, part));
      }

      EditorBrowser.View view = this.owner.browser.subcommandList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name, part);
      if (!(view instanceof EditorBrowser.SubcommandList list)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.subs.heading", "name", list.entry().name(), "count", list.children().size()), NamedTextColor.GOLD))
      );
      if (list.malformed()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.subs.notMapping"), NamedTextColor.YELLOW));
         return 1;
      }

      for (EditorBrowser.SubcommandRow row : list.children()) {
         source.sendMessage(
            Component.text("  [" + row.name() + "] " + (row.type().isBlank() ? "(" + EditorCommand.tr(source, "chat.editor.noType") + ")" : row.type()) + ": ", NamedTextColor.AQUA)
               .append(Component.text(row.fields().getOrDefault("command", ""), NamedTextColor.WHITE))
         );
         if (!row.inactive().isEmpty()) {
            source.sendMessage(Component.text("      " + EditorCommand.tr(source, "chat.editor.subs.inactive", "fields", String.join(", ", row.inactive())), NamedTextColor.DARK_GRAY));
         }

         if (!row.foreignFields().isEmpty()) {
            source.sendMessage(Component.text("      " + EditorCommand.tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())), NamedTextColor.DARK_GRAY));
         }
      }

      if (list.canEditHere()) {
         String root = this.owner.commandRoot(source);
         source.sendMessage(Component.text("  " + root + " sub add " + list.entry().name() + " <child> <type> command=\"/" + list.entry().name() + " <child>\" [key=value ...]", NamedTextColor.DARK_GRAY));
         source.sendMessage(Component.text("  " + root + " sub edit|rename|delete|move " + list.entry().name() + " <child> ...  (" + EditorCommand.tr(source, "chat.editor.subs.noAliases") + ")", NamedTextColor.DARK_GRAY));
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      return 1;
   }

   /** The place of a subcommand of a part. */
   private static String child(String part, String child) {
      return part.isEmpty() ? child : part + "/" + child;
   }

   private int subAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(StringArgumentType.getString(context, "fields"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      String type = StringArgumentType.getString(context, "type");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.addSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child, type, fields),
         EditorCommand.tr(context.getSource(), "chat.editor.op.addSub", "child", child, "name", name)
      );
   }

   /** {@code sub add <name> <child>}: one that does what its actions say, as a new command does. */
   private int subStart(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(source);
      if (EditorCommand.pages(source)) {
         this.owner.screens.next(source, ChatScreens.Screen.of("def", DraftTarget.Kind.COMMAND, name, child(part, child)));
      }
      return this.owner.operate(source, actor, () -> this.owner.browser.addSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child, "sequence", Map.of("command", child)),
         EditorCommand.tr(source, "chat.editor.op.addSub", "child", child, "name", name));
   }

   private int subEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      ActionFields.Parsed parsed;
      try {
         parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child, parsed.type(), parsed.fields()),
         EditorCommand.tr(context.getSource(), "chat.editor.op.editSub", "child", child, "name", name)
      );
   }

   private int subRename(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      String to = StringArgumentType.getString(context, "to");
      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         this.owner.screens.next(context.getSource(), ChatScreens.Screen.of("def", DraftTarget.Kind.COMMAND, name, child(part, to)));
      }
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.renameSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child, to),
         EditorCommand.tr(context.getSource(), "chat.editor.op.renameSub", "child", child, "name", name, "to", to)
      );
   }

   private int subDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         this.owner.screens.next(context.getSource(), ChatScreens.Screen.of("ways", DraftTarget.Kind.COMMAND, name, part));
      }
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.deleteSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child),
         EditorCommand.tr(context.getSource(), "chat.editor.op.deleteSub", "child", child, "name", name), true
      );
   }

   private int subMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveSubcommand(actor, DraftTarget.Kind.COMMAND, name, part, child, delta),
         EditorCommand.tr(context.getSource(), delta < 0 ? "chat.editor.op.moveSubUp" : "chat.editor.op.moveSubDown", "child", child, "name", name)
      );
   }

   private RequiredArgumentBuilder<CommandSource, Integer> indexArg(
      com.mojang.brigadier.Command<CommandSource> then
   ) {
      RequiredArgumentBuilder<CommandSource, Integer> index = RequiredArgumentBuilder.argument("index", IntegerArgumentType.integer(0));
      if (then != null) {
         index.executes(then);
      }

      return index;
   }

   private int form(CommandSource source, DraftTarget.Kind kind, String name, String part) {
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("def", kind, name, part));
      }

      EditorBrowser.View view = part.isEmpty() ? this.owner.browser.commandForm(this.owner.actor(source), kind, name) : this.owner.browser.commandForm(this.owner.actor(source), name, part);
      if (!(view instanceof EditorBrowser.CommandForm form)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(
            Component.text(
               EditorCommand.tr(source, "chat.editor.form.heading", "name", form.entry().name()) + (form.type().isBlank() ? " (" + EditorCommand.tr(source, "chat.editor.form.noTypeYet") + ")" : " [" + form.type() + "]"), NamedTextColor.GOLD
            )
         )
      );
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.types", "types", String.join(", ", form.types())), NamedTextColor.GRAY));

      for (EditorBrowser.FormField field : form.fields()) {
         String stands = this.formValue(source, name, part, form, field);
         boolean unset = stands.isBlank();
         String value = unset ? "(" + EditorCommand.tr(source, "chat.editor.unset") + ")" : stands;
         source.sendMessage(
            Component.text("  " + field.key() + (field.required() ? " *" : "") + ": ", NamedTextColor.AQUA)
               .append(Component.text(value, NamedTextColor.WHITE))
               .append(Component.text("  " + Messages.text(source, field.help()), NamedTextColor.DARK_GRAY))
         );
      }

      if (form.capabilities().contains("step_list")) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.form.steps", "command", this.owner.commandRoot(source) + " steps " + form.entry().name()), NamedTextColor.GRAY));
      }

      for (EditorBrowser.Field field : form.extraFields()) {
         if (field.key().equals("subcommands")) {
            continue; // they are listed below
         }

         source.sendMessage(
            Component.text("  " + field.key() + ": ", NamedTextColor.DARK_GRAY)
               .append(Component.text(field.value(), NamedTextColor.GRAY))
               .append(Component.text(" (" + EditorCommand.tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY))
         );
      }

      if (!form.parameters().isEmpty()) {
         String shown = form.parameters().stream()
            .map(parameter -> parameter.name() + ":" + parameter.type() + (parameter.optional() ? "?" : ""))
            .collect(java.util.stream.Collectors.joining(", "));
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.form.parameters", "parameters", shown), NamedTextColor.GRAY));
      }

      // M43c: how else it is typed, and what is below it
      if (kind == DraftTarget.Kind.COMMAND && this.owner.browser.partList(this.owner.actor(source), name) instanceof EditorBrowser.PartList parts && !parts.parts().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.form.ways"), NamedTextColor.GRAY));
         List<EditorBrowser.PartRow> rows = parts.parts();
         for (EditorBrowser.PartRow way : rows.subList(0, Math.min(rows.size(), WAYS_SHOWN))) {
            source.sendMessage(Component.text("    " + way.line(), way.enabled() ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY));
         }

         if (rows.size() > WAYS_SHOWN) {
            source.sendMessage(Component.text("    " + EditorCommand.tr(source, "chat.editor.flowmap.more", "count", rows.size() - WAYS_SHOWN), NamedTextColor.DARK_GRAY));
         }
      }

      for (EditorBrowser.Field field : form.inactiveFields()) {
         source.sendMessage(
            Component.text("  " + field.key() + ": ", NamedTextColor.DARK_GRAY)
               .append(Component.text(field.value(), NamedTextColor.GRAY))
               .append(Component.text(" (" + EditorCommand.tr(source, "chat.editor.form.inactive", "command", "unset command " + form.entry().name() + " " + field.key()) + ")", NamedTextColor.DARK_GRAY))
         );
      }

      if (!form.canEditHere()) {
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW)
         );
      } else {
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.editor.form.edit") + " " + this.owner.commandRoot(source) + " set command " + form.entry().name() + " <field> <value>  |  " + this.owner.commandRoot(source) + " actions command " + form.entry().name(), NamedTextColor.DARK_GRAY)
         );
      }

      return 1;
   }

   /**
    * M44a: what stands in a field, in words where it is no text: a count for a list, and the type a command has from its actions.
    *
    * @param part the subcommand it belongs to; empty for the command itself
    */
   private String formValue(CommandSource source, String name, String part, EditorBrowser.CommandForm form, EditorBrowser.FormField field) {
      EditorActor actor = this.owner.actor(source);
      if (field.key().equals("type") && field.value().isBlank() && !form.type().isBlank()) {
         return EditorCommand.tr(source, "chat.editor.form.derived", "type", form.type());
      }

      if (field.kind() == FieldKind.CONDITION_TREE) {
         return form.conditions() == null ? "" : EditorBrowser.conditionWords(form.conditions());
      }

      if (field.kind().textEditable()) {
         return field.value();
      }

      int count = switch (field.key()) {
         case "actions" -> this.owner.browser.actionList(actor, DraftTarget.Kind.COMMAND, name, part, null) instanceof EditorBrowser.ActionList list ? list.entries().size() : 0;
         case "to-run" -> this.owner.browser.stepList(actor, DraftTarget.Kind.COMMAND, name, part) instanceof EditorBrowser.StepList list ? list.steps().size() : 0;
         case "usages" -> this.owner.browser.partList(actor, name) instanceof EditorBrowser.PartList list ? (int)list.parts().stream().filter(one -> one.part().startsWith(part + "#")).count() : 0;
         default -> -1;
      };
      return count < 0 ? field.value() : count == 0 ? "" : EditorCommand.tr(source, field.key().equals("actions") ? "preview.count.actions" : "preview.count.items", "count", count);
   }

   private int setField(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name, String part, String field, String raw, boolean clear) {
      if (clear) {
         return this.owner.operate(source, actor, () -> this.owner.browser.clearCommandField(actor, kind, name, part, field), EditorCommand.tr(source, "chat.editor.op.clearField", "field", field, "name", name));
      }

      Object value = field != null && field.trim().equalsIgnoreCase("conditions") ? ChatBox.conditions(raw) : coerce(field, raw);
      return this.owner.operate(source, actor, () -> this.owner.browser.setCommandField(actor, kind, name, part, field, value), EditorCommand.tr(source, "chat.editor.op.setField", "field", field, "name", name));
   }

   /** {@code trigger.on_failure} names the on_failure list of a trigger; a plain kind is the primary {@code actions} list. */
   private static String kindPart(String raw) {
      int dot = raw.indexOf('.');
      return dot < 0 ? raw : raw.substring(0, dot);
   }

   private static String slotPart(String raw) {
      int dot = raw.indexOf('.');
      return dot < 0 ? null : raw.substring(dot + 1);
   }

   private int actions(CommandSource source, DraftTarget.Kind kind, String name, String part, String slot) {
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("acts", kind, name, part).in(slot, -1));
      }

      EditorBrowser.View view = this.owner.browser.actionListAt(this.owner.actor(source), kind, name, part, slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(
            Component.text(EditorCommand.tr(source, "chat.editor.actions.heading", "name", list.entry().name(), "count", list.entries().size()), NamedTextColor.GOLD)
         )
      );
      if (kind == DraftTarget.Kind.COMMAND && !this.owner.browser.registries().commands().has(list.commandType(), CommandTypeRegistry.Capability.ACTION_LIST)) {
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.wrongType",
               "type", list.commandType().isBlank() ? EditorCommand.tr(source, "chat.editor.untyped") : list.commandType(),
               "listType", this.owner.browser.registries().commands().withCapability(CommandTypeRegistry.Capability.ACTION_LIST).stream().findFirst().orElse("sequence")), NamedTextColor.YELLOW)
         );
      }

      for (EditorBrowser.ActionRow row : list.entries()) {
         source.sendMessage(
            Component.text("  [" + row.index() + "] " + row.type() + ": ", NamedTextColor.AQUA)
               .append(Component.text(row.summary(), NamedTextColor.WHITE))
               .append(
                  Component.text(row.foreignFields().isEmpty() ? "" : " (" + EditorCommand.tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())) + ")", NamedTextColor.DARK_GRAY)
               )
         );
         this.partLines(source, kind, EditorCommand.ref(name, part), this.listKey(kind, list, slot), row);
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.types", "types", String.join(", ", list.types())), NamedTextColor.GRAY));
      List<ActionSlotRegistry.Slot> slots = this.owner.browser.slotsOf(kind);
      if (slots.size() > 1) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.lists",
            "lists", slots.stream().map(entry -> entry.key().equals("actions") ? "trigger" : "trigger." + entry.key()).collect(java.util.stream.Collectors.joining(", ")),
            "example", this.owner.commandRoot(source) + " actions trigger.on_failure " + list.entry().name()), NamedTextColor.GRAY));
      }

      String kindText = slot == null || slot.equals("actions") ? kind.name().toLowerCase(Locale.ROOT) : kind.name().toLowerCase(Locale.ROOT) + "." + slot;
      if (list.canEditHere()) {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " action add " + kindText + " " + list.entry().name() + " <type> [key=value ...]", NamedTextColor.DARK_GRAY));
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " action edit|copy|delete|move " + kindText + " " + list.entry().name() + " <index> ...", NamedTextColor.DARK_GRAY));
         source.sendMessage(
            Component.text(
               "  " + EditorCommand.tr(source, "chat.editor.actions.fieldsHint"),
               NamedTextColor.DARK_GRAY
            )
         );
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      return 1;
   }

   // ---- M14: the action list as buttons ---------------------------------------------------------------

   /** {@code type: summary}, or just the summary when it already starts with the type ("delay 2s"). */
   private static String actionRowText(EditorBrowser.ActionRow row) {
      String summary = row.summary() == null ? "" : row.summary().replaceAll("\\s+", " ").trim();
      if (summary.isEmpty()) {
         return row.type();
      }

      return summary.regionMatches(true, 0, row.type(), 0, row.type().length()) ? summary : row.type() + ": " + summary;
   }

   /** The fields of an action type; a {@code delay} has its own single field, which the registry does not list. */
   private static List<ActionTypeRegistry.Field> actionFields(EditorBrowser browser, String type) {
      List<ActionTypeRegistry.Field> fields = browser.registries().actions().fieldsOf(type);
      return fields.isEmpty() && type.equals("delay") ? List.of(ActionTypeRegistry.DELAY_FIELD) : fields;
   }

   /** M43d: with those many types share: for whom it is, only if, and whether the next one waits. */
   static List<ActionTypeRegistry.Field> allFields(EditorBrowser browser, String type) {
      ActionTypeRegistry.Type registered = browser.registries().actions().find(type);
      List<ActionTypeRegistry.Field> fields = new ArrayList<>(actionFields(browser, type));
      fields.addAll(registered == null ? List.of(ActionTypeRegistry.IF_FIELD) : registered.commonFields());
      fields.removeIf(field -> field.kind() == FieldKind.ACTIONS || field.kind() == FieldKind.BRANCHES || field.kind() == FieldKind.PIECES); // they stand below, each with its button
      return fields;
   }

   /** Where a list stands: the place that was asked for when it is inside an action, else the key of its slot. */
   private String listKey(DraftTarget.Kind kind, EditorBrowser.ActionList list, String asked) {
      return asked != null && asked.indexOf('.') >= 0 ? asked : this.slotKey(kind, list.slot());
   }


   /** The YAML key of a slot ({@code actions}, {@code on_failure}) from its id, which is what an action list carries. */
   private String slotKey(DraftTarget.Kind kind, String slotId) {
      return this.owner.browser.slotsOf(kind).stream().filter(slot -> slot.id().equals(slotId)).map(ActionSlotRegistry.Slot::key).findFirst().orElse("actions");
   }

   /** The kind part of the typed action commands: {@code trigger}, {@code trigger.on_failure}, {@code command}. */
   static String actionKindText(DraftTarget.Kind kind, String slot) {
      String base = kind.name().toLowerCase(Locale.ROOT);
      return slot == null || slot.equals("actions") ? base : base + "." + slot;
   }



   /** {@code action show <kind> <name> <index>}: one action, its fields as key: value lines and its own buttons. */
   private int actionShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(source, kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      if (EditorCommand.pages(source)) {
         return this.owner.screens.open(source, ChatScreens.Screen.of("act", kind, name, part).in(slot, index));
      }

      EditorBrowser.View view = this.owner.browser.actionListAt(this.owner.actor(source), kind, name, part, slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         return this.owner.failure(source, view);
      }

      EditorBrowser.ActionRow row = list.entries().stream().filter(entry -> entry.index() == index).findFirst().orElse(null);
      if (row == null) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.actions.noSuch", "name", name, "number", index + 1));
      }

      String key = this.listKey(kind, list, slot);
      String kindText = actionKindText(kind, key);
      String target = kindText + " " + EditorCommand.ref(name, part) + " " + index;
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.actions.itemHeading", "number", index + 1, "name", name, "type", row.type()), NamedTextColor.GOLD))
      );

      Map<String, String> values = new LinkedHashMap<>(row.fields());
      row.conditions().forEach((field, conditions) -> values.put(field, EditorBrowser.conditionWords(conditions)));
      List<ActionTypeRegistry.Field> fields = allFields(this.owner.browser, row.type());
      List<ActionTypeRegistry.Field> empty = fields.stream().filter(field -> !field.required() && values.getOrDefault(field.key(), "").isBlank()).toList();
      boolean together = empty.size() > EMPTY_FIELDS_IN_LINES;
      List<String> shown = new ArrayList<>();
      source.sendMessage(this.actionField(source, "type", row.type()));
      for (ActionTypeRegistry.Field field : fields) {
         shown.add(field.key());
         if (!together || !empty.contains(field)) {
            String value = values.getOrDefault(field.key(), "");
            source.sendMessage(this.actionField(source, field.key() + (field.required() ? " *" : ""), value));
         }
      }

      for (var extra : row.fields().entrySet()) {
         if (!shown.contains(extra.getKey()) && !extra.getKey().equals("type")) {
            source.sendMessage(
               Component.text("  " + extra.getKey() + ": ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(extra.getValue(), NamedTextColor.GRAY))
                  .append(Component.text(" (" + EditorCommand.tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY))
            );
         }
      }

      if (together) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.emptyLabel") + " ", NamedTextColor.GRAY)
            .append(Component.text(empty.stream().map(ActionTypeRegistry.Field::key).collect(java.util.stream.Collectors.joining(", ")), NamedTextColor.DARK_GRAY)));
      }

      this.partLines(source, kind, EditorCommand.ref(name, part), key, row);

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " action edit|copy|delete|move " + target + " ...", NamedTextColor.DARK_GRAY));
      }

      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.list") + "]", EditorCommand.ROOT + " actions " + kindText + " " + EditorCommand.ref(name, part), EditorCommand.tr(source, "chat.editor.actions.backListHover")))
      );
      return 1;
   }


   /** One {@code key: value} line of an action. */
   private Component actionField(CommandSource source, String label, String value) {
      boolean unset = value.isBlank();
      return Component.text("  " + label + ": ", NamedTextColor.AQUA)
         .append(Component.text(unset ? "(" + EditorCommand.tr(source, "chat.editor.unset") + ")" : value, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE));
   }


   private int actionAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context, String pairs) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      String type = com.bachcter.velocityconduit.actions.ActionTypeRegistry.normalise(StringArgumentType.getString(context, "type"));
      Map<String, Object> fields;
      try {
         ActionTypeRegistry.Field main = pairs.isBlank() || LEADS.matcher(pairs).lookingAt() ? null : ActionScreens.main(this.owner.browser, type);
         fields = main == null ? ActionFields.parse(pairs) : Map.of(main.key(), pairs.trim());
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
      }

      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         ChatScreens.Screen list = ChatScreens.Screen.of("acts", kind, name, part).in(slot, -1);
         boolean goesOn = PieceScreens.group(this.owner.browser, type) != null; // a menu or a dialog is not done with its title
         int count = goesOn && this.owner.browser.actionListAt(actor, kind, name, part, slot) instanceof EditorBrowser.ActionList there ? there.entries().size() : 0;
         this.owner.screens.next(context.getSource(), goesOn ? list.page("act").in(slot, count) : ChatScreens.actions(list));
      }
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.addAction(actor, kind, name, part, slot, type, this.typedFields(type, fields)), EditorCommand.tr(context.getSource(), "chat.editor.op.addAction", "type", type, "name", name));
   }

   /** The number of an action as its screen gives it: a player counts from 1, the console reads the place it has to type. */
   private static int shown(CommandSource source, int index) {
      return source instanceof ConsoleCommandSource ? index : index + 1;
   }

   private int actionEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      String typed = StringArgumentType.getString(context, "changes");
      ActionFields.Parsed parsed;
      try {
         parsed = ActionFields.parseEdit(typed);
      } catch (EditorBrowser.EditorOperationException e) {
         // a text of several words without quotes, as one types it: message=Hello there
         java.util.regex.Matcher field = ONE_FIELD.matcher(typed);
         if (!field.matches()) {
            return this.owner.refused(context.getSource(), Messages.render(context.getSource(), e));
         }
         parsed = new ActionFields.Parsed(null, Map.of(field.group(1), field.group(2).trim()));
      }

      String resolvedType = parsed.type();
      Map<String, Object> fields = this.typedFields(resolvedType != null ? resolvedType : this.typeAt(context.getSource(), kind, name, part, slot, index), parsed.fields());
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editAction(actor, kind, name, part, slot, index, resolvedType, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.editAction", "index", shown(context.getSource(), index), "name", name)
      );
   }

   private String typeAt(CommandSource source, DraftTarget.Kind kind, String name, String part, String slot, int index) {
      EditorBrowser.ActionRow row = this.rowAt(source, kind, name, part, slot, index);
      return row == null ? "" : row.type();
   }

   private EditorBrowser.ActionRow rowAt(CommandSource source, DraftTarget.Kind kind, String name, String part, String slot, int index) {
      return this.owner.browser.actionListAt(this.owner.actor(source), kind, name, part, slot) instanceof EditorBrowser.ActionList list && index < list.entries().size() ? list.entries().get(index) : null;
   }

   private int actionCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         this.owner.screens.next(context.getSource(), ChatScreens.actions(ChatScreens.Screen.of("acts", kind, name, part).in(slot, -1)));
      }
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.duplicateAction(actor, kind, name, part, slot, index), EditorCommand.tr(context.getSource(), "chat.editor.op.copyAction", "index", shown(context.getSource(), index), "name", name)
      );
   }

   private int actionDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      if (EditorCommand.pages(context.getSource())) {
         this.owner.screens.next(context.getSource(), ChatScreens.actions(ChatScreens.Screen.of("acts", kind, name, part).in(slot, -1)));
      }
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.deleteAction(actor, kind, name, part, slot, index), EditorCommand.tr(context.getSource(), "chat.editor.op.deleteAction", "index", shown(context.getSource(), index), "name", name), true);
   }

   private int actionMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = EditorCommand.refName(StringArgumentType.getString(context, "name"));
      String part = EditorCommand.refPart(StringArgumentType.getString(context, "name"));
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveAction(actor, kind, name, part, slot, index, delta), EditorCommand.tr(context.getSource(), delta < 0 ? "chat.editor.op.moveActionUp" : "chat.editor.op.moveActionDown", "index", shown(context.getSource(), index), "name", name)
      );
   }

   /** Normalises a typed chat value: booleans for {@code enabled}, a list for {@code aliases}, text otherwise. */
   private static Object coerce(String field, String raw) {
      String key = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
      if (key.equals("enabled")) {
         Boolean flag = CommandValidator.toBoolean(raw);
         return flag == null ? raw : flag;
      }

      if (key.equals("aliases")) {
         if (raw == null || raw.isBlank()) {
            return List.of();
         }

         return Arrays.asList(raw.split("\\s*,\\s*"));
      }

      return raw;
   }

   int confirm(CommandSource source, String tokenValue) {
      EditorActor actor = this.owner.actor(source);
      if (!EditorPermission.canBrowse(actor)) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
      }

      if (!EditorPermission.canEdit(actor)) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
      }

      OperationRegistry.Decision decision = this.owner.operations.confirm(actor.id(), tokenValue);
      if (decision instanceof OperationRegistry.Rejected rejected) {
         this.owner.debug("editor confirm rejected: " + rejected.message());
         return this.owner.refused(source, Messages.render(source, rejected.text()));
      }

      // A privileged/destructive change is confirmed twice: the first press re-shows the diff and flow with a NEW
      // token and asks again, so the step-one token can never be replayed as the second confirmation.
      if (decision instanceof OperationRegistry.Advanced advanced) {
         OperationRegistry.Pending waiting = advanced.pending();
         this.owner.debug("editor confirmation advanced to step 2: action=" + waiting.action());
         if (EditorCommand.pages(source)) {
            return this.owner.screens.again(source);
         }

         source.sendMessage(
            Usefuls.PREFIX
               .append(Component.text(EditorCommand.tr(source, "chat.editor.op.secondRequired", "action", waiting.action()), NamedTextColor.YELLOW))
         );
         this.owner.sendDiff(source, waiting.session());
         this.owner.sendFlow(source, waiting.session());
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.editor.op.confirmStep2") + " ", NamedTextColor.WHITE)
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.confirmSave") + "]", EditorCommand.ROOT + " confirm " + waiting.token().value(), EditorCommand.tr(source, "chat.editor.op.confirmHover")))
               .append(Component.text("  ", NamedTextColor.WHITE))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.cancel") + "]", EditorCommand.ROOT + " cancel " + waiting.token().value(), EditorCommand.tr(source, "chat.editor.op.cancelHover")))
         );
         return 1;
      }

      OperationRegistry.Pending waiting = ((OperationRegistry.Confirmed) decision).pending();
      DraftSession session = waiting.session();
      if (DraftInspector.hasPrivilegedActions(session.document()) && !EditorPermission.canUsePrivileged(actor)) {
         return this.owner.refused(
            source,
            EditorCommand.tr(source, "chat.editor.op.needsPrivileged", "permission", EditorPermission.PRIVILEGED)
         );
      }

      ManagedFileWriter.Outcome outcome;
      try {
         outcome = this.owner.browser.service().save(actor, session, waiting.confirmation());
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.refused(source, Messages.render(source, e));
      }

      if (!outcome.saved()) {
         this.owner.debug("editor operation save failed: action=" + waiting.action());
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.op.notSaved", "action", waiting.action(), "reason", Messages.render(source, outcome.errorText())));
      }

      this.owner.debug("editor operation saved: action=" + waiting.action());
      if (EditorCommand.pages(source)) {
         return this.owner.screens.saved(source, session, outcome);
      }

      String backup = outcome.backup() == null ? EditorCommand.tr(source, "chat.editor.op.noBackupNewFile") : outcome.backup();
      String counts = outcome.report() == null ? "" : " " + EditorCommand.tr(source, "chat.editor.op.loaded", "commands", outcome.report().loaded(), "triggers", outcome.report().triggers());
      Component savedMessage = Usefuls.PREFIX
         .append(Component.text(EditorCommand.tr(source, "chat.editor.op.saved", "action", waiting.action()), NamedTextColor.GREEN))
         .append(Component.text(" " + EditorCommand.tr(source, "chat.editor.backup", "backup", backup) + counts, NamedTextColor.GRAY));
      if (outcome.warning() != null) {
         savedMessage = savedMessage.append(Component.text(" " + EditorCommand.tr(source, "chat.editor.warning", "warning", Messages.render(source, outcome.warningText())), NamedTextColor.YELLOW));
      }
      source.sendMessage(savedMessage);

      if (outcome.report() != null && !outcome.report().problems().entries().isEmpty()) {
         for (var entry : outcome.report().problems().entries()) {
            source.sendMessage(Component.text("  " + (entry.level() == com.bachcter.velocityconduit.util.Problems.Level.ERROR ? "ERROR " : "WARN ") + Messages.render(source, entry), entry.level() == com.bachcter.velocityconduit.util.Problems.Level.ERROR ? NamedTextColor.RED : NamedTextColor.YELLOW));
         }
      }

      return 1;
   }

   int cancel(CommandSource source, String tokenValue) {
      EditorActor actor = this.owner.actor(source);
      if (!EditorPermission.canBrowse(actor)) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
      }

      if (!EditorPermission.canEdit(actor)) {
         return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
      }

      OperationRegistry.Decision decision = this.owner.operations.cancel(actor.id(), tokenValue);
      if (decision instanceof OperationRegistry.Cancelled cancelled) {
         boolean discarded = this.discard(actor, cancelled.pending().session());
         this.owner.debug("editor cancel accepted: action=" + cancelled.pending().action() + ", draftDiscarded=" + discarded);
         if (EditorCommand.pages(source)) {
            return this.owner.screens.dropped(source, cancelled.pending().session().target(), discarded);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(EditorCommand.tr(source, discarded ? "chat.editor.draft.discarded" : "chat.editor.draft.nothingToDiscard"), discarded ? NamedTextColor.WHITE : NamedTextColor.GRAY)
            )
         );
         return 1;
      }

      // No matching operation token: a draft with no pending operation can still be cancelled by the [Cancel] button
      // in the drafts view, whose token is the draft's own (revision-bound) cancel token.
      UUID draftToken = parseUuid(tokenValue);
      DraftSession session = draftToken == null ? null : this.owner.drafts(actor).stream().filter(one -> one.acceptsCancel(draftToken)).findFirst().orElse(null);
      if (session != null) {
         boolean discarded = this.discard(actor, session);
         if (EditorCommand.pages(source)) {
            return this.owner.screens.dropped(source, session.target(), discarded);
         }

         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(EditorCommand.tr(source, discarded ? "chat.editor.draft.discarded" : "chat.editor.draft.nothingToDiscard"), discarded ? NamedTextColor.WHITE : NamedTextColor.GRAY)
            )
         );
         return 1;
      }

      if (decision instanceof OperationRegistry.Rejected rejected) {
         this.owner.debug("editor cancel rejected: " + rejected.message());
         return this.owner.refused(source, Messages.render(source, rejected.text()));
      }

      this.owner.debug("editor cancel rejected: no operation matched the supplied cancel value");
      return this.owner.refused(source, EditorCommand.tr(source, "chat.editor.nothingToCancel"));
   }

   private boolean discard(EditorActor actor, DraftSession session) {
      try {
         return this.owner.browser.discard(actor, session);
      } catch (EditorService.EditorPermissionException e) {
         return false;
      }
   }

   private static UUID parseUuid(String text) {
      try {
         return UUID.fromString(text);
      } catch (IllegalArgumentException | NullPointerException e) {
         return null;
      }
   }
}
