package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.CommandValidator;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * M13F F4.3: the one-level subcommand builder.
 *
 * <p>A command's {@code subcommands} is a mapping of child command definitions. A child is a normal command
 * definition, so its fields go through {@link CommandForms}; this class adds only what is specific to children:
 * <ul>
 *   <li>one level: a child cannot carry its own {@code subcommands}, and the builder refuses a parent that is already
 *       a child;</li>
 *   <li>names follow the parser ({@code letters, digits, '_' or '-'}) and collide case-insensitively, because the
 *       parser lower-cases keys and ignores a duplicate;</li>
 *   <li>{@code aliases} are not supported on children (the parser warns and ignores them). The builder never writes
 *       them and never deletes existing ones: they are reported by {@link #inactiveKeys} so the UI can show them as
 *       inactive/preserved;</li>
 *   <li>edits are fine-grained {@link EditOp}s on the child's own route, so siblings, comments and unknown keys stay.</li>
 * </ul>
 * Nothing here validates values; the parser stays the authority.
 */
public final class SubcommandForms {
   public static final String KEY = "subcommands";

   /** Keys a child may carry that the parser ignores. They are preserved, shown as inactive, never edited. */
   public static final List<String> INACTIVE_KEYS = List.of("aliases", KEY);

   private SubcommandForms() {
   }

   /** The child names in config order. An absent or non-mapping {@code subcommands} reads as empty. */
   public static List<String> names(YamlDocument document, String parentRoute) {
      Section subs = subs(document, parentRoute);
      return subs == null ? List.of() : subs.getRoutesAsStrings(false).stream().toList();
   }

   /** The child's keys the parser ignores, in the order stored; empty when none are present. */
   public static List<String> inactiveKeys(YamlDocument document, String parentRoute, String name) {
      Section child = child(document, parentRoute, name);
      List<String> present = new ArrayList<>();
      if (child != null) {
         for (String key : INACTIVE_KEYS) {
            if (child.contains(key)) {
               present.add(key);
            }
         }
      }

      return present;
   }

   /** Adds a child. {@code fields} must include a non-blank {@code command}. */
   public static List<EditOp> add(
      CommandTypeRegistry registry, YamlDocument document, String parentRoute, String name, String type, Map<String, Object> fields
   ) {
      requireTopLevel(parentRoute);
      requireMappingOrAbsent(document, parentRoute);
      String id = requireName(name);
      for (String existing : names(document, parentRoute)) {
         if (existing.toLowerCase(Locale.ROOT).equals(id.toLowerCase(Locale.ROOT))) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandNamedAlreadyExistsNames", "existing", existing));
         }
      }

      Object command = fields == null ? null : fields.get("command");
      if (command == null || String.valueOf(command).isBlank()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandNeedsCommandLine"));
      }

      return CommandForms.apply(registry, document, childRoute(parentRoute, id), type, checked(fields));
   }

   /** Changes the child's type and/or fields; unknown keys, aliases and nested data are untouched. */
   public static List<EditOp> update(
      CommandTypeRegistry registry, YamlDocument document, String parentRoute, String name, String type, Map<String, Object> fields
   ) {
      requireTopLevel(parentRoute);
      String id = requireChild(document, parentRoute, name);
      String route = childRoute(parentRoute, id);
      String resolved = type == null || type.isBlank() ? CommandForms.currentType(document, route) : type;
      return CommandForms.apply(registry, document, route, resolved, checked(fields));
   }

   public static List<EditOp> remove(YamlDocument document, String parentRoute, String name) {
      requireTopLevel(parentRoute);
      String id = requireChild(document, parentRoute, name);
      return List.of(EditOp.remove(childRoute(parentRoute, id)));
   }

   /**
    * Renames a child in place: its position and every key inside it, aliases and unknown keys included, stay as they
    * are. The new name follows the parser's rules and may not collide, ignoring case, with another child. Renaming to
    * the same text is a no-op (no operation).
    */
   public static List<EditOp> rename(YamlDocument document, String parentRoute, String name, String newName) {
      requireTopLevel(parentRoute);
      String id = requireChild(document, parentRoute, name);
      String target = requireName(newName);
      if (target.equals(id)) {
         return List.of();
      }

      Section subs = subs(document, parentRoute);
      for (String existing : subs.getRoutesAsStrings(false)) {
         if (!existing.equals(id) && existing.toLowerCase(Locale.ROOT).equals(target.toLowerCase(Locale.ROOT))) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandNamedAlreadyExistsNames", "existing", existing));
         }
      }

      Map<String, Object> result = new LinkedHashMap<>();
      for (String key : subs.getRoutesAsStrings(false)) {
         result.put(key.equals(id) ? target : key, EditOp.deepCopy(subs.get(key)));
      }

      return List.of(EditOp.replace(parentRoute + "." + KEY, result));
   }

   /** Moves a child by {@code delta} positions in the mapping; keys and contents are unchanged. */
   public static List<EditOp> move(YamlDocument document, String parentRoute, String name, int delta) {
      requireTopLevel(parentRoute);
      String id = requireChild(document, parentRoute, name);
      Section subs = subs(document, parentRoute);
      List<String> order = new ArrayList<>(subs.getRoutesAsStrings(false));
      int from = order.indexOf(id);
      int to = from + delta;
      if (to < 0 || to >= order.size()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of(delta < 0 ? "diag.subcommandForms.cannotMoveTop" : "diag.subcommandForms.cannotMoveBottom"));
      }

      order.remove(from);
      order.add(to, id);
      Map<String, Object> result = new LinkedHashMap<>();
      for (String key : order) {
         result.put(key, EditOp.deepCopy(subs.get(key)));
      }

      return List.of(EditOp.replace(parentRoute + "." + KEY, result));
   }

   private static Map<String, Object> checked(Map<String, Object> fields) {
      Map<String, Object> out = new LinkedHashMap<>();
      if (fields == null) {
         return out;
      }

      for (Map.Entry<String, Object> field : fields.entrySet()) {
         String key = field.getKey() == null ? "" : field.getKey().trim().toLowerCase(Locale.ROOT);
         if (key.equals("aliases")) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.aliasesSupportedSubcommandsParserIgnores"));
         }

         if (key.equals(KEY)) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandsCannotNestedOnlyOne"));
         }

         out.put(field.getKey(), field.getValue());
      }

      return out;
   }

   private static String childRoute(String parentRoute, String name) {
      return parentRoute + "." + KEY + "." + name;
   }

   private static void requireTopLevel(String parentRoute) {
      if (parentRoute == null || parentRoute.isBlank() || (parentRoute + ".").contains("." + KEY + ".")) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandsCannotNestedOnlyOne"));
      }
   }

   private static void requireMappingOrAbsent(YamlDocument document, String parentRoute) {
      if (document.contains(parentRoute + "." + KEY) && !document.isSection(parentRoute + "." + KEY)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandsMappingSoBuilderWill"));
      }
   }

   private static String requireName(String name) {
      if (name == null || !CommandValidator.isValidName(name)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.invalidSubcommandNameUseLetters", "name", name));
      }

      return name;
   }

   private static String requireChild(YamlDocument document, String parentRoute, String name) {
      Section subs = subs(document, parentRoute);
      if (subs != null && name != null) {
         for (String key : subs.getRoutesAsStrings(false)) {
            if (key.equals(name)) {
               requireName(key);
               if (!subs.isSection(key)) {
                  throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.subcommandSectionSoCannotEdited", "key", key));
               }

               return key;
            }
         }
      }

      throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.subcommandForms.noSubcommand", "name", name));
   }

   private static Section subs(YamlDocument document, String parentRoute) {
      String route = parentRoute + "." + KEY;
      return document.isSection(route) ? document.getSection(route) : null;
   }

   private static Section child(YamlDocument document, String parentRoute, String name) {
      Section subs = subs(document, parentRoute);
      return subs != null && name != null && subs.isSection(name) ? subs.getSection(name) : null;
   }
}
