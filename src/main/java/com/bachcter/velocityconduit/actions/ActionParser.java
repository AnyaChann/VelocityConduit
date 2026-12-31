package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.MessageFormatParser;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.InvalidKeyException;
import net.kyori.adventure.key.Key;

/**
 * Turns the 'actions' list of a config entry into an {@link ActionSequence}. Pure, like the rest of the load code:
 * it never throws on bad input and never logs; every problem goes into the {@link Problems} collector.
 */
public final class ActionParser {
   /** Longest single delay or boss bar duration. It may be long: what waits is let go when its player leaves ({@link WaitingRuns}). */
   public static final long MAX_DURATION_MILLIS = 7L * 24 * 60 * 60 * 1000;
   /**
    * Actions in one list ({@code actions}, {@code on_failure}, ...). Public so the editor enforces the same limit. A list of
    * this length loads and runs in 0.2 s; beyond it, a script that writes files has most likely gone wrong.
    */
   public static final int MAX_ACTIONS = 10_000;
   /** M43d: so many lists may stand inside one another; a story that needs more is easier to read as triggers. */
   public static final int MAX_INSIDE = 8;
   /** Branches of one action. Beyond it, a script that writes files has most likely gone wrong. */
   public static final int MAX_BRANCHES = 1_000;
   private static final int MAX_TICKS = (int)(MAX_DURATION_MILLIS / 50L);
   /** Action vocabularies are derived from the registry so parser and editor stay in sync. */
   private static List<String> types(ActionTypeRegistry registry, boolean allowRunTrigger) {
      return registry.types(allowRunTrigger ? ActionTypeRegistry.Scope.TRIGGER : ActionTypeRegistry.Scope.COMMAND);
   }

   private static List<String> proxyTypes(ActionTypeRegistry registry) {
      return registry.types(ActionTypeRegistry.Scope.PROXY_TRIGGER);
   }

   /**
    * The location of one action-list entry: its prose route (for the original message), its one-based index (the same
    * number the route and the editor's action blocks use), the definition kind it belongs to, and the YAML key of the
    * list it is in ({@code actions}, {@code on_failure}, {@code on_error}). It also builds the dotted {@code fieldPath}
    * of a field inside that entry, so a diagnostic from a handler list names the handler list and never the primary one.
    */
   public static record ActionLocation(String where, int index, Diagnostic.Kind kind, String listKey, Inside inside) {
      public ActionLocation(String where, int index, Diagnostic.Kind kind) {
         this(where, index, kind, "actions");
      }

      public ActionLocation(String where, int index, Diagnostic.Kind kind, String listKey) {
         this(where, index, kind, listKey, new Inside(ActionTypeRegistry.builtIn(), "", kind == Diagnostic.Kind.TRIGGER, false, 0, index, false));
      }

      String path() {
         return this.listKey + "." + this.index;
      }

      String path(String key) {
         return this.listKey + "." + this.index + "." + key;
      }

      /** M32d: public so another plugin's action (parsed outside this package) can mark the field it is about. */
      public Diagnostic diagnostic(String code, String key) {
         return Diagnostic.of(code, key == null ? this.path() : this.path(key), this.inside.outermost(), this.kind);
      }

      /** M43d: the conditions a list of this kind can have. */
      com.bachcter.velocityconduit.triggers.ConditionRegistry conditions() {
         return this.inside.registry().conditions();
      }
   }

   /**
    * M43d: what an action that holds lists has to know to read them.
    *
    * @param label     the command or trigger, for the console
    * @param depth     how many lists stand around this one
    * @param outermost the action of the outermost list it stands in, from 1
    * @param loop      whether a {@code repeat} is around it
    */
   public record Inside(ActionTypeRegistry registry, String label, boolean allowRunTrigger, boolean proxyWide, int depth, int outermost, boolean loop) {
      private Inside of(int outermost) {
         return new Inside(this.registry, this.label, this.allowRunTrigger, this.proxyWide, this.depth, outermost, this.loop);
      }
   }

   private ActionParser() {
   }

   /**
    * @param label used in runtime log messages (the command name)
    * @return null if any entry is invalid (errors reported)
    */
   public static ActionSequence parse(String label, List<?> entries, List<CommandParameter> parameters, String where, Problems problems) {
      return parse(label, entries, parameters, where, problems, false, List.of());
   }

   /**
    * Like {@link #parse(String, List, List, String, Problems)} for the actions of a trigger.
    *
    * @param allowRunTrigger true for triggers: 'type: run_trigger' is accepted
    * @param trailing        steps added after the listed ones, which is how a trigger's 'then' runs once every listed
    *                        step, delays included, is done
    */
   public static ActionSequence parse(
      String label, List<?> entries, List<CommandParameter> parameters, String where, Problems problems, boolean allowRunTrigger, List<RunTriggerAction> trailing
   ) {
      return parse(label, entries, parameters, where, problems, allowRunTrigger, trailing, false);
   }

   /**
    * Like the trigger flavour, for a trigger that runs for the proxy and has no player ('schedule', 'interval' with
    * 'scope: proxy'): only {@code broadcast}, {@code animation}, {@code console_command} and {@code delay} are accepted,
    * and a placeholder that needs a player is an error because nothing could fill it.
    *
    * @param proxyWide true for a trigger without a player
    */
   public static ActionSequence parse(
      String label,
      List<?> entries,
      List<CommandParameter> parameters,
      String where,
      Problems problems,
      boolean allowRunTrigger,
      List<RunTriggerAction> trailing,
      boolean proxyWide
   ) {
      return parse(label, entries, parameters, where, problems, allowRunTrigger, trailing, proxyWide, ActionTypeRegistry.builtIn());
   }

   /** Like the proxy-wide flavour, against an explicit registry instead of the built-in one (M13F Gate A). */
   public static ActionSequence parse(
      String label,
      List<?> entries,
      List<CommandParameter> parameters,
      String where,
      Problems problems,
      boolean allowRunTrigger,
      List<RunTriggerAction> trailing,
      boolean proxyWide,
      ActionTypeRegistry registry
   ) {
      return parse(label, entries, parameters, where, problems, allowRunTrigger, trailing, proxyWide, registry, "actions");
   }

   /**
    * Like the registry flavour for the list under {@code listKey} (an Action List Slot's YAML key): every diagnostic it
    * raises addresses that list, so the editor can point at the right one.
    */
   public static ActionSequence parse(
      String label,
      List<?> entries,
      List<CommandParameter> parameters,
      String where,
      Problems problems,
      boolean allowRunTrigger,
      List<RunTriggerAction> trailing,
      boolean proxyWide,
      ActionTypeRegistry registry,
      String listKey
   ) {
      int errorsBefore = problems.errors();
      Diagnostic.Kind kind = allowRunTrigger ? Diagnostic.Kind.TRIGGER : Diagnostic.Kind.COMMAND;
      if (entries.isEmpty()) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldActionsEmpty"), Diagnostic.of(Diagnostic.Codes.ACTIONS_EMPTY, listKey, null, kind));
         return null;
      }

      if (entries.size() > MAX_ACTIONS) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tooManyActions", "count", entries.size(), "max", MAX_ACTIONS));
         return null;
      }

      List<ActionSequence.Step> steps = steps(entries, parameters, where, problems, kind, listKey, new Inside(registry, label, allowRunTrigger, proxyWide, 0, 0, false));
      if (problems.errors() > errorsBefore) {
         return null;
      }

      if (steps.stream().allMatch(ActionSequence.Step::isDelay)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldActionsOnlyContainsDelays"), Diagnostic.of(Diagnostic.Codes.ACTIONS_ONLY_DELAYS, listKey, null, kind));
         return null;
      }

      if (trailing.isEmpty() && steps.get(steps.size() - 1).isDelay()) {
         problems.warn(
            where + " > action " + steps.size(),
            com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.delayAtEndListDoes"),
            Diagnostic.of(Diagnostic.Codes.ACTION_TRAILING_DELAY, listKey + "." + steps.size(), steps.size(), kind)
         );
      }

      AnimationAction.join(steps);
      for (RunTriggerAction call : trailing) {
         steps.add(ActionSequence.Step.of(call));
      }

      return ActionSequence.create(label, steps);
   }

   /** @param inside where the list stands; its {@code outermost} is 0 for a list that is itself the outermost */
   private static List<ActionSequence.Step> steps(
      List<?> entries, List<CommandParameter> parameters, String where, Problems problems, Diagnostic.Kind kind, String listKey, Inside inside
   ) {
      List<ActionSequence.Step> steps = new ArrayList<>();
      for (int index = 0; index < entries.size(); index++) {
         ActionLocation at = new ActionLocation(where + " > action " + (index + 1), index + 1, kind, listKey, inside.of(inside.outermost() == 0 ? index + 1 : inside.outermost()));
         Map<String, Object> fields = asFields(entries.get(index));
         if (fields == null) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.eachEntrySectionLikeType"), at.diagnostic(Diagnostic.Codes.ACTION_NOT_SECTION, null));
            continue;
         }

         ActionSequence.Step step = parseEntry(fields, parameters, at, problems, inside.allowRunTrigger(), inside.proxyWide(), inside.registry());
         if (step != null) {
            steps.add(step);
         }
      }

      return steps;
   }

   /**
    * M43d: a list inside the action at {@code at}.
    *
    * @param raw        what stands there
    * @param key        its place in the action, for instance {@code branches.2.actions}
    * @param prose      the same for people, for instance {@code branch 2}; empty when the action has only this list
    * @param required   whether it must hold an action; otherwise an empty one is as good as none
    * @param loop       whether it runs in turns; null when it does if the list around it does
    * @param withPlayer whether it runs for a player although the list around it may not
    * @return null after reporting an error
    */
   static ActionSequence inner(
      Object raw, String key, String prose, boolean required, List<CommandParameter> parameters, Boolean loop, boolean withPlayer, ActionLocation at, Problems problems
   ) {
      Inside around = at.inside();
      String where = prose.isEmpty() ? at.where() : at.where() + " > " + prose;
      String listKey = at.path(key);
      Diagnostic place = Diagnostic.of(Diagnostic.Codes.ACTIONS_EMPTY, listKey, around.outermost(), at.kind());
      if (raw != null && !(raw instanceof List<?>)) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.listOfActions", "key", key.substring(key.lastIndexOf('.') + 1)), place);
         return null;
      }

      List<?> entries = raw == null ? List.of() : (List<?>)raw;
      if (entries.isEmpty() && required) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldActionsEmpty"), place);
         return null;
      }

      if (around.depth() + 1 > MAX_INSIDE) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tooDeep", "max", MAX_INSIDE), place);
         return null;
      }

      if (entries.size() > MAX_ACTIONS) {
         problems.error(where, com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tooManyActions", "count", entries.size(), "max", MAX_ACTIONS), place);
         return null;
      }

      int errorsBefore = problems.errors();
      Inside inside = new Inside(around.registry(), around.label(), around.allowRunTrigger(), around.proxyWide() && !withPlayer, around.depth() + 1, around.outermost(), loop == null ? around.loop() : loop);
      List<ActionSequence.Step> steps = steps(entries, parameters, where, problems, at.kind(), listKey, inside);
      if (problems.errors() > errorsBefore) {
         return null;
      }

      AnimationAction.join(steps);
      // the console says where: "welcome > action 3 > branch 2: action 1 ..."
      String way = where.substring(where.indexOf(" > action ") < 0 ? 0 : where.indexOf(" > action "));
      return ActionSequence.create(around.label() + way, steps);
   }

   static Map<String, Object> asFields(Object entry) {
      if (entry instanceof Section section) {
         return new LinkedHashMap<>(section.getStringRouteMappedValues(false));
      }

      if (entry instanceof Map<?, ?> map) {
         Map<String, Object> fields = new LinkedHashMap<>();
         map.forEach((key, value) -> fields.put(String.valueOf(key), value));
         return fields;
      }

      return null;
   }

   private static ActionSequence.Step parseEntry(
      Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems, boolean allowRunTrigger, boolean proxyWide,
      ActionTypeRegistry registry
   ) {
      List<String> types = types(registry, allowRunTrigger);
      boolean hasDelay = fields.containsKey("delay");
      boolean hasType = fields.containsKey("type");
      if (hasDelay && hasType) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.entryEitherDelayActionType"), at.diagnostic(Diagnostic.Codes.ACTION_DELAY_AND_TYPE, null));
         return null;
      }

      if (hasDelay) {
         ActionSequence.Step pause = parseDelay(fields, at, problems);
         ActionCheck when = check(fields, ActionTypeRegistry.IF, proxyWide, at, problems);
         return pause == null || when == null ? null : when == ALWAYS ? pause : new ActionSequence.Step(null, pause.delayMillis(), when, null, false);
      }

      if (!hasType) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.missingTypeValidTypesWrite", "hint", com.bachcter.velocityconduit.i18n.Hint.list(types, "diag.hint.label.actionTypes")), at.diagnostic(Diagnostic.Codes.ACTION_MISSING_TYPE, "type"));
         return null;
      }

      String typeText = scalar(fields.get("type"));
      String type = ActionTypeRegistry.normalise(typeText == null ? "" : typeText);
      // M43e: one that makes no sense for a player (motd)
      boolean onlyWithoutPlayer = proxyTypes(registry).contains(type) && !registry.types(ActionTypeRegistry.Scope.TRIGGER).contains(type);
      if (!types.contains(type) && !(proxyWide && onlyWithoutPlayer)) {
         if (onlyWithoutPlayer) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of(type.equals("motd") ? "diag.triggerFactory.motdOnlyInList" : "diag.actionParser.typeOnlyWithoutPlayer", "type", type), at.diagnostic(Diagnostic.Codes.ACTION_TYPE_SCOPE, "type"));
         } else if (registry.isKnown(type)) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.typeOnlyAvailableTriggersValid", "type", type, "types", String.join(", ", types)), at.diagnostic(Diagnostic.Codes.ACTION_TYPE_SCOPE, "type"));
         } else {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidTypeValidTypes", "typeText", (typeText == null ? fields.get("type") : typeText), "hint", com.bachcter.velocityconduit.i18n.Hint.of(String.valueOf(typeText == null ? fields.get("type") : typeText), types, "diag.hint.label.actionTypes")), at.diagnostic(Diagnostic.Codes.ACTION_INVALID_TYPE, "type"));
         }
         return null;
      }

      List<String> proxyTypes = proxyTypes(registry);
      if (proxyWide && !proxyTypes.contains(type)) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.typeNeedsPlayerSoCannot", "type", type, "proxyTypes", String.join(", ", proxyTypes)), at.diagnostic(Diagnostic.Codes.ACTION_TYPE_NEEDS_PLAYER, "type"));
         return null;
      }

      ActionTypeRegistry.Type registered = registry.find(type);
      if (registered == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidTypeValidTypes", "typeText", (typeText == null ? fields.get("type") : typeText), "hint", com.bachcter.velocityconduit.i18n.Hint.of(String.valueOf(typeText == null ? fields.get("type") : typeText), types, "diag.hint.label.actionTypes")), at.diagnostic(Diagnostic.Codes.ACTION_INVALID_TYPE, "type"));
         return null;
      }

      int errorsBefore = problems.errors();
      // The text a player sees is declared by the action's own fields (formatted), so a new action type gets the
      // MiniMessage / legacy check without a list of type ids here.
      for (ActionTypeRegistry.Field declared : registered.fields()) {
         if (!declared.formatted()) {
            continue;
         }

         String field = declared.key();
         Object rawText = fields.get(field);
         String text = null;
         if (rawText instanceof String value) {
            text = value;
         } else if (rawText instanceof List<?> list && declared.kind() == com.bachcter.velocityconduit.editor.schema.FieldKind.MULTILINE_TEXT) {
            // A multi-line text field may be a list of lines; runtime joins them with newlines.
            text = list.stream().map(String::valueOf).collect(Collectors.joining("\n"));
         }
         if (text != null) {
            MessageFormatParser.Detection detection = MessageFormatParser.detect(text);
            if (!detection.valid()) {
               problems.error(at.where() + " > " + field, detection.text(),
                  at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, field));
            }
         }
      }
      if (problems.errors() > errorsBefore) return null;

      // The registry's field contract is the accepted-key list: no parse method keeps its own allow-list.
      warnUnknown(fields, registered.acceptedKeys(), registered.requiredKeys(), at, problems);
      Action action = registered.handler().parse(fields, parameters, allowRunTrigger, proxyWide, at, problems);
      ActionCheck when = registered.shares(ActionTypeRegistry.IF) ? check(fields, ActionTypeRegistry.IF, proxyWide, at, problems) : ALWAYS;
      Recipients to = registered.shares(ActionTypeRegistry.TO) ? to(registered, fields, parameters, proxyWide, at, problems) : null;
      boolean waits = registered.shares(ActionTypeRegistry.WAIT) && Boolean.TRUE.equals(bool(fields, ActionTypeRegistry.WAIT, at, problems));
      return action == null || problems.errors() > errorsBefore ? null : new ActionSequence.Step(action, 0L, when == ALWAYS ? null : when, to, waits);
   }

   private static final ActionCheck ALWAYS = context -> null;

   /** M43d: conditions in a field of an action: {@link #ALWAYS} when there are none, null after reporting what is wrong. */
   static ActionCheck check(Map<String, Object> fields, String key, boolean proxyWide, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null || raw instanceof List<?> list && list.isEmpty()) {
         return ALWAYS;
      }

      return com.bachcter.velocityconduit.triggers.Facts.read(raw, at.where() + " > " + key, proxyWide, problems, at.conditions());
   }

   /** M43d: who an action is for; null for the player it runs for. */
   private static Recipients to(ActionTypeRegistry.Type type, Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      Object raw = fields.get(ActionTypeRegistry.TO);
      if (raw == null) {
         if (proxyWide) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.toNeeded", "type", type.id()), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, ActionTypeRegistry.TO));
         }
         return null;
      }

      if (proxyWide) {
         for (ActionTypeRegistry.Field field : type.fields()) {
            Object value = fields.get(field.key());
            String text = value instanceof List<?> list ? list.stream().map(String::valueOf).collect(Collectors.joining("\n")) : value instanceof String one ? one : "";
            CommandValidator.rejectPlayerPlaceholders(text, field.key(), at.where(), problems);
         }
      }

      Recipients found = Recipients.read(raw, ActionTypeRegistry.TO, parameters, proxyWide, at, problems);
      return found == null || !found.others() ? null : found;
   }

   private static ActionSequence.Step parseDelay(Map<String, Object> fields, ActionLocation at, Problems problems) {
      warnUnknown(fields, Set.of(ActionTypeRegistry.DELAY_FIELD.key(), ActionTypeRegistry.IF), Set.of(), at, problems);
      Duration duration = duration(fields.get("delay"), "delay", at, problems);
      return duration == null ? null : ActionSequence.Step.delay(duration.toMillis());
   }

   /**
    * 'console_command' (runs on the proxy console) and 'player_command' (the player runs it; 'runs-on' is velocity,
    * the default, or backend). A leading '/' is harmless on the proxy but means "chat, not a command" if it is missing
    * on a backend line, so both cases get a warning.
    */
   static Action parseCommand(
      Map<String, Object> fields, List<CommandParameter> parameters, boolean console, boolean proxyWide, ActionLocation at, Problems problems
   ) {
      String command = requiredText(fields, "command", false, at, problems);
      if (command == null) {
         return null;
      }

      CommandAction.Mode mode = CommandAction.Mode.CONSOLE;
      if (!console) {
         String runsOn = optionalText(fields, "runs-on", at, problems);
         if (runsOn == null || runsOn.equalsIgnoreCase("velocity")) {
            mode = CommandAction.Mode.PLAYER_PROXY;
         } else if (runsOn.equalsIgnoreCase("backend")) {
            mode = CommandAction.Mode.PLAYER_BACKEND;
         } else {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidRunsValidValuesVelocity", "runsOn", runsOn), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "runs-on"));
            return null;
         }
      }

      String text = command.trim();
      if (text.startsWith("/") && mode != CommandAction.Mode.PLAYER_BACKEND) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.commandStartsRemovedBecauseProxy"));
      } else if (mode == CommandAction.Mode.PLAYER_BACKEND && !text.startsWith("/")) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.runsBackendTextSentAs"));
      }

      if (proxyWide) {
         CommandValidator.rejectPlayerPlaceholders(command, "command", at.where(), problems);
      }

      CommandValidator.warnUnknownPlaceholders(command, parameters, "command", at.where(), problems);
      if (mode == CommandAction.Mode.CONSOLE) {
         CommandValidator.warnConsoleValues(command, parameters, "command", at.where(), problems);
      }
      return new CommandAction(mode, command, parameters);
   }
   static Action parseMessage(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String message = requiredText(fields, "message", true, at, problems);
      if (message == null) {
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      return new MessageSelfAction(message, parameters);
   }

   static Action parseBroadcast(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      String message = requiredText(fields, "message", true, at, problems);
      String viewPermission = optionalText(fields, "view_permission", at, problems);
      if (message == null) {
         return null;
      }

      if (proxyWide) {
         CommandValidator.rejectPlayerPlaceholders(message, "message", at.where(), problems);
      }

      CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      return new BroadcastAction(message, viewPermission, parameters);
   }

   static Action parseTitle(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String title = optionalText(fields, "title", at, problems);
      String subtitle = optionalText(fields, "subtitle", at, problems);
      if (title == null && subtitle == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.typeTitleNeedsTitleSubtitle"), at.diagnostic(Diagnostic.Codes.ACTION_NEEDS_TITLE, "title"));
      }

      int fadeIn = ticks(fields, "fade-in", 10, at, problems);
      int stay = ticks(fields, "stay", 70, at, problems);
      int fadeOut = ticks(fields, "fade-out", 20, at, problems);
      if (title != null) {
         CommandValidator.warnUnknownPlaceholders(title, parameters, "title", at.where(), problems);
      }

      if (subtitle != null) {
         CommandValidator.warnUnknownPlaceholders(subtitle, parameters, "subtitle", at.where(), problems);
      }

      return title == null && subtitle == null ? null : new TitleAction(title, subtitle, fadeIn, stay, fadeOut, parameters);
   }

   static Action parseActionBar(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String message = requiredText(fields, "message", false, at, problems);
      if (message == null) {
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      return new ActionBarAction(message, parameters);
   }

   static Action parseBossBar(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String message = requiredText(fields, "message", false, at, problems);
      BossBar.Color color = enumValue(fields, "color", BossBar.Color.values(), BossBar.Color.WHITE, at, problems);
      BossBar.Overlay overlay = enumValue(fields, "overlay", BossBar.Overlay.values(), BossBar.Overlay.PROGRESS, at, problems);
      double progress = decimal(fields, "progress", 1.0, 0.0, 1.0, at, problems);
      Duration duration = fields.containsKey("duration") ? duration(fields.get("duration"), "duration", at, problems) : Duration.ofSeconds(5);
      if (message == null || duration == null) {
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      return new BossBarAction(message, color, overlay, (float)progress, duration.toMillis(), parameters, ActionSequence.proxyScheduler());
   }

   static Action parseRunTrigger(Map<String, Object> fields, ActionLocation at, Problems problems) {
      Object raw = fields.get("trigger");
      if (raw == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.typeRunTriggerNeedsTrigger"), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "trigger"));
         return null;
      }

      String name = scalar(raw);
      if (name == null || !CommandValidator.isValidName(name)) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldTriggerTriggerNameLetters", "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_NAME, "trigger"));
         return null;
      }

      return new RunTriggerAction(name, at.where());
   }

   static Action parseSound(Map<String, Object> fields, ActionLocation at, Problems problems) {
      String sound = requiredText(fields, "sound", false, at, problems);
      double volume = decimal(fields, "volume", 1.0, 0.0, 10.0, at, problems);
      double pitch = decimal(fields, "pitch", 1.0, 0.0, 4.0, at, problems);
      if (fields.containsKey("pitch") && (pitch < 0.5 || pitch > 2.0)) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.pitchOutsideClientClamps", "pitch", pitch));
      }

      return sound == null || soundId(sound, "sound", at, problems) == null ? null : new SoundAction(sound, (float)volume, (float)pitch);
   }

   /** The id of a sound as it is written; null after reporting that no sound can have it. */
   static String soundId(String sound, String key, ActionLocation at, Problems problems) {
      try {
         Key.key(sound.toLowerCase(Locale.ROOT));
      } catch (InvalidKeyException e) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidSoundMinecraftSoundIds", "sound", sound), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_SOUND, key));
         return null;
      }

      if (sound.indexOf('_') >= 0 && sound.indexOf('.') < 0 && sound.indexOf(':') < 0 && sound.indexOf('/') < 0) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.soundLooksLikeBukkitEnum", "sound", sound));
      }

      return sound;
   }

   /** {@code animation}: a text that moves; {@link AnimationParser} reads its many fields. */
   static Action parseAnimation(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      return AnimationParser.parse(fields, parameters, proxyWide, at, problems);
   }

   /** M17F: {@code set_var}: a variable name, an operation (set, add, remove) and a value. */
   static Action parseSetVar(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String name = requiredText(fields, "name", false, at, problems);
      String rawOp = optionalText(fields, "op", at, problems);
      com.bachcter.velocityconduit.state.PlayerVars.Op op = rawOp == null ? com.bachcter.velocityconduit.state.PlayerVars.Op.SET : com.bachcter.velocityconduit.state.PlayerVars.Op.parse(rawOp);
      String value = optionalText(fields, "value", at, problems);
      if (name == null) {
         return null;
      }

      if (!com.bachcter.velocityconduit.state.PlayerVars.validName(name)) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.badName", "name", name), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "name"));
         return null;
      }

      if (op == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.badOp", "op", rawOp), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "op"));
         return null;
      }

      if (op == com.bachcter.velocityconduit.state.PlayerVars.Op.SET && value == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.setNeedsValue", "name", name), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "value"));
         return null;
      }

      if (op == com.bachcter.velocityconduit.state.PlayerVars.Op.ADD && value != null && value.indexOf('%') < 0
            && com.bachcter.velocityconduit.state.PlayerVars.number(value, false) == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.addNotANumber", "name", name, "value", value), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "value"));
         return null;
      }

      if (op == com.bachcter.velocityconduit.state.PlayerVars.Op.REMOVE && value != null) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.removeIgnoresValue", "name", name));
      }

      if (value != null) {
         CommandValidator.warnUnknownPlaceholders(value, parameters, "value", at.where(), problems);
      }

      return new SetVarAction(name, op, op == com.bachcter.velocityconduit.state.PlayerVars.Op.REMOVE ? null : value, parameters);
   }

   /** M17F: {@code connect}: the backend server to send the player to (placeholders allowed), or several (M40e). */
   static Action parseConnect(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      Object server = fields.get("server");
      if (!(server instanceof List<?>)) {
         server = requiredText(fields, "server", false, at, problems);
      }
      if (server == null) {
         return null;
      }

      ServerChoice choice = ServerChoice.read(server, fields.get(ServerChoice.PICK), parameters, at.where(), problems, key -> at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
      return choice == null ? null : new ConnectAction(choice, parameters);
   }

   /** M17F: {@code tablist}: a header and/or a footer, or {@code clear: true} to remove both. */
   static Action parseTablist(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String header = optionalLines(fields, "header", at, problems);
      String footer = optionalLines(fields, "footer", at, problems);
      Boolean clear = bool(fields, "clear", at, problems);
      if (clear == null) {
         return null;
      }

      if (clear && (header != null || footer != null)) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tablistClearAndText"), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "clear"));
         return null;
      }

      if (!clear && header == null && footer == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.tablistNeedsText"), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, "header"));
         return null;
      }

      if (header != null) {
         CommandValidator.warnUnknownPlaceholders(header, parameters, "header", at.where(), problems);
      }

      if (footer != null) {
         CommandValidator.warnUnknownPlaceholders(footer, parameters, "footer", at.where(), problems);
      }

      return new TablistAction(header, footer, clear, parameters);
   }

   /** M17F: {@code clear_title}, optionally {@code reset: true}. */
   static Action parseClearTitle(Map<String, Object> fields, ActionLocation at, Problems problems) {
      Boolean reset = bool(fields, "reset", at, problems);
      return reset == null ? null : new ClearTitleAction(reset);
   }

   /** M17F: {@code kick}, with an optional message for the disconnect screen. */
   static Action parseKick(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String message = optionalLines(fields, "message", at, problems);
      if (message != null) {
         CommandValidator.warnUnknownPlaceholders(message, parameters, "message", at.where(), problems);
      }

      // a message that is not text has been reported; the caller drops the entry on any new error
      return new KickAction(message, parameters);
   }

   /** M17F.3: the most targets one run_random may draw from. */
   public static final int MAX_RANDOM_TARGETS = 1_000;

   /** M17F.3: {@code run_random}: 2 to 1,000 trigger names and, optionally, one weight (1 to 1000) per name. */
   static Action parseRunRandom(Map<String, Object> fields, ActionLocation at, Problems problems) {
      Object rawTargets = fields.get("triggers");
      List<?> items = rawTargets instanceof List<?> list ? list : rawTargets == null ? List.of() : List.of(rawTargets);
      List<String> targets = new ArrayList<>();
      for (Object item : items) {
         String name = scalar(item);
         if (name == null || !CommandValidator.isValidName(name)) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldTriggerTriggerNameLetters", "raw", String.valueOf(item)), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_NAME, "triggers"));
            return null;
         }

         targets.add(name);
      }

      if (targets.size() < 2 || targets.size() > MAX_RANDOM_TARGETS) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.randomTargets", "max", MAX_RANDOM_TARGETS), at.diagnostic(rawTargets == null ? Diagnostic.Codes.FIELD_MISSING : Diagnostic.Codes.FIELD_INVALID_VALUE, "triggers"));
         return null;
      }

      List<Integer> weights = new ArrayList<>();
      Object rawWeights = fields.get("weights");
      if (rawWeights == null) {
         targets.forEach(target -> weights.add(1));
      } else {
         List<?> given = rawWeights instanceof List<?> list ? list : List.of(rawWeights);
         for (Object item : given) {
            String text = scalar(item);
            Integer weight = text != null && text.matches("\\d{1,4}") ? Integer.valueOf(text) : null;
            if (weight == null || weight < 1 || weight > 1000) {
               problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.randomWeight", "value", String.valueOf(item)), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "weights"));
               return null;
            }

            weights.add(weight);
         }

         if (weights.size() != targets.size()) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.randomWeightCount", "weights", weights.size(), "targets", targets.size()), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "weights"));
            return null;
         }
      }

      if (new java.util.HashSet<>(targets.stream().map(name -> name.toLowerCase(Locale.ROOT)).toList()).size() != targets.size()) {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.randomDuplicate"));
      }

      return new RunRandomAction(targets, weights, at.where());
   }

   /** M17F.2: {@code resource_pack}: an http(s) URL, an optional SHA-1, {@code required} and a prompt. */
   static Action parseResourcePack(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String url = requiredText(fields, "url", false, at, problems);
      String hash = optionalText(fields, "hash", at, problems);
      Boolean required = bool(fields, "required", at, problems);
      String prompt = optionalLines(fields, "prompt", at, problems);
      if (url == null || required == null) {
         return null;
      }

      String address = url.trim();
      java.net.URI uri;
      try {
         uri = new java.net.URI(address);
      } catch (java.net.URISyntaxException e) {
         uri = null;
      }

      if (uri == null || uri.getHost() == null || address.length() > 1024
            || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.packBadUrl", "url", address), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "url"));
         return null;
      }

      byte[] bytes = null;
      if (hash != null) {
         String hex = hash.trim().toLowerCase(Locale.ROOT);
         if (!hex.matches("[0-9a-f]{40}")) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.packBadHash", "hash", hash), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "hash"));
            return null;
         }

         bytes = java.util.HexFormat.of().parseHex(hex);
      } else {
         problems.warn(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.packNoHash"));
      }

      if (prompt != null) {
         CommandValidator.warnUnknownPlaceholders(prompt, parameters, "prompt", at.where(), problems);
      }

      return new ResourcePackAction(address, bytes, required, prompt, parameters);
   }

   /** M17F.2: {@code transfer}: a host (placeholders allowed) and a port (25565 by default). */
   static Action parseTransfer(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      String host = requiredText(fields, "host", false, at, problems);
      Object rawPort = fields.get("port");
      int port = 25565;
      if (rawPort != null) {
         Integer value = null;
         if (rawPort instanceof Number number && number.doubleValue() == Math.floor(number.doubleValue())) {
            value = number.intValue();
         } else if (rawPort instanceof String text && text.trim().matches("\\d{1,5}")) {
            value = Integer.parseInt(text.trim());
         }

         if (value == null || value < 1 || value > 65535) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.transferBadPort", "port", String.valueOf(rawPort)), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "port"));
            return null;
         }

         port = value;
      }

      if (host == null) {
         return null;
      }

      String target = host.trim();
      if (target.indexOf('%') < 0 && !target.matches("[A-Za-z0-9.\\-]{1,253}|\\[[0-9A-Fa-f:]{2,45}\\]")) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.transferBadHost", "host", target), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "host"));
         return null;
      }

      CommandValidator.warnUnknownPlaceholders(target, parameters, "host", at.where(), problems);
      return new TransferAction(target.startsWith("[") ? target.substring(1, target.length() - 1) : target, port, parameters);
   }

   // ---- field readers: report problems, never throw ----

   /** Optional text that may be written as one line or a list of lines (joined with newlines); null when absent or blank. */
   static String optionalLines(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return null;
      }

      if (raw instanceof List<?> list) {
         String joined = list.stream().map(String::valueOf).collect(Collectors.joining("\n"));
         return joined.isBlank() ? null : joined;
      }

      if (raw instanceof Section || raw instanceof Map) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldText", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_NOT_TEXT, key));
         return null;
      }

      String text = String.valueOf(raw);
      return text.isBlank() ? null : text;
   }

   /** true or false (also as text); false when absent; null after reporting an error. */
   static Boolean bool(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return Boolean.FALSE;
      }

      if (raw instanceof Boolean value) {
         return value;
      }

      String text = scalar(raw);
      if ("true".equalsIgnoreCase(text)) {
         return Boolean.TRUE;
      }

      if ("false".equalsIgnoreCase(text)) {
         return Boolean.FALSE;
      }

      problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldTrueFalse", "key", key, "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
      return null;
   }

   static String scalar(Object raw) {
      if (raw == null || raw instanceof Section || raw instanceof Map || raw instanceof List) {
         return null;
      }

      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? null : text;
   }

   static String requiredText(Map<String, Object> fields, String key, boolean allowList, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         String found = fields.keySet().stream().filter(other -> !other.equals(key) && com.bachcter.velocityconduit.util.DidYouMean.nearestField(other, List.of(key)).isPresent()).findFirst().orElse(null);
         problems.error(at.where(), found == null
            ? com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.missingRequiredField", "key", key)
            : com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.missingRequiredFieldNear", "key", key, "found", found), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, key));
         return null;
      }

      String value;
      if (raw instanceof List<?> list) {
         if (!allowList) {
            problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldSingleLineTextList", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_NOT_LIST, key));
            return null;
         }

         value = list.stream().map(String::valueOf).collect(Collectors.joining("\n"));
      } else if (raw instanceof Section || raw instanceof Map) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldText", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_NOT_TEXT, key));
         return null;
      } else {
         value = String.valueOf(raw);
      }

      if (value.isBlank()) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldEmpty", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_EMPTY, key));
         return null;
      }

      return value;
   }

   static String optionalText(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return null;
      }

      String text = scalar(raw);
      if (text == null && (raw instanceof Section || raw instanceof Map || raw instanceof List)) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldText", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_NOT_TEXT, key));
      }

      return text;
   }

   /** Whole number of ticks, up to {@link #MAX_TICKS}. Returns the default when absent, and also after reporting an error. */
   private static int ticks(Map<String, Object> fields, String key, int fallback, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return fallback;
      }

      Integer value = null;
      if (raw instanceof Number number && number.doubleValue() == Math.floor(number.doubleValue())) {
         value = (int)Math.max(Math.min(number.doubleValue(), Integer.MAX_VALUE), Integer.MIN_VALUE);
      } else if (raw instanceof String text) {
         try {
            value = Integer.parseInt(text.trim());
         } catch (NumberFormatException e) {
            value = null;
         }
      }

      if (value == null || value < 0 || value > MAX_TICKS) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldWholeNumberTicksBetween", "key", key, "maxTicks", MAX_TICKS, "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         return fallback;
      }

      return value;
   }

   static double decimal(Map<String, Object> fields, String key, double fallback, double min, double max, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return fallback;
      }

      Double value = null;
      if (raw instanceof Number number) {
         value = number.doubleValue();
      } else if (raw instanceof String text) {
         try {
            value = Double.parseDouble(text.trim());
         } catch (NumberFormatException e) {
            value = null;
         }
      }

      if (value == null || value.isNaN() || value < min || value > max) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.fieldNumberBetweenGot", "key", key, "min", min, "max", max, "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
         return fallback;
      }

      return value;
   }

   static <E extends Enum<E>> E enumValue(Map<String, Object> fields, String key, E[] values, E fallback, ActionLocation at, Problems problems) {
      Object raw = fields.get(key);
      if (raw == null) {
         return fallback;
      }

      String text = scalar(raw);
      if (text != null) {
         String normalised = text.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');

         for (E candidate : values) {
            if (candidate.name().equals(normalised)) {
               return candidate;
            }
         }
      }

      String valid = Arrays.stream(values).map(value -> value.name().toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
      problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidValidValues", "key", key, "raw", raw, "valid", valid), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, key));
      return fallback;
   }

   /** A duration above zero and up to {@link #MAX_DURATION_MILLIS}. Returns null after reporting an error. */
   static Duration duration(Object raw, String key, ActionLocation at, Problems problems) {
      String text = scalar(raw);
      Duration value = text == null ? null : DurationParser.parse(text);
      if (value == null) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.invalidWriteNumberUnit", "key", key, "raw", raw, "examples", DurationParser.EXAMPLES), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_DURATION, key));
         return null;
      }

      if (value.isZero() || value.toMillis() > MAX_DURATION_MILLIS) {
         problems.error(at.where(), com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.aboveAtMostGot", "key", key, "max", DurationParser.write(MAX_DURATION_MILLIS), "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_DURATION, key));
         return null;
      }

      return value;
   }

   /**
    * The unknown fields of one entry, each once. A required field that is missing and has a near-miss here
    * ("text" for "message") is left to the missing-required error, which names the near-miss itself: one mistake, one message.
    */
   static void warnUnknown(Map<String, Object> fields, Set<String> allowed, Set<String> required, ActionLocation at, Problems problems) {
      for (String key : fields.keySet()) {
         if (!allowed.contains(key)) {
            // M34a: a field another plugin would call by this name, or a typo of one that is allowed here
            java.util.Optional<String> near = com.bachcter.velocityconduit.util.DidYouMean.nearestField(key, allowed.stream().filter(candidate -> !fields.containsKey(candidate)).toList());
            if (near.isPresent() && required.contains(near.get())) {
               continue;
            }

            problems.warn(at.where(), near.isPresent()
               ? com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.unknownFieldNear", "key", key, "near", near.get())
               : com.bachcter.velocityconduit.i18n.Text.of("diag.actionParser.unknownFieldIgnored", "key", key), at.diagnostic(Diagnostic.Codes.FIELD_UNKNOWN, key));
         }
      }
   }
}
