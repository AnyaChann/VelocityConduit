package com.bachcter.velocityconduit.commands;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.editor.ConditionProbe;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;

/** Routes carved out of the main chat dispatch for the M8d trigger editor. */
final class TriggerRoutes {
   private final EditorCommand owner;

   TriggerRoutes(EditorCommand owner) {
      this.owner = owner;
   }

   int triggerForm(CommandSource source, String name) {
      EditorActor actor = this.owner.actor(source);
      TriggerEditor editor;
      try {
         editor = this.owner.browser.trigger(actor, name);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.owner.error(source, Messages.render(source, e));
      }

      TriggerEditor.Form form = editor.form();
      if (!(source instanceof ConsoleCommandSource)) {
         return this.triggerScreen(source, name, form);
      }

      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.trigger.heading", "name", name), NamedTextColor.GOLD))
            .append(Component.text("  " + EditorCommand.tr(source, "chat.trigger.events", "events", form.events().isEmpty() ? "(" + EditorCommand.tr(source, "chat.editor.list.none") + ")" : String.join(", ", form.events())), NamedTextColor.AQUA))
            .append(Component.text("  " + EditorCommand.tr(source, "chat.trigger.scope", "scope", form.proxyWide() ? "proxy" : "player"), NamedTextColor.GRAY))
      );

      for (var entry : form.values().entrySet()) {
         source.sendMessage(Component.text("  " + entry.getKey() + ": ", NamedTextColor.AQUA).append(Component.text(entry.getValue(), NamedTextColor.WHITE)));
      }

      if (form.conditions() != null) {
         source.sendMessage(Component.text("  conditions: ", NamedTextColor.AQUA).append(Component.text(ConditionTree.describe(form.conditions()), NamedTextColor.WHITE)));
      }

      if (form.proxyConditions() != null) {
         source.sendMessage(Component.text("  proxy_conditions: ", NamedTextColor.AQUA).append(Component.text(ConditionTree.describe(form.proxyConditions()), NamedTextColor.WHITE)));
      }

      if (!form.hiddenFields().isEmpty()) {
         List<String> hidden = new ArrayList<>();
         for (TriggerSchema.Field field : form.hiddenFields()) {
            hidden.add(field.key);
         }

         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.trigger.notApplicable", "fields", String.join(", ", hidden)), NamedTextColor.DARK_GRAY));
      }

      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.trigger.editField") + " " + this.owner.commandRoot(source) + " trigger " + name + " set <field> <value>", NamedTextColor.GRAY));
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.trigger.conditions") + " " + this.owner.commandRoot(source) + " trigger " + name + " condition add <path> <type> <value> | remove <path> | group <path> <all|any|not> | clear", NamedTextColor.GRAY));
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.trigger.proxyConditions") + " " + this.owner.commandRoot(source) + " trigger " + name + " proxy add <path> online_players <value> | remove <path> | group <path> <all|any|not> | clear", NamedTextColor.GRAY));
      source.sendMessage(Component.text("  ").append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.flow") + "]", EditorCommand.ROOT + " flow trigger " + name, EditorCommand.tr(source, "chat.editor.flowmap.buttonHover"))));
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY).append(EditorCommand.control(source, "[" + EditorCommand.kindTitle(source, DraftTarget.Kind.TRIGGER) + "]", EditorCommand.ROOT + " triggers", EditorCommand.tr(source, "chat.editor.backHover"))));
      return 1;
   }

   /**
    * M14: a player's trigger editor. Every setting is one {@code key: value} line (help in the hover, click to type a
    * new value), conditions are a numbered list with Remove buttons, and the action lists are buttons, so no syntax has
    * to be remembered. The console keeps the typed form above.
    */
   private int triggerScreen(CommandSource source, String name, TriggerEditor.Form form) {
      String base = EditorCommand.ROOT + " trigger " + name;
      source.sendMessage(
         Usefuls.PREFIX
            .append(Component.text(EditorCommand.tr(source, "chat.trigger.heading", "name", name), NamedTextColor.GOLD))
            .append(Component.text("  " + EditorCommand.tr(source, "chat.trigger.scope", "scope", form.proxyWide() ? "proxy" : "player"), NamedTextColor.GRAY))
      );

      for (TriggerSchema.Field field : form.shownFields()) {
         if (field == TriggerSchema.Field.CONDITIONS || field == TriggerSchema.Field.PROXY_CONDITIONS) {
            continue;
         }

         String key = field.key;
         String stored = field == TriggerSchema.Field.ON ? String.join(", ", form.events())
            : field == TriggerSchema.Field.SCOPE ? form.scope() == null ? "" : form.scope()
            : form.values().getOrDefault(key, "");
         boolean unset = stored.isBlank();
         String hover = TriggerSchema.help(field) + "\n" + ChatBox.hint(source, base + " set " + key + " ", stored, unset);
         Component line = Component.text("  " + key + ": ", NamedTextColor.AQUA)
            .append(Component.text(unset ? "(" + EditorCommand.tr(source, "chat.editor.unset") + ")" : stored, unset ? NamedTextColor.DARK_GRAY : NamedTextColor.WHITE))
            .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)))
            .clickEvent(ClickEvent.suggestCommand(ChatBox.with(base + " set " + key + " ", stored)));
         if (field == TriggerSchema.Field.ONCE) {
            boolean on = stored.equalsIgnoreCase("true");
            line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.toggle") + "]", base + " set once " + !on, EditorCommand.tr(source, "chat.trigger.toggleHover")));
         } else if (field == TriggerSchema.Field.SCOPE && !form.events().isEmpty()) {
            String other = form.proxyWide() ? "player" : "proxy";
            line = line.append(Component.text(" ")).append(EditorCommand.control(source, "[" + other + "]", base + " set scope " + other, EditorCommand.tr(source, "chat.trigger.scopeHover", "scope", other)));
         }

         source.sendMessage(line);
      }

      boolean showPlayer = form.shownFields().contains(TriggerSchema.Field.CONDITIONS);
      boolean showProxy = form.shownFields().contains(TriggerSchema.Field.PROXY_CONDITIONS);
      if (showPlayer) {
         this.conditionBlock(source, base, "condition", false, form.conditions());
      }

      if (showProxy) {
         this.conditionBlock(source, base, "proxy", true, form.proxyConditions());
      }

      if (!form.hiddenFields().isEmpty()) {
         List<String> hidden = new ArrayList<>();
         for (TriggerSchema.Field field : form.hiddenFields()) {
            hidden.add(field.key);
         }

         // Which settings do not apply is a detail: a count on the line, the names in the hover.
         source.sendMessage(
            Component.text("  " + EditorCommand.tr(source, "chat.trigger.notApplicableCount", "count", hidden.size()), NamedTextColor.DARK_GRAY)
               .hoverEvent(HoverEvent.showText(Component.text(EditorCommand.tr(source, "chat.trigger.notApplicable", "fields", String.join(", ", hidden)), NamedTextColor.GRAY)))
         );
      }

      source.sendMessage(
         Component.text("  ")
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.actions") + "]", EditorCommand.ROOT + " actions trigger " + name, EditorCommand.tr(source, "chat.trigger.actionsHover")))
            .append(Component.text(" "))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.onFail") + "]", EditorCommand.ROOT + " actions trigger.on_failure " + name, EditorCommand.tr(source, "chat.trigger.onFailHover")))
            .append(Component.text(" "))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.onError") + "]", EditorCommand.ROOT + " actions trigger.on_error " + name, EditorCommand.tr(source, "chat.trigger.onErrorHover")))
      );
      source.sendMessage(
         Component.text("  ")
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.flow") + "]", EditorCommand.ROOT + " flow trigger " + name, EditorCommand.tr(source, "chat.editor.flowmap.buttonHover")))
            .append(Component.text(" "))
            .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.show") + "]", EditorCommand.ROOT + " show trigger " + name, EditorCommand.tr(source, "chat.editor.form.showHover")))
            .append(Component.text("   " + EditorCommand.tr(source, "chat.editor.back") + " ", NamedTextColor.DARK_GRAY))
            .append(EditorCommand.control(source, "[" + EditorCommand.kindTitle(source, DraftTarget.Kind.TRIGGER) + "]", EditorCommand.ROOT + " triggers", EditorCommand.tr(source, "chat.editor.backHover")))
      );
      return 1;
   }

   /** One condition tree: a numbered line per top-level condition with Remove, then Add and Clear. */
   private void conditionBlock(CommandSource source, String base, String branch, boolean proxy, List<ConditionTree> nodes) {
      source.sendMessage(Component.text("  " + EditorCommand.tr(source, proxy ? "chat.trigger.proxyConditions" : "chat.trigger.conditions"), NamedTextColor.AQUA));
      if (nodes == null) {
         source.sendMessage(Component.text("    (" + EditorCommand.tr(source, "chat.trigger.notSet") + ")", NamedTextColor.DARK_GRAY));
      } else if (nodes.isEmpty()) {
         source.sendMessage(Component.text("    " + EditorCommand.tr(source, "chat.editor.flowmap.always"), NamedTextColor.GRAY));
      } else {
         for (int i = 0; i < nodes.size(); i++) {
            source.sendMessage(
               Component.text("    " + i + "  ", NamedTextColor.DARK_GRAY)
                  .append(Component.text(EditorCommand.flowCut(ConditionTree.describe(List.of(nodes.get(i))), false), NamedTextColor.WHITE))
                  .append(Component.text(" "))
                  .append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.remove") + "]", base + " " + branch + " remove " + i, EditorCommand.tr(source, "chat.trigger.removeHover")).color(NamedTextColor.RED))
            );
         }
      }

      ConditionRegistry.Scope scope = proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER;
      String types = String.join(", ", this.owner.browser.registries().conditions().leafIds(scope));
      Component row = Component.text("    ")
         .append(EditorCommand.promptControl(source, "[" + EditorCommand.tr(source, "chat.button.add") + "]", base + " " + branch + " add root", EditorCommand.tr(source, "chat.trigger.addHover", "types", types)));
      if (nodes != null && !nodes.isEmpty()) {
         row = row.append(Component.text(" ")).append(EditorCommand.control(source, "[" + EditorCommand.tr(source, "chat.button.clear") + "]", base + " " + branch + " clear", EditorCommand.tr(source, "chat.trigger.clearHover")).color(NamedTextColor.RED));
      }

      source.sendMessage(row);
   }

   int triggerSet(CommandSource source, String name, String field, String value) {
      return this.owner.operate(source, this.owner.actor(source), () -> this.applyField(source, this.owner.browser.trigger(this.owner.actor(source), name), field, value), EditorCommand.tr(source, "chat.editor.op.updateTrigger", "name", name));
   }

   int triggerUnset(CommandSource source, String name, String field) {
      return this.owner.operate(source, this.owner.actor(source), () -> this.owner.browser.trigger(this.owner.actor(source), name).removeField(normaliseField(field)), EditorCommand.tr(source, "chat.editor.op.updateTrigger", "name", name));
   }

   private EditorBrowser.Operation applyField(CommandSource source, TriggerEditor editor, String rawField, String value) {
      String field = normaliseField(rawField);
      return switch (field) {
         case "on", "event" -> editor.setEvents(split(value));
         case "scope" -> editor.setScope(value.equalsIgnoreCase("clear") ? null : value);
         case "from" -> editor.setFrom(split(value));
         case "to" -> editor.setTo(split(value));
         case "commands" -> editor.setCommands(split(value));
         case "cancel" -> editor.setCancel(parseBoolean(source, value));
         case "arguments" -> editor.setArguments(parseBoolean(source, value));
         case "external" -> editor.setExternal(parseBoolean(source, value));
         case "pack_status" -> editor.setPackStatus(split(value));
         case "once" -> editor.setOnce(parseBoolean(source, value));
         case "max_times" -> editor.setMaxTimes(parseInt(source, value, "max_times"));
         case "cooldown" -> editor.setCooldown(value);
         case "while_running" -> editor.setWhileRunning(value);
         case "every" -> editor.setEvery(value);
         case "start" -> editor.setStart(value);
         case "at" -> editor.setScheduleTimes(split(value));
         case "days" -> editor.setScheduleDays(split(value));
         case "dates" -> editor.setDates(split(value));
         case "timezone" -> editor.setTimezone(value);
         case "words" -> editor.setWords(split(value));
         case "channel" -> editor.setChannel(value);
         case "cookie" -> editor.setCookie(value);
         case "after" -> editor.setAfter(value);
         case "then" -> editor.setThen(value.equalsIgnoreCase("clear") ? List.of() : split(value));
         default -> throw new EditorBrowser.EditorOperationException(
            EditorCommand.tr(source, "chat.trigger.unknownField", "field", field, "fields", "on, scope, from, to, commands, cancel, arguments, pack_status, once, max_times, cooldown, while-running, every, start, at, days, dates, timezone, words, channel, cookie, after, then")
         );
      };
   }

   /** {@code set <path> <type> <value>}: replaces the condition at an existing path in place. */
   LiteralArgumentBuilder<CommandSource> conditionLeafBranch(String literal, boolean proxy) {
      return LiteralArgumentBuilder.<CommandSource>literal(literal)
         .then(
            RequiredArgumentBuilder.<CommandSource, String>argument("path", StringArgumentType.word())
               .then(
                  RequiredArgumentBuilder.<CommandSource, String>argument("type", StringArgumentType.word())
                     .then(
                        RequiredArgumentBuilder.<CommandSource, String>argument("value", StringArgumentType.greedyString())
                           .executes(context -> this.conditionMutate(
                              context.getSource(),
                              StringArgumentType.getString(context, "name"),
                              proxy,
                              literal,
                              StringArgumentType.getString(context, "path"),
                              StringArgumentType.getString(context, "type"),
                              StringArgumentType.getString(context, "value")
                           ))
                     )
               )
         );
   }

   int conditionMutate(CommandSource source, String name, boolean proxy, String action, String path, String type, String value) {
      EditorActor actor = this.owner.actor(source);
      return this.owner.operate(source, actor, () -> {
         TriggerEditor editor = this.owner.browser.trigger(actor, name);
         List<Integer> indices = ConditionTree.parsePath(path);
         if (indices == null) {
            throw new EditorBrowser.EditorOperationException(EditorCommand.tr(source, "chat.trigger.badPath", "path", path));
         }

         List<ConditionTree> tree = proxy ? editor.proxyConditions() : editor.conditions();
         return switch (action) {
            case "clear" -> proxy ? editor.clearProxyConditions() : editor.clearConditions();
            case "remove" -> proxy ? editor.removeProxyCondition(tree, indices) : editor.removeCondition(tree, indices);
            case "group" -> proxy ? editor.addProxyConditionGroup(tree, indices, type) : editor.addConditionGroup(tree, indices, type);
            case "add" -> {
               ConditionTree leaf = conditionLeaf(type, value, proxy);
               yield proxy ? editor.addProxyCondition(tree, indices, leaf) : editor.addCondition(tree, indices, leaf);
            }
            case "set" -> {
               ConditionTree leaf = conditionLeaf(type, value, proxy);
               yield proxy ? editor.setProxyCondition(tree, indices, leaf) : editor.setCondition(tree, indices, leaf);
            }
            default -> throw new EditorBrowser.EditorOperationException(EditorCommand.tr(source, "chat.trigger.unknownAction", "action", action));
         };
      }, EditorCommand.tr(source, proxy ? "chat.editor.op.updateProxyConditions" : "chat.editor.op.updateConditions", "name", name));
   }

   /**
    * M30: {@code editor trigger <name> condition test [player]} and {@code ... proxy test}: the chat twin of Weditor's
    * "Test" beside the conditions. The trigger's conditions, from the person's open draft of it or else as saved, are
    * checked against an online player (the one typing by default) or against the online count; nothing runs and
    * nothing is opened. As in Weditor, the test assumes no first join and no login method.
    */
   int conditionTest(CommandSource source, String name, boolean proxy, String playerName) {
      EditorActor actor = this.owner.actor(source);
      Object tree;
      try {
         tree = this.owner.browser.conditionsOf(actor, name, proxy);
      } catch (EditorService.EditorPermissionException | EditorBrowser.EditorOperationException e) {
         return this.owner.error(source, Messages.render(source, e));
      } catch (Exception e) {
         return this.owner.error(source, EditorCommand.tr(source, "chat.trigger.test.failed", "error", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
      }
      if (tree == null || (tree instanceof List<?> list && list.isEmpty())) {
         source.sendMessage(Usefuls.PREFIX.append(Component.text(EditorCommand.tr(source, proxy ? "chat.trigger.test.noProxy" : "chat.trigger.test.none", "name", name), NamedTextColor.GRAY)));
         return 1;
      }

      com.bachcter.velocityconduit.web.LiveFacts facts = this.owner.liveFacts();
      var registry = this.owner.browser.registries().conditions();
      ConditionProbe.Result result;
      String subject;
      if (proxy) {
         int online = facts.onlinePlayers();
         result = ConditionProbe.proxy(registry, tree, online);
         subject = EditorCommand.tr(source, "chat.trigger.test.proxySubject", "online", online);
      } else {
         String who = playerName != null ? playerName
            : source instanceof com.velocitypowered.api.proxy.Player player ? player.getUsername() : null;
         if (who == null || who.isBlank()) {
            return this.owner.error(source, EditorCommand.tr(source, "chat.trigger.test.choosePlayer", "command", this.owner.commandRoot(source) + " trigger " + name + " condition test <player>"));
         }
         var online = facts.player(who);
         if (online.isEmpty()) {
            return this.owner.error(source, EditorCommand.tr(source, "chat.trigger.test.notOnline", "player", who));
         }
         var player = online.get();
         var context = new com.bachcter.velocityconduit.triggers.ConditionContext(
            player.username(),
            player.server() == null ? null : player.server().toLowerCase(Locale.ROOT),
            null,
            false,
            player.permission(),
            "",
            player.id(),
            player.protocol(),
            player.locale(),
            player.brand()
         );
         result = ConditionProbe.player(registry, tree, context);
         subject = EditorCommand.tr(source, "chat.trigger.test.playerSubject", "player", player.username(), "server", player.server() == null ? "-" : player.server());
      }

      if (result.errorText() != null) {
         return this.owner.error(source, Messages.render(source, result.errorText()));
      }

      source.sendMessage(Usefuls.PREFIX
         .append(Component.text(EditorCommand.tr(source, "chat.trigger.test.heading", "name", name, "subject", subject) + " ", NamedTextColor.GOLD))
         .append(Component.text(EditorCommand.tr(source, result.pass() ? "chat.trigger.test.pass" : "chat.trigger.test.fail"), result.pass() ? NamedTextColor.GREEN : NamedTextColor.RED)));
      List<ConditionTree> rows = ConditionTree.fromList(tree, registry, proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER);
      for (int i = 0; i < result.rows().size(); i++) {
         boolean pass = result.rows().get(i);
         String text = rows != null && i < rows.size() ? ConditionTree.describe(List.of(rows.get(i))) : "#" + (i + 1);
         source.sendMessage(Component.text("  " + (pass ? "\u2714 " : "\u2718 "), pass ? NamedTextColor.GREEN : NamedTextColor.RED)
            .append(Component.text(text, NamedTextColor.WHITE)));
      }
      if (!proxy) {
         source.sendMessage(Component.text("  " + EditorCommand.tr(source, "chat.trigger.test.assumed"), NamedTextColor.DARK_GRAY));
      }
      return 1;
   }

   /** Builds a leaf condition from a chat value with the registry's grammar; the parser still validates the result. */
   private ConditionTree conditionLeaf(String rawType, String value, boolean proxy) {
      String type = normaliseField(rawType);
      ConditionRegistry.Scope scope = proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER;
      try {
         return ConditionTree.leaf(type, this.owner.browser.registries().conditions().decode(scope, type, value));
      } catch (IllegalArgumentException e) {
         throw EditorBrowser.EditorOperationException.of(e);
      }
   }

   private List<String> split(String value) {
      List<String> parts = new ArrayList<>();
      for (String part : value.split("[,\\s]+")) {
         if (!part.isBlank()) {
            parts.add(part.trim());
         }
      }

      return parts;
   }

   private boolean parseBoolean(CommandSource source, String value) {
      String text = value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
      if (text.equals("true") || text.equals("yes") || text.equals("on")) {
         return true;
      }

      if (text.equals("false") || text.equals("no") || text.equals("off")) {
         return false;
      }

      throw new EditorBrowser.EditorOperationException(EditorCommand.tr(source, "chat.trigger.notBoolean", "value", value));
   }

   private int parseInt(CommandSource source, String value, String field) {
      try {
         return Integer.parseInt(value.trim());
      } catch (NumberFormatException e) {
         throw new EditorBrowser.EditorOperationException(EditorCommand.tr(source, "chat.trigger.notWhole", "value", value, "field", field));
      }
   }

   private static String normaliseField(String field) {
      return field == null ? "" : field.trim().toLowerCase(Locale.ROOT).replace('-', '_');
   }
}
