package com.bachcter.velocityconduit.i18n;

import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.registry.RegistrySet;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The display text the registries declare (event labels, condition phrases, field help, action-list names, trigger
 * settings and their groups), exposed as message keys derived from the registered ids. The English text stays where it
 * is declared, next to the registration, and becomes the English value of the key; a language file translates the key.
 * So a new event, condition, action or field needs no change here: its text is picked up from its registration, and
 * shows in English until a language file translates it.
 *
 * <p>Keys:
 * <ul>
 *   <li>{@code registry.event.<id>.label | .description | .note}, {@code registry.eventGroup.<slug>}, {@code registry.eventSource.<slug>}</li>
 *   <li>{@code registry.condition.<id>.label | .negLabel | .help}, {@code registry.conditionGroup.<op>.label | .help},
 *       {@code registry.condition.subject.player}</li>
 *   <li>{@code registry.triggerField.<key>.label | .help}, {@code registry.triggerField.<key>.option.<value>},
 *       {@code registry.triggerGroup.<slug>.label | .help}</li>
 *   <li>{@code registry.action.<type>.<field>.help}, {@code registry.slot.<id>.label | .help}</li>
 *   <li>{@code registry.commandField.<field>.help} (fields every command has), {@code registry.command.<type>.<field>.help}</li>
 *   <li>{@code registry.option.<field>.<value>} (M40e: the choices of a field of an action or a command)</li>
 *   <li>{@code registry.value.<name>.description} (M17h: the values a trigger run fills)</li>
 * </ul>
 *
 * <p>The interfaces receive the English text from the server (it also drives logic, such as grouping settings) and
 * translate it at the moment they show it, by finding the key whose English value it is. The same English text under
 * two keys must therefore translate the same way in a language; the localization check enforces it.
 */
public final class RegistryText {
   public static final String PREFIX = "registry.";

   private RegistryText() {
   }

   /** Every registry display text as key → English, in a stable order. Blank texts are skipped. */
   @SuppressWarnings("unchecked") // describe() returns plain maps; a Map cast cannot be checked at run time
   public static Map<String, String> defaults(RegistrySet registries) {
      Map<String, String> out = new LinkedHashMap<>();

      registries.events().presentations().forEach((id, view) -> {
         put(out, "registry.event." + id + ".label", view.get("label"));
         put(out, "registry.event." + id + ".description", view.get("description"));
         put(out, "registry.event." + id + ".note", view.get("note"));
         String group = view.get("group");
         put(out, "registry.eventGroup." + slug(group), group);
         put(out, "registry.eventSource." + slug(view.get("source")), view.get("source"));
      });

      Map<String, Object> conditions = registries.conditions().describe();
      for (Object scopeView : conditions.values()) {
         Map<String, Object> scope = (Map<String, Object>) scopeView;
         for (Map<String, Object> leaf : (List<Map<String, Object>>) scope.get("leaves")) {
            String id = String.valueOf(leaf.get("id"));
            put(out, "registry.condition." + id + ".label", leaf.get("label"));
            put(out, "registry.condition." + id + ".negLabel", leaf.get("negLabel"));
            put(out, "registry.condition." + id + ".help", leaf.get("help"));
         }

         ((Map<String, Object>) scope.get("groupInfo")).forEach((operator, info) -> {
            Map<String, Object> pair = (Map<String, Object>) info;
            put(out, "registry.conditionGroup." + operator + ".label", pair.get("label"));
            put(out, "registry.conditionGroup." + operator + ".help", pair.get("help"));
         });
         Object subject = scope.get("subject");
         if (subject != null && !String.valueOf(subject).isBlank()) {
            put(out, "registry.condition.subject." + slug(String.valueOf(subject).replaceFirst("^the ", "")), subject);
         }
      }

      TriggerSchema schema = new TriggerSchema(registries);
      for (TriggerSchema.FieldView view : schema.fieldViews(Set.copyOf(schema.eventIds()), null)) {
         put(out, "registry.triggerField." + view.key() + ".label", view.label());
         put(out, "registry.triggerField." + view.key() + ".help", view.help());
         for (TriggerSchema.Option option : view.options()) {
            put(out, "registry.triggerField." + view.key() + ".option." + (option.value().isEmpty() ? "default" : slug(option.value())), option.label());
         }

         put(out, "registry.triggerGroup." + slug(view.group()) + ".label", view.group());
         put(out, "registry.triggerGroup." + slug(view.group()) + ".help", TriggerSchema.groupHelp(view.group()));
      }

      // M17c: what people read a type, a command type and a placeholder by (Wiki reference, type pickers).
      for (ActionTypeRegistry.Scope scope : EnumSet.allOf(ActionTypeRegistry.Scope.class)) {
         for (String type : registries.actions().types(scope)) {
            ActionTypeRegistry.Type registered = registries.actions().find(type);
            put(out, "registry.actionType." + type + ".label", registered.label());
            put(out, "registry.actionType." + type + ".description", registered.description());
         }
      }

      for (String type : registries.commands().ids()) {
         CommandTypeRegistry.Type registered = registries.commands().find(type);
         put(out, "registry.commandType." + type + ".label", registered.label());
         put(out, "registry.commandType." + type + ".description", registered.description());
      }

      // M17h: the values a run fills (%trigger%, %kick_reason%, %failure_reason% …)
      for (com.bachcter.velocityconduit.actions.RunValues.Value value : com.bachcter.velocityconduit.actions.RunValues.ALL) {
         put(out, "registry.value." + value.name() + ".label", value.label());
         put(out, "registry.value." + value.name() + ".description", value.description());
      }

      for (PlaceholderRegistry.Entry placeholder : registries.placeholders().all()) {
         put(out, "registry.placeholder." + placeholder.name() + ".label", placeholder.label());
         put(out, "registry.placeholder." + placeholder.name() + ".description", placeholder.description());
      }

      for (ActionTypeRegistry.Scope scope : EnumSet.allOf(ActionTypeRegistry.Scope.class)) {
         for (String type : registries.actions().types(scope)) {
            for (ActionTypeRegistry.Field field : registries.actions().fieldsOf(type)) {
               put(out, "registry.action." + type + "." + field.key() + ".help", field.help());
               field.offer().options().forEach((value, label) -> put(out, "registry.option." + field.key() + "." + value, label));
            }
         }
      }

      for (ActionSlotRegistry.Slot slot : registries.slots().all()) {
         put(out, "registry.slot." + slot.id() + ".label", slot.label());
         put(out, "registry.slot." + slot.id() + ".help", slot.help());
      }

      for (FieldSpec field : registries.commands().commonFields()) {
         put(out, "registry.commandField." + field.key() + ".help", field.help());
      }

      for (String type : registries.commands().ids()) {
         for (FieldSpec field : registries.commands().fieldsOf(type)) {
            String common = out.get("registry.commandField." + field.key() + ".help");
            if (common == null || !common.equals(field.help())) {
               put(out, "registry.command." + type + "." + field.key() + ".help", field.help());
            }

            field.offer().options().forEach((value, label) -> put(out, "registry.option." + field.key() + "." + value, label));
         }
      }

      return out;
   }

   /** A lower-case key segment for a free-text name such as a group title. */
   static String slug(String text) {
      String plain = text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
      return plain.isEmpty() ? "none" : plain;
   }

   private static void put(Map<String, String> out, String key, Object value) {
      if (value == null) {
         return;
      }

      String text = String.valueOf(value).trim();
      if (!text.isEmpty() && key.matches("[A-Za-z0-9_.-]+")) {
         out.putIfAbsent(key, text);
      }
   }
}
