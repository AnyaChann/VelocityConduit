package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What the console, Chat and Weditor show about an integration: its report plus what the registries say it provides and
 * which loaded triggers depend on it. Read-only; holds no secrets and no player data.
 */
public final class IntegrationView {
   /** How many dependent trigger names a view lists; the count is always complete. */
   public static final int MAX_NAMES = 10;

   private IntegrationView() {
   }

   /** Events, conditions and placeholders that the registries mark as needing {@code id}. */
   public static List<String> provides(RegistrySet set, String id) {
      List<String> names = new ArrayList<>();
      for (TriggerEventRegistry.Event event : set.events().all()) {
         if (event.requires().equals(id)) {
            names.add("on: " + event.id());
         }
      }

      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         for (ConditionRegistry.Leaf leaf : set.conditions().leaves(scope)) {
            if (leaf.requires().equals(id) && !names.contains(leaf.id())) { // one that commands and triggers both have
               names.add(leaf.id());
            }
         }
      }

      for (PlaceholderRegistry.Entry placeholder : set.placeholders().all()) {
         if (placeholder.requires().equals(id)) {
            names.add("%" + placeholder.name() + (placeholder.parameterised() ? ":…" : "") + "%");
         }
      }

      // M32d: actions another plugin adds
      for (String type : pluginActionTypes(set, id)) {
         names.add("type: " + type);
      }

      return names;
   }

   /** M32d: the action types that need integration {@code id} (an empty id: every action type that needs any). */
   public static List<String> pluginActionTypes(RegistrySet set, String id) {
      java.util.Set<String> types = new java.util.LinkedHashSet<>();
      for (com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope scope : com.bachcter.velocityconduit.actions.ActionTypeRegistry.Scope.values()) {
         for (String type : set.actions().types(scope)) {
            String requires = set.actions().find(type).requires();
            if (!requires.isEmpty() && (id.isEmpty() || requires.equals(id))) {
               types.add(type);
            }
         }
      }

      return List.copyOf(types);
   }

   /** Names of the loaded triggers that listen to an event {@code id} provides. */
   public static List<String> dependents(RegistrySet set, List<Trigger> triggers, String id) {
      TriggerEventRegistry events = set.events();
      return triggers.stream()
         .filter(trigger -> trigger.on().stream().anyMatch(type -> {
            TriggerEventRegistry.Event event = events.of(type);
            return event != null && event.requires().equals(id);
         }))
         .map(Trigger::name)
         .toList();
   }

   /** One integration as a plain map for Weditor's JSON. */
   public static Map<String, Object> describe(IntegrationReport report, RegistrySet set, List<Trigger> triggers) {
      List<String> dependents = dependents(set, triggers, report.id());
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("id", report.id());
      row.put("name", report.displayName());
      row.put("kind", report.kind().name().toLowerCase(Locale.ROOT));
      row.put("state", report.state().name().toLowerCase(Locale.ROOT));
      row.put("version", report.version());
      row.put("reason", report.words().english());
      row.put("text", report.words().toJson());
      row.put("errors", report.errors());
      row.put("provides", provides(set, report.id()));
      row.put("dependents", dependents.size());
      row.put("dependentNames", dependents.stream().limit(MAX_NAMES).toList());
      return row;
   }

   public static List<Map<String, Object>> describeAll(IntegrationManager manager, RegistrySet set, List<Trigger> triggers) {
      List<Map<String, Object>> rows = new ArrayList<>();
      for (IntegrationReport report : manager.reports()) {
         rows.add(describe(report, set, triggers));
      }

      return rows;
   }
}
