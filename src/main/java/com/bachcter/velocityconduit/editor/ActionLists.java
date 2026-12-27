package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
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

   /** The list at {@code route} as detached maps; an absent list reads as empty. */
   public static List<Map<String, Object>> read(YamlDocument document, String route) {
      return readList(document.get(route));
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
      return EditOp.set(route, entries);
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
      return EditOp.set(route, entries);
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
            before.keySet().removeIf(key -> !given.contains(key) && !key.equals("type") && ActionSchema.allKnownKeys(registry).contains(key)); // the type keeps its place
         }
         built.add(buildEntry(registry, one.type(), one.fields(), before, scope, true));
      }

      List<Map<String, Object>> place = entries.subList(index, index + count);
      place.clear();
      place.addAll(built);
      return EditOp.set(route, entries);
   }

   public static EditOp remove(YamlDocument document, String route, int index) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      entries.remove(index);
      return EditOp.set(route, entries);
   }

   /**
    * Copies the entry at {@code index} and inserts the copy directly after it (M10c block copy). Every field — including
    * any key the editor does not recognise — is carried over, so duplicating a block never drops foreign data.
    */
   public static EditOp duplicate(YamlDocument document, String route, int index) {
      List<Map<String, Object>> entries = read(document, route);
      requireIndex(entries, index);
      requireRoom(entries.size());
      entries.add(index + 1, new LinkedHashMap<>(entries.get(index)));
      return EditOp.set(route, entries);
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
      return EditOp.set(route, entries);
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
         Object encoded = FieldCodec.encode(key, ActionSchema.kindOf(registry, key), entry.get(key), field.getValue()).orElse(NO_CHANGE);
         if (encoded == NO_CHANGE) {
            continue;
         }

         var spec = ActionSchema.fieldsOf(registry, normalised).stream().filter(candidate -> candidate.key().equals(key)).findFirst().orElse(null);
         if (FieldCodec.empties(spec, field.getValue())) {
            entry.remove(key);
         } else {
            entry.put(key, encoded);
         }
      }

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
