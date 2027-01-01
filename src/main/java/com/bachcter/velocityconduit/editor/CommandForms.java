package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The pure form logic of M8c: it turns a requested form change into {@link EditOp}s over the draft's detached
 * document. It knows which fields are valid for a command type (so an unrelated field is never written). It never
 * removes a field implicitly: when the type changes, fields the new type does not use become inactive but stay in the
 * file, and so does any key it does not know (for example {@code x-owner}). Removal is the explicit {@link #clear}, or an
 * optional field submitted as blank text ({@link FieldCodec#empties}): that is how a form says it was emptied.
 *
 * <p>Nothing here validates values: the parser is the only authority. The schema only decides what the form offers.
 */
public final class CommandForms {
   private CommandForms() {
   }

   /**
    * Applies a whole-form edit: the new type plus the fields the form collected.
    *
    * @param route the command's dotted route in the draft document, already resolved through the wrapper
    *              ({@link DraftRoutes#definition}); for a wrapped file it is {@code commands.alert}
    */
   public static List<EditOp> apply(CommandTypeRegistry registry, YamlDocument document, String route, String type, Map<String, Object> fields) {
      return apply(registry, document, route, type, fields, false);
   }

   /** @param usage M43c: whether it is one of the usages of a command */
   static List<EditOp> apply(CommandTypeRegistry registry, YamlDocument document, String route, String type, Map<String, Object> fields, boolean usage) {
      String normalised = CommandSchema.normalise(type);
      if (!CommandSchema.isKnownType(registry, normalised)) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.commandForms.knownCommandTypeValid", "type", type, "ids", String.join(", ", registry.ids())));
      }

      List<EditOp> ops = new ArrayList<>();
      // M13F F4.4: a type switch changes the active form, never the data. Known fields the new type does not use stay
      // in the file as inactive/preserved; removing one is the explicit clear() operation.
      Section existing = section(document, route);
      if (existing == null || existing.contains(CommandSchema.TYPE) || !normalised.equals(CommandFactory.typeOf(existing))) { // M43c: one that needs no type is not given one
         ops.add(EditOp.set(route + "." + CommandSchema.TYPE, normalised));
      }

      // Switching a non-sequence command to sequence must create the list that the action editor will manage.
      // Without it the detail UI can render, but the command remains invalid until the YAML is manually repaired.
      boolean idle = existing != null && (existing.contains(CommandFactory.USAGES) || existing.isSection("subcommands"));
      if (registry.has(normalised, CommandTypeRegistry.Capability.ACTION_LIST) && !idle && (existing == null || !existing.contains("actions"))) {
         ops.add(EditOp.set(route + ".actions", List.of()));
      }
      Map<String, Object> provided = fields == null ? Map.of() : fields;
      for (Map.Entry<String, Object> entry : provided.entrySet()) {
         String key = CommandSchema.key(registry, entry.getKey());
         if (key.equals(CommandSchema.TYPE)) {
            continue;
         }

         requireAllowed(registry, normalised, key, usage);
         // M13F F3: encode through the field codec against the stored node, so unchanged text is a no-op and a List
         // or boolean is never replaced by its display text.
         FieldCodec.encode(key, CommandSchema.kindOf(registry, key), existing == null ? null : existing.get(key), entry.getValue())
            .ifPresent(value -> ops.add(change(registry, normalised, route, key, entry.getValue(), value, usage)));
      }

      return ops;
   }

   /** Sets a single known field, refusing one that is not valid for the command's current type. */
   public static List<EditOp> set(CommandTypeRegistry registry, YamlDocument document, String route, String field, Object value) {
      return set(registry, document, route, field, value, false);
   }

   static List<EditOp> set(CommandTypeRegistry registry, YamlDocument document, String route, String field, Object value, boolean usage) {
      String key = CommandSchema.key(registry, field);
      if (key.equals(CommandSchema.TYPE)) {
         return apply(registry, document, route, String.valueOf(value), Map.of(), usage);
      }

      String type = currentType(document, route);
      requireAllowed(registry, type, key, usage);
      Section existing = section(document, route);
      return FieldCodec.encode(key, CommandSchema.kindOf(registry, key), existing == null ? null : existing.get(key), value)
         .map(encoded -> List.of(change(registry, type, route, key, value, encoded, usage)))
         .orElse(List.of());
   }

   /** The operation for one changed field: an optional field that was emptied is taken out, anything else is stored. */
   private static EditOp change(CommandTypeRegistry registry, String type, String route, String key, Object submitted, Object encoded, boolean usage) {
      return FieldCodec.empties(CommandSchema.form(registry, type, usage).field(key).orElse(null), submitted)
         ? EditOp.remove(route + "." + key)
         : EditOp.set(route + "." + key, encoded);
   }

   /** Removes a known field; a foreign (unknown) field is refused so it is never dropped by accident. */
   public static List<EditOp> clear(CommandTypeRegistry registry, YamlDocument document, String route, String field) {
      String key = CommandSchema.key(registry, field);
      if (!CommandSchema.allKnownKeys(registry).contains(key) && !key.equals(CommandTypeRegistry.ARGUMENTS.key())) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.commandForms.editorFieldExtraFieldsKept", "field", field));
      }

      return List.of(EditOp.remove(route + "." + key));
   }

   private static void requireAllowed(CommandTypeRegistry registry, String type, String key, boolean usage) {
      if (CommandSchema.isAllowed(registry, type, key, usage)) {
         return;
      }

      if (type == null || type.isBlank()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.commandForms.chooseCommandTypeFirstBelongs", "key", key));
      }

      throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.commandForms.fieldValidCommand", "key", key, "type", type));
   }

   /** The definition's current {@code type}, lower-cased, or an empty string when absent. */
   public static String currentType(YamlDocument document, String route) {
      Section section = section(document, route);
      if (section == null) {
         return "";
      }

      return CommandFactory.typeOf(section);
   }

   /** The definition's fields as a flat key/value map (sections and lists summarised as their key/size). */
   public static Map<String, Object> values(YamlDocument document, String route) {
      Map<String, Object> values = new LinkedHashMap<>();
      Section section = section(document, route);
      if (section == null) {
         return values;
      }

      for (String key : section.getRoutesAsStrings(false)) {
         values.put(key, section.get(key));
      }

      return values;
   }

   private static Section section(YamlDocument document, String route) {
      if (route == null || !document.isSection(route)) {
         return null;
      }

      return document.getSection(route);
   }
}
