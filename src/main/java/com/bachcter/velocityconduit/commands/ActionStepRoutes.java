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
                        return kind == null ? 1 : this.form(context.getSource(), kind, StringArgumentType.getString(context, "name"));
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
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.applyCommandForm(actor, kind, name, parsed.type(), coerceAll(parsed.fields())),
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

      return this.setField(
         context.getSource(),
         this.owner.actor(context.getSource()),
         kind,
         StringArgumentType.getString(context, "name"),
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
                        return kind == null ? 1 : this.actions(context.getSource(), kind, StringArgumentType.getString(context, "name"), slotPart(rawKind));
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

   // ---- M43d: what an action has inside it ------------------------------------------------------------

   /** {@code action branch <kind> <name> <index> add | copy N | delete N | up N | down N | weight N x | if N conditions}. */
   private int actionBranch(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String rawKind = StringArgumentType.getString(context, "kind");
      DraftTarget.Kind kind = this.owner.parseKind(source, kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      String[] words = StringArgumentType.getString(context, "change").trim().split("\\s+", 3);
      String what = words[0].toLowerCase(Locale.ROOT);
      int number = words.length > 1 && words[1].matches("\\d{1,6}") ? Integer.parseInt(words[1]) : 0;
      String rest = words.length > 2 ? words[2] : "";
      EditorBrowser.ActionRow row = this.rowAt(source, kind, name, slotPart(rawKind), index);
      if (row != null && !row.pieces().isEmpty()) {
         return this.changePiece(source, kind, name, rawKind, index, row, what, number);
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
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.branch.usage", "command", this.owner.commandRoot(source) + " action branch " + rawKind + " " + name + " " + index));
      }

      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> this.owner.browser.changeBranch(actor, kind, name, "", slotPart(rawKind), index, change),
         EditorCommand.tr(source, "chat.editor.op.changeBranch", "number", index + 1, "name", name), what.equals("delete"));
   }

   /** M44a: takes away or moves an item of a menu or a part of a dialog. What is in it is edited in Weditor. */
   private int changePiece(CommandSource source, DraftTarget.Kind kind, String name, String rawKind, int index, EditorBrowser.ActionRow row, String what, int number) {
      Map.Entry<String, Object> only = row.pieces().entrySet().iterator().next();
      List<Object> pieces = new ArrayList<>(only.getValue() instanceof List<?> list ? list : List.of());
      int to = what.equals("up") ? number - 2 : what.equals("down") ? number : number - 1;
      if (!List.of("delete", "up", "down").contains(what) || number < 1 || number > pieces.size() || to < 0 || to >= pieces.size()) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.piece.usage", "command", this.owner.commandRoot(source) + " action branch " + rawKind + " " + name + " " + index));
      }

      Object moved = pieces.remove(number - 1);
      if (!what.equals("delete")) {
         pieces.add(to, moved);
      }

      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> this.owner.browser.editAction(actor, kind, name, slotPart(rawKind), index, null, Map.of(only.getKey(), pieces)),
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

   /** The lists inside an action, each with a button that opens it, and for branches those that change them. */
   private void partLines(CommandSource source, DraftTarget.Kind kind, String name, String key, EditorBrowser.ActionRow row, boolean canEdit) {
      String place = kind.name().toLowerCase(Locale.ROOT) + "." + key + "." + (row.index() + 1) + ".";
      String branch = EditorCommand.ROOT + " action branch " + actionKindText(kind, key) + " " + name + " " + row.index() + " ";
      boolean console = source instanceof ConsoleCommandSource;
      this.pieceLines(source, name, place, branch, row, canEdit);
      List<EditorBrowser.RowPart> lists = row.parts().stream().filter(part -> !row.pieces().containsKey(part.key())).toList();
      long branches = lists.stream().filter(part -> part.number() > 0).count();
      for (EditorBrowser.RowPart part : lists) {
         String open = (console ? this.owner.commandRoot(source) : EditorCommand.ROOT) + " actions " + place + part.path() + " " + name;
         Component line = Component.text("  ").append(Component.text(partWords(source, row, part), NamedTextColor.AQUA))
            .append(Component.text(" · " + EditorCommand.tr(source, "chat.editor.branch.count", "count", part.rows().size()) + " ", NamedTextColor.GRAY));
         if (console) {
            source.sendMessage(line.append(Component.text(open, NamedTextColor.DARK_GRAY)));
            continue;
         }

         line = line.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.actions") + "]", open, EditorCommand.tr(source, "chat.editor.actions.openListHover")));
         if (canEdit && part.number() > 0) {
            String own = part.conditions() != null ? "if " : "weight ";
            String typed = part.conditions() != null ? ChatBox.typedConditions(part.conditions()) : part.weight();
            line = line.append(Component.text(" "))
               .append(EditorCommand.suggestButton("[" + own.trim() + "]", ChatBox.with(branch + own + part.number() + " ", typed), EditorCommand.tr(source, part.conditions() != null ? "chat.editor.branch.ifHover" : "chat.editor.branch.weightHover")));
            if (part.number() > 1) {
               line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", branch + "up " + part.number(), EditorCommand.tr(source, "chat.editor.branch.upHover")));
            }
            if (part.number() < branches) {
               line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", branch + "down " + part.number(), EditorCommand.tr(source, "chat.editor.branch.downHover")));
            }
            if (branches > 1) {
               line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[✕]", branch + "delete " + part.number(), EditorCommand.tr(source, "chat.editor.branch.deleteHover")).color(NamedTextColor.RED));
            }
         }

         source.sendMessage(line);
      }

      if (canEdit && branches > 0 && !console) {
         source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[+ " + EditorCommand.tr(source, "chat.editor.branch.add") + "]", branch + "add", EditorCommand.tr(source, "chat.editor.branch.addHover"))));
      }
   }

   /**
    * M44a: the items of a menu or the parts of a dialog, each by its name. Items without actions stand together in one line: a
    * menu can have fifty, and there is nothing else to say about them here.
    */
   private void pieceLines(CommandSource source, String name, String place, String branch, EditorBrowser.ActionRow row, boolean canEdit) {
      boolean console = source instanceof ConsoleCommandSource;
      String root = (console ? this.owner.commandRoot(source) : EditorCommand.ROOT) + " actions " + place;
      for (Map.Entry<String, Object> group : row.pieces().entrySet()) {
         List<?> pieces = group.getValue() instanceof List<?> list ? list : List.of();
         boolean items = group.getKey().equals("items");
         Component quiet = Component.text("  " + EditorCommand.tr(source, "chat.editor.piece.quiet") + " ", NamedTextColor.GRAY);
         boolean anyQuiet = false;
         for (int at = 0; at < pieces.size(); at++) {
            if (!(pieces.get(at) instanceof Map<?, ?> piece)) {
               continue;
            }

            String words = ChatBox.piece(source, group.getKey(), at + 1, piece);
            String open = root + group.getKey() + "." + (at + 1) + ".actions " + name;
            int count = piece.get("actions") instanceof List<?> list ? list.size() : 0;
            if (items && count == 0 && !console) {
               quiet = quiet.append(EditorCommand.control(source, "[" + words + "]", open, EditorCommand.tr(source, "chat.editor.piece.quietHover"))).append(Component.text(" "));
               anyQuiet = true;
               continue;
            }

            Component line = Component.text("  ").append(Component.text(words, NamedTextColor.AQUA));
            if (ChatBox.pressed(group.getKey(), piece)) {
               line = line.append(Component.text(" · " + EditorCommand.tr(source, "chat.editor.branch.count", "count", count) + " ", NamedTextColor.GRAY));
               line = line.append(console ? Component.text(open, NamedTextColor.DARK_GRAY)
                  : EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.actions") + "]", open, EditorCommand.tr(source, "chat.editor.actions.openListHover")));
            }

            if (canEdit && !console) {
               if (!items && at > 0) {
                  line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", branch + "up " + (at + 1), EditorCommand.tr(source, "chat.editor.piece.upHover")));
               }
               if (!items && at + 1 < pieces.size()) {
                  line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", branch + "down " + (at + 1), EditorCommand.tr(source, "chat.editor.piece.downHover")));
               }
               if (pieces.size() > 1) {
                  line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[✕]", branch + "delete " + (at + 1), EditorCommand.tr(source, "chat.editor.piece.deleteHover")).color(NamedTextColor.RED));
               }
            }

            source.sendMessage(line);
         }

         if (anyQuiet) {
            source.sendMessage(quiet);
         }
      }
   }

   // ---- M13F F4.2 / F4.3: console_command steps and one-level subcommands -----------------------------

   LiteralArgumentBuilder<CommandSource> steps() {
      return LiteralArgumentBuilder.<CommandSource>literal("steps")
         .then(this.owner.nameArg().executes(context -> this.steps(context.getSource(), StringArgumentType.getString(context, "name"))));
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

   private int steps(CommandSource source, String name) {
      EditorBrowser.View view = this.owner.browser.stepList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name);
      if (!(view instanceof EditorBrowser.StepList list)) {
         return this.owner.failure(source, view);
      }

      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.steps.heading", "name", list.entry().name(), "count", list.steps().size()), NamedTextColor.GOLD))
      );
      if (!(source instanceof ConsoleCommandSource)) {
         return this.stepScreen(source, list);
      }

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

   /** Edit, move-up and move-down buttons for one row of a list the admin can change. */
   private Component rowButtons(CommandSource source, String showCommand, String moveBase, boolean canEdit, boolean first, boolean last) {
      Component line = Component.text(" ")
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.edit") + "]", showCommand, EditorCommand.tr(source, "chat.editor.items.editHover")));
      if (canEdit && !first) {
         line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", moveBase + " up", EditorCommand.tr(source, "chat.editor.items.upHover")));
      }

      if (canEdit && !last) {
         line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", moveBase + " down", EditorCommand.tr(source, "chat.editor.items.downHover")));
      }

      return line;
   }

   /** Copy, Delete and move buttons for one entry's own screen. */
   private Component itemButtons(CommandSource source, String copyCommand, String deleteCommand, String moveBase, boolean first, boolean last) {
      Component line = Component.text("  ");
      if (copyCommand != null) {
         line = line.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.copy") + "]", copyCommand, EditorCommand.tr(source, "chat.editor.items.copyHover"))).append(Component.text(" "));
      }

      line = line.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.delete") + "]", deleteCommand, EditorCommand.tr(source, "chat.editor.items.deleteHover")).color(NamedTextColor.RED));
      if (!first) {
         line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", moveBase + " up", EditorCommand.tr(source, "chat.editor.items.upHover")));
      }

      if (!last) {
         line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", moveBase + " down", EditorCommand.tr(source, "chat.editor.items.downHover")));
      }

      return line;
   }

   private int stepScreen(CommandSource source, EditorBrowser.StepList list) {
      String name = list.entry().name();
      String base = EditorCommand.ROOT + " step ";
      List<EditorBrowser.StepRow> rows = list.steps();
      if (rows.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
      }

      for (int i = 0; i < rows.size(); i++) {
         EditorBrowser.StepRow row = rows.get(i);
         String command = row.fields().getOrDefault("command", "");
         Component text = Component.text(EditorCommand.flowCut(command.isBlank() ? "-" : command, false), NamedTextColor.WHITE)
            .hoverEvent(HoverEvent.showText(Component.text(
               EditorCommand.tr(source, "chat.editor.steps.rowHover", "executes", row.fields().getOrDefault("executes-on", "?"), "runs", row.fields().getOrDefault("runs-on", "?")), NamedTextColor.GRAY
            )));
         source.sendMessage(
            Component.text("  " + row.key() + "  ", NamedTextColor.DARK_GRAY).append(text)
               .append(this.rowButtons(source, base + "show " + name + " " + row.key(), base + "move " + name + " " + row.key(), list.canEditHere(), i == 0, i == rows.size() - 1))
         );
      }

      if (list.canEditHere()) {
         source.sendMessage(
            Component.text("  ").append(
               EditorCommand.suggestButton("[" + EditorCommand.tr(source, "chat.button.addStep") + "]", base + "add " + name + " executes-on=console runs-on=velocity command=", EditorCommand.tr(source, "chat.editor.steps.addHover"))
            )
         );
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      source.sendMessage(this.backToDefinition(source, DraftTarget.Kind.COMMAND, name));
      return 1;
   }

   /** {@code step show <name> <key>}: one step as key: value lines with its own buttons. */
   private int stepShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String name = StringArgumentType.getString(context, "name");
      String key = StringArgumentType.getString(context, "key");
      EditorBrowser.View view = this.owner.browser.stepList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name);
      if (!(view instanceof EditorBrowser.StepList list)) {
         return this.owner.failure(source, view);
      }

      int position = -1;
      for (int i = 0; i < list.steps().size(); i++) {
         if (list.steps().get(i).key().equals(key)) {
            position = i;
         }
      }

      if (position < 0) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.steps.noSuch", "name", name, "key", key));
      }

      EditorBrowser.StepRow row = list.steps().get(position);
      String base = EditorCommand.ROOT + " step ";
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.steps.itemHeading", "key", key, "name", name), NamedTextColor.GOLD)));
      for (String field : List.of("executes-on", "runs-on", "command")) {
         source.sendMessage(this.actionField(source, field, row.fields().getOrDefault(field, ""), EditorCommand.tr(source, switch (field) {
            case "executes-on" -> "chat.editor.steps.fieldHelp.executesOn";
            case "runs-on" -> "chat.editor.steps.fieldHelp.runsOn";
            default -> "chat.editor.steps.fieldHelp.command";
         }), base + "edit " + name + " " + key + " " + field + "=", row.fields().getOrDefault(field, ""), list.canEditHere()));
      }

      for (String foreign : row.foreignFields()) {
         source.sendMessage(Component.text("  " + foreign + " (" + EditorCommand.tr(source, "chat.editor.extraKept") + ")", NamedTextColor.DARK_GRAY));
      }

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else if (source instanceof ConsoleCommandSource) {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " step edit|copy|delete|move " + name + " " + key + " ...", NamedTextColor.DARK_GRAY));
      } else {
         source.sendMessage(this.itemButtons(source, base + "copy " + name + " " + key, base + "delete " + name + " " + key, base + "move " + name + " " + key, position == 0, position == list.steps().size() - 1));
      }

      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.list") + "]", EditorCommand.ROOT + " steps " + name, EditorCommand.tr(source, "chat.editor.actions.backListHover")))
      );
      return 1;
   }

   private int subScreen(CommandSource source, EditorBrowser.SubcommandList list) {
      String name = list.entry().name();
      String base = EditorCommand.ROOT + " sub ";
      List<EditorBrowser.SubcommandRow> rows = list.children();
      if (rows.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
      }

      for (int i = 0; i < rows.size(); i++) {
         EditorBrowser.SubcommandRow row = rows.get(i);
         Component line = Component.text("  ", NamedTextColor.WHITE)
            .append(Component.text(row.name(), NamedTextColor.GOLD))
            .append(Component.text(" " + (row.type().isBlank() ? "(" + EditorCommand.tr(source, "chat.editor.noType") + ")" : row.type()), NamedTextColor.GRAY))
            .append(this.rowButtons(source, base + "show " + name + " " + row.name(), base + "move " + name + " " + row.name(), list.canEditHere(), i == 0, i == rows.size() - 1));
         source.sendMessage(line);
      }

      if (list.canEditHere()) {
         source.sendMessage(
            Component.text("  ").append(
               EditorCommand.suggestButton("[" + EditorCommand.tr(source, "chat.button.addSub") + "]", base + "add " + name + " ", EditorCommand.tr(source, "chat.editor.subs.addHover", "name", name, "types", String.join(", ", list.types())))
            )
         );
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      source.sendMessage(this.backToDefinition(source, DraftTarget.Kind.COMMAND, name));
      return 1;
   }

   /** {@code sub show <name> <child>}: one subcommand, its fields as key: value lines and its own buttons. */
   private int subShow(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      CommandSource source = context.getSource();
      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      EditorBrowser.View view = this.owner.browser.subcommandList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name);
      if (!(view instanceof EditorBrowser.SubcommandList list)) {
         return this.owner.failure(source, view);
      }

      int position = -1;
      for (int i = 0; i < list.children().size(); i++) {
         if (list.children().get(i).name().equals(child)) {
            position = i;
         }
      }

      if (position < 0) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.subs.noSuch", "name", name, "child", child));
      }

      EditorBrowser.SubcommandRow row = list.children().get(position);
      String base = EditorCommand.ROOT + " sub ";
      String editPrefix = base + "edit " + name + " " + child + " ";
      source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.subs.itemHeading", "child", child, "name", name), NamedTextColor.GOLD)));
      source.sendMessage(this.actionField(source, "type", row.type(), EditorCommand.tr(source, "chat.editor.actions.typeHover"), editPrefix, row.type(), list.canEditHere()));
      EditorBrowser.CommandForm form = this.owner.browser.commandForm(this.owner.actor(source), name, child) instanceof EditorBrowser.CommandForm one ? one : null;
      for (var field : row.fields().entrySet()) {
         EditorBrowser.FormField noText = form == null ? null : form.fields().stream().filter(one -> one.key().equals(field.getKey()) && !one.kind().textEditable()).findFirst().orElse(null);
         if (noText != null) {
            source.sendMessage(this.actionField(source, field.getKey(), this.formValue(source, name, child, form, noText), "", "", null, false));
            continue;
         }

         source.sendMessage(this.actionField(source, field.getKey(), field.getValue(), EditorCommand.tr(source, "chat.editor.subs.fieldHelp"), editPrefix + field.getKey() + "=", field.getValue(), list.canEditHere()));
      }

      if (!row.inactive().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.subs.inactive", "fields", String.join(", ", row.inactive())), NamedTextColor.DARK_GRAY));
      }

      if (!row.foreignFields().isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.keeps", "fields", String.join(", ", row.foreignFields())), NamedTextColor.DARK_GRAY));
      }

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else if (source instanceof ConsoleCommandSource) {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " sub edit|rename|delete|move " + name + " " + child + " ...", NamedTextColor.DARK_GRAY));
      } else {
         Component buttons = Component.text("  ")
            .append(EditorCommand.promptButton("[" + EditorCommand.tr(source, "chat.button.rename") + "]", base + "rename " + name + " " + child, EditorCommand.tr(source, "chat.editor.row.renameHover")))
            .append(Component.text(" "))
            .append(EditorCommand.promptButton("[" + EditorCommand.tr(source, "chat.button.setField") + "]", editPrefix.trim(), EditorCommand.tr(source, "chat.editor.subs.setFieldHover")));
         source.sendMessage(buttons);
         source.sendMessage(this.itemButtons(source, null, base + "delete " + name + " " + child, base + "move " + name + " " + child, position == 0, position == list.children().size() - 1));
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
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.addStep(actor, DraftTarget.Kind.COMMAND, name, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.addStep", "name", name));
   }

   private int stepEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editStep(actor, DraftTarget.Kind.COMMAND, name, key, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.editStep", "key", key, "name", name)
      );
   }

   private int stepDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = StringArgumentType.getString(context, "name");
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.deleteStep(actor, DraftTarget.Kind.COMMAND, name, key), EditorCommand.tr(context.getSource(), "chat.editor.op.deleteStep", "key", key, "name", name), true
      );
   }

   private int stepCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = StringArgumentType.getString(context, "name");
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.copyStep(actor, DraftTarget.Kind.COMMAND, name, key), EditorCommand.tr(context.getSource(), "chat.editor.op.copyStep", "key", key, "name", name)
      );
   }

   private int stepMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String name = StringArgumentType.getString(context, "name");
      String key = StringArgumentType.getString(context, "key");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveStep(actor, DraftTarget.Kind.COMMAND, name, key, delta),
         EditorCommand.tr(context.getSource(), delta < 0 ? "chat.editor.op.moveStepUp" : "chat.editor.op.moveStepDown", "key", key, "name", name)
      );
   }

   LiteralArgumentBuilder<CommandSource> subcommands() {
      return LiteralArgumentBuilder.<CommandSource>literal("subcommands")
         .then(this.owner.nameArg().executes(context -> this.subcommands(context.getSource(), StringArgumentType.getString(context, "name"))));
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

   private int subcommands(CommandSource source, String name) {
      EditorBrowser.View view = this.owner.browser.subcommandList(this.owner.actor(source), DraftTarget.Kind.COMMAND, name);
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

      if (!(source instanceof ConsoleCommandSource)) {
         return this.subScreen(source, list);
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

   private int subAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(StringArgumentType.getString(context, "fields"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      String type = StringArgumentType.getString(context, "type");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.addSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, type, fields),
         EditorCommand.tr(context.getSource(), "chat.editor.op.addSub", "child", child, "name", name)
      );
   }

   private int subEdit(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      ActionFields.Parsed parsed;
      try {
         parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, parsed.type(), parsed.fields()),
         EditorCommand.tr(context.getSource(), "chat.editor.op.editSub", "child", child, "name", name)
      );
   }

   private int subRename(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      String to = StringArgumentType.getString(context, "to");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.renameSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, to),
         EditorCommand.tr(context.getSource(), "chat.editor.op.renameSub", "child", child, "name", name, "to", to)
      );
   }

   private int subDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.deleteSubcommand(actor, DraftTarget.Kind.COMMAND, name, child),
         EditorCommand.tr(context.getSource(), "chat.editor.op.deleteSub", "child", child, "name", name), true
      );
   }

   private int subMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String name = StringArgumentType.getString(context, "name");
      String child = StringArgumentType.getString(context, "child");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveSubcommand(actor, DraftTarget.Kind.COMMAND, name, child, delta),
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

   private int form(CommandSource source, DraftTarget.Kind kind, String name) {
      EditorBrowser.View view = this.owner.browser.commandForm(this.owner.actor(source), kind, name);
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
      boolean console = source instanceof ConsoleCommandSource;
      if (console) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.types", "types", String.join(", ", form.types())), NamedTextColor.GRAY));
      }

      for (EditorBrowser.FormField field : form.fields()) {
         String stands = this.formValue(source, name, "", form, field);
         boolean unset = stands.isBlank();
         String value = unset ? "(" + EditorCommand.tr(source, "chat.editor.unset") + ")" : stands;
         if (!console) {
            // The help is the hover and the field name is the click target, so the screen stays key: value.
            boolean conditions = field.kind() == FieldKind.CONDITION_TREE;
            String set = EditorCommand.ROOT + " set command " + form.entry().name() + " " + field.key() + " ";
            String typed = conditions ? ChatBox.typedConditions(form.conditions()) : field.key().equals("type") ? form.type() : field.value();
            String screen = switch (field.key()) {
               case "actions" -> EditorCommand.ROOT + " actions command " + form.entry().name();
               case "to-run" -> EditorCommand.ROOT + " steps " + form.entry().name();
               default -> null;
            };
            String how = field.kind().textEditable() || conditions ? ChatBox.hint(source, set, typed, unset) + (conditions ? "\n" + EditorCommand.tr(source, "chat.editor.branch.ifHover") : "")
               : EditorCommand.tr(source, screen != null ? "chat.editor.form.openHover" : "chat.editor.form.structuredHover");
            Component line = Component.text("  " + field.key() + (field.required() && unset ? " *" : "") + ": ", NamedTextColor.AQUA)
               .append(Component.text(value, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE))
               .hoverEvent(HoverEvent.showText(Component.text(Messages.text(source, field.help()) + (form.canEditHere() ? "\n" + how : ""), NamedTextColor.GRAY)));
            if (form.canEditHere() && (field.kind().textEditable() || conditions)) {
               line = line.clickEvent(ClickEvent.suggestCommand(ChatBox.with(set, typed)));
            } else if (form.canEditHere() && screen != null) {
               line = line.clickEvent(ClickEvent.runCommand(screen));
            }

            source.sendMessage(line);
            continue;
         }

         source.sendMessage(
            Component.text("  " + field.key() + (field.required() ? " *" : "") + ": ", NamedTextColor.AQUA)
               .append(Component.text(value, NamedTextColor.WHITE))
               .append(Component.text("  " + Messages.text(source, field.help()), NamedTextColor.DARK_GRAY))
         );
      }

      if (form.capabilities().contains("step_list") && console) {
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
      boolean subcommands = false;
      if (kind == DraftTarget.Kind.COMMAND && this.owner.browser.partList(this.owner.actor(source), name) instanceof EditorBrowser.PartList parts && !parts.parts().isEmpty()) {
         subcommands = parts.parts().stream().anyMatch(part -> !part.part().startsWith("#"));
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.form.ways"), NamedTextColor.GRAY));
         List<EditorBrowser.PartRow> rows = parts.parts();
         for (EditorBrowser.PartRow part : rows.subList(0, Math.min(rows.size(), WAYS_SHOWN))) {
            source.sendMessage(Component.text("    " + part.line(), part.enabled() ? NamedTextColor.WHITE : NamedTextColor.DARK_GRAY));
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
      } else if (!console) {
         Component buttons = Component.text("  ");
         if (form.capabilities().contains("action_list")) {
            buttons = buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.actions") + "]", EditorCommand.ROOT + " actions command " + form.entry().name(), EditorCommand.tr(source, "chat.editor.form.actionsHover"))).append(Component.text(" "));
         }

         if (form.capabilities().contains("step_list")) {
            buttons = buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.steps") + "]", EditorCommand.ROOT + " steps " + form.entry().name(), EditorCommand.tr(source, "chat.editor.form.stepsHover"))).append(Component.text(" "));
         }

         if (subcommands) {
            buttons = buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.subcommands") + "]", EditorCommand.ROOT + " subcommands " + form.entry().name(), EditorCommand.tr(source, "chat.editor.form.subcommandsHover"))).append(Component.text(" "));
         }

         buttons = buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.flow") + "]", EditorCommand.ROOT + " flow command " + form.entry().name(), EditorCommand.tr(source, "chat.editor.flowmap.buttonHover"))).append(Component.text(" "));
         source.sendMessage(buttons.append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.show") + "]", EditorCommand.ROOT + " show command " + form.entry().name(), EditorCommand.tr(source, "chat.editor.form.showHover"))));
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

   private int setField(CommandSource source, EditorActor actor, DraftTarget.Kind kind, String name, String field, String raw, boolean clear) {
      if (clear) {
         return this.owner.operate(source, actor, () -> this.owner.browser.clearCommandField(actor, kind, name, field), EditorCommand.tr(source, "chat.editor.op.clearField", "field", field, "name", name));
      }

      Object value = field != null && field.trim().equalsIgnoreCase("conditions") ? ChatBox.conditions(raw) : coerce(field, raw);
      return this.owner.operate(source, actor, () -> this.owner.browser.setCommandField(actor, kind, name, field, value), EditorCommand.tr(source, "chat.editor.op.setField", "field", field, "name", name));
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

   private int actions(CommandSource source, DraftTarget.Kind kind, String name, String slot) {
      EditorBrowser.View view = this.owner.browser.actionListAt(this.owner.actor(source), kind, name, slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         return this.owner.failure(source, view);
      }

      if (!(source instanceof ConsoleCommandSource)) {
         return this.actionScreen(source, kind, list, slot);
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
         this.partLines(source, kind, name, this.listKey(kind, list, slot), row, false);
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
   private List<ActionTypeRegistry.Field> actionFields(String type) {
      List<ActionTypeRegistry.Field> fields = this.owner.browser.registries().actions().fieldsOf(type);
      return fields.isEmpty() && type.equals("delay") ? List.of(ActionTypeRegistry.DELAY_FIELD) : fields;
   }

   /** M43d: with those many types share: for whom it is, only if, and whether the next one waits. */
   private List<ActionTypeRegistry.Field> allFields(String type) {
      ActionTypeRegistry.Type registered = this.owner.browser.registries().actions().find(type);
      List<ActionTypeRegistry.Field> fields = new ArrayList<>(this.actionFields(type));
      fields.addAll(registered == null ? List.of(ActionTypeRegistry.IF_FIELD) : registered.commonFields());
      fields.removeIf(field -> field.kind() == FieldKind.ACTIONS || field.kind() == FieldKind.BRANCHES || field.kind() == FieldKind.PIECES); // they stand below, each with its button
      return fields;
   }

   /** Where a list stands: the place that was asked for when it is inside an action, else the key of its slot. */
   private String listKey(DraftTarget.Kind kind, EditorBrowser.ActionList list, String asked) {
      return asked != null && asked.indexOf('.') >= 0 ? asked : this.slotKey(kind, list.slot());
   }

   /** The action a list inside it belongs to, as the command that shows it; null for a slot. */
   private static String around(DraftTarget.Kind kind, String name, String key) {
      java.util.regex.Matcher last = java.util.regex.Pattern.compile("(.*?)\\.(\\d+)\\.(?:(?:branches|items|parts)\\.\\d+\\.)?[a-z_-]+").matcher(key);
      return last.matches() ? EditorCommand.ROOT + " action show " + actionKindText(kind, last.group(1)) + " " + name + " " + (Integer.parseInt(last.group(2)) - 1) : null;
   }

   /** The YAML key of a slot ({@code actions}, {@code on_failure}) from its id, which is what an action list carries. */
   private String slotKey(DraftTarget.Kind kind, String slotId) {
      return this.owner.browser.slotsOf(kind).stream().filter(slot -> slot.id().equals(slotId)).map(ActionSlotRegistry.Slot::key).findFirst().orElse("actions");
   }

   /** The kind part of the typed action commands: {@code trigger}, {@code trigger.on_failure}, {@code command}. */
   private static String actionKindText(DraftTarget.Kind kind, String slot) {
      String base = kind.name().toLowerCase(Locale.ROOT);
      return slot == null || slot.equals("actions") ? base : base + "." + slot;
   }

   private Component backToDefinition(CommandSource source, DraftTarget.Kind kind, String name) {
      String edit = kind == DraftTarget.Kind.COMMAND ? EditorCommand.ROOT + " form command " + name : EditorCommand.ROOT + " trigger " + name;
      return Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
         .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.edit") + "]", edit, EditorCommand.tr(source, "chat.editor.actions.backHover")));
   }

   /**
    * A player's action list: one short row per action with Edit and move buttons, a button per action type to add one,
    * and a switch between the trigger's lists. Each button runs the same typed command as before.
    */
   private int actionScreen(CommandSource source, DraftTarget.Kind kind, EditorBrowser.ActionList list, String asked) {
      String name = list.entry().name();
      String currentKey = this.listKey(kind, list, asked);
      String around = around(kind, name, currentKey);
      String kindText = actionKindText(kind, currentKey);
      String base = EditorCommand.ROOT + " action ";
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.actions.heading", "name", name, "count", list.entries().size()), NamedTextColor.GOLD))
      );
      if (kind == DraftTarget.Kind.COMMAND && !this.owner.browser.registries().commands().has(list.commandType(), CommandTypeRegistry.Capability.ACTION_LIST)) {
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.wrongType",
               "type", list.commandType().isBlank() ? EditorCommand.tr(source, "chat.editor.untyped") : list.commandType(),
               "listType", this.owner.browser.registries().commands().withCapability(CommandTypeRegistry.Capability.ACTION_LIST).stream().findFirst().orElse("sequence")), NamedTextColor.YELLOW)
         );
         source.sendMessage(this.backToDefinition(source, kind, name));
         return 1;
      }

      List<ActionSlotRegistry.Slot> slots = this.owner.browser.slotsOf(kind);
      if (slots.size() > 1 && around == null) {
         Component row = Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.listsLabel") + " ", NamedTextColor.GRAY);
         for (ActionSlotRegistry.Slot slot : slots) {
            String label = switch (slot.key()) {
               case "actions" -> EditorCommand.tr(source, "chat.button.actions");
               case "on_failure" -> EditorCommand.tr(source, "chat.button.onFail");
               case "on_error" -> EditorCommand.tr(source, "chat.button.onError");
               default -> slot.key();
            };
            boolean current = slot.key().equals(currentKey);
            row = row.append(current
               ? Component.text(label, NamedTextColor.WHITE, TextDecoration.BOLD)
               : EditorCommand.control(source, "[" + label + "]", EditorCommand.ROOT + " actions " + actionKindText(kind, slot.key()) + " " + name, EditorCommand.tr(source, "chat.editor.actions.openListHover")))
               .append(Component.text(" "));
         }

         source.sendMessage(row);
      }

      List<EditorBrowser.ActionRow> rows = list.entries();
      if (rows.isEmpty()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.flowmap.noAction"), NamedTextColor.GRAY));
      }

      for (EditorBrowser.ActionRow row : rows) {
         int index = row.index();
         Component line = Component.text("  " + (index + 1) + "  ", NamedTextColor.DARK_GRAY)
            .append(Component.text(EditorCommand.flowCut(actionRowText(row), false), NamedTextColor.WHITE))
            .append(Component.text(row.parts().isEmpty() ? " " : " · " + EditorCommand.tr(source, "chat.editor.branch.inside", "count", row.parts().stream().mapToInt(part -> part.rows().size()).sum()) + " ", NamedTextColor.GRAY))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.edit") + "]", base + "show " + kindText + " " + name + " " + index, EditorCommand.tr(source, "chat.editor.actions.editHover")));
         if (list.canEditHere()) {
            if (index > 0) {
               line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", base + "move " + kindText + " " + name + " " + index + " up", EditorCommand.tr(source, "chat.editor.actions.upHover")));
            }

            if (index + 1 < rows.size()) {
               line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", base + "move " + kindText + " " + name + " " + index + " down", EditorCommand.tr(source, "chat.editor.actions.downHover")));
            }
         }

         source.sendMessage(line);
      }

      if (list.canEditHere()) {
         Component add = Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.addLabel") + " ", NamedTextColor.GRAY);
         for (String type : list.types()) {
            List<ActionTypeRegistry.Field> fields = this.actionFields(type);
            String firstRequired = fields.stream().filter(ActionTypeRegistry.Field::required).map(ActionTypeRegistry.Field::key).findFirst().orElse(null);
            String described = fields.stream().map(field -> field.key() + (field.required() ? "*" : "")).collect(java.util.stream.Collectors.joining(", "));
            add = add
               .append(EditorCommand.suggestButton("[" + type + "]", base + "add " + kindText + " " + name + " " + type + (firstRequired == null ? " " : " " + firstRequired + "="), EditorCommand.tr(source, "chat.editor.actions.addHover", "type", type, "fields", described.isEmpty() ? "-" : described)))
               .append(Component.text(" "));
         }

         source.sendMessage(add);
      } else {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      }

      source.sendMessage(around == null ? this.backToDefinition(source, kind, name)
         : Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.editor.branch.around") + "]", around, EditorCommand.tr(source, "chat.editor.branch.aroundHover"))));
      return 1;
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

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorBrowser.View view = this.owner.browser.actionListAt(this.owner.actor(source), kind, name, slot);
      if (!(view instanceof EditorBrowser.ActionList list)) {
         return this.owner.failure(source, view);
      }

      EditorBrowser.ActionRow row = list.entries().stream().filter(entry -> entry.index() == index).findFirst().orElse(null);
      if (row == null) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.actions.noSuch", "name", name, "number", index + 1));
      }

      boolean console = source instanceof ConsoleCommandSource;
      String key = this.listKey(kind, list, slot);
      String kindText = actionKindText(kind, key);
      String base = EditorCommand.ROOT + " action ";
      String target = kindText + " " + name + " " + index;
      source.sendMessage(
         Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, "chat.editor.actions.itemHeading", "number", index + 1, "name", name, "type", row.type()), NamedTextColor.GOLD))
      );

      Map<String, String> values = new LinkedHashMap<>(row.fields());
      Map<String, String> typed = new LinkedHashMap<>(row.fields());
      row.conditions().forEach((field, conditions) -> {
         values.put(field, EditorBrowser.conditionWords(conditions));
         typed.put(field, ChatBox.typedConditions(conditions));
      });
      List<ActionTypeRegistry.Field> fields = this.allFields(row.type());
      List<ActionTypeRegistry.Field> empty = fields.stream().filter(field -> !field.required() && values.getOrDefault(field.key(), "").isBlank()).toList();
      boolean together = empty.size() > EMPTY_FIELDS_IN_LINES;
      List<String> shown = new ArrayList<>();
      String editPrefix = base + "edit " + target + " ";
      source.sendMessage(this.actionField(source, "type", row.type(), EditorCommand.tr(source, "chat.editor.actions.typeHover"), editPrefix, row.type(), list.canEditHere()));
      for (ActionTypeRegistry.Field field : fields) {
         shown.add(field.key());
         if (!together || !empty.contains(field)) {
            String value = values.getOrDefault(field.key(), "");
            source.sendMessage(this.actionField(source, field.key() + (field.required() ? " *" : ""), value, Messages.text(source, field.help()), editPrefix + field.key() + "=", typed.get(field.key()), list.canEditHere()));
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
         source.sendMessage(this.emptyFields(source, empty, editPrefix, !console && list.canEditHere()));
      }

      this.partLines(source, kind, name, key, row, list.canEditHere());

      if (!list.canEditHere()) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.readOnlyCommand"), NamedTextColor.YELLOW));
      } else if (console) {
         source.sendMessage(Component.text("  " + this.owner.commandRoot(source) + " action edit|copy|delete|move " + target + " ...", NamedTextColor.DARK_GRAY));
      } else {
         Component buttons = Component.text("  ")
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.copy") + "]", base + "copy " + target, EditorCommand.tr(source, "chat.editor.actions.copyHover")))
            .append(Component.text(" "))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.delete") + "]", base + "delete " + target, EditorCommand.tr(source, "chat.editor.actions.deleteHover")).color(NamedTextColor.RED));
         if (index > 0) {
            buttons = buttons.append(Component.text(" ")).append(EditorCommand.control(source, "[↑]", base + "move " + target + " up", EditorCommand.tr(source, "chat.editor.actions.upHover")));
         }

         if (index + 1 < list.entries().size()) {
            buttons = buttons.append(Component.text(" ")).append(EditorCommand.control(source, "[↓]", base + "move " + target + " down", EditorCommand.tr(source, "chat.editor.actions.downHover")));
         }

         source.sendMessage(buttons);
      }

      source.sendMessage(
         Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY)
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.list") + "]", EditorCommand.ROOT + " actions " + kindText + " " + name, EditorCommand.tr(source, "chat.editor.actions.backListHover")))
      );
      return 1;
   }

   /** What an action could say and does not, one after another: a line for each would push the rest out of the chat. */
   private Component emptyFields(CommandSource source, List<ActionTypeRegistry.Field> fields, String editPrefix, boolean canEdit) {
      Component all = Component.text("  " + EditorCommand.tr(source, "chat.editor.actions.emptyLabel") + " ", NamedTextColor.GRAY);
      if (!canEdit) {
         return all.append(Component.text(fields.stream().map(ActionTypeRegistry.Field::key).collect(java.util.stream.Collectors.joining(", ")), NamedTextColor.DARK_GRAY));
      }

      for (ActionTypeRegistry.Field field : fields) {
         String hover = Messages.text(source, field.help()) + "\n" + EditorCommand.tr(source, "chat.editor.form.fieldHover");
         all = all.append(EditorCommand.suggestButton("[" + field.key() + "]", editPrefix + field.key() + "=", hover)).append(Component.text(" "));
      }
      return all;
   }

   /**
    * One {@code key: value} line of an action: the help is the hover, the line is the click target for the edit.
    *
    * @param typed the value as one would type it, which comes into the chat box with the click; null when that is not possible
    */
   private Component actionField(CommandSource source, String label, String value, String help, String prefill, String typed, boolean canEdit) {
      String written = typed == null ? null : ChatBox.quoted(typed);
      boolean unset = value.isBlank();
      Component line = Component.text("  " + label + ": ", NamedTextColor.AQUA)
         .append(Component.text(unset ? "(" + EditorCommand.tr(source, "chat.editor.unset") + ")" : value, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE));
      if (source instanceof ConsoleCommandSource || !canEdit) {
         return line;
      }

      return line
         .hoverEvent(HoverEvent.showText(Component.text(help + "\n" + ChatBox.hint(source, prefill, written, unset), NamedTextColor.GRAY)))
         .clickEvent(ClickEvent.suggestCommand(ChatBox.with(prefill, written)));
   }

   private int actionAdd(com.mojang.brigadier.context.CommandContext<CommandSource> context, String pairs) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      Map<String, Object> fields;
      try {
         fields = ActionFields.parse(pairs);
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String name = StringArgumentType.getString(context, "name");
      String type = StringArgumentType.getString(context, "type");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.addAction(actor, kind, name, slot, type, this.typedFields(type, fields)), EditorCommand.tr(context.getSource(), "chat.editor.op.addAction", "type", type, "name", name));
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

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      ActionFields.Parsed parsed;
      try {
         parsed = ActionFields.parseEdit(StringArgumentType.getString(context, "changes"));
      } catch (EditorBrowser.EditorOperationException e) {
         return this.owner.error(context.getSource(), Messages.render(context.getSource(), e));
      }

      String resolvedType = parsed.type();
      Map<String, Object> fields = this.typedFields(resolvedType != null ? resolvedType : this.typeAt(context.getSource(), kind, name, slot, index), parsed.fields());
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.editAction(actor, kind, name, slot, index, resolvedType, fields), EditorCommand.tr(context.getSource(), "chat.editor.op.editAction", "index", shown(context.getSource(), index), "name", name)
      );
   }

   private String typeAt(CommandSource source, DraftTarget.Kind kind, String name, String slot, int index) {
      EditorBrowser.ActionRow row = this.rowAt(source, kind, name, slot, index);
      return row == null ? "" : row.type();
   }

   private EditorBrowser.ActionRow rowAt(CommandSource source, DraftTarget.Kind kind, String name, String slot, int index) {
      return this.owner.browser.actionListAt(this.owner.actor(source), kind, name, slot) instanceof EditorBrowser.ActionList list && index < list.entries().size() ? list.entries().get(index) : null;
   }

   private int actionCopy(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.duplicateAction(actor, kind, name, slot, index), EditorCommand.tr(context.getSource(), "chat.editor.op.copyAction", "index", shown(context.getSource(), index), "name", name)
      );
   }

   private int actionDelete(com.mojang.brigadier.context.CommandContext<CommandSource> context) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(context.getSource(), actor, () -> this.owner.browser.deleteAction(actor, kind, name, slot, index), EditorCommand.tr(context.getSource(), "chat.editor.op.deleteAction", "index", shown(context.getSource(), index), "name", name), true);
   }

   private int actionMove(com.mojang.brigadier.context.CommandContext<CommandSource> context, int delta) {
      String rawKind = StringArgumentType.getString(context, "kind");
      String slot = slotPart(rawKind);
      DraftTarget.Kind kind = this.owner.parseKind(context.getSource(), kindPart(rawKind));
      if (kind == null) {
         return 1;
      }

      String name = StringArgumentType.getString(context, "name");
      int index = IntegerArgumentType.getInteger(context, "index");
      EditorActor actor = this.owner.actor(context.getSource());
      return this.owner.operate(
         context.getSource(), actor, () -> this.owner.browser.moveAction(actor, kind, name, slot, index, delta), EditorCommand.tr(context.getSource(), delta < 0 ? "chat.editor.op.moveActionUp" : "chat.editor.op.moveActionDown", "index", shown(context.getSource(), index), "name", name)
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
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
      }

      if (!EditorPermission.canEdit(actor)) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
      }

      OperationRegistry.Decision decision = this.owner.operations.confirm(actor.id(), tokenValue);
      if (decision instanceof OperationRegistry.Rejected rejected) {
         this.owner.debug("editor confirm rejected: " + rejected.message());
         return this.owner.error(source, Messages.render(source, rejected.text()));
      }

      // A privileged/destructive change is confirmed twice: the first press re-shows the diff and flow with a NEW
      // token and asks again, so the step-one token can never be replayed as the second confirmation.
      if (decision instanceof OperationRegistry.Advanced advanced) {
         OperationRegistry.Pending waiting = advanced.pending();
         this.owner.debug("editor confirmation advanced to step 2: action=" + waiting.action());
         if (!(source instanceof ConsoleCommandSource)) {
            this.owner.reviewScreen(source, waiting.session(), waiting.action(), waiting.token().value(), 2, null);
            return 1;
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
         return this.owner.error(
            source,
            EditorCommand.tr(source, "chat.editor.op.needsPrivileged", "permission", EditorPermission.PRIVILEGED)
         );
      }

      ManagedFileWriter.Outcome outcome;
      try {
         outcome = this.owner.browser.service().save(actor, session, waiting.confirmation());
      } catch (EditorService.EditorPermissionException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      if (!outcome.saved()) {
         this.owner.debug("editor operation save failed: action=" + waiting.action());
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.op.notSaved", "action", waiting.action(), "reason", Messages.render(source, outcome.errorText())));
      }

      this.owner.debug("editor operation saved: action=" + waiting.action());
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

      if (!(source instanceof ConsoleCommandSource)) {
         DraftTarget.Kind savedKind = session.target().kind();
         source.sendMessage(
            Component.text("  ")
               .append(EditorCommand.control(source, "[" + EditorCommand.kindTitle(source, savedKind) + "]", EditorCommand.ROOT + " " + EditorCommand.pluralPath(savedKind), EditorCommand.tr(source, "chat.editor.backHover")))
               .append(Component.text(" "))
               .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.menu") + "]", EditorCommand.ROOT, EditorCommand.tr(source, "chat.editor.menu.backHover")))
         );
      }

      return 1;
   }

   int cancel(CommandSource source, String tokenValue) {
      EditorActor actor = this.owner.actor(source);
      if (!EditorPermission.canBrowse(actor)) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.noBrowsePermission", "permission", EditorPermission.BROWSE));
      }

      if (!EditorPermission.canEdit(actor)) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.editor.noEditPermission", "permission", EditorPermission.EDIT));
      }

      OperationRegistry.Decision decision = this.owner.operations.cancel(actor.id(), tokenValue);
      if (decision instanceof OperationRegistry.Cancelled cancelled) {
         boolean discarded = this.discard(actor, cancelled.pending().session());
         this.owner.debug("editor cancel accepted: action=" + cancelled.pending().action() + ", draftDiscarded=" + discarded);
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
         source.sendMessage(
            Usefuls.PREFIX.append(
               Component.text(EditorCommand.tr(source, discarded ? "chat.editor.draft.discarded" : "chat.editor.draft.nothingToDiscard"), discarded ? NamedTextColor.WHITE : NamedTextColor.GRAY)
            )
         );
         return 1;
      }

      if (decision instanceof OperationRegistry.Rejected rejected) {
         this.owner.debug("editor cancel rejected: " + rejected.message());
         return this.owner.error(source, Messages.render(source, rejected.text()));
      }

      this.owner.debug("editor cancel rejected: no operation matched the supplied cancel value");
      return this.owner.error(source, EditorCommand.tr(source, "chat.editor.nothingToCancel"));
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
