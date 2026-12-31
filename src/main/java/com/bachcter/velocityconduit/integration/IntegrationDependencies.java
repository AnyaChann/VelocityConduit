package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Load-time warnings for definitions that use a condition or a placeholder which needs an integration that is not
 * ACTIVE. The definition stays valid and loads; the warning says why the condition has no data or the placeholder shows
 * nothing. (Events are handled by {@code TriggerManager}.) One warning per definition, integration and item.
 *
 * <p>It reads the raw YAML of each definition: every key under {@code conditions} / {@code proxy_conditions} that names a
 * condition marked as needing an integration, and every {@code %placeholder%} in any text of the definition.
 */
public final class IntegrationDependencies {
   private IntegrationDependencies() {
   }

   public static void warn(
      List<ConfigManager.Source> sources, RegistrySet set, Function<String, Optional<IntegrationReport>> view, Problems problems
   ) {
      Map<String, String> leafNeeds = new java.util.HashMap<>();
      for (ConditionRegistry.Scope scope : ConditionRegistry.Scope.values()) {
         for (ConditionRegistry.Leaf leaf : set.conditions().leaves(scope)) {
            if (!leaf.requires().isEmpty()) {
               leafNeeds.put(leaf.id(), leaf.requires());
            }
         }
      }

      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();
         for (String key : root.getRoutesAsStrings(false)) {
            if (!root.isSection(key)) {
               continue;
            }

            Section definition = root.getSection(key);
            if (Boolean.FALSE.equals(definition.get("enabled"))) {
               continue;
            }

            String where = source.file() + " > " + key;
            Set<String> reported = new LinkedHashSet<>();
            for (Object conditions : conditionsOf(definition)) {
               collectLeaves(conditions, leafNeeds, (leaf, value, integration) -> {
                  // M38c: 'vanished: false' is true of everyone without a vanish plugin, so there is nothing to warn about
                  IntegrationState state = view.apply(integration).map(IntegrationReport::state).orElse(IntegrationState.ABSENT);
                  if (!VanishIntegration.worksWithout(leaf, value, state)) {
                     report(true, leaf, integration, where, view, reported, problems);
                  }
               });
            }

            collectPlaceholders(definition, set.placeholders(), (placeholder, integration) -> report(false, placeholder, integration, where, view, reported, problems));
         }
      }
   }

   /**
    * Warns once per trigger and event whose integration (see {@code Event.requires}) is not ACTIVE. The trigger stays
    * valid and editable; it simply never fires.
    */
   public static void warnEvents(
      TriggerSet set, RegistrySet registries, Function<String, Optional<IntegrationReport>> view, Problems problems
   ) {
      for (Trigger trigger : set.all()) {
         for (TriggerType type : trigger.on()) {
            TriggerEventRegistry.Event event = registries.events().of(type);
            if (event == null || event.requires().isEmpty()) {
               continue;
            }

            IntegrationReport report = view.apply(event.requires()).orElse(null);
            if (report != null && report.active()) {
               continue;
            }

            String name = report == null ? event.requires() : report.displayName();
            IntegrationState state = report == null ? IntegrationState.ABSENT : report.state();
            String code = switch (state) {
               case INCOMPATIBLE -> Diagnostic.Codes.INTEGRATION_INCOMPATIBLE;
               case FAILED -> Diagnostic.Codes.INTEGRATION_FAILED;
               default -> Diagnostic.Codes.INTEGRATION_UNAVAILABLE;
            };
            String key = switch (state) {
               case INCOMPATIBLE -> "diag.triggerManager.needsIntegration.incompatible";
               case FAILED -> "diag.triggerManager.needsIntegration.failed";
               case DISABLED -> "diag.triggerManager.needsIntegration.disabled";
               default -> "diag.triggerManager.needsIntegration.absent";
            };
            problems.warn(trigger.file() + " > " + trigger.name(),
               Text.of(key, "event", type.id, "integration", name, "id", event.requires()), Diagnostic.trigger(code, "on"));
         }
      }
   }

   /** The conditions of a definition, and M43c of its subcommands and usages. */
   public static List<Object> conditionsOf(Section definition) {
      return conditions(definition, new ArrayList<>());
   }

   private static List<Object> conditions(Object node, List<Object> found) {
      if (node instanceof Section section) {
         for (String key : section.getRoutesAsStrings(false)) {
            into(key, section.get(key), found);
         }
      } else if (node instanceof Map<?, ?> map) {
         map.forEach((key, value) -> into(String.valueOf(key), value, found));
      }

      return found;
   }

   private static void into(String key, Object value, List<Object> found) {
      if (key.equals("conditions") || key.equals("proxy_conditions")) {
         if (value != null) {
            found.add(value);
         }
      } else if (key.equals("subcommands") && value instanceof Section children) {
         children.getRoutesAsStrings(false).forEach(child -> conditions(children.get(child), found));
      } else if (key.equals("usages") && value instanceof List<?> usages) {
         usages.forEach(usage -> conditions(usage, found));
      }
   }

   private interface Found {
      void found(String item, String integration);
   }

   private interface FoundLeaf {
      void found(String leaf, Object value, String integration);
   }

   private static void collectLeaves(Object node, Map<String, String> leafNeeds, FoundLeaf found) {
      if (node instanceof Section section) {
         for (String key : section.getRoutesAsStrings(false)) {
            String needs = leafNeeds.get(key.toLowerCase(Locale.ROOT));
            if (needs != null) {
               found.found(key.toLowerCase(Locale.ROOT), section.get(key), needs);
            }

            collectLeaves(section.get(key), leafNeeds, found);
         }
      } else if (node instanceof Map<?, ?> map) {
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            String key = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
            String needs = leafNeeds.get(key);
            if (needs != null) {
               found.found(key, entry.getValue(), needs);
            }

            collectLeaves(entry.getValue(), leafNeeds, found);
         }
      } else if (node instanceof List<?> list) {
         for (Object element : list) {
            collectLeaves(element, leafNeeds, found);
         }
      }
   }

   private static void collectPlaceholders(Object node, PlaceholderRegistry registry, Found found) {
      if (node instanceof String text) {
         for (PlaceholderRegistry.Reference reference : PlaceholderRegistry.references(text)) {
            PlaceholderRegistry.Entry entry = registry.find(reference.name());
            if (entry != null && !entry.requires().isEmpty() && entry.parameterised() == (reference.argument() != null)) {
               found.found("%" + reference.name() + "%", entry.requires());
            }
         }
      } else if (node instanceof Section section) {
         for (String key : section.getRoutesAsStrings(false)) {
            collectPlaceholders(section.get(key), registry, found);
         }
      } else if (node instanceof Map<?, ?> map) {
         for (Object value : map.values()) {
            collectPlaceholders(value, registry, found);
         }
      } else if (node instanceof List<?> list) {
         for (Object element : list) {
            collectPlaceholders(element, registry, found);
         }
      }
   }

   private static void report(
      boolean condition, String item, String integrationId, String where, Function<String, Optional<IntegrationReport>> view,
      Set<String> reported, Problems problems
   ) {
      IntegrationReport report = view.apply(integrationId).orElse(null);
      if (report != null && report.active()) {
         return;
      }

      IntegrationState state = report == null ? IntegrationState.ABSENT : report.state();
      if (!reported.add(integrationId + "|" + item)) {
         return;
      }

      String name = report == null ? integrationId : report.displayName();
      String key = switch (state) {
         case INCOMPATIBLE -> condition ? "diag.integrationDependencies.condition.incompatible" : "diag.integrationDependencies.placeholder.incompatible";
         case FAILED -> condition ? "diag.integrationDependencies.condition.failed" : "diag.integrationDependencies.placeholder.failed";
         case DISABLED -> condition ? "diag.integrationDependencies.condition.disabled" : "diag.integrationDependencies.placeholder.disabled";
         default -> condition ? "diag.integrationDependencies.condition.absent" : "diag.integrationDependencies.placeholder.absent";
      };
      String code = switch (state) {
         case INCOMPATIBLE -> Diagnostic.Codes.INTEGRATION_INCOMPATIBLE;
         case FAILED -> Diagnostic.Codes.INTEGRATION_FAILED;
         default -> Diagnostic.Codes.INTEGRATION_UNAVAILABLE;
      };
      problems.warn(where, Text.of(key, "item", item, "integration", name, "id", integrationId),
         Diagnostic.field(code, condition ? "conditions" : null));
   }
}
