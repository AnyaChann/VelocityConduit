package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Parses conditions that are meaningful without a player. This is intentionally separate from ConditionParser.
 *
 * Supported form:
 *
 * proxy_conditions:
 *   - online_players:
 *       min: 10
 *       max: 100
 *
 * A scalar number means exact equality. The list is an implicit AND; all/any/xor/not provide grouping.
 */
public final class ProxyConditionParser {
   public static final List<String> NAMES = List.of("online_players", "time", "chance", "server_online", "server_up",
      // M43e
      "compare", "hostname", "date", "global", "online", "online_with",
      // M33e: Maintenance's
      "maintenance", "maintenance_server", "all", "any", "xor", "not");
   /** The nesting limit for proxy conditions; public so the editor's tree builder uses the same one (M8d). */
   public static final int MAX_DEPTH = 8;

   private ProxyConditionParser() {
   }

   public static ProxyCondition parse(Object raw, String where, Problems problems) {
      return parse(raw, where, problems, ConditionRegistry.builtIn());
   }

   /** Like {@link #parse(Object, String, Problems)} against the given registry (production passes the plugin's own). */
   public static ProxyCondition parse(Object raw, String where, Problems problems, ConditionRegistry registry) {
      if (raw == null) {
         return ProxyCondition.ALWAYS;
      }

      if (!(raw instanceof List<?> entries)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.fieldProxyConditionsListConditions"));
         return null;
      }

      if (entries.isEmpty()) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.fieldProxyConditionsEmptyHas"));
         return ProxyCondition.ALWAYS;
      }

      com.bachcter.velocityconduit.i18n.Text tooBig = ConditionLimits.violation(entries);
      if (tooBig != null) {
         problems.error(where, tooBig);
         return null;
      }

      return allOf(entries, where, problems, 1, registry);
   }

   private static ProxyCondition allOf(List<?> entries, String where, Problems problems, int depth, ConditionRegistry registry) {
      int errorsBefore = problems.errors();
      List<ProxyCondition> parts = new ArrayList<>();

      for (int index = 0; index < entries.size(); index++) {
         ProxyCondition part = parseEntry(entries.get(index), where + " > proxy condition " + (index + 1), problems, depth, registry);
         if (part != null) {
            parts.add(part);
         }
      }

      if (problems.errors() > errorsBefore) {
         return null;
      }

      List<ProxyCondition> all = List.copyOf(parts);
      return context -> {
         for (ProxyCondition condition : all) {
            if (!condition.test(context)) {
               return false;
            }
         }
         return true;
      };
   }

   private static ProxyCondition parseEntry(Object entry, String at, Problems problems, int depth, ConditionRegistry registry) {
      String validNames = String.join(", ", registry.names(ConditionRegistry.Scope.PROXY));
      if (!(entry instanceof Map<?, ?> map) || map.size() != 1) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.containExactlyOneProxyCondition", "validNames", validNames));
         return null;
      }

      Map.Entry<?, ?> only = map.entrySet().iterator().next();
      String key = String.valueOf(only.getKey()).trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
      Object value = only.getValue();

      // The registry decides which names exist; this parser supplies the typed handler for each.
      if (!registry.isKnown(ConditionRegistry.Scope.PROXY, key)) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.unknownProxyConditionValid", "key", only.getKey(), "hint", com.bachcter.velocityconduit.i18n.Hint.of(key, registry.names(ConditionRegistry.Scope.PROXY), "diag.hint.label.proxyConditions")));
         return null;
      }

      if (registry.isGroup(key)) {
         return group(key, value, at, problems, depth, registry);
      }

      // Each leaf brings its own runtime check (ConditionRegistry.Leaf#proxy); this parser only walks the tree.
      ConditionRegistry.Leaf leaf = registry.find(ConditionRegistry.Scope.PROXY, key);
      if (leaf == null || leaf.proxy() == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.proxyConditionRegisteredButParser", "key", only.getKey()));
         return null;
      }

      return leaf.proxy().parse(value, at, problems);
   }

   static ProxyCondition onlinePlayers(Object raw, String at, Problems problems) {
      Integer exact = wholeNumber(raw);
      if (exact != null) {
         if (exact < 0) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.onlinePlayersZeroGreater"));
            return null;
         }
         return context -> context.onlinePlayers() == exact;
      }

      if (!(raw instanceof Map<?, ?> map)) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.onlinePlayersWholeNumberExact"));
         return null;
      }

      if (map.isEmpty()) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.onlinePlayersNeedsAtLeast"));
         return null;
      }

      for (Object key : map.keySet()) {
         String name = String.valueOf(key).trim().toLowerCase(Locale.ROOT);
         if (!name.equals("min") && !name.equals("max")) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.unknownOnlinePlayersFieldValid", "key", key));
         }
      }

      Integer min = readBound(map, "min", at, problems);
      Integer max = readBound(map, "max", at, problems);
      if (min == null && max == null) {
         return null;
      }
      if (min != null && max != null && min > max) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.onlinePlayersMinCannotGreater"));
         return null;
      }

      return context -> (min == null || context.onlinePlayers() >= min)
         && (max == null || context.onlinePlayers() <= max);
   }

   private static Integer readBound(Map<?, ?> map, String key, String at, Problems problems) {
      Object raw = map.get(key);
      if (raw == null) {
         return null;
      }

      Integer value = wholeNumber(raw);
      if (value == null || value < 0) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.onlinePlayersWholeNumberZero", "key", key, "raw", raw));
         return null;
      }
      return value;
   }

   private static ProxyCondition group(String kind, Object value, String at, Problems problems, int depth, ConditionRegistry registry) {
      int maxDepth = registry.maxDepth(ConditionRegistry.Scope.PROXY);
      if (depth > maxDepth) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.proxyConditionsNestedMoreThan", "maxDepth", maxDepth));
         return null;
      }

      List<?> entries = value instanceof List<?> list ? list : value instanceof Map<?, ?> ? List.of(value) : null;
      if (entries == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.containListProxyConditions", "kind", kind));
         return null;
      }
      if (entries.isEmpty()) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.proxyConditionParser.hasNoProxyConditions", "kind", kind));
         return null;
      }

      boolean alone = ConditionRegistry.operatorOf(kind).equals("xor"); // exactly one of them has to hold, not more
      if (kind.equals("any") || alone) {
         int errorsBefore = problems.errors();
         List<ProxyCondition> parts = new ArrayList<>();
         for (int index = 0; index < entries.size(); index++) {
            ProxyCondition part = parseEntry(entries.get(index), at + " > proxy condition " + (index + 1), problems, depth + 1, registry);
            if (part != null) {
               parts.add(part);
            }
         }
         if (problems.errors() > errorsBefore) {
            return null;
         }

         List<ProxyCondition> any = List.copyOf(parts);
         return context -> {
            boolean found = false;
            for (ProxyCondition condition : any) {
               if (condition.test(context)) {
                  if (!alone) {
                     return true;
                  }
                  if (found) {
                     return false; // a second one
                  }
                  found = true;
               }
            }
            return found;
         };
      }

      ProxyCondition inner = allOf(entries, at, problems, depth + 1, registry);
      if (inner == null) {
         return null;
      }
      return kind.equals("not") ? context -> !inner.test(context) : inner;
   }

   private static Integer wholeNumber(Object raw) {
      if (raw instanceof Number number) {
         double value = number.doubleValue();
         return value == Math.rint(value) && value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE ? (int)value : null;
      }

      if (raw == null || raw instanceof Map<?, ?> || raw instanceof List<?>) {
         return null;
      }

      try {
         return Integer.parseInt(String.valueOf(raw).trim());
      } catch (NumberFormatException e) {
         return null;
      }
   }
}
