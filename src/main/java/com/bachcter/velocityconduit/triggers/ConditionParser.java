package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Turns the 'conditions' list of a trigger into a {@link Condition}. Pure, like the rest of the loading code: it
 * never throws on bad input and never logs; every problem goes into the {@link Problems} collector.
 *
 * <p>The list is an implicit AND. Each entry is a one-key map:
 * <ul>
 *   <li>{@code server: lobby} or {@code server: [lobby, survival]}: the player is on one of these servers
 *   <li>{@code permission: some.node} (or a list): the player has one of these permissions
 *   <li>{@code first_join: true|false}: it is (or is not) the player's first join
 *   <li>{@code auth_method: login} or {@code [login, register]}: VeloAuth authenticated the player this way (only
 *       login-event triggers, and chains started by one, ever have a method)
 *   <li>{@code username: "^Admin"}: the whole name matches the regular expression (case-sensitive)
 *   <li>{@code all: [...]}, {@code any: [...]}, {@code xor: [...]} (exactly one of them), {@code not: [...]}: combine other
 *       conditions ({@code not} negates their AND)
 * </ul>
 * A list value of a simple condition always means "any of these"; use {@code all} for "every one of these".
 */
public final class ConditionParser {
   public static final List<String> NAMES = List.of("server", "permission", "first_join", "auth_method", "username", "var", "time", "chance", "client_version", "run_count", "locale", "client_brand", "server_online", "last_seen", "server_up",
      // M43e
      "compare", "online_for", "playtime", "ping", "hostname", "online_mode", "date", "global", "online", "online_with",
      // M43f
      "afk", "world", "game_mode", "health",
      // M33: the built-in plugin integrations' conditions
      "luckperms_group", "luckperms_permission", "bedrock", "bedrock_linked", "maintenance", "maintenance_server",
      // M38c
      "ajqueue_queued", "vanished", "all", "any", "xor", "not");
   /** The methods VeloAuth reports today; another value is allowed (a newer VeloAuth may add one) but draws a warning. */
   public static final List<String> AUTH_METHODS = List.of("login", "register", "totp", "premium", "session", "offline", "bedrock", "external");
   /**
    * How deeply conditions may nest. Public so the editor's condition-tree builder enforces the same limit instead of
    * inventing a second one (M8d); the parser stays the authority.
    */
   public static final int MAX_DEPTH = 8;

   private ConditionParser() {
   }

   /**
    * @param raw the value of 'conditions' (null when the trigger has none)
    * @return the condition ({@link Condition#ALWAYS} when there are none), or null after reporting an error
    */
   public static Condition parse(Object raw, String where, Problems problems) {
      return parse(raw, where, problems, ConditionRegistry.builtIn());
   }

   /** Like {@link #parse(Object, String, Problems)} against the given registry (production passes the plugin's own). */
   public static Condition parse(Object raw, String where, Problems problems, ConditionRegistry registry) {
      if (raw == null) {
         return Condition.ALWAYS;
      }

      if (!(raw instanceof List<?> entries)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.fieldConditionsListConditions"));
         return null;
      }

      if (entries.isEmpty()) {
         problems.warn(where, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.fieldConditionsEmptyHasNo"));
         return Condition.ALWAYS;
      }

      com.bachcter.velocityconduit.i18n.Text tooBig = ConditionLimits.violation(entries);
      if (tooBig != null) {
         problems.error(where, tooBig);
         return null;
      }

      return allOf(entries, where, problems, 1, registry);
   }

   private static Condition allOf(List<?> entries, String where, Problems problems, int depth, ConditionRegistry registry) {
      int errorsBefore = problems.errors();
      List<Condition> parts = new ArrayList<>();

      for (int index = 0; index < entries.size(); index++) {
         Condition part = parseEntry(entries.get(index), where + " > condition " + (index + 1), problems, depth, registry);
         if (part != null) {
            parts.add(part);
         }
      }

      if (problems.errors() > errorsBefore) {
         return null;
      }

      return allOf(List.copyOf(parts));
   }

   /** M43b: the cheap ones first, for whoever only wants to know whether they hold. */
   private static Condition[] cheapFirst(List<Condition> conditions) {
      return conditions.stream().sorted(java.util.Comparator.comparingInt(Condition::cost)).toArray(Condition[]::new);
   }

   private static int cost(List<Condition> conditions) {
      return conditions.stream().mapToInt(Condition::cost).max().orElse(0);
   }

   /** Every part must hold; {@link Condition#failure} names the first one that does not (and evaluates no further). */
   private static Condition allOf(List<Condition> all) {
      Condition[] quick = cheapFirst(all);
      int cost = cost(all);
      Set<String> servers = null;
      for (Condition condition : all) {
         Set<String> its = condition.servers();
         if (its != null && servers != null) {
            servers = new LinkedHashSet<>(servers);
            servers.retainAll(its);
         } else if (its != null) {
            servers = its;
         }
      }

      Set<String> only = servers;
      return new Condition() {
         @Override
         public Set<String> servers() {
            return only;
         }

         @Override
         public int cost() {
            return cost;
         }

         @Override
         public boolean test(ConditionContext context) {
            for (Condition condition : quick) {
               if (!condition.test(context)) {
                  return false;
               }
            }

            return true;
         }

         @Override
         public String failure(ConditionContext context) {
            for (Condition condition : all) {
               String failed = condition.failure(context);
               if (failed != null) {
                  return failed;
               }
            }

            return null;
         }
      };
   }

   /** M20: a condition entry as written in the YAML, short enough for one line of history: {@code server: [lobby]}. */
   static String describe(String key, Object value) {
      String text = key + ": " + describeValue(value);
      return text.length() <= 120 ? text : text.substring(0, 119) + "…";
   }

   private static String describeValue(Object value) {
      if (value instanceof List<?> list) {
         List<String> parts = new ArrayList<>();
         for (Object item : list) {
            parts.add(describeValue(item));
         }
         return "[" + String.join(", ", parts) + "]";
      }

      if (value instanceof Map<?, ?> map) {
         List<String> parts = new ArrayList<>();
         map.forEach((k, v) -> parts.add(k + ": " + describeValue(v)));
         return "{" + String.join(", ", parts) + "}";
      }

      return String.valueOf(value);
   }

   private static Condition parseEntry(Object entry, String at, Problems problems, int depth, ConditionRegistry registry) {
      List<String> validNames = registry.names(ConditionRegistry.Scope.PLAYER);
      if (!(entry instanceof Map<?, ?> map)) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.conditionSuchAsServerLobby", "hint", com.bachcter.velocityconduit.i18n.Hint.list(validNames, "diag.hint.label.conditions")));
         return null;
      }

      if (map.size() != 1) {
         // M34a: "type: permission" with "value: vip" is how other plugins write a condition; show it written here
         Object typed = map.get("type");
         Object given = map.containsKey("value") ? map.get("value") : map.get("values");
         if (map.size() == 2 && typed instanceof String name && given != null && !(given instanceof Map<?, ?>)) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.conditionTypeValue", "type", name, "value", given instanceof List<?> list ? "[" + list.stream().map(String::valueOf).collect(java.util.stream.Collectors.joining(", ")) + "]" : String.valueOf(given)));
            return null;
         }
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.conditionHasExactlyOneKey", "count", map.size()));
         return null;
      }

      Map.Entry<?, ?> only = map.entrySet().iterator().next();
      String key = String.valueOf(only.getKey()).trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
      Object value = only.getValue();

      // The registry decides which names exist; this parser supplies the typed handler for each.
      if (!registry.isKnown(ConditionRegistry.Scope.PLAYER, key)) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.unknownConditionValidConditions", "key", only.getKey(), "hint", com.bachcter.velocityconduit.i18n.Hint.of(key, validNames, "diag.hint.label.conditions")));
         return null;
      }

      if (registry.isGroup(key)) {
         return group(key, value, at, problems, depth, registry);
      }

      // Each leaf brings its own runtime check (ConditionRegistry.Leaf#player); this parser only walks the tree.
      ConditionRegistry.Leaf leaf = registry.find(ConditionRegistry.Scope.PLAYER, key);
      if (leaf == null || leaf.player() == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.conditionRegisteredButParserHas", "key", only.getKey()));
         return null;
      }

      Condition check = leaf.player().parse(value, at, problems);
      if (leaf.fact() == ConditionRegistry.Fact.GAME) {
         problems.readsGame(true);
      }
      // M20: a leaf names itself as written when it fails, so the run history can say which condition stopped a trigger
      return check == null ? null : Condition.labeled(describe(key, value), check, leaf.fact().cost);
   }

   static Condition server(Object value, String at, Problems problems) {
      Set<String> names = texts(value, "server", at, problems);
      if (names == null) {
         return null;
      }

      Set<String> allowed = Collections.unmodifiableSet(lowerCase(names));
      return new Condition() {
         @Override
         public Set<String> servers() {
            return allowed;
         }

         @Override
         public boolean test(ConditionContext context) {
            return context.server() != null && allowed.contains(context.server().toLowerCase(Locale.ROOT));
         }
      };
   }

   static Condition permission(Object value, String at, Problems problems) {
      Set<String> nodes = texts(value, "permission", at, problems);
      if (nodes == null) {
         return null;
      }

      return context -> {
         for (String node : nodes) {
            if (context.permission().test(node)) {
               return true;
            }
         }

         return false;
      };
   }

   static Condition firstJoin(Object value, String at, Problems problems) {
      Boolean expected = CommandValidator.toBoolean(value);
      if (expected == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.firstJoinTrueFalseGot", "value", value));
         return null;
      }

      boolean wanted = expected;
      return context -> context.firstJoin() == wanted;
   }

   /** The runtime check of the {@code auth_method} condition; declared by the VeloAuth integration. */
   public static Condition authMethod(Object value, String at, Problems problems) {
      Set<String> methods = texts(value, "auth_method", at, problems);
      if (methods == null) {
         return null;
      }

      Set<String> allowed = lowerCase(methods);
      for (String method : allowed) {
         if (!AUTH_METHODS.contains(method)) {
            problems.warn(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.authMethodValueOneVeloauth", "method", method, "authMethods", String.join(", ", AUTH_METHODS)));
         }
      }

      return context -> context.authMethod() != null && allowed.contains(context.authMethod().toLowerCase(Locale.ROOT));
   }

   static Condition username(Object value, String at, Problems problems) {
      String text = scalar(value);
      if (text == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.usernameRegularExpression"));
         return null;
      }

      try {
         Pattern pattern = Pattern.compile(text);
         return context -> context.username() != null && pattern.matcher(context.username()).matches();
      } catch (PatternSyntaxException e) {
         String reason = e.getDescription() == null ? "invalid pattern" : e.getDescription();
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.usernameValidRegularExpressionAt", "reason", reason, "index", e.getIndex(), "text", text));
         return null;
      }
   }

   /** M17F: one comparison of a player variable. */
   private static final Pattern VAR = Pattern.compile("\\s*([a-z0-9_]{1,32})\\s*(?:(==|=|!=|>=|<=|>|<)\\s*(.*?))?\\s*");

   /**
    * M17F: {@code var}: {@code name} (the variable is set), or {@code name <op> value} with = != > >= < <=. The order
    * comparisons are numeric and false when either side is not a number; = and != compare numbers as numbers and
    * anything else as text, ignoring case.
    */
   static Condition var(Object value, String at, Problems problems) {
      Variable variable = variable(value, at, problems);
      return variable == null ? null : context -> variable.holds(com.bachcter.velocityconduit.state.PlayerVars.get(context.playerId(), variable.name()));
   }

   /**
    * M43e: what {@code var} and {@code global} ask of a variable.
    *
    * @param op null: only whether it is set
    */
   record Variable(String name, String op, String expected) {
      /** @param actual null when it is not set */
      boolean holds(String actual) {
         return this.op == null ? actual != null : actual == null ? "!=".equals(this.op) : MoreConditions.holds(actual, this.op, this.expected);
      }
   }

   static Variable variable(Object value, String at, Problems problems) {
      String text = scalar(value);
      Matcher matcher = text == null ? null : VAR.matcher(text);
      if (matcher == null || !matcher.matches() || (matcher.group(2) != null && matcher.group(3).isEmpty())) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.badCondition", "value", String.valueOf(text)));
         return null;
      }

      String op = matcher.group(2);
      String expected = matcher.group(3) == null ? null : matcher.group(3).replaceAll("^\"(.*)\"$", "$1");
      if (op != null && !"=".equals(op) && !"==".equals(op) && !"!=".equals(op) && com.bachcter.velocityconduit.state.PlayerVars.number(expected, false) == null) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.compareNeedsNumber", "value", text));
         return null;
      }

      return new Variable(matcher.group(1), op, expected);
   }

   private static Condition group(String kind, Object value, String at, Problems problems, int depth, ConditionRegistry registry) {
      int maxDepth = registry.maxDepth(ConditionRegistry.Scope.PLAYER);
      if (depth > maxDepth) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.conditionsNestedMoreThanLevels", "maxDepth", maxDepth));
         return null;
      }

      List<?> entries;
      if (value instanceof List<?> list) {
         entries = list;
      } else if (value instanceof Map<?, ?>) {
         entries = List.of(value);
      } else {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.containListConditions", "kind", kind));
         return null;
      }

      if (entries.isEmpty()) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.hasNoConditions", "kind", kind));
         return null;
      }

      boolean alone = ConditionRegistry.operatorOf(kind).equals("xor"); // exactly one of them has to hold, not more
      if (kind.equals("any") || alone) {
         String label = describe(kind, value);
         int errorsBefore = problems.errors();
         List<Condition> parts = new ArrayList<>();

         for (int index = 0; index < entries.size(); index++) {
            Condition part = parseEntry(entries.get(index), at + " > condition " + (index + 1), problems, depth + 1, registry);
            if (part != null) {
               parts.add(part);
            }
         }

         if (problems.errors() > errorsBefore) {
            return null;
         }

         List<Condition> any = List.copyOf(parts);
         Condition[] quick = cheapFirst(any);
         int cost = cost(any);
         Set<String> servers = new LinkedHashSet<>();
         for (Condition condition : any) {
            Set<String> its = condition.servers();
            if (its == null) {
               servers = null; // one of them can hold anywhere
               break;
            }

            servers.addAll(its);
         }

         Set<String> only = servers;
         return new Condition() {
            @Override
            public Set<String> servers() {
               return only;
            }

            @Override
            public int cost() {
               return cost;
            }

            @Override
            public boolean test(ConditionContext context) {
               boolean found = false;
               for (Condition condition : quick) {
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
            }

            @Override
            public String failure(ConditionContext context) {
               // every entry was tried and failed: name them all, each as it failed; where more than one held, the group itself
               List<String> failed = new ArrayList<>();
               for (Condition condition : any) {
                  String reason = condition.failure(context);
                  if (reason != null) {
                     failed.add(reason);
                  } else if (!alone) {
                     return null;
                  }
               }

               int held = any.size() - failed.size();
               if (held > 0) {
                  return held == 1 ? null : label;
               }

               String text = kind + ": [" + String.join("; ", failed) + "]";
               return text.length() <= 160 ? text : text.substring(0, 159) + "…";
            }
         };
      }

      Condition inner = allOf(entries, at, problems, depth + 1, registry);
      if (inner == null) {
         return null;
      }

      if (!kind.equals("not")) {
         return inner;
      }

      // 'not' fails exactly when the conditions inside it all hold: it names itself as written
      String label = describe(kind, value);
      return new Condition() {
         @Override
         public int cost() {
            return inner.cost();
         }

         @Override
         public boolean test(ConditionContext context) {
            return !inner.test(context);
         }

         @Override
         public String failure(ConditionContext context) {
            return inner.failure(context) == null ? label : null;
         }
      };
   }

   /** One text or a list of texts; null after reporting an error. */
   private static Set<String> texts(Object value, String name, String at, Problems problems) {
      List<?> items = value instanceof List<?> list ? list : value == null ? List.of() : List.of(value);
      if (items.isEmpty()) {
         problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.needsAtLeastOneValue", "name", name));
         return null;
      }

      Set<String> result = new LinkedHashSet<>();

      for (Object item : items) {
         String text = scalar(item);
         if (text == null) {
            problems.error(at, com.bachcter.velocityconduit.i18n.Text.of("diag.conditionParser.nameListNamesGot", "name", name, "item", item));
            return null;
         }

         result.add(text);
      }

      return Collections.unmodifiableSet(result);
   }

   private static Set<String> lowerCase(Set<String> values) {
      Set<String> result = new LinkedHashSet<>();

      for (String value : values) {
         result.add(value.toLowerCase(Locale.ROOT));
      }

      return result;
   }

   private static String scalar(Object raw) {
      if (raw == null || raw instanceof Map || raw instanceof List) {
         return null;
      }

      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? null : text;
   }
}
