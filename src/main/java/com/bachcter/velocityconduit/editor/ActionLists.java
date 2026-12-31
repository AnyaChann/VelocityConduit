package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The pure action-list logic of M8c: read, add, edit, delete and reorder entries of an action list. Each mutation
 * returns one {@link EditOp} that replaces the whole list, so the session's op log and revision stay meaningful.
 *
 * <p>Every entry keeps any key the editor does not recognise (for example {@code x-note}); only the schema's own
 * action fields are ever set or cleared, and only when the entry's type actually supports them.
 */
public final class ActionLists {
   private ActionLists() {
   }

   /** The list at {@code route} as detached maps; an absent list reads as empty. It may be one inside an action, see {@link ActionPlace#on}. */
   public static List<Map<String, Object>> read(YamlDocument document, String route) {
      List<Map<String, Object>> list = readList(document.get(ActionPlace.slotRoute(route)));
      for (ActionPlace.Turn turn : ActionPlace.way(route)) {
         list = ActionPlace.into(list, turn);
      }
      return list;
   }

   /** Puts {@code entries} at {@code route}: the slot's whole list, with this list changed in it. */
   private static EditOp write(YamlDocument document, String route, List<Map<String, Object>> entries) {
      List<ActionPlace.Turn> way = ActionPlace.way(route);
      if (way.isEmpty()) {
         return EditOp.set(route, entries);
      }

      String slot = ActionPlace.slotRoute(route);
      List<Map<String, Object>> whole = readList(document.get(slot));
      put(whole, way, entries);
      return EditOp.set(slot, whole);
   }

   private static void put(List<Map<String, Object>> list, List<ActionPlace.Turn> way, List<Map<String, Object>> entries) {
      ActionPlace.Turn turn = way.get(0);
      if (way.size() == 1) {
         ActionPlace.put(list, turn, entries);
         return;
      }

      List<Map<String, Object>> inner = ActionPlace.into(list, turn);
      put(inner, way.subList(1, way.size()), entries);
      ActionPlace.put(list, turn, inner);
   }

   /** Entries that are maps already, as they are; a list that is something else is refused. */
   @SuppressWarnings("unchecked") // a detached copy (EditOp.deepCopy) holds lists of String-keyed maps
   static List<Map<String, Object>> listOf(Object value) {
      if (value == null) {
         return new ArrayList<>();
      }

      if (!(value instanceof List<?> list) || !list.stream().allMatch(one -> one instanceof Map<?, ?>)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.valueActionList"));
      }

      return (List<Map<String, Object>>)list;
   }

   /**
    * M43d: a change to the branches of an action.
    *
    * @param op     add, remove, copy, move or set; drop takes a list like {@code else} out
    * @param branch which one, counted from 0
    * @param delta  how far it moves
    * @param values what is set: {@code if} (a list of conditions) or {@code weight}; for drop, {@code list} names it
    */
   public record BranchChange(String op, int branch, int delta, Map<String, Object> values) {
   }

   public static EditOp branch(ActionTypeRegistry registry, YamlDocument document, String route, int index, BranchChange change) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      Map<String, Object> entry = entries.get(index);
      String type = typeOf(entry);
      if (change.op().equals("drop")) { // a list the action can do without, with all that is in it
         String list = String.valueOf(change.values().get("list"));
         if (!ActionSchema.holds(registry, type, list, FieldKind.ACTIONS) || ActionSchema.fieldsOf(registry, type).stream().anyMatch(field -> field.key().equals(list) && field.required())) {
            throw ActionPlace.gone();
         }
         entry.remove(list);
         return write(document, route, entries);
      }

      if (!ActionSchema.holds(registry, type, "branches", FieldKind.BRANCHES)) {
         throw ActionPlace.gone();
      }

      List<Map<String, Object>> branches = listOf(entry.get("branches"));
      if (!change.op().equals("add") && (change.branch() < 0 || change.branch() >= branches.size())) {
         throw ActionPlace.gone();
      }

      switch (change.op()) {
         case "add" -> branches.add(newBranch(type));
         case "copy" -> branches.add(change.branch() + 1, asMap(branches.get(change.branch())));
         case "remove" -> {
            if (branches.size() == 1) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.lastBranch"));
            }
            branches.remove(change.branch());
         }
         case "move" -> {
            int target = change.branch() + change.delta();
            if (target < 0 || target >= branches.size()) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(target < 0 ? "diag.actionLists.cannotMoveTop" : "diag.actionLists.cannotMoveBottom"));
            }
            branches.add(target, branches.remove(change.branch()));
         }
         case "set" -> {
            Map<String, Object> branch = branches.get(change.branch());
            change.values().forEach((key, value) -> {
               if (key.equals("if") && type.equals("choose")) {
                  branch.put(key, value == null ? new ArrayList<>() : EditOp.deepCopy(value));
               } else if (key.equals("weight") && type.equals("random")) {
                  FieldCodec.encode(key, FieldKind.NUMBER, branch.get(key), value).ifPresent(number -> branch.put(key, number));
               } else {
                  throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.fieldValidAction", "key", key, "normalised", type));
               }
            });
         }
         default -> throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.web.unknownOp", "op", change.op()));
      }

      if (branches.size() > com.bachcter.velocityconduit.actions.ActionParser.MAX_BRANCHES) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(
            "diag.actionParser.tooManyBranches", "count", branches.size(), "max", com.bachcter.velocityconduit.actions.ActionParser.MAX_BRANCHES));
      }

      entry.put("branches", branches);
      return write(document, route, entries);
   }

   /**
    * One of the branches of an entry, of the items of its menu or of the parts of its dialog, counted from 1; empty when it is
    * not there. For those who read beside the parser.
    */
   static Map<String, Object> branch(Map<String, Object> entry, String group, int number) {
      return entry.get(group) instanceof List<?> branches && number >= 1 && number <= branches.size() && EditOp.deepCopy(branches.get(number - 1)) instanceof Map<?, ?>
         ? asMap(branches.get(number - 1)) : Map.of();
   }

   /** The entries of a list inside an entry: of its field {@code key}, or of the one with that number there. */
   static List<Map<String, Object>> inside(Map<String, Object> entry, String key, int number) {
      Object list = number > 0 ? branch(entry, key, number).get("actions") : entry.get(key);
      return list instanceof List<?> ? readList(list) : List.of();
   }

   /**
    * Every entry of a list and of the lists inside its entries, in the order they are written, each with the number of the
    * outermost action it belongs to. For those who only read: it knows the lists by their names and needs no registry.
    */
   static void everyEntry(Object list, java.util.function.BiConsumer<Integer, Map<?, ?>> found) {
      if (list instanceof List<?> entries) {
         for (int at = 0; at < entries.size(); at++) {
            everyEntry(entries.get(at), at + 1, 0, found);
         }
      }
   }

   private static void everyEntry(Object entry, int number, int depth, java.util.function.BiConsumer<Integer, Map<?, ?>> found) {
      Object plain = entry instanceof Section ? EditOp.deepCopy(entry) : entry;
      if (!(plain instanceof Map<?, ?> map) || depth > 4 * com.bachcter.velocityconduit.actions.ActionParser.MAX_INSIDE) {
         return;
      }

      found.accept(number, map);
      for (String key : List.of("actions", "else", "otherwise", "on_close")) {
         if (map.get(key) instanceof List<?> inner) {
            inner.forEach(one -> everyEntry(one, number, depth + 1, found));
         }
      }

      for (String group : List.of("branches", "items", "parts")) {
         if (map.get(group) instanceof List<?> branches) {
            for (Object branch : branches) {
               Object held = branch instanceof Section ? EditOp.deepCopy(branch) : branch;
               if (held instanceof Map<?, ?> one && one.get("actions") instanceof List<?> inner) {
                  inner.forEach(action -> everyEntry(action, number, depth + 1, found));
               }
            }
         }
      }
   }

   private static Map<String, Object> newBranch(String type) {
      Map<String, Object> branch = new LinkedHashMap<>();
      if (type.equals("choose")) {
         branch.put("if", new ArrayList<>());
      } else {
         branch.put("weight", 1);
      }
      branch.put("actions", new ArrayList<>());
      return branch;
   }

   /** What a new action holds before anybody has filled it: empty lists, so there is something to put actions into. */
   private static void outline(String type, List<FieldSpec> fields, Map<String, Object> entry) {
      for (FieldSpec spec : fields) {
         if (!spec.required() || entry.get(spec.key()) != null) {
            continue;
         }

         if (spec.kind() == FieldKind.BRANCHES) {
            List<Object> branches = new ArrayList<>();
            branches.add(newBranch(type));
            if (type.equals("random")) {
               branches.add(newBranch(type));
            }
            entry.put(spec.key(), branches);
         } else if (!spec.kind().textEditable()) {
            entry.put(spec.key(), new ArrayList<>());
         }
      }
   }

   /** Detaches a raw YAML list node (a {@code List} of sections/maps) into independent maps. Null reads as empty. */
   public static List<Map<String, Object>> readList(Object raw) {
      if (raw == null) {
         return new ArrayList<>();
      }

      if (!(raw instanceof List<?> list)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.valueActionList"));
      }

      List<Map<String, Object>> entries = new ArrayList<>(list.size());
      for (Object item : list) {
         entries.add(asMap(item));
      }

      return entries;
   }

   /** Marks a field the codec decided not to touch. */
   private static final Object NO_CHANGE = new Object();

   /** Appends an entry; the new entry's type and fields are validated against the schema for the list's scope. */
   public static EditOp add(
      ActionTypeRegistry registry, YamlDocument document, String route, String type, Map<String, Object> provided, ActionTypeRegistry.Scope scope
   ) {
      List<Map<String, Object>> entries = read(document, route);
      requireRoom(entries.size());
      entries.add(buildEntry(registry, type, provided, null, scope, true));
      return write(document, route, entries);
   }

   /** Replaces one entry, preserving its foreign fields; {@code type} null keeps the entry's current type. */
   public static EditOp update(
      ActionTypeRegistry registry, YamlDocument document, String route, int index, String type, Map<String, Object> provided, ActionTypeRegistry.Scope scope
   ) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      Map<String, Object> existing = entries.get(index);
      String resolved = type == null ? currentType(existing) : type;
      entries.set(index, buildEntry(registry, resolved, provided, existing, scope, false));
      return write(document, route, entries);
   }

   /**
    * An action somebody made.
    *
    * @param was where it stood in the list before, or -1 when it is a new one: it keeps what the editor does not know of
    */
   public record Entry(String type, Map<String, Object> fields, int was) {
   }

   /**
    * M41: puts {@code list} in the place of {@code count} entries in one edit. Its fields are all there are: one that is not
    * given is taken out, unlike in {@link #update}.
    */
   public static EditOp replace(
      ActionTypeRegistry registry, YamlDocument document, String route, int index, int count, List<Entry> list, ActionTypeRegistry.Scope scope
   ) {
      List<Map<String, Object>> entries = read(document, route);
      if (index != entries.size() || count != 0) {
         requireIndex(entries, index);
         requireIndex(entries, index + Math.max(1, count) - 1);
      }
      if (list.isEmpty() || count < 0) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.typeRequired"));
      }

      requireRoom(entries.size() - count + list.size() - 1);
      List<Map<String, Object>> built = new ArrayList<>();
      for (Entry one : list) {
         Map<String, Object> before = one.was() >= index && one.was() < index + count ? new LinkedHashMap<>(entries.get(one.was())) : null;
         if (before != null) {
            Set<String> given = one.fields().keySet();
            String was = typeOf(before);
            // the type keeps its place, and what a form for one type does not know of stays: who it is for, its conditions
            before.keySet().removeIf(key -> !given.contains(key) && !key.equals("type") && !ActionSchema.isCommon(registry, was, key) && ActionSchema.allKnownKeys(registry).contains(key));
         }
         built.add(buildEntry(registry, one.type(), one.fields(), before, scope, true));
      }

      List<Map<String, Object>> place = entries.subList(index, index + count);
      place.clear();
      place.addAll(built);
      return write(document, route, entries);
   }

   public static EditOp remove(YamlDocument document, String route, int index) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      entries.remove(index);
      return write(document, route, entries);
   }

   /**
    * Copies the entry at {@code index} and inserts the copy directly after it (M10c block copy). Every field — including
    * any key the editor does not recognise — is carried over, so duplicating a block never drops foreign data.
    */
   public static EditOp duplicate(YamlDocument document, String route, int index) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      requireRoom(entries.size());
      entries.add(index + 1, asMap(entries.get(index)));
      return write(document, route, entries);
   }

   /** Moves the entry at {@code index} by {@code delta} (-1 up, +1 down), clamped to the list bounds. */
   public static EditOp move(YamlDocument document, String route, int index, int delta) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      int target = index + delta;
      if (target < 0 || target >= entries.size()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(delta < 0 ? "diag.actionLists.cannotMoveTop" : "diag.actionLists.cannotMoveBottom"));
      }

      Map<String, Object> moved = entries.remove(index);
      entries.add(target, moved);
      return write(document, route, entries);
   }

   /** Refuses to grow a list that already holds the most actions the parser accepts. */
   static void requireRoom(int size) {
      if (size >= com.bachcter.velocityconduit.actions.ActionParser.MAX_ACTIONS) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tooManyActions", "count", size + 1, "max", com.bachcter.velocityconduit.actions.ActionParser.MAX_ACTIONS));
      }
   }

   /** The action type of an entry ({@code delay} for a bare delay step). */
   public static String typeOf(Map<String, Object> entry) {
      if (entry.containsKey(ActionSchema.DELAY)) {
         return ActionSchema.DELAY;
      }

      Object type = entry.get("type");
      return type == null ? "?" : ActionSchema.normalise(String.valueOf(type));
   }

   private static String currentType(Map<String, Object> entry) {
      return typeOf(entry);
   }

   /**
    * Builds one entry: starts from the existing entry (so foreign fields survive), clears known action fields the
    * type does not support, then applies the type and the provided fields.
    */
   static Map<String, Object> buildEntry(
      ActionTypeRegistry registry, String type, Map<String, Object> provided, Map<String, Object> existing, ActionTypeRegistry.Scope scope, boolean requireType
   ) {
      if (type == null || type.isBlank()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(requireType ? "diag.actionLists.typeRequired" : "diag.actionLists.noTypeToEdit"));
      }

      String normalised = ActionSchema.normalise(type);
      if (!ActionSchema.isKnown(registry, normalised, scope)) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.validActionTypeHereValid", "type", type, "scope", String.join(", ", ActionSchema.types(registry, scope))));
      }

      Map<String, Object> entry = existing == null ? new LinkedHashMap<>() : new LinkedHashMap<>(existing);
      Set<String> allowed = ActionSchema.allowedKeys(registry, normalised);
      for (String key : ActionSchema.allKnownKeys(registry)) {
         if (!allowed.contains(key)) {
            entry.remove(key);
         }
      }

      if (ActionSchema.isDelay(normalised)) {
         entry.remove("type");
      } else {
         entry.remove(ActionSchema.DELAY);
         entry.put("type", normalised);
      }

      // one key may mean two things: 'while' is a list of servers of an animation and the conditions of a repeat
      String before = existing == null ? normalised : typeOf(existing);
      if (!before.equals(normalised)) {
         entry.keySet().removeIf(key -> !key.equals("type") && allowed.contains(key) && ActionSchema.kindOf(registry, before, key) != ActionSchema.kindOf(registry, normalised, key));
      }

      Map<String, Object> fields = provided == null ? Map.of() : provided;
      for (Map.Entry<String, Object> field : fields.entrySet()) {
         String key = canonicalKey(allowed, field.getKey());
         if (!allowed.contains(key)) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.fieldValidAction", "key", field.getKey(), "normalised", normalised));
         }

         if (key.equals("type")) {
            continue;
         }

         // M13F F3: encode through the field codec against the entry's current value, so an unchanged field keeps its
         // exact node (a List of lines, a number) and a changed one is stored with the right shape.
         Object encoded = FieldCodec.encode(key, ActionSchema.kindOf(registry, normalised, key), entry.get(key), field.getValue()).orElse(NO_CHANGE);
         if (encoded == NO_CHANGE) {
            continue;
         }

         var spec = ActionSchema.fieldsOf(registry, normalised).stream().filter(candidate -> candidate.key().equals(key)).findFirst().orElse(null);
         if (FieldCodec.empties(spec, field.getValue()) || spec != null && !spec.required() && field.getValue() instanceof List<?> list && list.isEmpty()) {
            entry.remove(key);
         } else {
            entry.put(key, encoded);
         }
      }

      ActionTypeRegistry.Type registered = registry.find(normalised);
      if (scope == ActionTypeRegistry.Scope.PROXY_TRIGGER && existing == null && registered != null && registered.shares(ActionTypeRegistry.TO)) {
         entry.putIfAbsent(ActionTypeRegistry.TO, "everyone"); // it runs for nobody in particular
      }
      outline(normalised, ActionSchema.fieldsOf(registry, normalised), entry);

      // FieldSpec.required is enforced by the shared server-side operation, not just by browser form hints.
      // This stops empty blocks entering the detached draft through either the web API or the chat/core adapter.
      for (var spec : ActionSchema.fieldsOf(registry, normalised)) {
         if (spec.required() && isBlank(entry.get(spec.key()))) {
            throw new EditorBrowser.EditorOperationException(
               com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.requiredFieldBlankAction", "key", spec.key(), "normalised", normalised));
         }
      }

      return entry;
   }

   /**
    * Resolves a submitted field name to the schema's own spelling. The type vocabulary folds '-' into '_', but field
    * names such as {@code fade-in} and {@code fade-out} are stored with their dash; folding them made a form edit of
    * those fields fail as "not valid for a title action".
    */
   private static String canonicalKey(Set<String> allowed, String raw) {
      if (raw != null && allowed.contains(raw)) {
         return raw;
      }

      String normalised = ActionSchema.normalise(raw);
      for (String candidate : allowed) {
         if (ActionSchema.normalise(candidate).equals(normalised)) {
            return candidate;
         }
      }

      return normalised;
   }

   private static boolean isBlank(Object value) {
      return value == null || value instanceof CharSequence text && text.toString().isBlank();
   }

   /** A short one-line description of an entry, for the list view, from the built-in action types. */
   public static String describe(Map<String, Object> entry) {
      return describe(entry, com.bachcter.velocityconduit.registry.RegistrySet.builtIns().build().actions());
   }

   /**
    * A short one-line description of an entry, for the list view. The action type names the fields it is summed up by
    * (see {@code ActionTypeRegistry.Field#inSummary}), so a new action type needs no change here.
    */
   public static String describe(Map<String, Object> entry, com.bachcter.velocityconduit.actions.ActionTypeRegistry registry) {
      String type = typeOf(entry);
      if (type.equals(ActionSchema.DELAY)) {
         return "delay " + scalar(entry.get(ActionSchema.DELAY));
      }

      return registry.summarise(type, entry, ActionLists::scalar);
   }

   /**
    * M36e: what an action is set to, in one line for the web page: the summary fields as a form shows them ("2s",
    * "rules", "points = 5"). {@link #describe(Map, ActionTypeRegistry)} is the chat's version, where an arrow stands
    * between the type's id and its target and a list is only counted.
    */
   public static String line(ActionTypeRegistry registry, String type, Map<String, String> values) {
      if (ActionSchema.DELAY.equals(type)) {
         return values.getOrDefault(ActionSchema.DELAY, "");
      }

      ActionTypeRegistry.Type registered = registry.find(type);
      if (registered == null) {
         return "";
      }

      StringBuilder line = new StringBuilder();
      for (ActionTypeRegistry.Field field : registered.fields()) {
         String value = values.get(field.key());
         if (field.summary() == null || value == null || value.isBlank()) {
            continue;
         }

         if (line.length() > 0) {
            line.append(field.summary().startsWith("=") ? " = " : " / ");
         }

         line.append(value);
      }

      return line.toString();
   }

   private static String scalar(Object raw) {
      if (raw == null) {
         return "";
      }

      if (raw instanceof Section section) {
         return Messages.server("preview.count.fields", "count", section.getKeys().size());
      }

      if (raw instanceof Map<?, ?> map) {
         return Messages.server("preview.count.fields", "count", map.size());
      }

      if (raw instanceof List<?> list) {
         return Messages.server("preview.count.items", "count", list.size());
      }

      return String.valueOf(raw);
   }

   /** The foreign (unknown) keys inside an entry, so the view can point them out as kept. */
   public static List<String> foreignKeys(ActionTypeRegistry registry, Map<String, Object> entry) {
      List<String> keys = new ArrayList<>();
      for (String key : entry.keySet()) {
         if (!ActionSchema.allKnownKeys(registry).contains(key)) {
            keys.add(key);
         }
      }

      return keys;
   }

   @SuppressWarnings("unchecked") // the parsed YAML tree holds String keys; a Map cast cannot be checked at run time
   private static Map<String, Object> asMap(Object item) {
      Object copy = EditOp.deepCopy(item);
      if (copy instanceof Map<?, ?> map) {
         return (Map<String, Object>)map;
      }

      throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.actionListEntrySectionLike"));
   }

   private static void requireIndex(List<?> entries, int index) {
      if (index < 0 || index >= entries.size()) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.actionLists.noActionAtPositionList", "index", index, "entriesCount", entries.size()));
      }
   }
}
