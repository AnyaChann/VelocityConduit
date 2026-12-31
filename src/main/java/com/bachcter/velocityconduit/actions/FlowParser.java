package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.actions.ActionParser.ActionLocation;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.editor.schema.FieldOffer;
import com.bachcter.velocityconduit.i18n.Hint;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** M43d: the actions that hold lists of actions: their fields, and how they are read. */
final class FlowParser {
   static final String ACTIONS = "actions";
   static final String BRANCHES = "branches";
   static final String ELSE = "else";
   static final String WEIGHT = "weight";
   static final String OTHERWISE = "otherwise";
   static final String EVERY = "every";
   static final String WHILE = "while";
   static final String UNTIL = "until";
   static final int MAX_BRANCHES = ActionParser.MAX_BRANCHES;
   static final int MAX_WEIGHT = 1_000_000;
   private static final EnumSet<ActionTypeRegistry.Scope> EVERYWHERE = EnumSet.allOf(ActionTypeRegistry.Scope.class);

   private FlowParser() {
   }

   static void register(ActionTypeRegistry.Builder builder) {
      builder.add(new ActionTypeRegistry.Type("choose", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required(BRANCHES, "each with if (conditions) and actions; the first one whose conditions hold runs").of(FieldKind.BRANCHES),
            ActionTypeRegistry.Field.optional(ELSE, "actions that run when none of them does").of(FieldKind.ACTIONS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> choose(fields, parameters, proxyWide, at, problems)).withPreview("flow", false)
         .shown("Choose", "Looks at conditions and runs one of several lists of actions: the first whose conditions hold.")
         .withExample("- type: choose\n  branches:\n    - if:\n        - permission: network.vip\n      actions:\n        - type: message\n          message: \"<gold>Welcome back, VIP!\"\n  else:\n    - type: message\n      message: \"<gray>Welcome back!\""));
      builder.add(new ActionTypeRegistry.Type("random", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.required(BRANCHES, "each with actions and a weight (default 1): one of them runs, one with twice the weight twice as often").of(FieldKind.BRANCHES)),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> random(fields, parameters, at, problems)).withPreview("flow", false)
         .shown("By chance", "Runs one of several lists of actions, drawn anew each time.")
         .withExample("- type: random\n  branches:\n    - weight: 9\n      actions:\n        - type: message\n          message: \"<gray>Nothing this time.\"\n    - weight: 1\n      actions:\n        - type: message\n          message: \"<gold>You have won!\""));
      builder.add(new ActionTypeRegistry.Type("repeat", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.optional("times", "how often: a number, or an argument that holds one; without it, for good").withPlaceholders().of(FieldKind.NUMBER).inSummary("x "),
            ActionTypeRegistry.Field.optional(WHILE, "conditions: it goes on as long as they hold").of(FieldKind.CONDITION_TREE),
            ActionTypeRegistry.Field.optional(EVERY, "the pause between two turns, e.g. 1s").inSummary(),
            ActionTypeRegistry.Field.required(ACTIONS, "what runs in every turn; its texts can use %turn% and %turns_left%").of(FieldKind.ACTIONS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> repeat(fields, parameters, proxyWide, at, problems)).withPreview("flow", false)
         .shown("Repeat", "Runs a list of actions again and again: so many times, as long as conditions hold, or for good.")
         .withExample("- type: repeat\n  times: 3\n  every: 1s\n  actions:\n    - type: title\n      title: \"<gold>%turns_left%\""));
      builder.add(new ActionTypeRegistry.Type("for_each", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required("players", "for whom: everyone, server, server:NAME, permission:NODE, or an argument that holds a player's name").inSummary("-> ")
               .offering(FieldOffer.PLAYERS),
            ActionTypeRegistry.Field.optional("matching", "conditions: only those players for whom they hold").of(FieldKind.CONDITION_TREE),
            ActionTypeRegistry.Field.optional(EVERY, "the pause before the next player begins, e.g. 1s (default: all at once)"),
            ActionTypeRegistry.Field.required(ACTIONS, "what runs for each of them, as if they had started it; %started_by% is who did").of(FieldKind.ACTIONS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> forEach(fields, parameters, proxyWide, at, problems)).withPreview("flow", false)
         .shown("For each player", "Runs a list of actions once for each of several players, with their own name, server and variables.")
         .withExample("- type: for_each\n  players: everyone\n  matching:\n    - permission: network.staff\n  actions:\n    - type: message\n      message: \"<yellow>%player_name%, %started_by% needs you\""));
      builder.add(new ActionTypeRegistry.Type("wait_for", EVERYWHERE,
         List.of(
            ActionTypeRegistry.Field.required(UNTIL, "conditions: the next action waits until they hold").of(FieldKind.CONDITION_TREE),
            ActionTypeRegistry.Field.optional("within", "how long it waits at most, e.g. 30s; then the list ends (default: however long it takes)").inSummary(),
            ActionTypeRegistry.Field.optional(OTHERWISE, "actions that run when that time is over").of(FieldKind.ACTIONS)
         ),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> waitFor(fields, parameters, proxyWide, at, problems)).withPreview("flow", false)
         .shown("Wait until", "Goes on once conditions hold, for example when the player has reached another server.")
         .withExample("- type: wait_for\n  until:\n    - server: survival\n  within: 30s\n  otherwise:\n    - type: message\n      message: \"<red>That took too long.\""));
      builder.add(new ActionTypeRegistry.Type("stop", EVERYWHERE,
         List.of(ActionTypeRegistry.Field.optional("what", "all (default), repeat for the repeat it stands in, or turn for this turn of it").inSummary()
            .offering(FieldOffer.of("all", "Everything", "repeat", "This repeat", "turn", "This turn"))),
         (fields, parameters, allowRunTrigger, proxyWide, at, problems) -> stop(fields, at, problems)).withPreview("flow", false)
         .shown("Stop", "Ends here: nothing after it runs. Inside a repeat it can end only the repeat or the turn.")
         .withExample("- type: stop"));
   }

   private static Action choose(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      List<Map<String, Object>> given = branches(fields, at, problems);
      if (given == null) {
         return null;
      }

      int errors = problems.errors();
      List<ChooseAction.Branch> branches = new ArrayList<>();
      for (int index = 1; index <= given.size(); index++) {
         Map<String, Object> branch = given.get(index - 1);
         ActionLocation place = branch(at, index);
         ActionParser.warnUnknown(branch, Set.of(ActionTypeRegistry.IF, ACTIONS), Set.of(), place, problems);
         ActionCheck check = null;
         if (none(branch.get(ActionTypeRegistry.IF))) {
            problems.error(place.where(), Text.of("diag.actionParser.branchNeedsIf"), Diagnostic.of(Diagnostic.Codes.FIELD_MISSING, at.path(BRANCHES + "." + index + "." + ActionTypeRegistry.IF), at.inside().outermost(), at.kind()));
         } else {
            check = ActionParser.check(branch, ActionTypeRegistry.IF, proxyWide, place, problems);
         }

         ActionSequence list = ActionParser.inner(branch.get(ACTIONS), BRANCHES + "." + index + "." + ACTIONS, "branch " + index, false, parameters, null, false, at, problems);
         branches.add(new ChooseAction.Branch(check, list));
      }

      ActionSequence otherwise = ActionParser.inner(fields.get(ELSE), ELSE, ELSE, false, parameters, null, false, at, problems);
      return problems.errors() > errors ? null : new ChooseAction(branches, fields.get(ELSE) == null ? null : otherwise);
   }

   private static Action random(Map<String, Object> fields, List<CommandParameter> parameters, ActionLocation at, Problems problems) {
      List<Map<String, Object>> given = branches(fields, at, problems);
      if (given == null) {
         return null;
      }

      int errors = problems.errors();
      List<RandomAction.Branch> branches = new ArrayList<>();
      for (int index = 1; index <= given.size(); index++) {
         Map<String, Object> branch = given.get(index - 1);
         ActionLocation place = branch(at, index);
         ActionParser.warnUnknown(branch, Set.of(WEIGHT, ACTIONS), Set.of(), place, problems);
         Object raw = branch.get(WEIGHT);
         String text = raw == null ? "1" : ActionParser.scalar(raw);
         int weight = text != null && text.matches("\\d{1,7}") ? Integer.parseInt(text) : 0;
         if (weight < 1 || weight > MAX_WEIGHT) {
            problems.error(place.where(), Text.of("diag.actionParser.weight", "max", MAX_WEIGHT, "raw", raw), Diagnostic.of(Diagnostic.Codes.FIELD_INVALID_VALUE, at.path(BRANCHES + "." + index + "." + WEIGHT), at.inside().outermost(), at.kind()));
         }

         ActionSequence list = ActionParser.inner(branch.get(ACTIONS), BRANCHES + "." + index + "." + ACTIONS, "branch " + index, false, parameters, null, false, at, problems);
         branches.add(new RandomAction.Branch(weight, list));
      }

      return problems.errors() > errors ? null : new RandomAction(branches);
   }

   private static Action repeat(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      Object raw = fields.get("times");
      String times = raw == null ? null : ActionParser.scalar(raw);
      if (raw != null && (times == null || times.indexOf('%') < 0 && !times.matches("0*[1-9]\\d{0,17}"))) {
         problems.error(at.where(), Text.of("diag.actionParser.times", "raw", raw), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "times"));
      } else if (times != null) {
         if (proxyWide) {
            CommandValidator.rejectPlayerPlaceholders(times, "times", at.where(), problems);
         }
         CommandValidator.warnUnknownPlaceholders(times, parameters, "times", at.where(), problems);
      }

      ActionCheck check = none(fields.get(WHILE)) ? null : ActionParser.check(fields, WHILE, proxyWide, at, problems);
      long every = pause(fields, EVERY, at, problems);
      ActionSequence list = ActionParser.inner(fields.get(ACTIONS), ACTIONS, "", true, with(parameters, RepeatAction.VALUES), true, false, at, problems);
      return problems.errors() > errors ? null : new RepeatAction(times, parameters, check, every, list);
   }

   private static Action forEach(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      Recipients players = Recipients.read(fields.get("players"), "players", parameters, proxyWide, at, problems);
      ActionCheck matching = none(fields.get("matching")) ? null : ActionParser.check(fields, "matching", false, at, problems);
      long every = pause(fields, EVERY, at, problems);
      ActionSequence list = ActionParser.inner(fields.get(ACTIONS), ACTIONS, "", true, with(parameters, ForEachAction.VALUES), false, true, at, problems);
      return problems.errors() > errors ? null : new ForEachAction(players, matching, every, list);
   }

   private static Action waitFor(Map<String, Object> fields, List<CommandParameter> parameters, boolean proxyWide, ActionLocation at, Problems problems) {
      int errors = problems.errors();
      ActionCheck until = null;
      if (none(fields.get(UNTIL))) {
         problems.error(at.where(), Text.of("diag.actionParser.missingRequiredField", "key", UNTIL), at.diagnostic(Diagnostic.Codes.FIELD_MISSING, UNTIL));
      } else {
         until = ActionParser.check(fields, UNTIL, proxyWide, at, problems);
      }

      long within = pause(fields, "within", at, problems);
      ActionSequence otherwise = ActionParser.inner(fields.get(OTHERWISE), OTHERWISE, OTHERWISE, false, parameters, null, false, at, problems);
      if (within == 0L && !none(fields.get(OTHERWISE)) && problems.errors() == errors) {
         problems.warn(at.where(), Text.of("diag.actionParser.otherwiseWithoutWithin"), at.diagnostic(Diagnostic.Codes.FIELD_UNKNOWN, OTHERWISE));
      }

      return problems.errors() > errors ? null : new WaitForAction(until, within, fields.get(OTHERWISE) == null ? null : otherwise);
   }

   private static Action stop(Map<String, Object> fields, ActionLocation at, Problems problems) {
      String text = ActionParser.optionalText(fields, "what", at, problems);
      StopAction.What what = text == null ? StopAction.What.ALL : null;
      for (StopAction.What one : StopAction.What.values()) {
         if (one.id.equalsIgnoreCase(text)) {
            what = one;
         }
      }

      if (what == null) {
         problems.error(at.where(), Text.of("diag.actionParser.stopWhat", "raw", text, "hint", Hint.of(text, Arrays.stream(StopAction.What.values()).map(one -> one.id).toList(), "diag.hint.label.values")),
            at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "what"));
         return null;
      }

      if (what != StopAction.What.ALL && !at.inside().loop()) {
         problems.error(at.where(), Text.of("diag.actionParser.stopNeedsRepeat", "what", what.id), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, "what"));
         return null;
      }

      return new StopAction(what);
   }

   // ---- what they share

   private static boolean none(Object raw) {
      return raw == null || raw instanceof List<?> list && list.isEmpty();
   }

   private static ActionLocation branch(ActionLocation at, int index) {
      return new ActionLocation(at.where() + " > branch " + index, index, at.kind(), at.path(BRANCHES), at.inside());
   }

   /** The branches as they stand there; null after reporting that there are none. */
   private static List<Map<String, Object>> branches(Map<String, Object> fields, ActionLocation at, Problems problems) {
      Object raw = fields.get(BRANCHES);
      if (none(raw) || !(raw instanceof List<?> list)) {
         problems.error(at.where(), Text.of("diag.actionParser.branches"), at.diagnostic(raw == null ? Diagnostic.Codes.FIELD_MISSING : Diagnostic.Codes.FIELD_INVALID_VALUE, BRANCHES));
         return null;
      }

      if (list.size() > MAX_BRANCHES) {
         problems.error(at.where(), Text.of("diag.actionParser.tooManyBranches", "count", list.size(), "max", MAX_BRANCHES), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, BRANCHES));
         return null;
      }

      List<Map<String, Object>> all = new ArrayList<>();
      for (Object one : list) {
         Map<String, Object> branch = ActionParser.asFields(one);
         if (branch == null) {
            problems.error(at.where() + " > branch " + (all.size() + 1), Text.of("diag.actionParser.branches"), at.diagnostic(Diagnostic.Codes.FIELD_INVALID_VALUE, BRANCHES + "." + (all.size() + 1)));
            return null;
         }
         all.add(branch);
      }

      return all;
   }

   /** A duration in milliseconds; 0 when it is not there. */
   private static long pause(Map<String, Object> fields, String key, ActionLocation at, Problems problems) {
      Duration given = fields.get(key) == null ? null : ActionParser.duration(fields.get(key), key, at, problems);
      return given == null ? 0L : given.toMillis();
   }

   static List<CommandParameter> with(List<CommandParameter> parameters, List<CommandParameter> more) {
      List<CommandParameter> all = new ArrayList<>(more);
      parameters.stream().filter(one -> more.stream().noneMatch(own -> own.name.equals(one.name))).forEach(all::add);
      return List.copyOf(all);
   }
}
