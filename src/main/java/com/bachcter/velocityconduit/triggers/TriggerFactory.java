package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the trigger sections of the config files into a {@link TriggerSet}. Pure, like the command loading: it does
 * not touch Velocity, never throws on bad input and never logs; every problem goes into the {@link Problems}
 * collector (with the file and trigger name), and the caller decides whether the result is applied.
 */
public final class TriggerFactory {
   /**
    * Placeholders every trigger action can use besides the built-in ones. They are modelled as command parameters
    * so the existing action code and placeholder validation work unchanged; {@link TriggerManager} supplies the values.
    */
   public static final List<CommandParameter> VARIABLES = ActionSlotRegistry.TRIGGER_VARIABLES;
   /** The only placeholder a trigger that runs for the proxy can use besides %proxy_total_players%: it has no player. */
   public static final List<CommandParameter> PROXY_VARIABLES = ActionSlotRegistry.PROXY_TRIGGER_VARIABLES;
   private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})");
   /** Longest cooldown accepted: ten years, which is "practically never again" and stays far from overflow. */
   public static final int MAX_TIMES_LIMIT = 1_000_000;
   /** Shortest and longest 'every' of an interval trigger. The clock that starts them ticks once a second. */
   public static final long MIN_EVERY_MILLIS = 1_000L;
   public static final long MAX_EVERY_MILLIS = 7L * 24 * 60 * 60 * 1000;

   private TriggerFactory() {
   }

   /** Validates every trigger of every file, with the default chain limits. */
   public static TriggerSet parse(List<ConfigManager.Source> sources, Problems problems) {
      return parse(sources, problems, ChainSettings.DEFAULTS);
   }

   /**
    * Validates every trigger of every file. Triggers with errors are left out and counted as skipped. When all files
    * are read, the calls between triggers are checked: a chain deeper than chain.max-depth is an error (the trigger
    * that starts it is left out); a call that cannot work is a warning. Loops are allowed.
    *
    * @param chain the limits of this load, so chain.max-depth is the one that was just read from config.yaml
    */
   public static TriggerSet parse(List<ConfigManager.Source> sources, Problems problems, ChainSettings chain) {
      return parse(sources, problems, chain, RegistrySet.builtIns().build());
   }

   /** Like the chain flavour, against explicit registries (production passes the plugin's own set). */
   public static TriggerSet parse(List<ConfigManager.Source> sources, Problems problems, ChainSettings chain, RegistrySet registries) {
      return parse(sources, problems, chain, registries, List.of());
   }

   /** @param fromCommands M43d: the triggers that commands start: they are looked for as well, and count as somebody who calls */
   public static TriggerSet parse(List<ConfigManager.Source> sources, Problems problems, ChainSettings chain, RegistrySet registries, List<RunTriggerAction> fromCommands) {
      List<Trigger> loaded = new ArrayList<>();
      Map<String, String> definedIn = new HashMap<>();
      Set<String> disabledNames = new HashSet<>();
      Set<String> skippedNames = new HashSet<>();
      int disabled = 0;
      int skipped = 0;

      for (ConfigManager.Source source : sources) {
         Section root = source.definitions();

         for (String key : root.getRoutesAsStrings(false)) {
            String where = source.file() + " > " + key;
            if (!CommandValidator.isValidName(key)) {
               problems.error(where, Text.of("diag.triggerFactory.invalidTriggerNameUseLetters"));
               skipped++;
               continue;
            }

            String lower = key.toLowerCase(Locale.ROOT);
            if (!root.isSection(key)) {
               problems.error(where, Text.of("diag.triggerFactory.triggerDefinitionExpectedSection"));
               skipped++;
               skippedNames.add(lower);
               continue;
            }

            String previousFile = definedIn.putIfAbsent(lower, source.file());
            if (previousFile != null) {
               problems.error(where, Text.of("diag.triggerFactory.duplicateTriggerNameAlreadyDefined", "previousFile", previousFile));
               skipped++;
               continue;
            }

            Section section = root.getSection(key);
            Boolean enabled = CommandValidator.enabled(section, where, problems);
            if (enabled == null) {
               skipped++;
               skippedNames.add(lower);
            } else if (!enabled) {
               disabled++;
               disabledNames.add(lower);
            } else {
               Trigger trigger = null;
               try {
                  trigger = create(key, source.file(), section, where, problems, registries);
               } catch (StackOverflowError e) {
                  // this one is left out, the others load
                  problems.error(where, Text.of("diag.configManager.nestedTooDeep"));
               }

               if (trigger == null) {
                  skipped++;
                  skippedNames.add(lower);
               } else {
                  loaded.add(trigger);
               }
            }
         }
      }

      ChainGraph graph = new ChainGraph(loaded);
      List<Trigger> kept = new ArrayList<>();

      for (Trigger trigger : loaded) {
         // Only a trigger that an event can start matters: it is where every chain begins, and its depth covers
         // everything it can reach. A trigger that only listens to 'chain' is no deeper than the one calling it.
         if (startsFromEvent(trigger) && graph.depth(trigger.name()) > chain.maxDepth()) {
            problems.error(
               trigger.file() + " > " + trigger.name(),
               Text.of("diag.triggerFactory.chainLevelsDeepMoreThan", "depth", graph.depth(trigger.name()), "maxDepth", chain.maxDepth(), "path", way(graph.longestPath(trigger.name()))));
            skipped++;
            skippedNames.add(ChainGraph.key(trigger.name()));
         } else {
            kept.add(trigger);
         }
      }

      warnAboutCalls(kept, fromCommands, disabledNames, skippedNames, problems);
      return new TriggerSet(kept, disabled, skipped);
   }

   /** The levels of a chain for a message: a long one by its beginning and its end. */
   private static String way(List<String> levels) {
      int count = levels.size();
      return count <= 12 ? String.join(" -> ", levels)
         : String.join(" -> ", levels.subList(0, 8)) + " -> ... -> " + String.join(" -> ", levels.subList(count - 3, count));
   }

   private static boolean startsFromEvent(Trigger trigger) {
      return trigger.startsFromEvent();
   }

   /**
    * Warns about calls that cannot work: the called trigger is missing, disabled, was skipped because of errors, or
    * does not listen to 'chain'. These are not errors, so one broken trigger never blocks a reload; at run time such a
    * call stops the chain. Also warns about a chain-only trigger that nobody calls.
    */
   private static void warnAboutCalls(List<Trigger> triggers, List<RunTriggerAction> fromCommands, Set<String> disabledNames, Set<String> skippedNames, Problems problems) {
      Map<String, Trigger> byName = new HashMap<>();
      for (Trigger trigger : triggers) {
         byName.put(ChainGraph.key(trigger.name()), trigger);
      }

      Set<String> called = new HashSet<>();

      List<RunTriggerAction> calls = new ArrayList<>();
      triggers.forEach(trigger -> calls.addAll(ChainGraph.calls(trigger)));
      int own = calls.size();
      calls.addAll(fromCommands);
      for (int at = 0; at < calls.size(); at++) {
         RunTriggerAction call = calls.get(at);
         String name = ChainGraph.key(call.target());
         Trigger target = byName.get(name);
         Text reason;
         if (target == null) {
            reason = Text.of(disabledNames.contains(name) ? "diag.triggerFactory.targetDisabled"
               : skippedNames.contains(name) ? "diag.triggerFactory.targetSkipped" : "diag.triggerFactory.targetMissing");
         } else if (!target.listensToChain()) {
            reason = Text.of("diag.triggerFactory.targetNoChain");
         } else {
            called.add(name);
            continue;
         }

         problems.warn(call.where(), Text.of(at < own ? "diag.triggerFactory.callsTriggerWhichChainStops" : "diag.triggerFactory.commandCallsNothing", "target", call.target(), "reason", reason));
      }

      for (Trigger trigger : triggers) {
         if (!trigger.startsFromEvent() && !called.contains(ChainGraph.key(trigger.name()))) {
            problems.warn(trigger.file() + " > " + trigger.name(), Text.of("diag.triggerFactory.onlyListensChainButNo"));
         }
      }
   }

   /** @return null if the trigger is invalid (errors reported) */
   static Trigger create(String name, String file, Section section, String where, Problems problems) {
      return create(name, file, section, where, problems, RegistrySet.builtIns().build());
   }

   static Trigger create(String name, String file, Section section, String where, Problems problems, RegistrySet registries) {
      ActionTypeRegistry actionTypes = registries.actions();
      TriggerEventRegistry events = registries.events();
      int errorsBefore = problems.errors();
      Set<TriggerType> on = readOn(section, events, where, problems);
      Set<String> from = names(section, "from", where, problems);
      Set<String> to = names(section, "to", where, problems);
      boolean proxyWide = readScope(section, on, events, where, problems);

      if (on != null) {
         if (!events.hasCapabilityOf(on, TriggerEventRegistry.Capability.SERVER_SWITCH) && (!from.isEmpty() || !to.isEmpty())) {
            problems.warn(where, Text.of("diag.triggerFactory.fromOnlyApplyServerSwitch"));
         }

         List<String> sharedMoment = events.withCapabilityOf(on, TriggerEventRegistry.Capability.SHARED_JOIN_MOMENT);
         if (sharedMoment.size() > 1) {
            problems.warn(where, Text.of("diag.triggerFactory.listingBothRunsActionsTwice", "first", sharedMoment.get(0), "second", sharedMoment.get(1)));
         }
      }

      Object rawConditions = section.get("conditions");
      Condition condition = proxyWide ? Condition.ALWAYS : ConditionParser.parse(rawConditions, where, problems, registries.conditions());
      Object rawProxyConditions = section.get("proxy_conditions");
      ProxyCondition proxyCondition;
      if (proxyWide) {
         proxyCondition = ProxyConditionParser.parse(rawProxyConditions, where, problems, registries.conditions());
      } else {
         if (rawProxyConditions != null) {
            problems.error(where, Text.of("diag.triggerFactory.proxyConditionsOnlyAppliesTriggers"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_PROXY_CONDITIONS_SCOPE, "proxy_conditions"));
         }
         proxyCondition = ProxyCondition.ALWAYS;
      }

      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.AUTH_METHOD_VALUE) && mentions(rawConditions, "auth_method")) {
         problems.warn(where, Text.of("diag.triggerFactory.authMethodConditionOnlyHas"));
      }

      if (on != null && events.hasCapabilityOf(on, TriggerEventRegistry.Capability.PLAYER_LEAVING)) {
         if (mentions(rawConditions, "permission")) {
            problems.warn(where, Text.of("diag.triggerFactory.permissionConditionDisconnectTriggerMay"));
         }

         if (mentions(rawConditions, "server")) {
            problems.warn(where, Text.of("diag.triggerFactory.serverConditionDisconnectTriggerMay"));
         }
      }

      int maxTimes = readMaxTimes(section, where, problems);
      long cooldownMillis = readCooldown(section, where, problems);
      OneAtATime.Mode whileRunning = CommandValidator.whileRunning(section, where, problems, Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, OneAtATime.FIELD));
      long everyMillis = readEvery(section, on, events, where, problems);
      boolean startOnJoin = readStart(section, on, events, proxyWide, where, problems);
      TriggerSchedule schedule = readSchedule(section, on, events, where, problems);
      if (proxyWide) {
         checkProxyWide(section, on, rawConditions, where, problems);
      }

      if (on != null) {
         checkConditionsMet(on, events, proxyWide ? "proxy_conditions" : "conditions", proxyWide ? rawProxyConditions : rawConditions, where, problems);
      }

      List<RunTriggerAction> thenCalls = readThen(section, where, problems);
      List<String> commands = readCommands(section, where, problems);
      boolean cancel = readCancel(section, where, problems);
      boolean arguments = readFlag(section, "arguments", where, problems);
      // M32b: another plugin may start this chain target through the API
      boolean external = readFlag(section, "external", where, problems);
      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.CHAIN_TARGET) && section.contains("external")) {
         problems.warn(where, Text.of("diag.triggerFactory.externalOnlyChain"));
      }

      List<String> packStatuses = readPackStatuses(section, where, problems);
      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.COMMAND) && section.contains("arguments")) {
         problems.warn(where, Text.of("diag.triggerFactory.argumentsOnlyCommand"));
      }

      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.RESOURCE_PACK) && section.contains("pack_status")) {
         problems.warn(where, Text.of("diag.triggerFactory.packStatusOnlyResourcePack"));
      }

      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.COMMAND) && section.contains("commands")) {
         problems.warn(where, Text.of("diag.triggerFactory.commandsOnlyApplyCommand"));
      }

      // M17i: 'cancel' stops a command or a server move
      if (on != null && !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.CANCELLABLE) && section.contains("cancel")) {
         problems.warn(where, Text.of("diag.triggerFactory.cancelOnlyCancellable"));
      }

      if (cancel && commands.isEmpty() && on != null && events.hasCapabilityOf(on, TriggerEventRegistry.Capability.COMMAND)) {
         problems.warn(where, Text.of("diag.triggerFactory.cancelEveryCommand"));
      }

      Wants wants = on == null ? Wants.NOTHING : readWants(section, on, events, where, problems);
      // M32c: the values another plugin's event fills are read like the built-in events' values
      List<CommandParameter> pluginValues = pluginValues(on, events);
      ActionSequence onFailure = readHandler(section, registries.slots().find(ActionSlotRegistry.TRIGGER_ON_FAILURE), name, proxyWide, where, problems, actionTypes, pluginValues);
      ActionSequence onError = readHandler(section, registries.slots().find(ActionSlotRegistry.TRIGGER_ON_ERROR), name, proxyWide, where, problems, actionTypes, pluginValues);

      ActionSequence actions = null;
      Object rawActions = section.get("actions");
      if (rawActions == null) {
         problems.error(where, Text.of("diag.triggerFactory.missingRequiredFieldActions"), Diagnostic.trigger(Diagnostic.Codes.FIELD_MISSING, "actions"));
      } else if (!(rawActions instanceof List<?> entries)) {
         problems.error(where, Text.of("diag.triggerFactory.fieldActionsListActions"), Diagnostic.trigger(Diagnostic.Codes.FIELD_NOT_LIST, "actions"));
      } else {
         // The slot names the scope, the placeholders and whether 'then' calls follow; ActionParser is bound to it.
         ActionSlotRegistry.Slot slot = registries.slots().find(ActionSlotRegistry.TRIGGER_ACTIONS);
         actions = ActionParser.parse(
            "trigger " + name, entries, with(slot.variables(proxyWide), pluginValues), where, problems, slot.allowRunTrigger(),
            proxyWide || !slot.withThen() ? List.of() : thenCalls, proxyWide, actionTypes, slot.key()
         );
      }

      if (on != null && actions != null) {
         checkActionsFit(on, events, actions, where, problems);
      }

      if (on != null) {
         warnValuesFromOtherEvents(section, on, events, with(registries.slots().find(ActionSlotRegistry.TRIGGER_ACTIONS).variables(proxyWide), pluginValues), where, problems);
      }

      for (String key : section.getRoutesAsStrings(false)) {
         if (!registries.triggerFields().keys().contains(key)) {
            java.util.Optional<String> near = com.bachcter.velocityconduit.util.DidYouMean.nearestField(key, registries.triggerFields().keys().stream().filter(candidate -> !section.contains(candidate)).toList());
            problems.warn(where, near.isPresent()
               ? Text.of("diag.triggerFactory.unknownFieldNear", "key", key, "near", near.get())
               : Text.of("diag.triggerFactory.unknownFieldIgnored", "key", key), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_UNKNOWN_FIELD, key));
         }
      }

      if (problems.errors() > errorsBefore || on == null || actions == null || condition == null) {
         return null;
      }

      return new Trigger(
         name, file, Collections.unmodifiableSet(on), from, to, condition, cooldownMillis, maxTimes, actions, everyMillis,
         startOnJoin, proxyWide, schedule, proxyCondition, onFailure, onError, commands, cancel, arguments, packStatuses, external, whileRunning, wants
      );
   }

   /** M17F: the command names or patterns of a {@code command} trigger, without a leading '/', lower case. */
   private static List<String> readCommands(Section section, String where, Problems problems) {
      Object raw = section.get("commands");
      if (raw == null) {
         return List.of();
      }

      List<String> patterns = new ArrayList<>();
      for (Object item : raw instanceof List<?> list ? list : List.of(raw)) {
         String text = scalar(item);
         String pattern = text == null ? "" : text.trim().replaceFirst("^/+", "").replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
         if (pattern.isEmpty() || pattern.length() > 100) {
            problems.error(where, Text.of("diag.triggerFactory.commandPatternInvalid", "value", String.valueOf(item)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "commands"));
            return List.of();
         }

         if (!patterns.contains(pattern)) {
            patterns.add(pattern);
         }
      }

      return List.copyOf(patterns);
   }

   /**
    * M17g: warns once per value when an action list uses a value that only some events fill (%kick_reason%,
    * %command_args%, …) and none of this trigger's events fills it, so it would always be empty. A trigger that a chain
    * can start is left alone: a chain carries the values of the event that started it. Values the generic placeholder
    * check already reports (not known in this context at all) are left to it.
    */
   private static void warnValuesFromOtherEvents(Section section, Set<TriggerType> on, TriggerEventRegistry events,
                                                 List<com.bachcter.velocityconduit.types.CommandParameter> known, String where, Problems problems) {
      if (events.hasCapabilityOf(on, TriggerEventRegistry.Capability.CHAIN_TARGET)) {
         return;
      }

      Set<String> eventValues = events.eventValues();
      Set<String> provided = events.valuesOf(on);
      Set<String> inContext = new java.util.HashSet<>();
      known.forEach(parameter -> inContext.add(parameter.name));
      Set<String> reported = new java.util.LinkedHashSet<>();
      List<String> texts = new ArrayList<>();
      for (String key : List.of("actions", "on_failure", "on_error")) {
         collectTexts(section.get(key), texts);
      }

      for (String text : texts) {
         for (com.bachcter.velocityconduit.registry.PlaceholderRegistry.Reference reference : com.bachcter.velocityconduit.registry.PlaceholderRegistry.references(text)) {
            String name = reference.name();
            if (reference.argument() == null && eventValues.contains(name) && !provided.contains(name) && inContext.contains(name) && reported.add(name)) {
               problems.warn(where, Text.of("diag.triggerFactory.valueFromOtherEvent", "value", name, "event", String.valueOf(events.providerOf(name))),
                  Diagnostic.trigger(Diagnostic.Codes.PLACEHOLDER_WRONG_EVENT, "actions"));
            }
         }
      }
   }

   private static void collectTexts(Object node, List<String> out) {
      if (node instanceof String text) {
         out.add(text);
      } else if (node instanceof List<?> list) {
         list.forEach(item -> collectTexts(item, out));
      } else if (node instanceof Map<?, ?> map) {
         map.values().forEach(value -> collectTexts(value, out));
      } else if (node instanceof Section nested) {
         nested.getStringRouteMappedValues(false).values().forEach(value -> collectTexts(value, out));
      }
   }

   /** M17F.2: the answers a {@code resource_pack} trigger reacts to. */
   public static final List<String> PACK_STATUSES = List.of("loaded", "declined", "failed", "discarded");

   private static List<String> readPackStatuses(Section section, String where, Problems problems) {
      Object raw = section.get("pack_status");
      if (raw == null) {
         return List.of();
      }

      List<String> statuses = new ArrayList<>();
      for (Object item : raw instanceof List<?> list ? list : List.of(raw)) {
         String text = scalar(item);
         String status = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
         if (!PACK_STATUSES.contains(status)) {
            problems.error(where, Text.of("diag.triggerFactory.packStatusInvalid", "value", String.valueOf(item), "valid", String.join(", ", PACK_STATUSES)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "pack_status"));
            return List.of();
         }

         if (!statuses.contains(status)) {
            statuses.add(status);
         }
      }

      return List.copyOf(statuses);
   }

   /** M17F.2: a true/false trigger field; false when absent or after reporting an error. */
   private static boolean readFlag(Section section, String key, String where, Problems problems) {
      Object raw = section.get(key);
      if (raw == null) {
         return false;
      }

      if (raw instanceof Boolean value) {
         return value;
      }

      problems.error(where, Text.of("diag.triggerFactory.fieldTrueFalse", "key", key, "value", String.valueOf(raw)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, key));
      return false;
   }

   /** M17F: {@code cancel: true} stops the command a {@code command} trigger runs for. */
   private static boolean readCancel(Section section, String where, Problems problems) {
      Object raw = section.get("cancel");
      if (raw == null) {
         return false;
      }

      if (raw instanceof Boolean value) {
         return value;
      }

      problems.error(where, Text.of("diag.triggerFactory.fieldCancelTrueFalse", "value", String.valueOf(raw)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, "cancel"));
      return false;
   }

   /**
    * Parses an optional failure/error handler. Handler actions reuse the trigger action syntax but have no nested
    * handler of their own; errors inside a handler are logged by ActionSequence instead of recursing forever.
    */
   private static ActionSequence readHandler(
      Section section,
      ActionSlotRegistry.Slot slot,
      String name,
      boolean proxyWide,
      String where,
      Problems problems,
      ActionTypeRegistry actionTypes,
      List<CommandParameter> pluginValues
   ) {
      String key = slot.key();
      Object raw = section.get(key);
      if (raw == null) {
         return null;
      }

      String at = where + " > " + key;
      if (!(raw instanceof List<?> entries)) {
         problems.error(at, Text.of("diag.triggerFactory.fieldListActions", "key", key), Diagnostic.trigger(Diagnostic.Codes.FIELD_NOT_LIST, key));
         return null;
      }

      return ActionParser.parse("trigger " + name + " > " + key, entries, with(slot.variables(proxyWide), pluginValues), at, problems, slot.allowRunTrigger(), List.of(), proxyWide, actionTypes, slot.key());
   }

   /** M32c: the values the trigger's events from other plugins fill, as parameters its actions may use. */
   private static List<CommandParameter> pluginValues(Set<TriggerType> on, TriggerEventRegistry events) {
      if (on == null) {
         return List.of();
      }

      List<CommandParameter> values = new ArrayList<>();
      for (TriggerType type : on) {
         TriggerEventRegistry.Event event = type.isPluginEvent() ? events.of(type) : null;
         if (event != null) {
            for (String value : event.provides()) {
               values.add(new CommandParameter(value, "string"));
            }
         }
      }

      return values;
   }

   private static List<CommandParameter> with(List<CommandParameter> base, List<CommandParameter> extra) {
      if (extra.isEmpty()) {
         return base;
      }

      List<CommandParameter> all = new ArrayList<>(base);
      all.addAll(extra);
      return all;
   }

   /**
    * The run limit from 'once' and 'max_times' (once means 1). 0 means unlimited. Errors are reported; the value is
    * then meaningless because the trigger is dropped.
    */
   private static int readMaxTimes(Section section, String where, Problems problems) {
      Object rawOnce = section.get("once");
      Object rawMax = section.get("max_times");
      boolean once = false;

      if (rawOnce != null) {
         Boolean parsed = CommandValidator.toBoolean(rawOnce);
         if (parsed == null) {
            problems.error(where, Text.of("diag.triggerFactory.fieldOnceTrueFalseGot", "rawOnce", rawOnce), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_BOOLEAN, "once"));
         } else {
            once = parsed;
         }
      }

      if (rawMax == null) {
         return once ? 1 : 0;
      }

      if (once) {
         problems.error(where, Text.of("diag.triggerFactory.onceMaxTimesCannotCombined"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_ONCE_AND_MAX_TIMES, "max_times"));
         return 0;
      }

      Integer value = wholeNumber(rawMax);
      if (value == null || value < 1 || value > MAX_TIMES_LIMIT) {
         problems.error(where, Text.of("diag.triggerFactory.fieldMaxTimesWholeNumber", "maxTimesLimit", MAX_TIMES_LIMIT, "rawMax", rawMax), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_MAX_TIMES, "max_times"));
         return 0;
      }

      return value;
   }

   /**
    * The 'then' field: one trigger name or a list of names. They run after every action (delays included), one after
    * the other, which is why they are returned as calls to add at the end of the actions. Empty when absent or after
    * reporting an error.
    */
   private static List<RunTriggerAction> readThen(Section section, String where, Problems problems) {
      Object raw = section.get("then");
      if (raw == null) {
         return List.of();
      }

      String at = where + " > then";
      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      List<RunTriggerAction> calls = new ArrayList<>();

      for (Object item : items) {
         String text = scalar(item);
         if (text == null || !CommandValidator.isValidName(text)) {
            problems.error(at, Text.of("diag.triggerFactory.thenNameTriggerListTrigger", "item", item), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_NAME, "then"));
            return List.of();
         }

         calls.add(new RunTriggerAction(text, at));
      }

      return calls;
   }

   /**
    * Whether the trigger runs for the proxy (no player) instead of for each player: always for 'schedule', and for
    * 'interval' when 'scope: proxy'. 'scope' is 'player' (the default) or 'proxy'.
    */
   private static boolean readScope(Section section, Set<TriggerType> on, TriggerEventRegistry events, String where, Problems problems) {
      Object raw = section.get("scope");
      // A fixed proxy context (schedule) is always proxy-wide; a selectable one (interval) follows 'scope'.
      boolean schedule = on != null && events.hasFixedProxyContextOf(on);
      boolean interval = on != null && events.hasCapabilityOf(on, TriggerEventRegistry.Capability.SCOPE);
      if (raw == null) {
         return schedule;
      }

      if (on != null && !schedule && !interval) {
         problems.warn(where, Text.of("diag.triggerFactory.scopeOnlyAppliesIntervalTriggers"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_SCOPE_IGNORED, "scope"));
         return false;
      }

      String text = scalar(raw);
      boolean proxy;
      if (text != null && text.equalsIgnoreCase("proxy")) {
         proxy = true;
      } else if (text != null && text.equalsIgnoreCase("player")) {
         proxy = false;
      } else {
         problems.error(where, Text.of("diag.triggerFactory.invalidScopeValidValuesPlayer", "raw", raw), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_SCOPE, "scope"));
         return schedule;
      }

      if (schedule && !proxy) {
         problems.error(where, Text.of("diag.triggerFactory.scheduleTriggerAlwaysRunsProxy"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_SCOPE_SCHEDULE, "scope"));
      }

      return schedule || proxy;
   }

   /**
    * What a trigger that runs for the proxy cannot have, because it has no player: conditions, the per-player run
    * limits, chains, and more than one trigger type.
    */
   private static void checkProxyWide(Section section, Set<TriggerType> on, Object rawConditions, String where, Problems problems) {
      if (on != null && on.size() > 1) {
         String ids = on.stream().map(type -> type.id).sorted().collect(java.util.stream.Collectors.joining(", "));
         problems.error(where, Text.of("diag.triggerFactory.triggerRunsProxyListensExactly", "ids", ids), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_PROXY_SINGLE_EVENT, "on"));
      }

      if (rawConditions != null) {
         problems.error(where, Text.of("diag.triggerFactory.conditionsNeedPlayerTriggerRuns"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_CONDITIONS_REQUIRE_PLAYER, "conditions"));
      }

      for (String key : List.of("once", "max_times", "cooldown")) {
         if (section.get(key) != null) {
            problems.error(where, Text.of("diag.triggerFactory.countsRunsPerPlayerTrigger", "key", key), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_PER_PLAYER_FIELD, key));
         }
      }

      if (section.get("then") != null) {
         problems.error(where, Text.of("diag.triggerFactory.thenStartsOtherTriggersWhich"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_THEN_REQUIRES_PLAYER, "then"));
      }
   }

   /**
    * M37: what an event that stands alone ('conditions_met') asks for: no other event beside it, and at least one
    * condition, since nothing else says when the trigger runs.
    */
   private static void checkConditionsMet(Set<TriggerType> on, TriggerEventRegistry events, String field, Object rawConditions, String where, Problems problems) {
      List<String> alone = events.withCapabilityOf(on, TriggerEventRegistry.Capability.STANDALONE);
      if (!alone.isEmpty() && on.size() > 1) {
         problems.error(where, Text.of("diag.triggerEvents.standaloneEvent", "event", alone.get(0)), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_STANDALONE_EVENT, "on"));
      }

      List<String> needing = events.withCapabilityOf(on, TriggerEventRegistry.Capability.NEEDS_CONDITIONS);
      if (needing.isEmpty()) {
         return;
      }

      if (rawConditions == null || rawConditions instanceof List<?> list && list.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.eventNeedsConditions", "event", needing.get(0), "field", field), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_MISSING_CONDITIONS, field));
      } else if (mentions(rawConditions, "chance")) {
         problems.warn(where, Text.of("diag.triggerFactory.chanceDrawnEverySecond", "event", needing.get(0)));
      }
   }

   /**
    * The 'at', 'days' and 'timezone' fields of a schedule trigger. Null for any other trigger (where the fields only
    * earn a warning) and after reporting an error.
    */
   private static TriggerSchedule readSchedule(Section section, Set<TriggerType> on, TriggerEventRegistry events, String where, Problems problems) {
      if (on == null || !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.SCHEDULE)) {
         if (on != null) {
            for (String key : List.of("at", "days", "dates", "timezone")) {
               if (section.get(key) != null) {
                  problems.warn(where, Text.of("diag.triggerFactory.onlyAppliesScheduleTriggersIgnored", "key", key), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_FIELD_IGNORED, key));
               }
            }
         }

         return null;
      }

      List<LocalTime> times = readTimes(section.get("at"), where, problems);
      Set<DayOfWeek> days = readDays(section.get("days"), where, problems);
      ZoneId zone = readZone(section.get("timezone"), where, problems);
      int errorsBefore = problems.errors();
      Dates dates = readDates(section.get("dates"), where, problems);
      if (times == null || days == null || zone == null || problems.errors() > errorsBefore) {
         return null;
      }

      TriggerSchedule schedule = new TriggerSchedule(times, days, zone, dates);
      if (dates != null && schedule.next(java.time.ZonedDateTime.now(zone)) == null) {
         problems.warn(where, Text.of("diag.triggerFactory.datesNeverCome", "dates", dates), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "dates"));
      }

      return schedule;
   }

   /** M43e: {@code dates}: one or several of what {@link Dates} reads; null when there are none. */
   private static Dates readDates(Object raw, String where, Problems problems) {
      if (raw == null || raw instanceof List<?> none && none.isEmpty()) {
         return null;
      }

      List<String> texts = new ArrayList<>();
      for (Object item : raw instanceof List<?> list ? list : List.of(raw)) {
         String text = scalar(item);
         if (text == null || Dates.parse(text) == null) {
            problems.error(where, Text.of("diag.triggerFactory.dateFormat", "value", String.valueOf(item)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "dates"));
            return null;
         }

         texts.add(text.trim());
      }

      return Dates.parse(String.join(", ", texts));
   }

   /** M43e: what a trigger waits for in the chat, a plugin's message, a cookie or the server list. */
   private static Wants readWants(Section section, Set<TriggerType> on, TriggerEventRegistry events, String where, Problems problems) {
      boolean chat = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.CHAT);
      boolean message = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.PLUGIN_MESSAGE);
      boolean cookie = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.COOKIE);
      only(section, "words", chat, "chat", where, problems);
      only(section, "channel", message, "plugin_message", where, problems);
      only(section, "cookie", cookie, "cookie", where, problems);
      boolean away = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.AFK);
      only(section, "after", away, "afk", where, problems);
      if (away) {
         problems.readsGame(true);
      }
      boolean byHost = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.SERVER_LIST)
         && (names(section.get("proxy_conditions"), "hostname") || names(section.get("actions"), "hostname"));
      return new Wants(chat ? readWords(section.get("words"), where, problems) : List.of(), message ? readChannel(section.get("channel"), where, problems) : null,
         cookie ? readCookie(section.get("cookie"), where, problems) : null, byHost, away ? readAfter(section.get("after"), where, problems) : Wants.AWAY_AFTER);
   }

   /** M43f: a look comes once a second, so less than that cannot be told. */
   private static long readAfter(Object raw, String where, Problems problems) {
      if (raw == null) {
         return Wants.AWAY_AFTER;
      }

      String text = scalar(raw);
      Duration duration = text == null ? null : DurationParser.parse(text);
      if (duration == null || duration.toMillis() < 1_000L) {
         problems.error(where, Text.of("diag.triggerFactory.badAfter", "raw", raw, "examples", DurationParser.EXAMPLES), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "after"));
         return Wants.AWAY_AFTER;
      }

      return duration.toMillis();
   }

   private static void only(Section section, String field, boolean applies, String event, String where, Problems problems) {
      if (!applies && section.contains(field)) {
         problems.warn(where, Text.of("diag.triggerFactory.fieldOnlyFor", "field", field, "event", event), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, field));
      }
   }

   private static List<String> readWords(Object raw, String where, Problems problems) {
      List<String> words = new ArrayList<>();
      for (Object item : raw == null ? List.of() : raw instanceof List<?> list ? list : List.of(raw)) {
         String text = scalar(item);
         if (text == null || text.isBlank() || text.length() > 256) {
            problems.error(where, Text.of("diag.triggerFactory.badWord", "value", String.valueOf(item)), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "words"));
            return List.of();
         }

         words.add(text.trim());
      }

      return words;
   }

   private static String readChannel(Object raw, String where, Problems problems) {
      String channel = raw == null ? "" : String.valueOf(scalar(raw)).trim();
      if (channel.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.needsChannel"), Diagnostic.trigger(Diagnostic.Codes.FIELD_MISSING, "channel"));
         return null;
      }

      try {
         com.bachcter.velocityconduit.actions.PluginMessageAction.channel(channel);
         return channel;
      } catch (IllegalArgumentException e) {
         problems.error(where, Text.of("diag.actionParser.badChannel", "channel", channel), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "channel"));
         return null;
      }
   }

   private static String readCookie(Object raw, String where, Problems problems) {
      String key = raw == null ? "" : String.valueOf(scalar(raw)).trim();
      if (key.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.needsCookie"), Diagnostic.trigger(Diagnostic.Codes.FIELD_MISSING, "cookie"));
         return null;
      }

      try {
         if (key.indexOf(':') > 0) {
            return net.kyori.adventure.key.Key.key(key).asString();
         }
      } catch (net.kyori.adventure.key.InvalidKeyException e) {
         // reported below
      }

      problems.error(where, Text.of("diag.actionParser.badCookieKey", "key", key), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "cookie"));
      return null;
   }

   /** Whether something in there is called {@code name}, as a key or as a placeholder in a text. */
   private static boolean names(Object raw, String name) {
      if (raw instanceof List<?> list) {
         return list.stream().anyMatch(item -> names(item, name));
      }

      if (raw instanceof Section section) {
         return names(section.getStringRouteMappedValues(false), name);
      }

      if (raw instanceof Map<?, ?> map) {
         return map.entrySet().stream().anyMatch(entry -> name.equalsIgnoreCase(String.valueOf(entry.getKey()).trim()) || names(entry.getValue(), name));
      }

      return raw != null && String.valueOf(raw).contains("%" + name + "%");
   }

   /** M43e: actions that can do nothing in the events of this trigger. */
   private static void checkActionsFit(Set<TriggerType> on, TriggerEventRegistry events, ActionSequence actions, String where, Problems problems) {
      Diagnostic place = Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_VALUE, "actions");
      boolean list = events.hasCapabilityOf(on, TriggerEventRegistry.Capability.SERVER_LIST);
      List<ActionSequence.Step> steps = actions.everyStep();
      if (!list && steps.stream().anyMatch(step -> step.action() instanceof com.bachcter.velocityconduit.actions.MotdAction)) {
         problems.warn(where, Text.of("diag.triggerFactory.motdOnlyInList"), place);
      } else if (list && steps.stream().noneMatch(step -> step.action() instanceof com.bachcter.velocityconduit.actions.MotdAction)) {
         problems.warn(where, Text.of("diag.triggerFactory.listNeedsMotd"), place);
      } else if (list) {
         String others = steps.stream().filter(step -> !step.isDelay() && !(step.action() instanceof com.bachcter.velocityconduit.actions.FlowAction)
               && !(step.action() instanceof com.bachcter.velocityconduit.actions.MotdAction))
            .map(step -> com.bachcter.velocityconduit.actions.ActionNames.typeOf(step.action())).distinct().collect(java.util.stream.Collectors.joining(", "));
         if (!others.isEmpty()) {
            problems.warn(where, Text.of("diag.triggerFactory.onlyMotdInList", "types", others), place);
         }
      }

      if (events.hasCapabilityOf(on, TriggerEventRegistry.Capability.NOT_YET_IN)) {
         Set<String> unseen = com.bachcter.velocityconduit.actions.NotYetIn.types(actions);
         if (!unseen.isEmpty()) {
            problems.warn(where, Text.of("diag.triggerFactory.notYetIn", "types", String.join(", ", unseen)), place);
         }
      }
   }

   /** The times of day of 'at', sorted and without duplicates; null after reporting an error. */
   private static List<LocalTime> readTimes(Object raw, String where, Problems problems) {
      if (raw == null) {
         problems.error(where, Text.of("diag.triggerFactory.scheduleTriggerNeedsAtTime"), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_MISSING_AT, "at"));
         return null;
      }

      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      if (items.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.fieldAtEmptyGiveAt"), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_EMPTY_AT, "at"));
         return null;
      }

      java.util.TreeSet<LocalTime> times = new java.util.TreeSet<>();
      boolean valid = true;

      for (Object item : items) {
         if (item instanceof Number) {
            problems.error(
               where,
               Text.of("diag.triggerFactory.timeAtNumberTimeDay", "item", item),
               Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_INVALID_TIME, "at")
            );
            valid = false;
            continue;
         }

         String text = scalar(item);
         Matcher matcher = text == null ? null : TIME.matcher(text);
         if (matcher == null || !matcher.matches() || Integer.parseInt(matcher.group(1)) > 23 || Integer.parseInt(matcher.group(2)) > 59) {
            problems.error(where, Text.of("diag.triggerFactory.invalidTimeAtWriteHh", "item", item), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_INVALID_TIME, "at"));
            valid = false;
            continue;
         }

         if (!times.add(LocalTime.of(Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))))) {
            problems.warn(where, Text.of("diag.triggerFactory.timeListedTwiceAt", "text", text), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_DUPLICATE_TIME, "at"));
         }
      }

      return valid ? List.copyOf(times) : null;
   }

   /** The weekdays of 'days'; empty (every day) when absent; null after reporting an error. */
   private static Set<DayOfWeek> readDays(Object raw, String where, Problems problems) {
      if (raw == null) {
         return Set.of();
      }

      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      if (items.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.fieldDaysEmptyLeaveOut"), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_EMPTY_DAYS, "days"));
         return null;
      }

      Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
      boolean valid = true;

      for (Object item : items) {
         String text = scalar(item);
         Set<DayOfWeek> named = text == null ? null : dayNames(text.toLowerCase(Locale.ROOT));
         if (named == null) {
            problems.error(where, Text.of("diag.triggerFactory.invalidDayDaysValidMon", "item", item), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_INVALID_DAY, "days"));
            valid = false;
         } else {
            days.addAll(named);
         }
      }

      return valid ? days : null;
   }

   static Set<DayOfWeek> dayNames(String name) {
      return switch (name) {
         case "mon", "monday" -> EnumSet.of(DayOfWeek.MONDAY);
         case "tue", "tuesday" -> EnumSet.of(DayOfWeek.TUESDAY);
         case "wed", "wednesday" -> EnumSet.of(DayOfWeek.WEDNESDAY);
         case "thu", "thursday" -> EnumSet.of(DayOfWeek.THURSDAY);
         case "fri", "friday" -> EnumSet.of(DayOfWeek.FRIDAY);
         case "sat", "saturday" -> EnumSet.of(DayOfWeek.SATURDAY);
         case "sun", "sunday" -> EnumSet.of(DayOfWeek.SUNDAY);
         case "weekdays" -> EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
         case "weekend", "weekends" -> EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY);
         default -> null;
      };
   }

   /** The time zone of 'timezone'; the proxy machine's own zone when absent; null after reporting an error. */
   private static ZoneId readZone(Object raw, String where, Problems problems) {
      if (raw == null) {
         return ZoneId.systemDefault();
      }

      String text = scalar(raw);
      if (text == null) {
         problems.error(where, Text.of("diag.triggerFactory.timezoneTimeZoneIdSuch"), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_INVALID_TIMEZONE, "timezone"));
         return null;
      }

      try {
         return ZoneId.of(text);
      } catch (DateTimeException e) {
         problems.error(where, Text.of("diag.triggerFactory.unknownTimeZoneUseId", "text", text), Diagnostic.trigger(Diagnostic.Codes.SCHEDULE_UNKNOWN_TIMEZONE, "timezone"));
         return null;
      }
   }
   /**
    * The 'every' field of an interval trigger, in milliseconds: required for it, 1s to 7d. 0 for any other trigger
    * (where the field only earns a warning) and after reporting an error.
    */
   private static long readEvery(Section section, Set<TriggerType> on, TriggerEventRegistry events, String where, Problems problems) {
      Object raw = section.get("every");
      boolean interval = on != null && events.hasCapabilityOf(on, TriggerEventRegistry.Capability.INTERVAL);
      if (!interval) {
         if (raw != null && on != null) {
            problems.warn(where, Text.of("diag.triggerFactory.everyOnlyAppliesIntervalTriggers"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_EVERY_IGNORED, "every"));
         }

         return 0L;
      }

      if (raw == null) {
         problems.error(where, Text.of("diag.triggerFactory.intervalTriggerNeedsEveryHow"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_MISSING_EVERY, "every"));
         return 0L;
      }

      String text = scalar(raw);
      Duration duration = text == null ? null : DurationParser.parse(text);
      if (duration == null) {
         problems.error(where, Text.of("diag.triggerFactory.invalidEveryWriteNumberUnit", "raw", raw, "examples", DurationParser.EXAMPLES), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_EVERY, "every"));
         return 0L;
      }

      if (duration.toMillis() < MIN_EVERY_MILLIS || duration.toMillis() > MAX_EVERY_MILLIS) {
         problems.error(where, Text.of("diag.triggerFactory.everyBetweenGot", "min", DurationParser.write(MIN_EVERY_MILLIS), "max", DurationParser.write(MAX_EVERY_MILLIS), "raw", raw), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_EVERY_RANGE, "every"));
         return 0L;
      }

      return duration.toMillis();
   }

   /**
    * The 'start' field of an interval trigger: 'after' (the default, the first run comes one 'every' after the player
    * joins) or 'join' (it also runs at once when they join). Returns true for join.
    */
   private static boolean readStart(
      Section section, Set<TriggerType> on, TriggerEventRegistry events, boolean proxyWide, String where, Problems problems
   ) {
      Object raw = section.get("start");
      if (raw == null) {
         return false;
      }

      if (proxyWide) {
         problems.warn(where, Text.of("diag.triggerFactory.startOnlyAppliesIntervalTriggers"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_START_IGNORED, "start"));
         return false;
      }

      if (on == null || !events.hasCapabilityOf(on, TriggerEventRegistry.Capability.INTERVAL)) {
         if (on != null) {
            problems.warn(where, Text.of("diag.triggerFactory.startOnlyAppliesIntervalTriggers2"), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_START_IGNORED, "start"));
         }

         return false;
      }

      String text = scalar(raw);
      if (text != null && text.equalsIgnoreCase("after")) {
         return false;
      }

      if (text != null && text.equalsIgnoreCase("join")) {
         return true;
      }

      problems.error(where, Text.of("diag.triggerFactory.invalidStartValidValuesAfter", "raw", raw), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_START, "start"));
      return false;
   }

   /** The cooldown in milliseconds, 0 when absent. */
   private static long readCooldown(Section section, String where, Problems problems) {
      Object raw = section.get("cooldown");
      if (raw == null) {
         return 0L;
      }

      String text = scalar(raw);
      Duration duration = text == null ? null : DurationParser.parse(text);
      if (duration == null) {
         problems.error(where, Text.of("diag.triggerFactory.invalidCooldownWriteNumberUnit", "raw", raw, "examples", DurationParser.EXAMPLES), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_COOLDOWN, "cooldown"));
         return 0L;
      }

      if (duration.isZero() || duration.toMillis() > DurationParser.MAX_COOLDOWN_MILLIS) {
         problems.error(where, Text.of("diag.triggerFactory.cooldownAboveAtMostD", "raw", raw), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_COOLDOWN, "cooldown"));
         return 0L;
      }

      return duration.toMillis();
   }

   private static Integer wholeNumber(Object raw) {
      if (raw instanceof Number number) {
         double value = number.doubleValue();
         return value == Math.rint(value) && Math.abs(value) <= Integer.MAX_VALUE ? (int)value : null;
      }

      String text = scalar(raw);
      if (text == null) {
         return null;
      }

      try {
         return Integer.parseInt(text);
      } catch (NumberFormatException e) {
         return null;
      }
   }

   /** Whether a condition with this name appears anywhere in the (possibly nested) conditions. */
   private static boolean mentions(Object raw, String name) {
      if (raw instanceof List<?> list) {
         for (Object item : list) {
            if (mentions(item, name)) {
               return true;
            }
         }
      } else if (raw instanceof Map<?, ?> map) {
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (name.equals(String.valueOf(entry.getKey()).trim().toLowerCase(Locale.ROOT)) || mentions(entry.getValue(), name)) {
               return true;
            }
         }
      }

      return false;
   }

   /** The 'on' field: one trigger name or a list of them. Returns null after reporting an error. */
   private static Set<TriggerType> readOn(Section section, TriggerEventRegistry events, String where, Problems problems) {
      Object raw = section.get("on");
      if (raw == null) {
         problems.error(where, Text.of("diag.triggerFactory.missingRequiredFieldValidTriggers", "hint", com.bachcter.velocityconduit.i18n.Hint.list(events.ids(), "diag.hint.label.triggers")), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_MISSING_ON, "on"));
         return null;
      }

      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      if (items.isEmpty()) {
         problems.error(where, Text.of("diag.triggerFactory.fieldEmptyValidTriggers", "hint", com.bachcter.velocityconduit.i18n.Hint.list(events.ids(), "diag.hint.label.triggers")), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_EMPTY_ON, "on"));
         return null;
      }

      Set<TriggerType> result = EnumSet.noneOf(TriggerType.class);
      boolean valid = true;

      for (Object item : items) {
         String text = scalar(item);
         TriggerType type = text == null ? null : events.parse(text);
         if (type == null) {
            List<String> replacements = TriggerEventRegistry.replacedBy(text);
            if (replacements.isEmpty()) {
               problems.error(where, Text.of("diag.triggerFactory.invalidTriggerValidTriggers", "item", item, "hint", com.bachcter.velocityconduit.i18n.Hint.of(String.valueOf(item), events.ids(), "diag.hint.label.triggers")), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_ON, "on"));
            } else {
               // an event that was split by source: name the ones that replace it instead of only "invalid"
               problems.error(where, Text.of("diag.triggerFactory.eventRenamed", "item", item, "replacements", String.join(", ", replacements)), Diagnostic.trigger(Diagnostic.Codes.TRIGGER_INVALID_ON, "on"));
            }
            valid = false;
         } else {
            result.add(type);
         }
      }

      return valid ? result : null;
   }

   /** A server name or a list of server names, lower-cased. Empty when absent or after reporting an error. */
   private static Set<String> names(Section section, String key, String where, Problems problems) {
      Object raw = section.get(key);
      if (raw == null) {
         return Set.of();
      }

      List<?> items = raw instanceof List<?> list ? list : List.of(raw);
      Set<String> result = new LinkedHashSet<>();

      for (Object item : items) {
         String text = scalar(item);
         if (text == null) {
            problems.error(where, Text.of("diag.triggerFactory.fieldServerNameListServer", "key", key), Diagnostic.trigger(Diagnostic.Codes.FIELD_INVALID_NAME, key));
            return Set.of();
         }

         result.add(text.toLowerCase(Locale.ROOT));
      }

      return Collections.unmodifiableSet(result);
   }

   private static String scalar(Object raw) {
      if (raw == null || raw instanceof Section || raw instanceof Map || raw instanceof List) {
         return null;
      }

      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? null : text;
   }
}
