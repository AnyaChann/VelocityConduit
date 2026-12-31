package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerFieldRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Schema metadata and context rules for the M8d trigger editor. It is derived from the parsers' own vocabulary
 * ({@link TriggerType}, the condition registry, {@link TriggerFactory} limits) so the
 * editor and the runtime cannot drift, and it is <em>hints only</em>: the parser is still the only authority.
 *
 * <p>M13F F5: event ids, execution contexts, capabilities and field applicability come from the
 * {@link TriggerEventRegistry} and {@link TriggerFieldRegistry} of the {@link RegistrySet} this schema is built over,
 * the very data the parser reads, so a capability cannot reveal a setting the parser ignores.
 *
 * <p>Two jobs:
 * <ul>
 *   <li>tell the chat layer which fields apply to a given event/scope combination, so a form never offers a
 *       player-only field on a proxy-wide trigger or an {@code every} on a non-interval trigger;</li>
 *   <li>{@link #issues} names the combinations the editor refuses to write at all (with a plain-language reason),
 *       mirroring the parser's hard errors so the admin gets the message before a draft is even built.</li>
 * </ul>
 */
public final class TriggerSchema {
   public static final int MAX_TIMES_LIMIT = TriggerFactory.MAX_TIMES_LIMIT;
   public static final long MIN_EVERY_MILLIS = TriggerFactory.MIN_EVERY_MILLIS;
   public static final long MAX_EVERY_MILLIS = TriggerFactory.MAX_EVERY_MILLIS;
   public static final List<String> SCHEDULE_DAYS = List.of("mon", "tue", "wed", "thu", "fri", "sat", "sun", "weekdays", "weekend");

   /** The fields of a trigger; {@link #rule} says whether each applies to a given event/scope. */
   public enum Field {
      ON,
      SCOPE,
      EVERY,
      START,
      AT,
      DAYS,
      DATES,
      TIMEZONE,
      FROM,
      TO,
      COMMANDS,
      CANCEL,
      ARGUMENTS,
      WORDS,
      CHANNEL,
      COOKIE,
      AFTER,
      PACK_STATUS,
      EXTERNAL,
      ONCE,
      MAX_TIMES,
      COOLDOWN,
      WHILE_RUNNING(OneAtATime.FIELD),
      CONDITIONS,
      PROXY_CONDITIONS,
      THEN,
      ON_FAILURE,
      ON_ERROR,
      ACTIONS;

      /** As it stands in the file. */
      public final String key;

      Field() {
         this.key = this.name().toLowerCase(Locale.ROOT);
      }

      Field(String key) {
         this.key = key;
      }

      /** The field with this key, {@code -} and {@code _} alike, or null. */
      public static Field of(String key) {
         String plain = key == null ? "" : key.trim().toLowerCase(Locale.ROOT).replace('-', '_');
         for (Field field : values()) {
            if (field.key.replace('-', '_').equals(plain)) {
               return field;
            }
         }

         return null;
      }
   }

   /**
    * Whether a field applies.
    *
    * @param shown whether the editor should offer the field
    * @param note  a short reason, so the chat layer can explain why a field is shown or hidden
    */
   public record Rule(Field field, boolean shown, String note, String when) {
   }

   /** A small, serialisable choice used by schema-driven controls. */
   public record Option(String value, String label) {
   }

   /**
    * Presentation metadata for one trigger setting. The browser renders controls and groups from this descriptor;
    * event applicability is expressed as data in {@code when}, not duplicated in JavaScript conditionals.
    */
   public record FieldView(
      String key, String label, String kind, String placeholder, String help,
      String group, boolean advanced, boolean required, String when, List<Option> options
   ) {
      FieldView asRequired() {
         return new FieldView(this.key, this.label, this.kind, this.placeholder, this.help, this.group, this.advanced, true, this.when, this.options);
      }
   }

   /** An editor-level compatibility problem; {@code level} is {@code error} (refused) or {@code warn} (hint only). */
   public record Issue(String level, Field field, com.bachcter.velocityconduit.i18n.Text text) {
      /** The issue in English. */
      public String message() {
         return this.text.english();
      }

      public boolean isError() {
         return this.level.equals("error");
      }
   }

   private final TriggerEventRegistry eventRegistry;
   private final TriggerFieldRegistry fieldRegistry;
   private final ConditionRegistry conditionRegistry;

   public TriggerSchema(RegistrySet registries) {
      this.eventRegistry = registries.events();
      this.fieldRegistry = registries.triggerFields();
      this.conditionRegistry = registries.conditions();
   }

   /** The condition vocabulary (leaves, groups, value shapes, depth limits) for the browser. */
   public Map<String, Object> conditionSchema() {
      return this.conditionRegistry.describe();
   }

   /** Every event id a trigger can listen to, in registration (display) order. */
   public List<String> eventIds() {
      return this.eventRegistry.ids();
   }

   /** The normalised event ids of a trigger (order preserved, duplicates removed). */
   public static Set<String> events(TriggerType... types) {
      Set<String> ids = new LinkedHashSet<>();
      for (TriggerType type : types) {
         if (type != null) {
            ids.add(type.id);
         }
      }

      return ids;
   }

   /** Parses an event id to a {@link TriggerType}; null if unknown. */
   public TriggerType event(String id) {
      return this.eventRegistry.parse(id);
   }

   public static boolean has(Set<String> events, String id) {
      return events.contains(id);
   }

   public boolean isInterval(Set<String> events) {
      return this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.INTERVAL);
   }

   public boolean isSchedule(Set<String> events) {
      return this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.SCHEDULE);
   }

   public boolean isServerSwitch(Set<String> events) {
      return this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.SERVER_SWITCH);
   }

   /** Whether any selected event exposes a selectable execution scope. */
   public boolean supportsScope(Set<String> events) {
      return this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.SCOPE);
   }

   /** Whether any selected event runs without a player, using the execution policy the registry declares. */
   public boolean isProxyWide(Set<String> events, String scope) {
      return this.eventRegistry.isProxyWide(events, scope);
   }

   /** Execution-context metadata for the browser; adding an event does not require a frontend condition update. */
   public Map<String, String> eventContexts() {
      return this.eventRegistry.contexts();
   }

   /** How each event is named and grouped for a person; the browser lists events from this, not from its own ids. */
   public Map<String, Map<String, String>> eventPresentation() {
      return this.eventRegistry.presentations();
   }

   /** Capability metadata lets the browser filter fields without knowing individual event ids. */
   public Map<String, List<String>> eventCapabilities() {
      return this.eventRegistry.capabilities();
   }

   /** Whether the events contain anything an event (not another trigger) can start. */
   public boolean startsFromEvent(Set<String> events) {
      return this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.EVENT_SOURCE);
   }

   /** The rule for one field under the given events and scope, from the field registry. */
   public Rule rule(Field field, Set<String> events, String scope) {
      TriggerFieldRegistry.Field definition = this.fieldRegistry.find(field.key);
      if (definition == null) {
         throw new IllegalStateException("Trigger field is not registered: " + field);
      }

      return new Rule(field, this.matches(definition.when(), events, scope), definition.note(), definition.when());
   }

   /** Evaluates a compact conjunction of event/context predicates shared with the browser. */
   private boolean matches(String when, Set<String> events, String scope) {
      if (when == null || when.isBlank()) return true;
      boolean proxyWide = this.isProxyWide(events, scope);
      for (String condition : when.split("&")) {
         if (condition.startsWith("event:")) {
            if (!events.contains(condition.substring("event:".length()))) return false;
         } else if (condition.startsWith("capability:")) {
            String capability = condition.substring("capability:".length()).toUpperCase(Locale.ROOT);
            TriggerEventRegistry.Capability required;
            try {
               required = TriggerEventRegistry.Capability.valueOf(capability);
            } catch (IllegalArgumentException ignored) {
               return false;
            }
            if (!this.eventRegistry.hasCapability(events, required)) return false;
         } else if ("context:player".equals(condition)) {
            if (proxyWide) return false;
         } else if ("context:proxy".equals(condition)) {
            if (!proxyWide) return false;
         } else {
            return false;
         }
      }
      return true;
   }

   /**
    * All UI descriptors, including fields not applicable to the current selection. The browser evaluates only the
    * generic event/context predicates, while the backend continues to enforce them in {@link TriggerEditor}.
    */
   public List<FieldView> fieldViews(Set<String> events, String scope) {
      List<FieldView> views = new ArrayList<>();
      for (Field field : Field.values()) {
         // 'on' and 'scope' have their own controls; the action lists (actions, on_failure, on_error) are Action List Slots
         // edited with the shared block editor, not generic field controls.
         if (field == Field.ON || field == Field.SCOPE || field == Field.ACTIONS || field == Field.ON_FAILURE || field == Field.ON_ERROR) continue;
         Rule rule = this.rule(field, events, scope);
         FieldView view = presentation(field, rule.when());
         // M37: a trigger whose event is its conditions cannot do without them, M43e: the proxy's no more than a player's
         boolean needed = (field == Field.CONDITIONS || field == Field.PROXY_CONDITIONS) && this.eventRegistry.hasCapability(events, TriggerEventRegistry.Capability.NEEDS_CONDITIONS);
         views.add(needed ? view.asRequired() : view);
      }
      // Read in the order the questions come up: where, when, how often, only if, and finally what follows the actions.
      views.sort(java.util.Comparator.comparingInt(view -> GROUP_ORDER.indexOf(view.group())));
      return List.copyOf(views);
   }

   private static FieldView presentation(Field field, String when) {
      String key = field.key;
      return switch (field) {
         case FROM -> view(key, "From servers", "list", "lobby, limbo", "The servers the player leaves. Empty: any server.",
            "Event details", false, false, when);
         case TO -> view(key, "To servers", "list", "survival, minigames", "The servers the player enters. Empty: any server.",
            "Event details", false, false, when);
         case COMMANDS -> view(key, "Commands", "list", "spawn, warp *",
            "The commands this trigger reacts to, without '/'. A name matches the command with any arguments; * matches anything. Empty: every command.",
            "Event details", false, false, when);
         case CANCEL -> view(key, "Stop it from happening", "boolean", null,
            "When the trigger runs, the command or the server move does not happen. Commands with signed arguments (such as /msg) cannot be stopped and still run.",
            "Event details", false, false, when);
         case ARGUMENTS -> view(key, "Pass the arguments", "boolean", null,
            "The command's arguments reach the actions as %command_args% (plain text). Off: only the command's name is passed.",
            "Event details", false, false, when);
         case WORDS -> view(key, "Words", "list", "ip, how do i join",
            "Words or phrases, one of which has to be in the message. Capitals do not matter; help* also finds helper. Empty: every message.",
            "Event details", false, false, when);
         case CHANNEL -> view(key, "Channel", "text", "myplugin:events",
            "The channel the plugin on the server sends on, such as myplugin:events.",
            "Event details", false, true, when);
         case COOKIE -> view(key, "Cookie", "text", "mynetwork:origin",
            "The name of the cookie to read, such as mynetwork:origin.",
            "Event details", false, true, when);
         case AFTER -> view(key, "Away after", "text", "5m",
            "How long the player does nothing at all before it counts as away, such as 90s or 10m. Empty: 5 minutes.",
            "Event details", false, false, when);
         case EXTERNAL -> view(key, "Other plugins may start it", "boolean", null,
            "Another plugin on the proxy may start this trigger for a player through VelocityConduit's API. Its conditions and limits still apply. Off: only other triggers start it.",
            "Event details", false, false, when);
         case PACK_STATUS -> view(key, "Answers", "list", "declined, failed",
            "The answers this trigger reacts to: loaded, declined, failed, discarded. Empty: every answer.",
            "Event details", false, false, when);
         case CONDITIONS -> view(key, "Player conditions", "condition-tree", null,
            "What must be true of the player for the actions to run.",
            "Only when", true, false, when);
         case PROXY_CONDITIONS -> view(key, "Proxy conditions", "condition-tree", null,
            "What must be true of the network for the actions to run, such as how many players are online.",
            "Only when", true, false, when);
         // M17g: the limits are optional and fold away like "Only when"; a group that holds a value opens by itself
         case ONCE -> view(key, "Run once per player", "boolean", null,
            "It runs a single time for each player and never again.",
            "Per-player limits", true, false, when);
         case MAX_TIMES -> view(key, "Maximum runs per player", "number", "3",
            "How many times it may run for each player. Empty: no limit.",
            "Per-player limits", true, false, when);
         case COOLDOWN -> view(key, "Cooldown", "text", "30m",
            "How long before it can run again for the same player, such as 30s, 10m or 2h. Empty: no wait.",
            "Per-player limits", true, false, when);
         case WHILE_RUNNING -> view(key, "When it starts again", "select", null,
            "What happens when it starts again before it is over. Each player counts on their own.",
            "If it is still running", true, false, when, whileRunning());
         case EVERY -> view(key, "Run interval", "text", "10m",
            "How often it runs, from 1 second to 7 days, such as 30s, 10m or 1d.",
            "Timing", false, true, when);
         case START -> view(key, "First run", "select", null,
            "When the first run for a player comes.",
            "Timing", false, false, when,
            List.of(new Option("", "Default: after one interval"), new Option("after", "After one interval"), new Option("join", "When the player joins")));
         case AT -> view(key, "Times of day", "list", "09:00, 18:30",
            "One or more times of day, such as 09:00, 18:30.",
            "Timing", false, true, when);
         case DAYS -> view(key, "Days of the week", "list", "mon, tue, wed",
            "The days it runs on: mon to sun, weekdays or weekend. Empty: every day.",
            "Timing", false, false, when);
         case DATES -> view(key, "Dates", "list", "12-25, 1, last",
            "The dates it runs on: 12-25 every year, 2027-01-31 that one day, 1 or last every month, 12-24 - 12-26 from one to the other. Empty: every date.",
            "Timing", false, false, when);
         case TIMEZONE -> view(key, "Time zone", "text", "Asia/Ho_Chi_Minh",
            "An IANA name such as Asia/Ho_Chi_Minh. Empty: the time zone of the proxy's machine.",
            "Timing", false, false, when);
         case THEN -> view(key, "Triggers to start", "list", "after_login, give_reward",
            "The triggers to start once every action of this one has finished.",
            "After it runs", false, false, when);
         default -> null;
      };
   }

   private static List<Option> whileRunning() {
      List<Option> options = new ArrayList<>(List.of(new Option("", "Default: both run")));
      FieldOffer.WHILE_RUNNING.options().forEach((value, label) -> options.add(new Option(value, label)));
      return options;
   }

   /** One sentence saying what a setting is for, for hover text in the Chat editor. */
   public static String help(Field field) {
      return switch (field) {
         case ON -> "The events that start this trigger.";
         case SCOPE -> "player: runs for a player. proxy: runs once for the whole proxy.";
         case ACTIONS -> "What the trigger does, in order.";
         case ON_FAILURE -> "Runs when an action fails.";
         case ON_ERROR -> "Runs when an action raises an error.";
         default -> {
            FieldView view = presentation(field, null);
            yield view == null ? "" : view.help();
         }
      };
   }

   /** Groups that only exist for some events; the browser shows them right under the event picker. */
   public static final List<String> EVENT_GROUPS = List.of("Event details", "Timing");

   /** The group shown beside the action lists instead of with the settings, because it describes what follows them. */
   public static final String GROUP_AFTER_ACTIONS = "After it runs";
   private static final List<String> GROUP_ORDER = List.of(
      "Event details", "Timing", "Per-player limits", "If it is still running", "Only when", GROUP_AFTER_ACTIONS);

   /** One sentence for the browser saying what a settings group is for; {@code ""} for an unknown group. */
   public static String groupHelp(String group) {
      return switch (group) {
         case "Event details" -> "What the chosen event is about: the servers, commands, words or answers it is limited to.";
         case "Per-player limits" -> "Keep it from running too often for the same player.";
         case "If it is still running" -> "What happens when it starts again before it is over.";
         case "Timing" -> "How often it runs, or at which times.";
         case "Only when" -> "Conditions that must be true for the actions to run. If they are not, nothing happens.";
         case "After it runs" -> "Other triggers to start once this trigger's actions have finished.";
         default -> "";
      };
   }

   private static FieldView view(
      String key, String label, String kind, String placeholder, String help,
      String group, boolean advanced, boolean required, String when
   ) {
      return new FieldView(key, label, kind, placeholder, help, group, advanced, required, when, List.of());
   }

   private static FieldView view(
      String key, String label, String kind, String placeholder, String help,
      String group, boolean advanced, boolean required, String when, List<Option> options
   ) {
      return new FieldView(key, label, kind, placeholder, help, group, advanced, required, when, List.copyOf(options));
   }
   /**
    * Editor-level compatibility issues for a trigger built from these events/scope and optional nodes. Any
    * {@code "error"} issue means the editor refuses the change with that message; {@code "warn"} issues are hints the
    * parser would also raise. The parser's verdict is still the final authority.
    */
   public List<Issue> issues(Set<String> events, String scope, boolean hasConditions, boolean hasProxyConditions, boolean hasThen) {
      List<Issue> issues = new ArrayList<>();
      if (events.isEmpty()) {
         issues.add(new Issue("error", Field.ON, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerSchema.noEvent")));
         return issues;
      }

      // One explicit execution context first (design 8.6): a contradictory selection is reported, never resolved by guessing.
      TriggerEventRegistry.Resolution resolution = this.eventRegistry.resolve(events, scope);
      for (TriggerEventRegistry.Conflict conflict : resolution.conflicts()) {
         issues.add(new Issue("error", Field.valueOf(conflict.field().toUpperCase(Locale.ROOT)), conflict.text()));
      }

      boolean proxyWide = resolution.proxyWide();
      if (proxyWide && hasConditions) {
         issues.add(new Issue("error", Field.CONDITIONS, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerSchema.conditionsNeedPlayer")));
      }

      if (!proxyWide && hasProxyConditions) {
         issues.add(new Issue("error", Field.PROXY_CONDITIONS, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerSchema.proxyConditionsOnly")));
      }

      if (proxyWide && hasThen) {
         issues.add(new Issue("error", Field.THEN, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerSchema.thenNeedsPlayer")));
      }

      List<String> sharedMoment = this.eventRegistry.withCapability(events, TriggerEventRegistry.Capability.SHARED_JOIN_MOMENT);
      if (sharedMoment.size() > 1) {
         issues.add(new Issue("warn", Field.ON, com.bachcter.velocityconduit.i18n.Text.of("diag.triggerSchema.sharedMoment", "first", sharedMoment.get(0), "second", sharedMoment.get(1))));
      }

      return issues;
   }

   /** The event ids, lower-cased and parsed, that are unknown to {@link TriggerType}. */
   public List<String> unknownEvents(Set<String> events) {
      List<String> unknown = new ArrayList<>();
      for (String event : events) {
         if (this.eventRegistry.parse(event) == null) {
            unknown.add(event);
         }
      }

      return unknown;
   }

   /** Normalises a value for comparison; kept here so both the schema and the editor agree. */
   static String normalise(String value) {
      return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
   }
}
