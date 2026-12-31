package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * M17c: the Wiki's reference, read from the registries the parsers and editors use. Five sections (command types,
 * action types, trigger events, conditions, placeholders), each in registry order, with what a person needs to use an
 * entry: its name and sentence, its fields or settings, where it may be used, the integration it needs, and a YAML
 * example. Texts are the English registry text; the browser translates them by the same keys as the editors
 * ({@link com.bachcter.velocityconduit.i18n.RegistryText}). Built from memory only: no file, no definition, nothing a
 * reader could not already learn from the editors.
 *
 * <p>The vocabulary part never changes while the plugin runs; an integration's state can (one that keeps failing is
 * switched off), so {@code needsName} / {@code needsState} are read at the moment the catalogue is built.
 */
public final class ReferenceCatalog {
   public static final int VERSION = 1;

   private ReferenceCatalog() {
   }

   /** The whole catalogue as plain maps and lists, ready for JSON. */
   public static Map<String, Object> build(RegistrySet set, Function<String, Optional<IntegrationReport>> integrations) {
      Function<String, Optional<IntegrationReport>> view = integrations == null ? id -> Optional.empty() : integrations;
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("version", VERSION);
      out.put("commandTypes", commandTypes(set));
      out.put("commonCommandFields", fields(set.commands().commonFields()));
      out.put("actionTypes", actionTypes(set));
      out.put("commonActionFields", List.of(actionField(ActionTypeRegistry.TO_FIELD), actionField(ActionTypeRegistry.IF_FIELD), actionField(ActionTypeRegistry.WAIT_FIELD)));
      out.put("events", events(set, view));
      out.put("conditions", conditions(set, view));
      out.put("placeholders", placeholders(set, view));
      out.put("values", values(set));
      return Collections.unmodifiableMap(out);
   }

   private static List<Map<String, Object>> commandTypes(RegistrySet set) {
      List<Map<String, Object>> list = new ArrayList<>();
      for (String id : set.commands().ids()) {
         CommandTypeRegistry.Type type = set.commands().find(id);
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", type.id());
         item.put("label", type.label());
         item.put("description", type.description());
         item.put("fields", fields(type.fields()));
         item.put("capabilities", type.capabilities().stream().map(c -> c.name().toLowerCase(Locale.ROOT)).sorted().toList());
         item.put("privileged", privilege(type.id()));
         item.put("example", type.example());
         list.add(item);
      }

      return list;
   }

   private static List<Map<String, Object>> fields(List<FieldSpec> specs) {
      List<Map<String, Object>> list = new ArrayList<>();
      for (FieldSpec field : specs) {
         Map<String, Object> one = field(field.key(), field.required(), field.kind().name(), field.help());
         one.put("formatted", field.formatted());
            field.offer().describe(one);
         list.add(one);
      }

      return list;
   }

   private static Map<String, Object> field(String key, boolean required, String kind, String help) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("key", key);
      item.put("required", required);
      item.put("kind", kind.toLowerCase(Locale.ROOT));
      item.put("help", help);
      return item;
   }

   private static List<Map<String, Object>> actionTypes(RegistrySet set) {
      List<Map<String, Object>> list = new ArrayList<>();
      Set<String> seen = new java.util.LinkedHashSet<>();
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) {
         seen.addAll(set.actions().types(scope));
      }

      for (String id : seen) {
         ActionTypeRegistry.Type type = set.actions().find(id);
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", type.id());
         item.put("label", type.label());
         item.put("description", type.description());
         item.put("scopes", type.scopes().stream().map(s -> s.name().toLowerCase(Locale.ROOT)).toList());
         List<Map<String, Object>> fields = new ArrayList<>();
         for (ActionTypeRegistry.Field field : type.fields()) {
            fields.add(actionField(field));
         }

         item.put("fields", fields);
         item.put("common", type.commonFields().stream().map(ActionTypeRegistry.Field::key).toList());
         item.put("privileged", privilege(type.id()));
         item.put("example", type.example());
         list.add(item);
      }

      return list;
   }

   private static Map<String, Object> actionField(ActionTypeRegistry.Field field) {
      Map<String, Object> one = field(field.key(), field.required(), field.kind().name(), field.help());
      one.put("formatted", field.formatted());
      field.offer().describe(one);
      return one;
   }

   private static String privilege(String type) {
      return DraftInspector.privilegeOf(type).name().toLowerCase(Locale.ROOT);
   }

   private static List<Map<String, Object>> events(RegistrySet set, Function<String, Optional<IntegrationReport>> view) {
      TriggerSchema schema = new TriggerSchema(set);
      List<Map<String, Object>> list = new ArrayList<>();
      for (TriggerEventRegistry.Event event : set.events().all()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", event.id());
         item.put("label", event.presentation().label());
         item.put("description", event.presentation().description());
         item.put("group", event.presentation().group());
        item.put("source", event.presentation().source());
         item.put("note", event.note());
         item.put("context", event.context().name().toLowerCase(Locale.ROOT));
         List<String> settings = new ArrayList<>();
         Set<String> one = Set.of(event.id());
         if (schema.supportsScope(one)) {
            settings.add("scope");
         }

         for (TriggerSchema.Field field : TriggerSchema.Field.values()) {
            if (field == TriggerSchema.Field.ON || field == TriggerSchema.Field.SCOPE || field == TriggerSchema.Field.ACTIONS) {
               continue;
            }

            // A setting is listed when it applies in at least one context the event can run in.
            if (schema.rule(field, one, null).shown() || (schema.supportsScope(one) && schema.rule(field, one, "proxy").shown())) {
               settings.add(field.key);
            }
         }

         item.put("settings", settings);
         // M17h: the values ({@code %name%}) this event fills for its actions
         item.put("provides", event.provides());
         needs(item, event.requires(), view);
         item.put("example", event.example());
         list.add(item);
      }

      return list;
   }

   private static Map<String, Object> conditions(RegistrySet set, Function<String, Optional<IntegrationReport>> view) {
      ConditionRegistry registry = set.conditions();
      List<Map<String, Object>> leaves = new ArrayList<>();
      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         for (ConditionRegistry.Leaf leaf : registry.leaves(scope)) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", leaf.id());
            item.put("scope", scope.name().toLowerCase(Locale.ROOT));
            item.put("label", registry.leafLabel(leaf.id(), false));
            item.put("negLabel", registry.leafLabel(leaf.id(), true));
            item.put("help", leaf.help());
            item.put("kind", leaf.kind().name().toLowerCase(Locale.ROOT));
            item.put("default", leaf.defaultValue());
            item.put("options", leaf.options());
            needs(item, leaf.requires(), view);
            item.put("example", leaf.example());
            leaves.add(item);
         }
      }

      @SuppressWarnings("unchecked") // describe() returns plain maps; a Map cast cannot be checked at run time
      Map<String, Object> groupInfo = (Map<String, Object>) ((Map<String, Object>) registry.describe().get("player")).get("groupInfo");
      List<Map<String, Object>> groups = new ArrayList<>();
      for (String operator : registry.groups()) {
         @SuppressWarnings("unchecked") // describe() returns plain maps; a Map cast cannot be checked at run time
         Map<String, Object> info = (Map<String, Object>) groupInfo.getOrDefault(operator, Map.of());
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", operator);
         item.put("label", String.valueOf(info.getOrDefault("label", operator)));
         item.put("help", String.valueOf(info.getOrDefault("help", "")));
         groups.add(item);
      }

      Map<String, Object> out = new LinkedHashMap<>();
      out.put("leaves", leaves);
      out.put("groups", groups);
      Map<String, Object> depth = new LinkedHashMap<>();
      depth.put("player", registry.maxDepth(ConditionRegistry.Scope.PLAYER));
      depth.put("proxy", registry.maxDepth(ConditionRegistry.Scope.PROXY));
      out.put("maxDepth", depth);
      return out;
   }

   /**
    * M17h: the values a trigger run fills, with where they come from: every trigger, the events that fill an event
    * value, or the failure handlers.
    */
   private static List<Map<String, Object>> values(RegistrySet set) {
      List<Map<String, Object>> list = new ArrayList<>();
      for (com.bachcter.velocityconduit.actions.RunValues.Value value : com.bachcter.velocityconduit.actions.RunValues.ALL) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", value.name());
         item.put("token", "%" + value.name() + "%");
         item.put("group", value.group().name().toLowerCase(Locale.ROOT));
         item.put("label", value.label());
         item.put("sample", value.sample());
         item.put("withoutPlayer", com.bachcter.velocityconduit.actions.ActionSlotRegistry.PROXY_TRIGGER_VARIABLES.stream().anyMatch(one -> one.name.equals(value.name()))
            || value.group() == com.bachcter.velocityconduit.actions.RunValues.Group.FAILURE);
         item.put("description", value.description());
         List<String> events = new ArrayList<>();
         if (value.group() == com.bachcter.velocityconduit.actions.RunValues.Group.EVENT) {
            set.events().all().forEach(event -> {
               if (event.provides().contains(value.name())) {
                  events.add(event.id());
               }
            });
         }

         item.put("events", events);
         item.put("example", value.example());
         list.add(item);
      }

      return list;
   }

   /** M40c: under which heading the Insert list shows a placeholder: the player, the network, or neither (more). */
   private static String topic(PlaceholderRegistry.Entry entry) {
      if (Set.of("time", "date", "datetime", "random").contains(entry.name())) return "more";
      return entry.scope() == PlaceholderRegistry.Scope.PROXY || entry.name().equals("server_online_players") ? "network" : "player";
   }

   private static List<Map<String, Object>> placeholders(RegistrySet set, Function<String, Optional<IntegrationReport>> view) {
      List<Map<String, Object>> list = new ArrayList<>();
      for (PlaceholderRegistry.Entry entry : set.placeholders().all()) {
         Map<String, Object> item = new LinkedHashMap<>();
         item.put("id", entry.name());
         item.put("token", "%" + entry.name() + (entry.parameterised() ? ":<argument>" : "") + "%");
         item.put("scope", entry.scope().name().toLowerCase(Locale.ROOT));
         item.put("topic", topic(entry));
         item.put("label", entry.label());
         item.put("sample", entry.sample());
         item.put("description", entry.description());
         item.put("parameterised", entry.parameterised());
         needs(item, entry.requires(), view);
         item.put("example", entry.example());
         list.add(item);
      }

      return list;
   }

   /** The integration an entry needs and, when it is not active, the same "Needs X: state" facts the pickers show. */
   private static void needs(Map<String, Object> item, String requires, Function<String, Optional<IntegrationReport>> view) {
      item.put("requires", requires == null ? "" : requires);
      if (requires == null || requires.isEmpty()) {
         return;
      }

      IntegrationReport report = view.apply(requires).orElse(null);
      if (report != null) {
         item.put("requiresName", report.displayName());
         if (!report.active()) {
            item.put("needsName", report.displayName());
            item.put("needsState", report.state().name().toLowerCase(Locale.ROOT));
         }
      }
   }
}
