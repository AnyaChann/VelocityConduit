package com.bachcter.velocityconduit.editor.schema;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The schema of one entry in an action list, mirroring the vocabulary of {@code ActionParser} (M8a design §3). Which
 * types are offered depends on where the list lives: a typed command sequence can use the player-facing actions, a
 * trigger can additionally start other triggers and run commands, and a proxy-wide trigger only the player-less ones.
 *
 * <p>This class no longer keeps its own type/field lists: {@link ActionTypeRegistry} is the single source (M11-C), and
 * the editor vocabulary, the parser's accepted types and {@code WebViews.actionList} all derive from it. Which scopes
 * a list offers is {@link ActionTypeRegistry.Scope}.
 *
 * <p>A delay entry has no {@code type}; it is written as {@code delay: 3s}. All other entries carry a {@code type}
 * plus that type's fields.
 */
public final class ActionSchema {
   /** Special "type" for a pause; it is written as a bare {@code delay} key. */
   public static final String DELAY = ActionTypeRegistry.DELAY;

   private ActionSchema() {
   }

   public static FieldKind kindOf(ActionTypeRegistry registry, String key) {
      return registry.kindOf(key);
   }

   /** The action types offered for a scope, in form order (delay is always offered last, as a special entry). */
   public static List<String> types(ActionTypeRegistry registry, ActionTypeRegistry.Scope scope) {
      List<String> types = new ArrayList<>(registry.types(scope));
      types.add(DELAY);
      return List.copyOf(types);
   }

   public static boolean isKnown(ActionTypeRegistry registry, String type, ActionTypeRegistry.Scope scope) {
      return types(registry, scope).contains(normalise(type));
   }

   public static boolean isDelay(String type) {
      return DELAY.equals(normalise(type));
   }

   /** The fields of an action type (never includes {@code type} itself, or {@code delay} for a delay entry). */
   public static List<FieldSpec> fieldsOf(ActionTypeRegistry registry, String type) {
      String normalised = normalise(type);
      if (normalised.equals(DELAY)) {
         return List.of(FieldSpec.required(ActionTypeRegistry.DELAY_FIELD.key(), ActionTypeRegistry.DELAY_FIELD.help()));
      }

      List<FieldSpec> fields = new ArrayList<>();
      for (ActionTypeRegistry.Field field : registry.fieldsOf(normalised)) {
         fields.add(new FieldSpec(field.key(), field.required(), field.help(), field.kind(), field.formatted(), field.offer()));
      }

      return List.copyOf(fields);
   }

   public static NodeSpec form(ActionTypeRegistry registry, String type) {
      return new NodeSpec(normalise(type), fieldsOf(registry, type));
   }

   /** Every key valid for the type: {@code type} (except for a delay) plus the type's own fields. */
   public static Set<String> allowedKeys(ActionTypeRegistry registry, String type) {
      Set<String> keys = new LinkedHashSet<>();
      String normalised = normalise(type);
      if (!normalised.equals(DELAY)) {
         keys.add("type");
      }

      for (FieldSpec field : fieldsOf(registry, normalised)) {
         keys.add(field.key());
      }

      return keys;
   }

   /** Every action key the editor knows across all types; anything else inside an entry is foreign and preserved. */
   public static Set<String> allKnownKeys(ActionTypeRegistry registry) {
      Set<String> keys = new LinkedHashSet<>();
      keys.add("type");
      keys.add(DELAY);
      keys.addAll(registry.allFieldKeys());
      return keys;
   }

   /** Normalises a type the way {@code ActionParser} does (case-insensitive, '-'/' ' for '_'). */
   public static String normalise(String type) {
      return ActionTypeRegistry.normalise(type);
   }
}
