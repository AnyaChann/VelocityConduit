import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerFieldRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.util.Problems;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * M13F F5: the {@link TriggerEventRegistry} and {@link TriggerFieldRegistry} are the one source for trigger events and
 * top-level fields, and the parser and the editor schema agree with them.
 *
 * <p>The gate is the parity sweep: for every non-empty combination of the built-in events and each scope, every
 * registered field is added to an otherwise valid trigger. A field the editor offers (applicable) must not be ignored
 * or rejected by the real parser, and a field it hides must be ignored or rejected, so capability metadata can never
 * enable a setting the parser drops.
 */
public class M13F5Check {
   private static int passed;
   private static int failed;

   private static final List<String> EVENT_IDS = List.of("join", "first_join", "login", "first_server", "transferred", "cookie", "server_switch", "server_connect", "disconnect", "veloauth_auth_success", "online_mode_auth_success", "external_auth_success", "kicked", "server_stopped", "command", "command_done", "chat", "resource_pack", "locale_change", "brand_received", "afk", "back", "plugin_message", "server_registered", "server_unregistered", "server_started", "server_down", "server_list", "proxy_start", "proxy_reload", "proxy_shutdown", "interval", "schedule", "conditions_met", "chain",
      // M33b: LuckPerms' events, after the core ones
      "luckperms_group_added", "luckperms_group_removed", "maintenance_changed", "maintenance_server_changed",
      "limboauth_auth_success", "authmevelocity_auth_success", "libertybans_punished", "libertybans_pardoned",
      // M38c
      "librelogin_auth_success", "nuvotifier_vote", "ajqueue_sent", "vanish_started", "vanish_ended");

   /**
    * The core events (up to chain): every combination of them is swept, as before M33. M37: conditions_met stands alone,
    * so it is swept alone and in pairs, like a plugin's event; another core event would double the sweep for nothing. M40e:
    * server_stopped too, which the registry describes exactly as kicked (checked below), and kicked is in every combination.
    * M43e: its ten events too, alone and in pairs.
    */
   private static final Set<String> IN_PAIRS = Set.of("afk", "back", "conditions_met", "server_stopped", "login", "first_server", "transferred", "cookie", "command_done", "chat", "plugin_message",
      "server_started", "server_down", "server_list");
   private static final List<String> CORE_EVENT_IDS = EVENT_IDS.subList(0, EVENT_IDS.indexOf("chain") + 1).stream()
      .filter(id -> !IN_PAIRS.contains(id)).toList();

   /**
    * The event combinations the sweeps cover: every combination of the core events and, M33, each plugin integration's
    * event alone and paired with every other event. Every subset of all of them (2^27 and growing) would never end.
    */
   private static List<Set<String>> combinations() {
      List<Set<String>> all = new ArrayList<>();
      for (int mask = 1; mask < (1 << CORE_EVENT_IDS.size()); mask++) {
         Set<String> events = new LinkedHashSet<>();
         for (int bit = 0; bit < CORE_EVENT_IDS.size(); bit++) {
            if ((mask & (1 << bit)) != 0) {
               events.add(CORE_EVENT_IDS.get(bit));
            }
         }
         all.add(events);
      }

      List<String> plugins = EVENT_IDS.stream().filter(id -> !CORE_EVENT_IDS.contains(id)).toList();
      for (int i = 0; i < plugins.size(); i++) {
         all.add(new LinkedHashSet<>(List.of(plugins.get(i))));
         for (String other : EVENT_IDS) {
            if (!other.equals(plugins.get(i)) && (CORE_EVENT_IDS.contains(other) || plugins.indexOf(other) > i)) {
               all.add(new LinkedHashSet<>(List.of(plugins.get(i), other)));
            }
         }
      }

      return all;
   }

   /** A valid sample value (YAML flow syntax) for every field that can be added to a trigger. */
   private static final Map<String, String> SAMPLES = new LinkedHashMap<>();

   static {
      SAMPLES.put("from", "a");
      SAMPLES.put("to", "b");
      SAMPLES.put("conditions", "[{permission: vc.x}]");
      SAMPLES.put("proxy_conditions", "[{online_players: 1}]");
      SAMPLES.put("once", "true");
      SAMPLES.put("max_times", "2");
      SAMPLES.put("cooldown", "10s");
      SAMPLES.put("while-running", "skip");
      SAMPLES.put("then", "other");
      SAMPLES.put("every", "10s");
      SAMPLES.put("start", "join");
      SAMPLES.put("at", "[\"09:00\"]");
      SAMPLES.put("days", "[mon]");
      SAMPLES.put("timezone", "UTC");
      SAMPLES.put("dates", "[12-25]");
      SAMPLES.put("words", "[ip]");
      SAMPLES.put("after", "10m");
      SAMPLES.put("channel", "\"a:b\"");
      SAMPLES.put("cookie", "\"a:b\"");
   }

   private static final TriggerSchema SCHEMA = new TriggerSchema(RegistrySet.builtIns().build());

   public static void main(String[] args) throws Exception {
      section("event registry: ids, order, contexts and capabilities", M13F5Check::events);
      section("a selected event set resolves to one context or reports its conflict", M13F5Check::resolution);
      section("field registry and the parser's known fields", M13F5Check::fields);
      section("Gate A for the trigger registries", M13F5Check::gateA);
      section("every settings group tells the user what it is for", M13F5Check::groupHelp);
      section("every built-in event is named for a person, not only by its id", M13F5Check::eventPresentation);
      section("runtime capability agreement: the registry and the built trigger say the same", M13F5Check::runtimeAgreement);
      section("event-specific warnings come from capabilities with unchanged text", M13F5Check::warnings);
      section("parity: editor applicability vs the real parser, every event combination", M13F5Check::parity);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void eventPresentation() {
      var shown = SCHEMA.eventPresentation();
      check(shown.keySet().equals(new LinkedHashSet<>(SCHEMA.eventIds())), "every event id has a presentation, in display order");
      for (var entry : shown.entrySet()) {
         var one = entry.getValue();
         check(!one.get("label").isBlank() && !one.get("label").equals(entry.getKey()), "'" + entry.getKey() + "' has a plain-language label");
         check(!one.get("description").isBlank(), "'" + entry.getKey() + "' says when it fires");
         check(!one.get("group").isBlank(), "'" + entry.getKey() + "' belongs to a group");
      }
      var custom = TriggerEventRegistry.Event.of("custom_x", TriggerType.JOIN, TriggerEventRegistry.ExecutionContext.PLAYER);
      check(custom.presentation().label().equals("custom_x") && custom.presentation().group().equals("Other"),
         "an event registered without presentation is listed by its id under Other");
   }

   private static void groupHelp() {
      java.util.Set<String> groups = new java.util.TreeSet<>();
      for (String event : List.of("join", "first_join", "server_switch", "disconnect", "interval", "schedule", "chain")) {
         for (String scope : List.of("", "player", "proxy")) {
            for (TriggerSchema.FieldView view : SCHEMA.fieldViews(java.util.Set.of(event), scope)) {
               groups.add(view.group());
            }
         }
      }
      check(!groups.isEmpty(), "the editor offers settings groups");
      for (String group : groups) {
         check(!TriggerSchema.groupHelp(group).isBlank(), "group '" + group + "' has a one-line explanation");
      }
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   private static String message(Runnable body) {
      try {
         body.run();
         return "";
      } catch (RuntimeException e) {
         return String.valueOf(e.getMessage());
      }
   }

   private static void events() {
      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      check(registry.ids().equals(EVENT_IDS), "the display order is the registry's, with M17F's and M17i's events, then M33's plugin integrations'");
      check(registry.validText().equals(TriggerType.validValues()), "the parser's valid-triggers text equals the runtime enum's");
      check(Arrays.stream(TriggerType.values()).filter(type -> !type.isPluginEvent()).allMatch(type -> registry.of(type) != null && registry.of(type).id().equals(type.id)),
         "every runtime tag is registered once, under its own id");
      check(registry.parse(" First-Join ") == TriggerType.FIRST_JOIN && registry.parse("leave") == null && registry.parse(null) == null,
         "lookup is case/separator insensitive and rejects near misses");

      var interval = registry.find("interval");
      check(interval.context() == TriggerEventRegistry.ExecutionContext.SCOPE
            && interval.capabilities().equals(Set.of(TriggerEventRegistry.Capability.INTERVAL, TriggerEventRegistry.Capability.SCOPE, TriggerEventRegistry.Capability.EVENT_SOURCE)),
         "interval has a selectable context, INTERVAL, (implied) SCOPE and is an event source");
      var schedule = registry.find("schedule");
      check(schedule.context() == TriggerEventRegistry.ExecutionContext.PROXY
            && schedule.capabilities().equals(Set.of(TriggerEventRegistry.Capability.SCHEDULE, TriggerEventRegistry.Capability.EVENT_SOURCE)),
         "schedule has a fixed proxy context, SCHEDULE and is an event source");
      check(registry.find("server_switch").capabilities().equals(Set.of(TriggerEventRegistry.Capability.SERVER_SWITCH, TriggerEventRegistry.Capability.EVENT_SOURCE)),
         "server_switch has SERVER_SWITCH and is an event source");
      check(registry.find("join").capabilities().equals(Set.of(TriggerEventRegistry.Capability.EVENT_SOURCE, TriggerEventRegistry.Capability.SHARED_JOIN_MOMENT))
            && registry.find("chain").capabilities().equals(Set.of(TriggerEventRegistry.Capability.CHAIN_TARGET, TriggerEventRegistry.Capability.AUTH_METHOD_VALUE)),
         "join is an event source that shares the join moment; chain is a chain target and is not an event source");
      check(registry.withCapability(Set.of("chain", "join", "first_join"), TriggerEventRegistry.Capability.EVENT_SOURCE).equals(List.of("join", "first_join")),
         "chain starts no trigger by itself: it is the only event that is not an event source");
      check(registry.find("disconnect").capabilities().contains(TriggerEventRegistry.Capability.PLAYER_LEAVING)
            && registry.find("veloauth_auth_success").capabilities().contains(TriggerEventRegistry.Capability.AUTH_METHOD_VALUE)
            && registry.find("online_mode_auth_success").capabilities().contains(TriggerEventRegistry.Capability.AUTH_METHOD_VALUE)
            && registry.find("external_auth_success").capabilities().contains(TriggerEventRegistry.Capability.AUTH_METHOD_VALUE),
         "disconnect and every login event declare their event-specific warnings as capabilities");
      check(registry.find("external_auth_success").requires().isEmpty() && registry.find("external_auth_success").presentation().description().contains("/velocityconduit auth")
            && "veloauth".equals(registry.find("veloauth_auth_success").requires()),
         "the command's login event needs no integration and says where it comes from; VeloAuth's needs VeloAuth");
      check(registry.contexts().get("schedule").equals("proxy") && registry.capabilities().get("interval").contains("scope"),
         "the browser metadata is built from the registry");
   }

   private static void resolution() {
      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      check(registry.resolve(Set.of("join"), null).resolved() && !registry.resolve(Set.of("join"), null).proxyWide(), "join resolves to the player context");
      check(registry.resolve(Set.of("interval"), "proxy").proxyWide() && registry.resolve(Set.of("interval"), "proxy").resolved(), "interval + proxy resolves to the proxy context");
      check(!registry.resolve(Set.of("interval"), "player").proxyWide(), "interval + player resolves to the player context");
      var schedulePlayer = registry.resolve(Set.of("schedule"), "player");
      check(!schedulePlayer.resolved() && schedulePlayer.conflicts().get(0).field().equals("scope"), "schedule + scope: player is a conflict on scope");
      var mixed = registry.resolve(new LinkedHashSet<>(List.of("schedule", "join")), null);
      check(!mixed.resolved() && mixed.conflicts().get(0).field().equals("on"), "a proxy context with a second event is a conflict on 'on'");
      check(SCHEMA.issues(new LinkedHashSet<>(List.of("schedule", "join")), null, false, false, false).stream().anyMatch(i -> i.isError()),
         "the editor refuses that combination instead of guessing which event wins");
   }

   private static void fields() throws Exception {
      TriggerFieldRegistry registry = TriggerFieldRegistry.builtIn();
      check(registry.keys().equals(new LinkedHashSet<>(List.of(
            "on", "enabled", "scope", "every", "start", "at", "days", "dates", "timezone", "from", "to", "commands", "cancel", "arguments", "words", "channel", "cookie", "after", "pack_status", "external", "once", "max_times", "cooldown", "while-running",
            "conditions", "proxy_conditions", "then", "on_failure", "on_error", "actions"))),
         "the registry lists every top-level trigger field");
      check(registry.find("on").required() && registry.find("actions").required() && !registry.find("every").required(), "required fields are marked");
      for (TriggerSchema.Field field : TriggerSchema.Field.values()) {
         check(registry.find(field.key) != null, "the editor field " + field + " is a registered key");
      }

      // The parser derives its known fields from the registry: a registered key is never reported unknown, a stranger is.
      Problems problems = new Problems();
      String yaml = "t:\n  on: join\n  actions:\n    - type: message\n      message: hi\n  bogus: 1\n";
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(yaml))), problems);
      check(problems.entries().stream().anyMatch(e -> e.message().contains("unknown field 'bogus'")), "an unregistered key is reported unknown");
      for (String key : List.of("on", "enabled", "actions", "then", "on_failure", "proxy_conditions")) {
         Problems known = new Problems();
         String withKey = "t:\n  on: join\n  actions:\n    - type: message\n      message: hi\n  " + key + ": x\n";
         TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(withKey))), known);
         check(known.entries().stream().noneMatch(e -> e.message().contains("unknown field '" + key + "'")), "the registered key '" + key + "' is never reported unknown");
      }
   }

   private static void gateA() {
      var dupEvent = message(() -> RegistrySet.builtIns().event(TriggerEventRegistry.Event.of("join", TriggerType.JOIN, TriggerEventRegistry.ExecutionContext.PLAYER)).build());
      check(dupEvent.contains("duplicate trigger event id 'join'"), "a duplicate event id fails the build");
      var dupTag = message(() -> RegistrySet.builtIns().event(TriggerEventRegistry.Event.of("another_join", TriggerType.JOIN, TriggerEventRegistry.ExecutionContext.PLAYER)).build());
      check(dupTag.contains("registered twice"), "a second id for one runtime tag fails the build");
      check(message(() -> RegistrySet.builtIns().triggerField(new TriggerFieldRegistry.Field("every", "", "", false)).build()).contains("duplicate trigger field 'every'"),
         "a duplicate field key fails the build");
      check(Arrays.stream(TriggerEventRegistry.class.getMethods()).noneMatch(m -> List.of("register", "unregister", "reset").contains(m.getName()))
            && Arrays.stream(TriggerFieldRegistry.class.getMethods()).noneMatch(m -> List.of("register", "unregister", "reset").contains(m.getName())),
         "the registries have no register, unregister or reset");
      boolean immutable;
      try {
         TriggerEventRegistry.builtIn().ids().add("x");
         immutable = false;
      } catch (UnsupportedOperationException e) {
         immutable = true;
      }

      check(immutable, "the event id list cannot be modified");
      check(RegistrySet.builtIns().build().events() != RegistrySet.builtIns().build().events(), "two built sets never share a registry instance");
   }

   private static void runtimeAgreement() throws Exception {
      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      int checked = 0;
      List<String> offenders = new ArrayList<>();
      for (Set<String> events : combinations()) {
         if (!registry.resolve(events, null).resolved()) {
            continue;
         }

         var trigger = triggerOf(events);
         if (trigger == null) {
            offenders.add("not built: " + events);
            continue;
         }

         checked++;
         boolean chain = registry.hasCapability(events, TriggerEventRegistry.Capability.CHAIN_TARGET);
         boolean source = registry.hasCapability(events, TriggerEventRegistry.Capability.EVENT_SOURCE);
         boolean interval = registry.hasCapability(events, TriggerEventRegistry.Capability.INTERVAL);
         if (trigger.listensToChain() != chain || trigger.startsFromEvent() != source || trigger.listensToInterval() != interval
            || trigger.proxyWide() != registry.isProxyWide(events, null)) {
            offenders.add(events + " chain=" + trigger.listensToChain() + "/" + chain + " source=" + trigger.startsFromEvent() + "/" + source
               + " interval=" + trigger.listensToInterval() + "/" + interval + " proxy=" + trigger.proxyWide() + "/" + registry.isProxyWide(events, null));
         }
      }

      offenders.stream().limit(15).forEach(o -> System.out.println("        " + o));
      check(checked > 50, "compared " + checked + " built triggers with the registry");
      check(offenders.isEmpty(), "chain target, event source, interval and proxy context agree for every combination (" + offenders.size() + " disagree)");
   }

   private static void warnings() throws Exception {
      check(parse(new LinkedHashSet<>(List.of("join", "first_join")), null, Map.of()).entries().stream().anyMatch(e ->
            e.message().equals("listing both 'join' and 'first_join' runs the actions twice on a player's first join")),
         "join + first_join keeps its exact warning");
      check(parse(Set.of("join"), null, Map.of("conditions", "[{auth_method: premium}]")).entries().stream().anyMatch(e -> e.message().contains("'auth_method' condition")),
         "an auth_method condition warns on an event that carries no auth method");
      check(parse(Set.of("veloauth_auth_success"), null, Map.of("conditions", "[{auth_method: premium}]")).entries().stream().noneMatch(e -> e.message().contains("'auth_method' condition")),
         "a login-event trigger does not get that warning");
      check(parse(Set.of("chain"), null, Map.of("conditions", "[{auth_method: premium}]")).entries().stream().noneMatch(e -> e.message().contains("'auth_method' condition")),
         "nor does a chain trigger");
      check(parse(Set.of("disconnect"), null, Map.of("conditions", "[{permission: vc.x}]")).entries().stream().anyMatch(e -> e.message().contains("disconnect trigger may not work")),
         "a permission condition on a disconnect trigger keeps its warning");
      check(SCHEMA.issues(new LinkedHashSet<>(List.of("join", "first_join")), null, false, false, false).stream().anyMatch(i -> !i.isError() && i.message().contains("'join' and 'first_join'")),
         "the editor raises the same join + first_join hint");
      check(SCHEMA.startsFromEvent(Set.of("join")) && !SCHEMA.startsFromEvent(Set.of("chain")), "the editor asks the registry whether an event starts a trigger");
   }

   /** What these events cannot do without (M43e). */
   private static void needed(Set<String> events, String scope, Map<String, String> fields) {
      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      if (registry.hasCapability(events, TriggerEventRegistry.Capability.NEEDS_CONDITIONS)) {
         boolean proxy = "proxy".equals(scope);
         fields.put(proxy ? "proxy_conditions" : "conditions", proxy ? "[{online_players: 1}]" : "[{permission: vc.x}]");
      }

      if (registry.hasCapability(events, TriggerEventRegistry.Capability.PLUGIN_MESSAGE)) {
         fields.put("channel", "\"a:b\"");
      }

      if (registry.hasCapability(events, TriggerEventRegistry.Capability.COOKIE)) {
         fields.put("cookie", "\"a:b\"");
      }
   }

   private static com.bachcter.velocityconduit.triggers.Trigger triggerOf(Set<String> events) throws Exception {
      Map<String, String> fields = new LinkedHashMap<>();
      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      if (registry.hasCapability(events, TriggerEventRegistry.Capability.INTERVAL)) {
         fields.put("every", "10s");
      }

      if (registry.hasCapability(events, TriggerEventRegistry.Capability.SCHEDULE)) {
         fields.put("at", "[\"09:00\"]");
      }

      needed(events, null, fields);
      StringBuilder yaml = new StringBuilder("t:\n  on: [" + String.join(", ", events) + "]\n");
      fields.forEach((key, value) -> yaml.append("  ").append(key).append(": ").append(value).append('\n'));
      yaml.append("  actions:\n    - type: broadcast\n      message: hi\n");
      var set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(yaml.toString()))), new Problems(), ChainSettings.DEFAULTS);
      return set.find("t");
   }

   // ---- the parity sweep -----------------------------------------------------------------------------

   private static void parity() throws Exception {
      // Every event combination is independent of the others and parsing touches no shared state, so the sweep runs on
      // every core; the results are gathered in combination order, so the counts and the offenders listed are exactly
      // those of a one-by-one sweep. It is the longest check of the suite (over a million parses).
      TriggerEventRegistry.Event kicked = TriggerEventRegistry.builtIn().find("kicked"), stopped = TriggerEventRegistry.builtIn().find("server_stopped");
      check(kicked.capabilities().equals(stopped.capabilities()) && kicked.context() == stopped.context(), "server_stopped takes the settings that kicked takes, so pairs are enough for it");
      List<SweepResult> results = combinations().parallelStream()
         .map(M13F5Check::sweep)
         .toList();
      List<String> offenders = new ArrayList<>();
      int combos = 0;
      int probes = 0;
      for (SweepResult result : results) {
         offenders.addAll(result.offenders());
         combos += result.combos();
         probes += result.probes();
      }

      for (String offender : offenders.stream().limit(25).toList()) {
         System.out.println("        " + offender);
      }

      check(combos > 100 && probes > 1000, "the sweep covered " + combos + " event/scope combinations and " + probes + " field probes");
      check(offenders.isEmpty(), "no applicability disagreement between the editor and the parser (" + offenders.size() + " found)");
   }

   private record SweepResult(List<String> offenders, int combos, int probes) {
   }

   /** One event combination, with every scope and every field sample. */
   private static SweepResult sweep(Set<String> events) {
      try {
         List<String> offenders = new ArrayList<>();
         int combos = 0;
         int probes = 0;
         String[] scopes = {null, "player", "proxy"};

         for (String scope : scopes) {
            if (!TriggerEventRegistry.builtIn().resolve(events, scope).resolved()) {
               continue; // contradictory: the editor reports the conflict, there is no context to compare against
            }

            Problems baseline = parse(events, scope, Map.of());
            if (baseline.hasErrors()) {
               offenders.add("baseline not valid: " + events + " scope=" + scope + " -> " + first(baseline));
               continue;
            }

            combos++;
            for (Map.Entry<String, String> sample : SAMPLES.entrySet()) {
               probes++;
               String key = sample.getKey();
               boolean shown = SCHEMA.rule(TriggerSchema.Field.of(key), events, scope).shown();
               boolean reacts = reacts(parse(events, scope, Map.of(key, sample.getValue())), key);
               if (shown && reacts) {
                  offenders.add("editor offers '" + key + "' but the parser ignores/rejects it: " + events + " scope=" + scope);
               } else if (!shown && !reacts) {
                  offenders.add("editor hides '" + key + "' but the parser honours it silently: " + events + " scope=" + scope);
               }
            }
         }

         // 'scope' itself, on top of the events with no base scope.
         for (String value : List.of("player", "proxy")) {
            if (!TriggerEventRegistry.builtIn().resolve(events, value).resolved()) {
               continue;
            }

            probes++;
            boolean shown = SCHEMA.rule(TriggerSchema.Field.SCOPE, events, value).shown();
            Problems problems = parse(events, null, Map.of("scope", value));
            boolean reacts = reacts(problems, "scope");
            boolean fixedProxy = TriggerEventRegistry.builtIn().hasFixedProxyContext(events);
            if (shown && reacts) {
               offenders.add("editor offers 'scope: " + value + "' but the parser ignores/rejects it: " + events);
            } else if (!shown && !reacts && !fixedProxy) {
               offenders.add("editor hides 'scope: " + value + "' but the parser honours it silently: " + events);
            }
         }

         return new SweepResult(offenders, combos, probes);
      } catch (Exception e) {
         throw new IllegalStateException("parity sweep failed for " + events, e);
      }
   }

   /** A field "reacts" when the parser rejects the trigger or warns that the field is ignored. */
   private static boolean reacts(Problems problems, String key) {
      return problems.hasErrors() || problems.entries().stream().anyMatch(entry -> entry.level() == Problems.Level.WARN
         && entry.message().contains("'" + key + "'") && entry.message().contains("ignored"));
   }

   private static String first(Problems problems) {
      return problems.entries().isEmpty() ? "" : problems.entries().get(0).toString();
   }

   private static Problems parse(Set<String> events, String scope, Map<String, String> extra) throws Exception {
      Map<String, String> fields = new LinkedHashMap<>();
      if (scope != null) {
         fields.put("scope", scope);
      }

      TriggerEventRegistry registry = TriggerEventRegistry.builtIn();
      if (registry.hasCapability(events, TriggerEventRegistry.Capability.INTERVAL)) {
         fields.put("every", "10s");
      }

      if (registry.hasCapability(events, TriggerEventRegistry.Capability.SCHEDULE)) {
         fields.put("at", "[\"09:00\"]");
      }

      needed(events, scope == null ? extra.get("scope") : scope, fields);
      fields.putAll(extra);
      StringBuilder yaml = new StringBuilder("t:\n  on: [" + String.join(", ", events) + "]\n");
      fields.forEach((key, value) -> yaml.append("  ").append(key).append(": ").append(value).append('\n'));
      yaml.append("  actions:\n    - type: broadcast\n      message: hi\n");
      Problems problems = new Problems();
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", DraftDocuments.load(yaml.toString()))), problems, ChainSettings.DEFAULTS);
      return problems;
   }
}
