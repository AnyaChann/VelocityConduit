package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.editor.DraftChanges;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.velocitypowered.api.command.CommandSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M44b: what the pages of the chat editor say, in the reader's language: the names of actions, events and settings as Weditor
 * has them, conditions as a sentence, and what a draft changes as somebody would tell it.
 */
final class ChatWords {
   private final CommandSource source;
   private final EditorBrowser browser;

   ChatWords(CommandSource source, EditorBrowser browser) {
      this.source = source;
      this.browser = browser;
   }

   String tr(String key, Object... params) {
      return Messages.tr(this.source, key, params);
   }

   private String find(String key) {
      return Messages.find(this.source, key);
   }

   /** A word of the page, or null: {@code ui.fieldName.<key>} and the like. */
   private String known(String family, String id) {
      return this.find(family + id.toLowerCase(Locale.ROOT).replace('-', '_'));
   }

   String registered(String english) {
      return Messages.text(this.source, english);
   }

   String action(String type) {
      ActionTypeRegistry.Type registered = this.browser.registries().actions().find(type);
      return type.equals("delay") ? this.tr("chat.page.delay") : registered == null || registered.label() == null ? type : this.registered(registered.label());
   }

   /** What an action is for, a sentence. */
   String actionHelp(String type) {
      ActionTypeRegistry.Type registered = this.browser.registries().actions().find(type);
      return type.equals("delay") ? this.tr("chat.page.delayHelp") : registered == null || registered.description() == null ? "" : this.registered(registered.description());
   }

   String commandType(String type) {
      CommandTypeRegistry.Type registered = this.browser.registries().commands().find(type);
      String own = this.known("ui.typeName.", type);
      return own != null ? own : registered == null ? type : this.registered(registered.label());
   }

   String commandTypeHelp(String type) {
      CommandTypeRegistry.Type registered = this.browser.registries().commands().find(type);
      return registered == null ? "" : this.registered(registered.description());
   }

   String event(String id) {
      Map<String, String> view = this.browser.registries().events().presentations().get(id);
      String own = this.known("ui.typeName.", id);
      return own != null ? own : view == null ? id : this.registered(view.get("label"));
   }

   String events(List<String> ids) {
      return String.join(", ", ids.stream().map(this::event).toList());
   }

   /** What a setting is called, short enough to stand before its value. */
   String field(String key) {
      String own = this.known("chat.page.field.", key);
      own = own == null ? this.known("ui.fieldName.", key) : own;
      return own != null ? own : upper(key.replace('_', ' ').replace('-', ' '));
   }

   /** When one would want it. */
   String why(String key, String help) {
      String own = this.known("ui.optionWhy.", key.equals("if") ? "conditions" : key);
      return own != null ? own : upper(this.registered(help == null ? "" : help));
   }

   String count(String key, int count) {
      String one = count == 1 ? this.known("chat.page.one.", key.substring(key.lastIndexOf('.') + 1)) : null;
      return one != null ? one : this.tr(key, "count", count);
   }

   static String upper(String text) {
      return text == null || text.isEmpty() ? "" : text.substring(0, text.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT) + text.substring(text.offsetByCodePoints(0, 1));
   }

   /** As it stands within a sentence; an abbreviation stays as it is. */
   static String lower(String text) {
      return text.length() > 1 && Character.isUpperCase(text.charAt(1)) || text.isEmpty() ? text : text.substring(0, 1).toLowerCase(Locale.ROOT) + text.substring(1);
   }

   /** A value as somebody reads it: the words of a choice, yes and no, a text without its colours. */
   String value(String key, FieldKind kind, FieldOffer offer, String stored) {
      if (kind == FieldKind.BOOLEAN || stored.equals("true") || stored.equals("false")) {
         return stored.equalsIgnoreCase("true") ? this.tr("chat.page.yes") : stored.equalsIgnoreCase("false") ? this.tr("chat.page.no") : stored;
      }

      if (offer != null && offer.live().equals("recipients")) {
         return this.whom(stored);
      }

      String option = offer == null ? null : offer.options().get(stored);
      if (option != null) {
         return this.registered(option);
      }

      return key.equals("type") ? this.commandType(stored) : kind == FieldKind.MULTILINE_TEXT ? ChatBox.plain(stored) : stored;
   }

   String whom(String stored) {
      int colon = stored.indexOf(':');
      String kind = colon < 0 ? stored : stored.substring(0, colon);
      String name = colon < 0 ? "" : stored.substring(colon + 1).trim();
      return switch (kind) {
         case "player" -> name.isEmpty() ? this.tr("ui.whom.player") : name;
         case "server" -> name.isEmpty() ? this.tr("ui.whom.server") : this.tr("ui.whom.onServer", "name", name);
         case "everyone" -> this.tr("ui.whom.everyone");
         case "permission" -> this.tr("ui.whom.withPermission", "name", name);
         default -> stored;
      };
   }

   // ---- conditions -----------------------------------------------------------------------------------------

   /** Conditions as one sentence; empty when there are none. */
   String conditions(Object written) {
      List<ConditionTree> tree = written == null ? null : ConditionTree.fromList(written);
      if (written == null || tree == null) {
         return written == null ? "" : this.tr("chat.page.unreadable");
      }

      return String.join(this.tr("ui.flow.and"), tree.stream().map(node -> this.condition(node, false, tree.size() > 1)).toList());
   }

   /** @param within whether other conditions stand beside it, so that a group needs brackets */
   String condition(ConditionTree node, boolean negated, boolean within) {
      if (node instanceof ConditionTree.Leaf leaf) {
         String value = this.conditionValue(leaf);
         String phrase = this.phrase(leaf, negated);
         return value.isEmpty() ? phrase : phrase + " " + value;
      }

      ConditionTree.Group group = (ConditionTree.Group)node;
      List<ConditionTree> children = group.children();
      String op = ConditionRegistry.operatorOf(group.op());
      if (op.equals("not") && children.size() == 1 && children.get(0) instanceof ConditionTree.Leaf && !negated) {
         return this.condition(children.get(0), true, within);
      }

      String inner = String.join(this.tr(op.equals("any") ? "ui.conditions.or" : op.equals("xor") ? "chat.page.comma" : "ui.flow.and"), children.stream().map(child -> this.condition(child, false, children.size() > 1)).toList());
      String whole = op.equals("xor") ? this.tr("ui.conditions.oneGroup", "inner", inner) : op.equals("not") ? this.tr("ui.conditions.notGroup", "inner", inner) : within && children.size() > 1 ? "(" + inner + ")" : inner;
      return negated ? this.tr("ui.conditions.notGroup", "inner", inner) : whole;
   }

   /** Of a yes or no the phrase says all: "plays Bedrock Edition", "plays Java Edition". */
   String phrase(ConditionTree.Leaf leaf, boolean negated) {
      boolean no = Boolean.FALSE.equals(com.bachcter.velocityconduit.util.CommandValidator.toBoolean(leaf.value()));
      return this.registered(this.browser.registries().conditions().leafLabel(leaf.type(), negated != no));
   }

   String conditionValue(ConditionTree.Leaf leaf) {
      Object value = leaf.value();
      if (com.bachcter.velocityconduit.util.CommandValidator.toBoolean(value) != null) {
         return "";
      }

      if (value instanceof Map<?, ?> range) {
         Object min = range.get("min");
         Object max = range.get("max");
         return min != null && max != null ? this.tr("ui.createTriggerConditionEditor.between", "value", min, "value2", max)
            : this.tr(min != null ? "ui.createTriggerConditionEditor.atLeast" : "ui.createTriggerConditionEditor.atMost", "value", min != null ? min : String.valueOf(max));
      }

      return value instanceof List<?> many ? String.join(this.tr("ui.conditions.or"), many.stream().map(String::valueOf).toList()) : String.valueOf(value);
   }

   // ---- actions -------------------------------------------------------------------------------------------

   /** What an action says or does, beside its name. */
   String action(EditorBrowser.ActionRow row) {
      for (String key : row.textFields()) {
         String text = row.type().equals("menu") || row.type().equals("dialog") || row.type().equals("motd") || !row.fields().containsKey(key) ? "" : ChatBox.plain(row.fields().get(key));
         if (!text.isEmpty()) {
            return text;
         }
      }

      if (!row.pieces().isEmpty()) {
         Map.Entry<String, Object> only = row.pieces().entrySet().iterator().next();
         int count = only.getValue() instanceof List<?> list ? list.size() : 0;
         String title = ChatBox.plain(row.fields().get("title"));
         return (title.isEmpty() ? "" : title + " · ") + this.count(only.getKey().equals("items") ? "chat.page.items" : "chat.page.parts", count);
      }

      if (!row.conditions().isEmpty() && row.line().isEmpty() && !row.type().equals("repeat")) {
         return this.conditions(row.conditions().values().iterator().next());
      }

      if (row.type().equals("for_each")) {
         return this.whom(row.fields().getOrDefault("players", ""));
      }

      return row.line();
   }

   /** What a list inside an action is. */
   String part(EditorBrowser.ActionRow row, EditorBrowser.RowPart part) {
      if (part.number() > 0 && row.pieces().containsKey(part.key())) {
         Object pieces = row.pieces().get(part.key());
         return pieces instanceof List<?> list && part.number() <= list.size() && list.get(part.number() - 1) instanceof Map<?, ?> piece ? this.piece(part.key(), part.number(), piece) : "";
      }

      if (part.conditions() != null) {
         String when = this.conditions(part.conditions());
         return when.isEmpty() ? this.tr("chat.page.ifUnset") : this.tr("chat.page.if", "conditions", when);
      }

      return part.number() > 0 ? this.tr("chat.page.chance", "weight", part.weight()) : this.list(part.key(), row.type());
   }

   /** What a list is for, by the field it stands in. */
   String list(String key, String type) {
      return switch (key) {
         case "else" -> this.tr("chat.page.else");
         case "otherwise" -> this.tr("chat.page.otherwise");
         case "on_close" -> this.tr("chat.page.closed");
         case "on_failure", "on_error" -> this.field(key);
         default -> this.tr(type.equals("for_each") ? "chat.page.each" : type.equals("repeat") ? "chat.page.turn" : "chat.page.does");
      };
   }

   String piece(String group, int number, Map<?, ?> piece) {
      return ChatBox.piece(this.source, group, number, piece);
   }

   // ---- changes ------------------------------------------------------------------------------------------

   /** What a draft changes, a line each. */
   List<String> changes(DraftTarget.Kind kind, String name, List<DraftChanges.Change> changes) {
      return changes.stream().map(change -> this.change(kind, name, change)).toList();
   }

   private String change(DraftTarget.Kind kind, String name, DraftChanges.Change change) {
      List<Object> path = change.path();
      String word = EditorCommand.kindWord(this.source, kind);
      if (path.isEmpty()) {
         return this.tr(change.added() ? "chat.page.change.new" : change.removed() ? "chat.page.change.gone" : "chat.page.change.other", "kind", word, "name", name);
      }

      // the way there in words, and what is changed at its end
      List<String> where = new ArrayList<>();
      StringBuilder typed = new StringBuilder("/" + name);
      boolean below = false;
      String what = "";
      Object last = path.get(path.size() - 1);
      boolean entry = false;
      for (int at = 0; at < path.size(); at++) {
         Object step = path.get(at);
         Object next = at + 1 < path.size() ? path.get(at + 1) : null;
         if (step.equals("subcommands") && next instanceof String child) {
            typed.append(' ').append(child);
            below = true;
            at++;
            entry = at == path.size() - 1;
            what = typed.toString();
         } else if (step instanceof String list && next instanceof Integer number) {
            at++;
            entry = at == path.size() - 1;
            what = switch (list) {
               case "usages" -> this.tr("chat.page.change.usage", "number", number + 1);
               case "branches" -> this.tr("chat.page.change.branch", "number", number + 1);
               case "items" -> this.tr("chat.page.change.item", "number", number + 1);
               case "parts" -> this.tr("chat.page.change.part", "number", number + 1);
               case "actions" -> this.tr("chat.page.change.action", "number", number + 1);
               default -> this.list(list, "") + " " + (number + 1);
            };
            if (entry && List.of("items", "parts").contains(list) && (change.removed() ? change.before() : change.after()) instanceof Map<?, ?> piece) {
               what = this.piece(list, number + 1, piece);
            }
            if (!entry) {
               if (below && where.isEmpty()) {
                  where.add(typed.toString());
               }
               where.add(what);
            }
         } else {
            entry = false;
            what = this.field(String.valueOf(step));
            if (next != null && !step.equals("actions")) {
               where.add(what);
            }
         }
      }

      if (below && where.isEmpty() && !what.equals(typed.toString())) {
         where.add(typed.toString());
      }
      String around = where.isEmpty() ? "" : String.join(" › ", where) + ": ";
      if (change.moved()) {
         return around + this.tr("chat.page.change.order", "list", lower(this.listName(last)));
      }

      if (entry || last instanceof Integer) {
         Object one = change.removed() ? change.before() : change.after();
         String type = one instanceof Map<?, ?> map && (map.get("type") != null || map.containsKey("delay")) && !what.startsWith("/")
            ? " (" + lower(this.action(map.containsKey("delay") ? "delay" : String.valueOf(map.get("type")).replace('-', '_'))) + ")" : "";
         return around + this.tr(change.added() ? "chat.page.change.added" : change.removed() ? "chat.page.change.removed" : "chat.page.change.edited", "what", lower(what) + type);
      }

      String key = String.valueOf(last);
      if (change.removed()) {
         return around + this.tr("chat.page.change.removed", "what", lower(what));
      }

      String now = this.raw(key, change.after());
      return around + what + ": " + (change.added() ? now : this.tr("chat.page.change.from", "before", this.raw(key, change.before()), "after", now));
   }

   private String listName(Object key) {
      return key instanceof String name ? name.equals("actions") ? this.tr("chat.page.does") : this.field(name) : this.tr("chat.page.does");
   }

   /** A value in the line of a change. */
   private String raw(String key, Object value) {
      if (List.of("conditions", "proxy_conditions", "if", "while", "until", "matching").contains(key) && value instanceof List<?> list && list.stream().allMatch(Map.class::isInstance)) {
         String words = this.conditions(value);
         return words.isEmpty() ? "-" : words;
      }

      if (key.equals("on")) {
         return this.events(value instanceof List<?> list ? list.stream().map(String::valueOf).toList() : List.of(String.valueOf(value).split("[,\\s]+")));
      }

      if (value instanceof List<?> list && list.stream().anyMatch(Map.class::isInstance)) {
         return this.count("chat.page.actions", list.size());
      }

      if (value instanceof Map<?, ?> map) {
         return this.tr("preview.count.fields", "count", map.size());
      }

      String text = value instanceof List<?> list ? String.join(", ", list.stream().map(String::valueOf).toList()) : String.valueOf(value);
      return this.value(key, null, null, text.contains("\n") || text.contains("<") ? ChatBox.plain(text) : text);
   }

   /** The label of a choice of a trigger's setting. */
   String option(TriggerSchema.FieldView view, String value) {
      return view.options().stream().filter(option -> option.value().equals(value)).map(option -> this.registered(option.label())).findFirst().orElse(value);
   }
}
