package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.commands.ChatPage.Bit;
import com.bachcter.velocityconduit.commands.ChatPage.Row;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M44b: the conditions of a definition, an action or a branch as sentences that can be changed piece by piece: another value,
 * the opposite, one or the other, away. {@code if <kind> <name> <field> <change>}, where a place is written as 0.1.
 */
final class ConditionScreens {
   private static final List<String> OFTEN = List.of("online_players", "server", "permission", "first_join", "var", "time", "online_for");
   private static final Map<String, List<String>> GROUPS = groups();

   private ConditionScreens() {
   }

   private static Map<String, List<String>> groups() {
      Map<String, List<String>> all = new LinkedHashMap<>();
      all.put("person", List.of("server", "permission", "username", "first_join", "online_for", "playtime", "last_seen", "run_count", "afk", "auth_method", "online_mode"));
      all.put("game", List.of("world", "game_mode", "health", "client_version", "client_brand", "locale", "ping", "hostname"));
      all.put("network", List.of("online_players", "server_online", "server_up", "online", "online_with"));
      all.put("time", List.of("time", "date", "chance"));
      all.put("values", List.of("var", "global", "compare"));
      return all;
   }

   /** The conditions as they are written. */
   private static Object written(EditorCommand owner, CommandSource source, ChatScreens.Screen at) {
      EditorBrowser browser = owner.browser;
      if (at.index() < 0) {
         Map<String, Object> all = browser.written(owner.actor(source), at.kind(), at.name(), at.part());
         return all.getOrDefault(at.extra(), all.get(at.extra().replace('_', '-')));
      }

      EditorBrowser.ActionRow row = row(owner, source, at);
      PieceScreens.Named piece = PieceScreens.Named.of(at.extra());
      if (piece != null) {
         return PieceScreens.find(row, piece).get(piece.key());
      }
      int branch = branch(at.extra());
      return branch == 0 ? row.conditions().get(at.extra())
         : row.parts().stream().filter(part -> part.number() == branch).findFirst().orElseThrow(() -> new ChatSheet.Gone(Text.of("chat.page.noField", "field", at.extra()))).conditions();
   }

   private static EditorBrowser.ActionRow row(EditorCommand owner, CommandSource source, ChatScreens.Screen at) {
      EditorBrowser.View view = owner.browser.actionListAt(owner.actor(source), at.kind(), at.name(), at.part(), at.slot());
      if (!(view instanceof EditorBrowser.ActionList list) || at.index() >= list.entries().size()) {
         throw new ChatSheet.Gone(Text.of("chat.editor.actions.noSuch", "name", at.name(), "number", at.index() + 1));
      }
      return list.entries().get(at.index());
   }

   /** Which branch {@code branches.2} is; 0 for a field. */
   private static int branch(String field) {
      return field.startsWith("branches.") ? DefinitionScreens.parsed(field.substring(9)) : 0;
   }

   /** Conditions are about the player, or where there is none about the network. */
   private static ConditionRegistry.Scope scope(EditorCommand owner, CommandSource source, ChatScreens.Screen at) {
      if (at.extra().equals("proxy_conditions")) {
         return ConditionRegistry.Scope.PROXY;
      }
      if (at.index() < 0 || at.kind() != DraftTarget.Kind.TRIGGER || !owner.browser.draftTriggerSettings(owner.actor(source), at.name()).proxyWide()) {
         return ConditionRegistry.Scope.PLAYER;
      }

      // below "for each player" there is one again
      for (ActionScreens.Around around = ActionScreens.around(at.slot()); around != null; around = ActionScreens.around(around.slot())) {
         EditorBrowser.View view = owner.browser.actionListAt(owner.actor(source), at.kind(), at.name(), at.part(), around.slot());
         if (view instanceof EditorBrowser.ActionList list && around.index() < list.entries().size() && list.entries().get(around.index()).type().equals("for_each")) {
            return ConditionRegistry.Scope.PLAYER;
         }
      }
      return ConditionRegistry.Scope.PROXY;
   }

   // ---- changing --------------------------------------------------------------------------------------------

   /** One change of the conditions, typed or pressed; {@code pick} only shows what there is to choose from. */
   static int change(EditorCommand owner, CommandSource source, ChatScreens.Screen at, String typed) {
      String[] words = typed.trim().split("\\s+", 3);
      String what = words[0].toLowerCase(Locale.ROOT);
      if (what.equals("pick")) {
         return owner.screens.open(source, at.choosing(typed.trim().substring(4).trim()));
      }

      return owner.operate(source, owner.actor(source), () -> {
         ConditionRegistry registry = owner.browser.registries().conditions();
         ConditionRegistry.Scope scope = scope(owner, source, at);
         Object written = written(owner, source, at);
         List<ConditionTree> tree = written == null ? List.of() : ConditionTree.fromList(written, registry, scope);
         if (tree == null) {
            throw new EditorBrowser.EditorOperationException(Text.of("chat.page.unreadable"));
         }
         return write(owner, source, at, changed(registry, scope, tree, what, words));
      }, EditorCommand.tr(source, "chat.editor.op.updateConditions", "name", at.name()));
   }

   private static List<ConditionTree> changed(ConditionRegistry registry, ConditionRegistry.Scope scope, List<ConditionTree> tree, String what, String[] words) {
      if (what.equals("clear")) {
         return List.of();
      }

      String where = words.length > 1 ? words[1] : "root";
      boolean or = where.startsWith("or:");
      List<Integer> path = ConditionTree.parsePath(or ? where.substring(3) : where);
      String rest = words.length > 2 ? words[2] : "";
      if (path == null || !what.startsWith("add") && (path.isEmpty() || ConditionTree.get(tree, path) == null) || or && path.isEmpty()) {
         throw new EditorBrowser.EditorOperationException(Text.of("chat.trigger.badPath", "path", where));
      }

      return switch (what) {
         case "add", "addnot" -> {
            String[] added = rest.split("\\s+", 2);
            ConditionTree leaf = leaf(registry, scope, added[0], added.length > 1 ? added[1] : "");
            leaf = what.equals("add") ? leaf : opposite(registry, scope, leaf);
            if (!or) {
               yield ConditionTree.add(tree, path, leaf);
            }

            // beside a condition of a group that is one or the other already, else in a new one
            List<Integer> around = path.subList(0, path.size() - 1);
            if (!around.isEmpty() && ConditionTree.get(tree, around) instanceof ConditionTree.Group group && operator(group).equals("any")) {
               yield ConditionTree.add(tree, around, leaf);
            }
            yield ConditionTree.replace(tree, path, ConditionTree.group("any", List.of(ConditionTree.get(tree, path), leaf)));
         }
         case "set" -> {
            ConditionTree old = ConditionTree.get(tree, path);
            boolean not = old instanceof ConditionTree.Group group && operator(group).equals("not") && group.children().size() == 1;
            ConditionTree inner = not ? ((ConditionTree.Group)old).children().get(0) : old;
            if (!(inner instanceof ConditionTree.Leaf leaf)) {
               throw new EditorBrowser.EditorOperationException(Text.of("chat.trigger.badPath", "path", where));
            }
            ConditionTree now = leaf(registry, scope, leaf.type(), rest);
            yield ConditionTree.replace(tree, path, not ? ConditionTree.group("not", List.of(now)) : now);
         }
         case "not" -> ConditionTree.replace(tree, path, opposite(registry, scope, ConditionTree.get(tree, path)));
         case "op" -> {
            if (!(ConditionTree.get(tree, path) instanceof ConditionTree.Group group)) {
               throw new EditorBrowser.EditorOperationException(Text.of("chat.trigger.badPath", "path", where));
            }
            String op = switch (operator(group)) {
               case "all" -> "any";
               case "any" -> "xor";
               default -> "all";
            };
            yield ConditionTree.replace(tree, path, ConditionTree.group(op, group.children()));
         }
         case "remove" -> {
            List<ConditionTree> left = ConditionTree.remove(tree, path);
            // a group of one is that one, and an empty one is nothing
            List<Integer> around = path.subList(0, path.size() - 1);
            if (!around.isEmpty() && ConditionTree.get(left, around) instanceof ConditionTree.Group group) {
               if (group.children().isEmpty()) {
                  left = ConditionTree.remove(left, around);
               } else if (group.children().size() == 1 && !operator(group).equals("not")) {
                  left = ConditionTree.replace(left, around, group.children().get(0));
               }
            }
            yield left;
         }
         default -> throw new EditorBrowser.EditorOperationException(Text.of("chat.trigger.unknownAction", "action", what));
      };
   }

   private static String operator(ConditionTree.Group group) {
      return ConditionRegistry.operatorOf(group.op());
   }

   private static ConditionTree leaf(ConditionRegistry registry, ConditionRegistry.Scope scope, String id, String value) {
      ConditionRegistry.Leaf known = registry.find(scope, id);
      try {
         return ConditionTree.leaf(ConditionRegistry.normalise(id), known != null && value.isBlank() && known.defaultValue() != null ? known.defaultValue() : registry.decode(scope, id, value));
      } catch (IllegalArgumentException refusal) {
         throw EditorBrowser.EditorOperationException.of(refusal);
      }
   }

   /** What is a yes or no turns round by itself, everything else with "not" before it. */
   private static ConditionTree opposite(ConditionRegistry registry, ConditionRegistry.Scope scope, ConditionTree node) {
      if (node instanceof ConditionTree.Group group && operator(group).equals("not") && group.children().size() == 1) {
         return group.children().get(0);
      }
      Boolean flag = node instanceof ConditionTree.Leaf leaf ? com.bachcter.velocityconduit.util.CommandValidator.toBoolean(leaf.value()) : null;
      return flag != null ? ConditionTree.leaf(((ConditionTree.Leaf)node).type(), !flag) : ConditionTree.group("not", List.of(node));
   }

   private static EditorBrowser.Operation write(EditorCommand owner, CommandSource source, ChatScreens.Screen at, List<ConditionTree> tree) {
      EditorBrowser browser = owner.browser;
      var actor = owner.actor(source);
      Object list = ConditionTree.toList(tree);
      PieceScreens.Named piece = PieceScreens.Named.of(at.extra());
      if (piece != null) {
         EditorBrowser.ActionRow row = row(owner, source, at);
         List<Object> pieces = PieceScreens.all(row, piece.group());
         Map<String, Object> now = PieceScreens.find(row, piece);
         if (tree.isEmpty()) {
            now.remove(piece.key());
         } else {
            now = PieceScreens.put(now, piece.key(), list);
         }
         pieces.set(piece.number() - 1, now);
         return browser.editAction(actor, at.kind(), at.name(), at.part(), at.slot(), at.index(), null, Map.of(piece.group(), pieces));
      }
      int branch = branch(at.extra());
      if (branch > 0) {
         return browser.changeBranch(actor, at.kind(), at.name(), at.part(), at.slot(), at.index(), new com.bachcter.velocityconduit.editor.ActionLists.BranchChange("set", branch - 1, 0, Map.of("if", list)));
      }
      if (at.index() >= 0) {
         return browser.editAction(actor, at.kind(), at.name(), at.part(), at.slot(), at.index(), null, Map.of(at.extra(), tree.isEmpty() ? "" : list));
      }
      if (at.kind() == DraftTarget.Kind.TRIGGER) {
         return browser.setTriggerField(actor, at.name(), at.extra(), list, tree.isEmpty());
      }
      return tree.isEmpty() ? browser.clearCommandField(actor, at.kind(), at.name(), at.part(), at.extra()) : browser.setCommandField(actor, at.kind(), at.name(), at.part(), at.extra(), list);
   }

   // ---- the pages -----------------------------------------------------------------------------------------

   private static String command(ChatSheet sheet) {
      ChatScreens.Screen at = sheet.at;
      return (at.index() < 0 ? sheet.way() : sheet.way(at.slot(), at.index())).when() + at.extra() + " ";
   }

   static void conditions(ChatSheet sheet) {
      ChatScreens.Screen at = sheet.at;
      Object written = written(sheet.owner, sheet.source, at);
      ConditionRegistry.Scope scope = scope(sheet.owner, sheet.source, at);
      List<ConditionTree> tree = written == null ? List.of() : ConditionTree.fromList(written, sheet.browser.registries().conditions(), scope);
      String base = command(sheet);
      int branch = branch(at.extra());
      PieceScreens.Named piece = PieceScreens.Named.of(at.extra());
      String title = branch > 0 ? sheet.tr("chat.page.change.branch", "number", branch) : sheet.words.field(piece == null ? at.extra() : piece.key());
      String back = at.index() < 0 ? sheet.home() : piece != null ? PieceScreens.page(sheet, at.slot(), at.index(), piece.piece()) : ChatSheet.ROOT + " action show " + sheet.list(at.slot()) + " " + at.index();
      List<String> way = new ArrayList<>(List.of(sheet.self()));
      if (at.index() >= 0) {
         EditorBrowser.ActionRow row = ActionScreens.row(sheet, at.slot(), at.index());
         way.add(piece != null ? sheet.words.piece(piece.group(), piece.number(), PieceScreens.find(row, piece)) : sheet.words.action(row.type()));
         way.add(back);
      }

      if (!at.sub().isEmpty() && sheet.edit) {
         pick(sheet, scope, base, title, way);
         return;
      }

      sheet.crumbs(title, way.toArray(String[]::new));
      sheet.page.line();
      if (tree == null) {
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.unreadable"), ChatPage.WARN)));
      } else if (tree.isEmpty()) {
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr(piece == null ? "chat.page.always" : "chat.page.piece.always"), ChatPage.QUIET)));
      } else {
         sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("chat.page.allTrue"), ChatPage.DIM)));
         nodes(sheet, scope, tree, List.of(), base);
      }

      if (sheet.edit && tree != null) {
         sheet.page.line();
         Row add = ChatPage.end(ChatPage.run("+ " + sheet.tr("chat.page.addCondition"), ChatPage.ACT, base + "pick root", sheet.tr("chat.page.addConditionHover")));
         sheet.page.add(tree.isEmpty() ? add : add.right(ChatPage.run(sheet.tr("chat.page.clear"), ChatPage.BAD, base + "clear", sheet.tr("chat.trigger.clearHover"))));
      } else {
         sheet.page.close();
      }
      sheet.feet(sheet.button("chat.page.done", back, "chat.page.doneHover"));
   }

   private static void nodes(ChatSheet sheet, ConditionRegistry.Scope scope, List<ConditionTree> nodes, List<Integer> around, String base) {
      int indent = ChatSheet.LIST + around.size() * 12;
      for (int at = 0; at < nodes.size(); at++) {
         List<Integer> path = new ArrayList<>(around);
         path.add(at);
         String where = ConditionTree.formatPath(path);
         ConditionTree node = nodes.get(at);
         boolean not = node instanceof ConditionTree.Group group && operator(group).equals("not") && group.children().size() == 1;
         ConditionTree inner = not ? ((ConditionTree.Group)node).children().get(0) : node;
         Row row = ChatPage.beside();
         if (inner instanceof ConditionTree.Leaf leaf) {
            row.at(indent, ChatPage.giving(sheet.words.phrase(leaf, not), ChatPage.QUIET));
            String value = sheet.words.conditionValue(leaf);
            if (!value.isEmpty()) {
               row.add(ChatPage.text(" ", ChatPage.QUIET), sheet.edit ? value(sheet, scope, leaf, value, where, base) : ChatPage.giving(value, ChatPage.VALUE));
            }
         } else {
            String op = operator((ConditionTree.Group)inner);
            Bit name = ChatPage.text(sheet.tr(op.equals("any") ? "chat.page.oneOf" : op.equals("xor") ? "chat.page.exactlyOne" : op.equals("not") ? "chat.page.noneOf" : "chat.page.allOf"), sheet.edit ? ChatPage.ACT : ChatPage.VALUE);
            row.at(indent, not ? ChatPage.text(sheet.tr("chat.page.notGroup") + " ", ChatPage.WARN) : ChatPage.text("", ChatPage.QUIET));
            row.add(sheet.edit && !not ? ChatPage.run(name, base + "op " + where, sheet.tr("chat.page.opHover")) : name);
         }

         if (sheet.edit) {
            Bit gap = ChatPage.text("  ", ChatPage.QUIET);
            row.right(ChatPage.run(sheet.tr("chat.page.not"), not ? ChatPage.WARN : ChatPage.ACT, base + "not " + where, sheet.tr("chat.page.notHover")), gap,
               ChatPage.run(sheet.tr("chat.page.or"), ChatPage.ACT, base + "pick or:" + where, sheet.tr("chat.page.orHover")), gap,
               ChatPage.run("✕", ChatPage.BAD, base + "remove " + where, sheet.tr("chat.page.deleteHover")));
         }
         sheet.page.add(row);
         if (inner instanceof ConditionTree.Group group) {
            List<Integer> inside = new ArrayList<>(path);
            if (not) {
               inside.add(0);
            }
            nodes(sheet, scope, group.children(), inside, base);
         }
      }
   }

   private static Bit value(ChatSheet sheet, ConditionRegistry.Scope scope, ConditionTree.Leaf leaf, String shown, String where, String base) {
      Bit bit = ChatPage.giving(shown, ChatPage.ACT);
      if (!choices(sheet, scope, leaf.type()).isEmpty()) {
         return ChatPage.run(bit, base + "pick =" + where + " " + leaf.type(), sheet.tr("chat.page.chooseHover"));
      }
      Object value = leaf.value();
      String typed = value instanceof Map<?, ?> range ? String.join(" ", range.entrySet().stream().map(one -> one.getKey() + "=" + one.getValue()).toList())
         : value instanceof List<?> many ? String.join(", ", many.stream().map(String::valueOf).toList()) : String.valueOf(value);
      String set = base + "set " + where + " ";
      return sheet.write(bit, set, typed, ChatWords.upper(sheet.words.registered(help(sheet, scope, leaf.type()))), () -> form(sheet, scope, leaf.type(), set, typed));
   }

   /** The window for the value of a condition; a new one can be turned round there at once. */
   private static ChatWindows.Form form(ChatSheet sheet, ConditionRegistry.Scope scope, String id, String line, String now) {
      String label = ChatWords.upper(sheet.words.registered(sheet.browser.registries().conditions().leafLabel(id, false)));
      boolean added = line.contains(" add ");
      List<DialogLook.Input> inputs = new ArrayList<>(List.of(ChatWindows.field(ChatWindows.TEXT, sheet.tr("chat.window.value"), now, false)));
      if (added) {
         inputs.add(new DialogLook.Switch("not", ChatWindows.words(sheet.tr("chat.window.not"), ChatPage.VALUE), false));
      }
      return new ChatWindows.Form(label, List.of(ChatWords.upper(sheet.words.registered(help(sheet, scope, id)))), inputs, null, values -> {
         String value = values.getOrDefault(ChatWindows.TEXT, "");
         int verb = line.lastIndexOf(" add ");
         String put = added && "true".equals(values.get("not")) ? line.substring(0, verb) + " addnot " + line.substring(verb + 5) : line;
         return value.isBlank() ? sheet.tr("chat.window.needed") : value.equals(now) ? null : sheet.owner.run(sheet.source, put + value);
      });
   }

   private static String help(ChatSheet sheet, ConditionRegistry.Scope scope, String id) {
      ConditionRegistry.Leaf known = sheet.browser.registries().conditions().find(scope, id);
      return known == null ? "" : known.help();
   }

   /** The values there are for a condition; empty when it takes any. */
   private static List<String> choices(ChatSheet sheet, ConditionRegistry.Scope scope, String id) {
      if (List.of("server", "server_online", "server_up").contains(id)) {
         return sheet.owner.liveFacts().servers();
      }
      ConditionRegistry.Leaf known = sheet.browser.registries().conditions().find(scope, id);
      return known == null ? List.of() : known.options();
   }

   /** {@code root}, {@code root .time} (a group), {@code or:0 server} (a condition), {@code =0 server} (another value for it). */
   private static void pick(ChatSheet sheet, ConditionRegistry.Scope scope, String base, String title, List<String> way) {
      String[] words = sheet.at.sub().split("\\s+", 2);
      String where = words[0];
      String asked = words.length > 1 ? words[1] : "";
      ConditionRegistry registry = sheet.browser.registries().conditions();
      way.add(title);
      way.add(base.stripTrailing());
      String[] back = way.size() > 4 ? new String[] {way.get(0), way.get(1), way.get(way.size() - 2), way.get(way.size() - 1)} : way.toArray(String[]::new);
      if (registry.find(scope, asked) != null) {
         String put = base + (where.startsWith("=") ? "set " + where.substring(1) + " " : "add " + where + " " + asked + " ");
         sheet.crumbs(ChatWords.upper(sheet.words.registered(registry.leafLabel(asked, false))), back);
         sheet.page.line();
         for (String value : choices(sheet, scope, asked)) {
            sheet.page.add(ChatPage.node(ChatPage.text("○", ChatPage.DIM)).at(DefinitionScreens.CHOICE, ChatPage.run(ChatPage.giving(value, ChatPage.ACT), put + value, sheet.tr("chat.page.takeHover"))));
         }
         sheet.page.add(ChatPage.end(sheet.write(ChatPage.text("✎ " + sheet.tr("chat.page.typeValue"), ChatPage.ACT), put, "", ChatWords.upper(sheet.words.registered(help(sheet, scope, asked))), () -> form(sheet, scope, asked, put, ""))));
      } else {
         sheet.crumbs(sheet.tr(where.startsWith("or:") ? "chat.page.addOr" : "chat.page.addCondition"), back);
         sheet.page.line();
         Map<String, List<String>> groups = new LinkedHashMap<>();
         List<String> rest = new ArrayList<>(registry.leafIds(scope));
         List<String> all = List.copyOf(rest);
         GROUPS.forEach((group, ids) -> {
            List<String> here = ids.stream().filter(rest::remove).toList();
            if (!here.isEmpty()) {
               groups.put(group, here);
            }
         });
         if (!rest.isEmpty()) {
            groups.put("other", rest);
         }

         String unfolded = asked.startsWith(".") ? asked.substring(1) : "";
         if (!groups.containsKey(unfolded)) {
            sheet.page.add(ChatPage.node(ChatPage.text(sheet.tr("ui.pick.often"), ChatPage.DIM)));
            OFTEN.stream().filter(all::contains).forEach(id -> sheet.page.add(offered(sheet, scope, base, where, id)));
            sheet.page.line();
         }
         groups.forEach((group, ids) -> {
            boolean open = group.equals(unfolded);
            sheet.page.add(sheet.group(sheet.tr("ui.pick.group." + group), ids.size(), open, base + "pick " + where + (open ? "" : " ." + group)));
            if (open) {
               ids.forEach(id -> sheet.page.add(offered(sheet, scope, base, where, id)));
            }
         });
         sheet.page.close();
      }
      sheet.feet(sheet.button("chat.page.done", base.stripTrailing(), "chat.page.doneHover"));
   }

   private static Row offered(ChatSheet sheet, ConditionRegistry.Scope scope, String base, String where, String id) {
      ConditionRegistry registry = sheet.browser.registries().conditions();
      ConditionRegistry.Leaf leaf = registry.find(scope, id);
      Bit name = ChatPage.text(ChatPage.cut(ChatWords.upper(sheet.words.registered(registry.leafLabel(id, false))), 136), ChatPage.ACT);
      String about = ChatWords.upper(sheet.words.registered(leaf.help()));
      String add = base + "add " + where + " " + id;
      Bit bit = leaf.kind() == ConditionRegistry.ValueKind.BOOLEAN ? ChatPage.run(name, add + " true", about)
         : !choices(sheet, scope, id).isEmpty() ? ChatPage.run(name, base + "pick " + where + " " + id, about)
         : sheet.write(name, add + " ", "", about, () -> form(sheet, scope, id, add + " ", ""));
      return ChatPage.beside().at(ChatSheet.LIST, bit).at(150, ChatPage.giving(about, ChatPage.DIM));
   }
}
