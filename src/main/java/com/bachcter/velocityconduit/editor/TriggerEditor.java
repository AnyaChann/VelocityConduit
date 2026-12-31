package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.util.DurationParser;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The M8d guided trigger editor: event- and scope-aware forms, a recursive condition-tree builder, {@code then}/chain
 * and {@code on_failure}/{@code on_error} handlers, all applied to a managed trigger's draft.
 *
 * <p>It follows the same contract as {@link EditorBrowser}: every method applies one mutation to the admin's draft,
 * re-validates the whole configuration through the real parsers, and returns a validated {@link EditorBrowser.Operation}.
 * Nothing is written until the chat layer's confirm step. {@link TriggerSchema} supplies the context rules as hints and
 * lets the editor refuse combinations the parser would reject, so the admin gets a clear message before a draft is
 * built; the parser's verdict in the returned validation is still final.
 */
public final class TriggerEditor {
   private final EditorBrowser browser;
   private final EditorActor actor;
   private final DefinitionEntry entry;
   private final DraftSession session;
   private final String name;
   private final String routeBase;
   private final TriggerSchema schema;

   TriggerEditor(EditorBrowser browser, EditorActor actor, DefinitionEntry entry, DraftSession session) {
      this.browser = browser;
      this.actor = actor;
      this.entry = entry;
      this.session = session;
      this.schema = new TriggerSchema(browser.registries());
      this.name = entry.name();
      // Resolve the wrapper once: a shipped default trigger lives under triggers:, an editor-managed one at the root.
      this.routeBase = DraftRoutes.definition(session.document(), DraftTarget.Kind.TRIGGER, this.name);
   }

   public String name() {
      return this.name;
   }

   public DraftSession session() {
      return this.session;
   }

   public DefinitionEntry entry() {
      return this.entry;
   }

   /** The event ids currently set on the trigger (normalised, in order, duplicates removed). */
   public Set<String> events() {
      return new LinkedHashSet<>(normaliseList(this.raw("on")));
   }

   /** The current {@code scope} value (lower-cased), or null when it is not set. */
   public String scope() {
      Object raw = this.raw("scope");
      return raw == null ? null : String.valueOf(raw).trim().toLowerCase(Locale.ROOT);
   }

   /** Whether the trigger currently runs for the proxy (schedule, or interval with proxy scope). */
   public boolean proxyWide() {
      return this.schema.isProxyWide(this.events(), this.scope());
   }

   /** The current player conditions as a tree, or null when the field is not set/unreadable. */
   public List<ConditionTree> conditions() {
      return ConditionTree.fromList(this.raw("conditions"), this.conditionRegistry(), ConditionRegistry.Scope.PLAYER);
   }

   /** The current proxy conditions as a tree, or null when the field is not set/unreadable. */
   public List<ConditionTree> proxyConditions() {
      return ConditionTree.fromList(this.raw("proxy_conditions"), this.conditionRegistry(), ConditionRegistry.Scope.PROXY);
   }

   private ConditionRegistry conditionRegistry() {
      return this.browser.registries().conditions();
   }

   /**
    * Whether the stored value of {@code conditions} (or {@code proxy_conditions}) is set but is a shape the builder
    * cannot represent: an unknown condition, a condition of the other scope, or a malformed node. Such a value is shown
    * as unsupported and is never edited by node, so nothing the person wrote is lost.
    */
   public boolean conditionsUnsupported(boolean proxy) {
      Object raw = this.raw(proxy ? "proxy_conditions" : "conditions");
      return raw != null && (proxy ? this.proxyConditions() : this.conditions()) == null;
   }

   private void requireRepresentable(boolean proxy) {
      if (this.conditionsUnsupported(proxy)) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.storedContainConditionShapeBuilder", "field", (proxy ? "proxy_conditions" : "conditions")));
      }
   }

   /** The current {@code then} target names. */
   public List<String> then() {
      return normaliseList(this.raw("then"));
   }

   // ---- event / scope ----

   /** Sets {@code on} to one event (the common case). */
   public EditorBrowser.Operation setEvent(String event) {
      return this.setEvents(List.of(event));
   }

   /** Sets the whole {@code on} list, dropping {@code scope} when the new event set no longer supports it. */
   public EditorBrowser.Operation setEvents(List<String> eventIds) {
      List<String> normalised = this.normaliseEvents(eventIds);
      Set<String> nextEvents = new LinkedHashSet<>(normalised);
      String nextScope = this.schema.supportsScope(nextEvents) ? this.scope() : null;
      return this.applySettings(normalised, nextEvents, nextScope);
   }

   /**
    * Atomically applies the event and scope controls from the web settings form. Events declare their execution
    * context and capabilities, so a selectable scope is retained only when the new event set supports it.
    */
   public EditorBrowser.Operation setSettings(List<String> eventIds, String requestedScope) {
      List<String> normalised = this.normaliseEvents(eventIds);
      Set<String> nextEvents = new LinkedHashSet<>(normalised);
      String nextScope = null;
      if (this.schema.supportsScope(nextEvents) && requestedScope != null && !requestedScope.isBlank()) {
         String value = requestedScope.trim().toLowerCase(Locale.ROOT);
         if (!value.equals("player") && !value.equals("proxy")) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.scopePlayerProxyGot", "requestedScope", requestedScope));
         }
         nextScope = value;
      }
      return this.applySettings(normalised, nextEvents, nextScope);
   }

   private List<String> normaliseEvents(List<String> eventIds) {
      List<String> normalised = new ArrayList<>();
      for (String id : eventIds == null ? List.<String>of() : eventIds) {
         String text = id == null ? null : id.trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
         if (text == null || this.schema.event(text) == null) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.knownEventValidEvents", "id", id, "eventIds", String.join(", ", this.schema.eventIds())));
         }
         if (!normalised.contains(text)) normalised.add(text);
      }
      if (normalised.isEmpty()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.triggerNeedsAtLeastOne", "eventIds", String.join(", ", this.schema.eventIds())));
      }
      return normalised;
   }

   private EditorBrowser.Operation applySettings(List<String> normalisedEvents, Set<String> nextEvents, String nextScope) {
      this.guard(this.state().withEvents(nextEvents).withScope(nextScope));

      List<EditOp> ops = new ArrayList<>();
      if (!new ArrayList<>(this.events()).equals(normalisedEvents)) {
         ops.add(EditOp.set(this.route("on"), new ArrayList<>(normalisedEvents)));
      }
      if (!Objects.equals(this.scope(), nextScope)) {
         ops.add(nextScope == null ? EditOp.remove(this.route("scope")) : EditOp.set(this.route("scope"), nextScope));
      }
      return this.apply(ops);
   }

   /** Sets {@code scope} to {@code player} or {@code proxy}; {@code null} removes the field. */
   public EditorBrowser.Operation setScope(String scope) {
      if (scope == null) {
         return this.apply(EditOp.remove(this.route("scope")));
      }

      String value = scope.trim().toLowerCase(Locale.ROOT);
      if (!value.equals("player") && !value.equals("proxy")) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.scopePlayerProxyGot2", "scope", scope));
      }

      this.requireField(TriggerSchema.Field.SCOPE);
      this.guard(this.state().withScope(value));
      return this.apply(EditOp.set(this.route("scope"), value));
   }

   /**
    * Applies one typed setting from the web editor. Keeping this dispatch beside the guided editor means the browser
    * never edits arbitrary YAML paths and every value still passes the same context checks and parser validation.
    */
   public EditorBrowser.Operation setField(String field, Object value) {
      String key = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
      return switch (key) {
         case "scope" -> this.setScope(requireString(value, key));
         case "from" -> this.setFrom(stringValues(value, key));
         case "to" -> this.setTo(stringValues(value, key));
         case "commands" -> this.setCommands(stringValues(value, key));
         case "cancel" -> {
            if (!(value instanceof Boolean enabled)) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.cancelBoolean"));
            }
            yield this.setCancel(enabled);
         }
         case "arguments" -> {
            if (!(value instanceof Boolean enabled)) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.argumentsBoolean"));
            }
            yield this.setArguments(enabled);
         }
         case "external" -> {
            if (!(value instanceof Boolean enabled)) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.externalBoolean"));
            }
            yield this.setExternal(enabled);
         }
         case "pack_status" -> this.setPackStatus(stringValues(value, key));
         case "words" -> this.setWords(stringValues(value, key));
         case "channel" -> this.setChannel(requireString(value, key));
         case "cookie" -> this.setCookie(requireString(value, key));
         case "after" -> this.setAfter(requireString(value, key));
         case "once" -> {
            if (!(value instanceof Boolean enabled)) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.onceBoolean"));
            }
            yield this.setOnce(enabled);
         }
         case "max_times" -> {
            if (!(value instanceof Number number) || number.doubleValue() != number.intValue()) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.maxTimesWholeNumber"));
            }
            yield this.setMaxTimes(number.intValue());
         }
         case "cooldown" -> this.setCooldown(requireString(value, key));
         case OneAtATime.FIELD -> this.setWhileRunning(requireString(value, key));
         case "every" -> this.setEvery(requireString(value, key));
         case "start" -> this.setStart(requireString(value, key));
         case "at" -> this.setScheduleTimes(stringValues(value, key));
         case "days" -> this.setScheduleDays(stringValues(value, key));
         case "dates" -> this.setDates(stringValues(value, key));
         case "timezone" -> this.setTimezone(requireString(value, key));
         case "conditions" -> this.setConditions(conditionValues(value, key));
         case "proxy_conditions" -> this.setProxyConditions(conditionValues(value, key));
         case "then" -> this.setThen(stringValues(value, key));
         case "on_failure", "on_error" -> this.setHandler(key, actionValues(value, key));
         case "on", "actions", "enabled" ->
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.editedThroughDedicatedControl", "key", key));
         default -> throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.unknownUnsupportedTriggerField", "key", key));
      };
   }

   private static String requireString(Object value, String field) {
      if (!(value instanceof String text) || text.isBlank()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.nonEmptyString", "field", field));
      }
      return text;
   }

   private static List<String> stringValues(Object value, String field) {
      if (!(value instanceof List<?> list)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.listStrings", "field", field));
      }
      List<String> out = new ArrayList<>();
      for (Object item : list) {
         if (!(item instanceof String text) || text.isBlank()) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.containOnlyNonEmptyStrings", "field", field));
         }
         out.add(text.trim());
      }
      return out;
   }

   private List<ConditionTree> conditionValues(Object value, String field) {
      boolean proxy = field.equals("proxy_conditions");
      ConditionRegistry registry = this.conditionRegistry();
      ConditionRegistry.Scope scope = proxy ? ConditionRegistry.Scope.PROXY : ConditionRegistry.Scope.PLAYER;
      List<ConditionTree> tree = ConditionTree.fromList(value, registry, scope);
      if (tree == null) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.jsonArraySingleKeyCondition", "field", field, "scope", String.join(", ", registry.names(scope))));
      }
      return tree;
   }

   private static List<Map<String, Object>> actionValues(Object value, String field) {
      if (!(value instanceof List<?> list)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.jsonArrayActionObjects", "field", field));
      }
      if (list.size() > com.bachcter.velocityconduit.actions.ActionParser.MAX_ACTIONS) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tooManyActions", "count", list.size(), "max", com.bachcter.velocityconduit.actions.ActionParser.MAX_ACTIONS));
      }
      List<Map<String, Object>> out = new ArrayList<>();
      for (Object item : list) {
         if (!(item instanceof Map<?, ?> map)) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.containOnlyActionObjects", "field", field));
         }
         Map<String, Object> action = new LinkedHashMap<>();
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
               throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.actionKeysStrings", "field", field));
            }
            action.put(key, entry.getValue());
         }
         out.add(action);
      }
      return out;
   }

   public EditorBrowser.Operation setFrom(List<String> servers) {
      this.requireServerSwitch("from");
      return this.applyList("from", servers, String::trim);
   }

   public EditorBrowser.Operation setTo(List<String> servers) {
      this.requireServerSwitch("to");
      return this.applyList("to", servers, String::trim);
   }

   /** M17F: the commands an {@code on: command} trigger reacts to, stored without '/'. */
   public EditorBrowser.Operation setCommands(List<String> commands) {
      this.requireField(TriggerSchema.Field.COMMANDS);
      return this.applyList("commands", commands, command -> command.trim().replaceFirst("^/+", "").toLowerCase(Locale.ROOT));
   }

   /** M17F: whether an {@code on: command} trigger stops the command it runs for. */
   public EditorBrowser.Operation setCancel(boolean cancel) {
      this.requireField(TriggerSchema.Field.CANCEL);
      return this.apply(EditOp.set(this.route("cancel"), cancel));
   }

   /** M17F.2: whether an {@code on: command} trigger passes the command's arguments as {@code %command_args%}. */
   public EditorBrowser.Operation setArguments(boolean arguments) {
      this.requireField(TriggerSchema.Field.ARGUMENTS);
      return this.apply(EditOp.set(this.route("arguments"), arguments));
   }

   /** M32b: whether another plugin may start this chain target through the API. */
   public EditorBrowser.Operation setExternal(boolean external) {
      this.requireField(TriggerSchema.Field.EXTERNAL);
      return this.apply(EditOp.set(this.route("external"), external));
   }

   /** M17F.2: the answers an {@code on: resource_pack} trigger reacts to. */
   public EditorBrowser.Operation setPackStatus(List<String> statuses) {
      this.requireField(TriggerSchema.Field.PACK_STATUS);
      return this.applyList("pack_status", statuses, status -> status.trim().toLowerCase(Locale.ROOT));
   }

   // ---- run limits ----

   public EditorBrowser.Operation setOnce(boolean once) {
      this.requireField(TriggerSchema.Field.ONCE);
      return this.apply(EditOp.set(this.route("once"), once));
   }

   public EditorBrowser.Operation setMaxTimes(int max) {
      if (max < 1 || max > TriggerSchema.MAX_TIMES_LIMIT) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.maxTimesFromGot", "maxTimesLimit", TriggerSchema.MAX_TIMES_LIMIT, "max", max));
      }

      this.requireField(TriggerSchema.Field.MAX_TIMES);
      return this.apply(EditOp.set(this.route("max_times"), max));
   }

   /** M43b: what happens when it starts again before it is over. */
   public EditorBrowser.Operation setWhileRunning(String mode) {
      OneAtATime.Mode chosen = mode == null ? null : OneAtATime.Mode.of(mode.trim());
      if (chosen == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.whileRunning", "raw", mode,
            "hint", com.bachcter.velocityconduit.i18n.Hint.of(mode, OneAtATime.Mode.ids(), "diag.hint.label.values")));
      }

      this.requireField(TriggerSchema.Field.WHILE_RUNNING);
      return this.apply(EditOp.set(this.route(OneAtATime.FIELD), chosen.id));
   }

   public EditorBrowser.Operation setCooldown(String duration) {
      this.requireDuration(duration, "cooldown");
      this.requireField(TriggerSchema.Field.COOLDOWN);
      return this.apply(EditOp.set(this.route("cooldown"), duration.trim()));
   }

   // ---- interval ----

   /** Sets {@code every}; the value is checked against the parser's own bounds first. */
   public EditorBrowser.Operation setEvery(String duration) {
      Duration parsed = this.requireDuration(duration, "every");
      if (parsed.toMillis() < TriggerSchema.MIN_EVERY_MILLIS || parsed.toMillis() > TriggerSchema.MAX_EVERY_MILLIS) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.everyBetweenGot",
            "min", DurationParser.write(TriggerSchema.MIN_EVERY_MILLIS), "max", DurationParser.write(TriggerSchema.MAX_EVERY_MILLIS), "duration", duration));
      }

      this.requireField(TriggerSchema.Field.EVERY);
      return this.apply(EditOp.set(this.route("every"), duration.trim()));
   }

   /** Sets {@code start} to {@code after} or {@code join}. */
   public EditorBrowser.Operation setStart(String start) {
      String value = start == null ? null : start.trim().toLowerCase(Locale.ROOT);
      if (value == null || (!value.equals("after") && !value.equals("join"))) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.startAfterJoinGot", "start", start));
      }

      this.requireField(TriggerSchema.Field.START);
      return this.apply(EditOp.set(this.route("start"), value));
   }

   // ---- schedule ----

   public EditorBrowser.Operation setScheduleTimes(List<String> times) {
      this.requireField(TriggerSchema.Field.AT);
      if (times == null || times.isEmpty()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.scheduleTriggerNeedsAtLeast"));
      }

      return this.applyList("at", times, String::trim);
   }

   public EditorBrowser.Operation setScheduleDays(List<String> days) {
      this.requireField(TriggerSchema.Field.DAYS);
      if (days == null || days.isEmpty()) {
         return this.apply(EditOp.remove(this.route("days")));
      }

      List<String> normalised = new ArrayList<>();
      for (String day : days) {
         String value = day == null ? null : day.trim().toLowerCase(Locale.ROOT);
         if (value == null || !TriggerSchema.SCHEDULE_DAYS.contains(value)) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.knownDayValid", "day", day, "scheduleDays", String.join(", ", TriggerSchema.SCHEDULE_DAYS)));
         }

         normalised.add(value);
      }

      return this.applyList("days", normalised, day -> day.trim().toLowerCase(Locale.ROOT));
   }

   /** M43e: the dates of a schedule, as {@link com.bachcter.velocityconduit.triggers.Dates} reads them. */
   public EditorBrowser.Operation setDates(List<String> dates) {
      this.requireField(TriggerSchema.Field.DATES);
      return this.applyList("dates", dates, String::trim);
   }

   /** M43e: the words a message has to have for a {@code chat} trigger. */
   public EditorBrowser.Operation setWords(List<String> words) {
      this.requireField(TriggerSchema.Field.WORDS);
      return this.applyList("words", words, String::trim);
   }

   public EditorBrowser.Operation setChannel(String channel) {
      this.requireField(TriggerSchema.Field.CHANNEL);
      return this.apply(EditOp.set(this.route("channel"), channel == null ? null : channel.trim()));
   }

   /** M43f: empty takes it out, so that the usual time counts. */
   public EditorBrowser.Operation setAfter(String duration) {
      this.requireField(TriggerSchema.Field.AFTER);
      boolean none = duration == null || duration.isBlank();
      if (!none) {
         this.requireDuration(duration, "after");
      }
      return this.apply(none ? EditOp.remove(this.route("after")) : EditOp.set(this.route("after"), duration.trim()));
   }

   public EditorBrowser.Operation setCookie(String cookie) {
      this.requireField(TriggerSchema.Field.COOKIE);
      return this.apply(EditOp.set(this.route("cookie"), cookie == null ? null : cookie.trim()));
   }

   public EditorBrowser.Operation setTimezone(String zone) {
      this.requireField(TriggerSchema.Field.TIMEZONE);
      return this.apply(EditOp.set(this.route("timezone"), zone == null ? null : zone.trim()));
   }

   // ---- conditions ----

   /** Replaces the player condition tree. Refused when the trigger runs for the proxy, and when it nests too deep. */
   public EditorBrowser.Operation setConditions(List<ConditionTree> tree) {
      this.requireField(TriggerSchema.Field.CONDITIONS);
      this.requireDepth(tree, this.conditionRegistry().maxDepth(ConditionRegistry.Scope.PLAYER));
      this.requireBreadth(tree);
      if (tree == null || tree.isEmpty()) {
         return this.apply(EditOp.remove(this.route("conditions")));
      }

      return this.apply(EditOp.set(this.route("conditions"), ConditionTree.toList(tree)));
   }

   /** Replaces the proxy condition tree. Refused on a player-scoped trigger, and when it nests too deep. */
   public EditorBrowser.Operation setProxyConditions(List<ConditionTree> tree) {
      this.requireField(TriggerSchema.Field.PROXY_CONDITIONS);
      this.requireDepth(tree, this.conditionRegistry().maxDepth(ConditionRegistry.Scope.PROXY));
      this.requireBreadth(tree);
      if (tree == null || tree.isEmpty()) {
         return this.apply(EditOp.remove(this.route("proxy_conditions")));
      }

      return this.apply(EditOp.set(this.route("proxy_conditions"), ConditionTree.toList(tree)));
   }

   /** Adds a condition node to the group at {@code parentPath} (empty for the top level) of the player conditions. */
   public EditorBrowser.Operation addCondition(List<ConditionTree> tree, List<Integer> parentPath, ConditionTree node) {
      this.requireKnown(node, ConditionRegistry.Scope.PLAYER);
      this.requireRepresentable(false);
      List<ConditionTree> current = tree == null ? List.of() : tree;
      List<ConditionTree> updated = ConditionTree.add(current, parentPath, node);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionGroupAt", "parentPath", ConditionTree.formatPath(parentPath)));
      }

      return this.setConditions(updated);
   }

   /** Removes the condition node at {@code path} from the player conditions. */
   public EditorBrowser.Operation removeCondition(List<ConditionTree> tree, List<Integer> path) {
      this.requireRepresentable(false);
      List<ConditionTree> updated = ConditionTree.remove(tree == null ? List.of() : tree, path);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionAt", "path", ConditionTree.formatPath(path)));
      }

      return this.setConditions(updated);
   }

   /** Wraps/adds a group at {@code parentPath} of the player conditions. */
   public EditorBrowser.Operation addConditionGroup(List<ConditionTree> tree, List<Integer> parentPath, String op) {
      return this.addCondition(tree, parentPath, ConditionTree.group(this.groupOp(op), List.of()));
   }

   private String groupOp(String op) {
      String group = op == null ? null : op.trim().toLowerCase(Locale.ROOT);
      if (group == null || !this.conditionRegistry().isGroup(group)) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.groupOneGot", "groups", String.join(", ", this.conditionRegistry().groups()), "op", op));
      }

      return group;
   }

   // The proxy tree has the same operations as the player tree, over the PROXY scope of the condition registry.

   /** Replaces the leaf or group at {@code path} of the player conditions in place (same position, new content). */
   public EditorBrowser.Operation setCondition(List<ConditionTree> tree, List<Integer> path, ConditionTree node) {
      this.requireKnown(node, ConditionRegistry.Scope.PLAYER);
      this.requireRepresentable(false);
      List<ConditionTree> updated = ConditionTree.replace(tree == null ? List.of() : tree, path, node);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionAt", "path", ConditionTree.formatPath(path)));
      }

      return this.setConditions(updated);
   }

   public EditorBrowser.Operation setProxyCondition(List<ConditionTree> tree, List<Integer> path, ConditionTree node) {
      this.requireKnown(node, ConditionRegistry.Scope.PROXY);
      this.requireRepresentable(true);
      List<ConditionTree> updated = ConditionTree.replace(tree == null ? List.of() : tree, path, node);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionAt", "path", ConditionTree.formatPath(path)));
      }

      return this.setProxyConditions(updated);
   }

   public EditorBrowser.Operation addProxyCondition(List<ConditionTree> tree, List<Integer> parentPath, ConditionTree node) {
      this.requireKnown(node, ConditionRegistry.Scope.PROXY);
      this.requireRepresentable(true);
      List<ConditionTree> updated = ConditionTree.add(tree == null ? List.of() : tree, parentPath, node);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionGroupAt", "parentPath", ConditionTree.formatPath(parentPath)));
      }

      return this.setProxyConditions(updated);
   }

   public EditorBrowser.Operation removeProxyCondition(List<ConditionTree> tree, List<Integer> path) {
      this.requireRepresentable(true);
      List<ConditionTree> updated = ConditionTree.remove(tree == null ? List.of() : tree, path);
      if (updated == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thereNoConditionAt", "path", ConditionTree.formatPath(path)));
      }

      return this.setProxyConditions(updated);
   }

   public EditorBrowser.Operation addProxyConditionGroup(List<ConditionTree> tree, List<Integer> parentPath, String op) {
      return this.addProxyCondition(tree, parentPath, ConditionTree.group(this.groupOp(op), List.of()));
   }

   /** A node being added must be a leaf of the scope or a group operator; the parser still validates its value. */
   private void requireKnown(ConditionTree node, ConditionRegistry.Scope scope) {
      if (node instanceof ConditionTree.Leaf leaf && this.conditionRegistry().find(scope, leaf.type()) == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.conditionValid", "type", leaf.type(), "scope", scope.name().toLowerCase(Locale.ROOT), "valid", String.join(", ", this.conditionRegistry().leafIds(scope))));
      }
   }

   /** Removes the whole player condition field. */
   public EditorBrowser.Operation clearConditions() {
      return this.apply(EditOp.remove(this.route("conditions")));
   }

   /** Removes the whole proxy condition field. */
   public EditorBrowser.Operation clearProxyConditions() {
      return this.apply(EditOp.remove(this.route("proxy_conditions")));
   }

   // ---- chains and handlers ----

   /** Sets {@code then} to the given trigger names; an empty list removes the field. */
   public EditorBrowser.Operation setThen(List<String> targets) {
      this.requireField(TriggerSchema.Field.THEN);
      if (targets == null || targets.isEmpty()) {
         return this.apply(EditOp.remove(this.route("then")));
      }

      List<String> normalised = new ArrayList<>();
      for (String target : targets) {
         String value = target == null ? null : target.trim();
         if (value == null || value.isEmpty()) {
            throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.thenNeedsTriggerNamesLetters"));
         }

         normalised.add(value);
      }

      return this.applyList("then", normalised, String::trim);
   }

   /** Replaces the {@code on_failure} or {@code on_error} handler action list; an empty list removes the field. */
   public EditorBrowser.Operation setHandler(String key, List<Map<String, Object>> actions) {
      if (!key.equals("on_failure") && !key.equals("on_error")) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.handlerFailureErrorGot", "key", key));
      }

      if (actions == null || actions.isEmpty()) {
         return this.apply(EditOp.remove(this.route(key)));
      }

      List<Object> value = new ArrayList<>(actions);
      return this.apply(EditOp.set(this.route(key), value));
   }

   /** Removes the {@code on_failure} or {@code on_error} handler. */
   public EditorBrowser.Operation clearHandler(String key) {
      return this.setHandler(key, List.of());
   }

   /** Removes an optional field by name (never {@code on} or {@code actions}). */
   public EditorBrowser.Operation removeField(String field) {
      String key = field == null ? "" : field.trim().toLowerCase(Locale.ROOT);
      if (key.equals("on") || key.equals("actions")
         || (key.equals("every") && this.schema.isInterval(this.events()))
         || (key.equals("at") && this.schema.isSchedule(this.events()))) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.requiredActiveTriggerTypeCannot", "key", key));
      }

      TriggerSchema.Field spec = TriggerSchema.Field.of(key);
      if (spec == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.unknownTriggerField", "key", key));
      }

      return this.apply(EditOp.remove(this.route(spec.key)));
   }

   // ---- internals ----

   private EditorBrowser.Operation apply(EditOp op) {
      return this.apply(List.of(op));
   }

   /**
    * M13F F3: writes a field the parser accepts as a scalar or a List. The stored shape is preserved (see
    * {@link FieldCodec#encodeStringList}); unchanged content leaves the stored node exactly as it was.
    */
   private EditorBrowser.Operation applyList(String key, List<String> items, java.util.function.UnaryOperator<String> canon) {
      return FieldCodec.encodeStringList(this.raw(key), items, canon)
         .map(value -> this.apply(EditOp.set(this.route(key), value)))
         .orElseGet(() -> this.apply(List.<EditOp>of()));
   }

   /** Applies a related settings transition before validating once, so event/scope normalization stays coherent. */
   private EditorBrowser.Operation apply(List<EditOp> ops) {
      this.session.editBatch(ops, this.browser.service().sessions().now());
      return this.browser.validated(this.actor, this.session, this.entry);
   }

   /** Snapshot of the cross-field state used by {@link TriggerSchema#issues}. */
   record State(Set<String> events, String scope, boolean hasConditions, boolean hasProxyConditions, boolean hasThen) {
      State withEvents(Set<String> newEvents) {
         return new State(newEvents, this.scope, this.hasConditions, this.hasProxyConditions, this.hasThen);
      }

      State withScope(String newScope) {
         return new State(this.events, newScope, this.hasConditions, this.hasProxyConditions, this.hasThen);
      }
   }

   private State state() {
      return new State(this.events(), this.scope(), this.raw("conditions") != null, this.raw("proxy_conditions") != null, this.raw("then") != null);
   }

   /** Refuses (with the schema's message) when the prospective state has an error-level compatibility problem. */
   private void guard(State state) {
      for (TriggerSchema.Issue issue : this.schema.issues(state.events(), state.scope(), state.hasConditions(), state.hasProxyConditions(), state.hasThen())) {
         if (issue.isError()) {
            throw new EditorBrowser.EditorOperationException(issue.text());
         }
      }
   }

   /** Refuses a condition tree that nests deeper than the parser's own limit. */
   private void requireDepth(List<ConditionTree> tree, int limit) {
      int depth = ConditionTree.groupDepth(tree);
      if (depth > limit) {
         throw new EditorBrowser.EditorOperationException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.conditionsNestedLevelsDeepMore", "depth", depth, "limit", limit));
      }
   }

   /** Refuses a tree with too many conditions or groups, a list with too many values or a value that is too long. */
   private void requireBreadth(List<ConditionTree> tree) {
      if (tree == null || tree.isEmpty()) {
         return;
      }

      com.bachcter.velocityconduit.i18n.Text tooBig = com.bachcter.velocityconduit.triggers.ConditionLimits.violation(ConditionTree.toList(tree));
      if (tooBig != null) {
         throw new EditorBrowser.EditorOperationException(tooBig);
      }
   }

   private void requireField(TriggerSchema.Field field) {
      TriggerSchema.Rule rule = this.schema.rule(field, this.events(), this.scope());
      if (!rule.shown()) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.doesApplyHere", "field", field.key, "note", rule.note()));
      }
   }

   private void requireServerSwitch(String field) {
      if (!this.schema.isServerSwitch(this.events())) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.onlyAppliesServerSwitchTriggers", "field", field));
      }
   }

   private Duration requireDuration(String text, String field) {
      Duration parsed = text == null ? null : DurationParser.parse(text);
      if (parsed == null) {
         throw new EditorBrowser.EditorOperationException(com.bachcter.velocityconduit.i18n.Text.of("diag.triggerEditor.invalidWriteNumberUnit", "field", field, "text", text, "examples", DurationParser.EXAMPLES));
      }

      return parsed;
   }

   private Object raw(String field) {
      return this.session.document().get(this.route(field));
   }

   private String route(String field) {
      return this.routeBase + "." + field;
   }

   private static List<String> normaliseList(Object raw) {
      List<String> out = new ArrayList<>();
      if (raw instanceof List<?> list) {
         for (Object item : list) {
            if (item != null) {
               out.add(String.valueOf(item).trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_'));
            }
         }
      } else if (raw != null) {
         out.add(String.valueOf(raw).trim().toLowerCase(Locale.ROOT).replace('-', '_').replace(' ', '_'));
      }

      return out;
   }

   /** The chat-facing snapshot of the trigger editor's form: current values plus which fields apply. */
   public Form form() {
      Set<String> events = this.events();
      String scope = this.scope();
      List<TriggerSchema.Field> shown = new ArrayList<>();
      List<TriggerSchema.Field> hidden = new ArrayList<>();
      for (TriggerSchema.Field field : TriggerSchema.Field.values()) {
         if (field == TriggerSchema.Field.ACTIONS || field == TriggerSchema.Field.ON_FAILURE || field == TriggerSchema.Field.ON_ERROR) {
            continue;
         }

         (this.schema.rule(field, events, scope).shown() ? shown : hidden).add(field);
      }

      Map<String, String> values = new LinkedHashMap<>();
      for (TriggerSchema.Field field : TriggerSchema.Field.values()) {
         String key = field.key;
         if (key.equals("on_failure") || key.equals("on_error")) {
            continue;
         }

         Object raw = this.raw(key);
         if (raw != null) {
            values.put(key, describe(raw));
         }
      }

      return new Form(events, scope, this.proxyWide(), shown, hidden, values, this.conditions(), this.proxyConditions());
   }

   /**
    * What the chat layer renders.
    *
    * @param events           the events currently set
    * @param scope            the scope currently set, or null
    * @param proxyWide        whether the trigger runs for the proxy
    * @param shownFields      fields that apply and should be offered
    * @param hiddenFields     fields that do not apply here and should be explained, not offered
    * @param values           the current value of each set field, as text
    * @param conditions       the player condition tree (null when unset)
    * @param proxyConditions  the proxy condition tree (null when unset)
    */
   public record Form(
      Set<String> events,
      String scope,
      boolean proxyWide,
      List<TriggerSchema.Field> shownFields,
      List<TriggerSchema.Field> hiddenFields,
      Map<String, String> values,
      List<ConditionTree> conditions,
      List<ConditionTree> proxyConditions
   ) {
   }

   private static String describe(Object raw) {
      if (raw instanceof List<?> list) {
         List<String> parts = new ArrayList<>(list.size());
         for (Object item : list) {
            parts.add(String.valueOf(item));
         }

         return String.join(", ", parts);
      }

      return String.valueOf(raw);
   }
}
