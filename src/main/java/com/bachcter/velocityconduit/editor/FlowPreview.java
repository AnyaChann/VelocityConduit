package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionNames;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.FlowAction;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.CommandWays;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * M8-F1 static Execution Flow Preview: it analyses a validated draft and describes its possible control flow
 * <b>without executing any action</b>.
 *
 * <p>The description is derived from the models the real loader builds ({@link DraftValidator#parse}) and the draft's
 * own YAML tree. It never calls an action's {@code run}, never touches a scheduler, and never reads live proxy state.
 * Because there is no runtime context, branches that depend on a player, server, permission, authentication or proxy
 * fact are reported as {@link Result#UNKNOWN}; command executions are reported as {@link Result#NOT_SIMULATED}, and a
 * {@code player_command} with {@code runs-on: backend} is specifically called out because the proxy cannot observe the
 * backend result. Chains are walked as a bounded graph using the project's {@link ChainSettings} limits, so an
 * unbounded loop is never expanded indefinitely.
 */
public final class FlowPreview {
   /** Explicit result states. {@code null} on a {@link Line} means "descriptive step, no pass/fail claim". */
   public enum Result {
      PASS,
      FAIL,
      UNKNOWN,
      NOT_SIMULATED
   }

   /** One rendered line of the flow. {@code depth} is an indentation level for the chat renderer. */
   public record Line(int depth, Text message, Result result) {
      public Line(int depth, Text message) {
         this(depth, message, null);
      }

      /** The line's text in English. */
      public String text() {
         return this.message.english();
      }

      /** The line with its result tag, e.g. {@code [UNKNOWN] message ...}. */
      public String render() {
         return this.render(LanguageCatalog.DEFAULT_LANGUAGE);
      }

      /** The line with its result tag in {@code language}. */
      public String render(String language) {
         String indent = "  ".repeat(Math.max(0, this.depth));
         String text = this.message.render(language);
         return this.result == null ? indent + text : indent + "[" + Messages.format(language, "preview.state." + this.result.name()) + "] " + text;
      }
   }

   /**
    * The whole preview.
    *
    * @param validated  false when the draft does not parse; then {@code lines} explains why and nothing else is shown
    * @param lines      the ordered flow
    * @param warnings   unresolved references, loops and limit notes, in the order they were found
    */
   public record Preview(
      DraftTarget.Kind kind, String name, String file, int revision, boolean validated, List<Line> lines, List<Text> warningTexts
   ) {
      public Preview {
         lines = List.copyOf(lines);
         warningTexts = List.copyOf(warningTexts);
      }

      /** The warnings in English. */
      public List<String> warnings() {
         return this.warningTexts.stream().map(Text::english).toList();
      }

      public List<String> render() {
         return this.render(LanguageCatalog.DEFAULT_LANGUAGE);
      }

      public List<String> render(String language) {
         List<String> out = new ArrayList<>();
         out.add(this.name);
         for (Line line : this.lines) {
            out.add(line.render(language));
         }

         if (!this.warningTexts.isEmpty()) {
            out.add(Messages.format(language, "preview.warnings"));
            for (Text warning : this.warningTexts) {
               out.add("  ! " + warning.render(language));
            }
         }

         return out;
      }
   }

   private FlowPreview() {
   }

   /**
    * Builds a static preview of the definition the draft produces.
    *
    * @param baseText the file text captured at open (used only to name a brand-new/renamed definition); may be null
    */
   public static Preview preview(DraftValidator.Context context, DraftTarget target, YamlDocument document, int revision, String baseText) {
      DraftValidator.Parsed parsed = DraftValidator.parse(context, target, document);
      List<Text> warnings = new ArrayList<>();
      if (parsed.problems().hasErrors()) {
         List<Line> lines = new ArrayList<>();
         lines.add(new Line(0, Text.of("preview.flow.notValid"), Result.FAIL));
         for (var entry : parsed.problems().entries()) {
            lines.add(new Line(1, Messages.text(entry), entry.level() == com.bachcter.velocityconduit.util.Problems.Level.ERROR ? Result.FAIL : Result.UNKNOWN));
         }

         return new Preview(target.kind(), target.name(), target.sourceName(), revision, false, lines, warnings);
      }

      String name = resolveName(document, baseText, target);
      Section section = DraftRoutes.section(document, target.kind(), name);

      if (target.kind() == DraftTarget.Kind.COMMAND) {
         return commandPreview(target, revision, parsed, name, section, warnings);
      }

      return triggerPreview(target, revision, parsed, name, section, context.chain(), warnings);
   }

   // ---- command --------------------------------------------------------------------------------------

   private static Preview commandPreview(
      DraftTarget target, int revision, DraftValidator.Parsed parsed, String name, Section section, List<Text> warnings
   ) {
      List<Line> lines = new ArrayList<>();
      BaseCommand command = name == null ? null : findCommand(parsed.commands(), name);
      if (command == null) {
         lines.add(new Line(0, Text.of("preview.flow.commandDisabled", "name", name), Result.FAIL));
         return new Preview(DraftTarget.Kind.COMMAND, name, target.sourceName(), revision, true, lines, warnings);
      }

      CommandType type = command.type;
      lines.add(new Line(0, Text.of("preview.flow.commandHeader", "name", command.name, "type", type == null ? "?" : type.getType().toLowerCase(Locale.ROOT))));
      lines.add(new Line(0, Text.of("preview.flow.usage", "usage", command.command.startsWith("/") ? command.command.substring(1) : command.command)));
      if (!command.parameters.isEmpty()) {
         List<String> params = new ArrayList<>();
         for (CommandParameter parameter : command.parameters) {
            params.add(parameter.name + ":" + parameter.type);
         }

         lines.add(new Line(0, Text.of("preview.flow.arguments", "list", String.join(", ", params))));
      }

      addWay(lines, 0, command, section, section, warnings);
      return new Preview(DraftTarget.Kind.COMMAND, command.name, target.sourceName(), revision, true, lines, warnings);
   }

   /** What happens when a command is typed one way, then the other ways and what is below it. @param whole the whole command as it is written */
   private static void addWay(List<Line> lines, int depth, BaseCommand command, Section whole, Section section, List<Text> warnings) {
      CommandType type = command.type;
      Action action = command.action();
      if (action instanceof ActionSequence sequence && command.acts()) {
         lines.add(new Line(depth, Text.of("preview.flow.actions")));
         addSteps(lines, depth + 1, sequence, entries(section, "actions"), warnings);
         if (command.rules().onFailure() != null) {
            lines.add(new Line(depth, Text.of("preview.flow.onFailure")));
            addSteps(lines, depth + 1, command.rules().onFailure(), entries(section, "on_failure"), warnings);
         }

         if (command.rules().onError() != null) {
            lines.add(new Line(depth, Text.of("preview.flow.onError")));
            addSteps(lines, depth + 1, command.rules().onError(), entries(section, "on_error"), warnings);
         }
      } else if (type == CommandType.CONSOLE_COMMAND) {
         lines.add(new Line(depth, Text.of("preview.flow.toRunSteps")));
         addConsoleSteps(lines, depth + 1, section, warnings);
      } else if (action != null && command.acts()) {
         lines.add(new Line(depth, Text.of("preview.flow.action", "name", type == null ? ActionNames.describe(action) : type.getType().toLowerCase(Locale.ROOT)), Result.NOT_SIMULATED));
      } else if (command.usages().isEmpty() && command.children().isEmpty()) {
         lines.add(new Line(depth, Text.of("preview.flow.noAction")));
      }

      for (List<BaseCommand> below : List.of(command.usages(), command.children())) {
         for (BaseCommand one : below) {
            lines.add(new Line(depth, Text.of("preview.flow.commandWay", "usage", CommandWays.line(one, "/" + one.path()))));
            addWay(lines, depth + 1, one, whole, whole == null ? null : CommandParts.section(whole, CommandParts.of(one)), warnings);
         }
      }
   }

   private static List<Map<String, Object>> entries(Section section, String key) {
      return ActionLists.readList(section == null ? null : section.get(key));
   }

   // ---- trigger --------------------------------------------------------------------------------------

   private static Preview triggerPreview(
      DraftTarget target, int revision, DraftValidator.Parsed parsed, String name, Section section, ChainSettings chain, List<Text> warnings
   ) {
      List<Line> lines = new ArrayList<>();
      Trigger trigger = name == null ? null : parsed.triggers().find(name);
      if (trigger == null) {
         lines.add(new Line(0, Text.of("preview.flow.triggerDisabled", "name", name), Result.FAIL));
         return new Preview(DraftTarget.Kind.TRIGGER, name, target.sourceName(), revision, true, lines, warnings);
      }

      List<String> events = new ArrayList<>();
      for (TriggerType type : trigger.on()) {
         events.add(type.id);
      }

      lines.add(new Line(0, Text.of("preview.flow.triggerHeader", "name", trigger.name())));
      lines.add(new Line(0, Text.of("preview.flow.events", "list", String.join(", ", events))));
      lines.add(new Line(0, Text.of("preview.flow.scope", "scope", Text.of(trigger.proxyWide() ? "preview.scope.proxy" : "preview.scope.player"))));
      addLimits(lines, trigger);

      addConditions(lines, section, trigger, warnings);
      addChain(lines, parsed.triggers(), trigger, chain, warnings);

      lines.add(new Line(0, Text.of("preview.flow.actions")));
      addSteps(lines, 1, trigger.actions(), ActionLists.readList(section == null ? null : section.get("actions")), warnings);

      if (trigger.onFailure() != null) {
         lines.add(new Line(0, Text.of("preview.flow.onFailure")));
         addSteps(lines, 1, trigger.onFailure(), ActionLists.readList(section == null ? null : section.get("on_failure")), warnings);
      }

      if (trigger.onError() != null) {
         lines.add(new Line(0, Text.of("preview.flow.onError")));
         addSteps(lines, 1, trigger.onError(), ActionLists.readList(section == null ? null : section.get("on_error")), warnings);
      }

      return new Preview(DraftTarget.Kind.TRIGGER, trigger.name(), target.sourceName(), revision, true, lines, warnings);
   }

   private static void addLimits(List<Line> lines, Trigger trigger) {
      List<String> parts = new ArrayList<>();
      if (trigger.everyMillis() > 0) {
         parts.add("every " + formatDelay(trigger.everyMillis()) + (trigger.startOnJoin() ? " (start: join)" : ""));
      }

      if (trigger.schedule() != null) {
         parts.add("schedule " + trigger.schedule().times() + " " + trigger.schedule().zone().getId()
            + (trigger.schedule().days().isEmpty() ? "" : " " + trigger.schedule().days()));
      }

      if (trigger.cooldownMillis() > 0) {
         parts.add("cooldown " + formatDelay(trigger.cooldownMillis()));
      }

      if (trigger.maxTimes() > 0) {
         parts.add("max_times " + trigger.maxTimes());
      }

      if (trigger.whileRunning() != OneAtATime.Mode.TOGETHER) {
         parts.add(OneAtATime.FIELD + " " + trigger.whileRunning().id);
      }

      if (!parts.isEmpty()) {
         lines.add(new Line(0, Text.of("preview.flow.limits", "list", String.join(", ", parts))));
      }
   }

   private static void addConditions(List<Line> lines, Section section, Trigger trigger, List<Text> warnings) {
      Object rawConditions = section == null ? null : section.get("conditions");
      List<ConditionTree> conditions = rawConditions == null ? List.of() : ConditionTree.fromList(rawConditions);

      if (trigger.proxyWide()) {
         lines.add(new Line(0, Text.of("preview.flow.conditionsProxyWide")));
      } else if (conditions == null) {
         lines.add(new Line(0, Text.of("preview.flow.conditionsUnknownShape"), Result.UNKNOWN));
      } else if (conditions.isEmpty()) {
         lines.add(new Line(0, Text.of("preview.flow.conditionsAlways")));
      } else {
         lines.add(new Line(0, Text.of("preview.flow.conditions", "shape", ConditionTree.describe(conditions)), Result.UNKNOWN));
         lines.add(new Line(0, Text.of("preview.flow.conditionsNote"), Result.UNKNOWN));
      }

      if (trigger.proxyWide()) {
         Object rawProxy = section == null ? null : section.get("proxy_conditions");
         List<ConditionTree> proxy = rawProxy == null ? List.of() : ConditionTree.fromList(rawProxy);
         if (proxy == null) {
            lines.add(new Line(0, Text.of("preview.flow.proxyConditionsUnknownShape"), Result.UNKNOWN));
         } else if (proxy.isEmpty()) {
            lines.add(new Line(0, Text.of("preview.flow.proxyConditionsAlways")));
         } else {
            lines.add(new Line(0, Text.of("preview.flow.proxyConditions", "shape", ConditionTree.describe(proxy)), Result.UNKNOWN));
         }
      }
   }

   // ---- action steps ---------------------------------------------------------------------------------

   private static void addSteps(List<Line> lines, int depth, ActionSequence sequence, List<Map<String, Object>> entries, List<Text> warnings) {
      if (sequence == null) {
         lines.add(new Line(depth, Text.of("preview.none")));
         return;
      }

      List<ActionSequence.Step> steps = sequence.steps();
      if (steps.isEmpty()) {
         lines.add(new Line(depth, Text.of("preview.none")));
         return;
      }

      for (int index = 0; index < steps.size(); index++) {
         ActionSequence.Step step = steps.get(index);
         Map<String, Object> entry = index < entries.size() ? entries.get(index) : null;
         if (step.isDelay()) {
            lines.add(new Line(depth, Text.of("preview.flow.stepDelay", "number", index + 1, "delay", formatDelay(step.delayMillis()))));
            continue;
         }

         Action action = step.action();
         if (action instanceof RunTriggerAction call) {
            lines.add(new Line(depth, Text.of("preview.flow.stepRunTrigger", "number", index + 1, "target", call.target()), Result.UNKNOWN));
         } else if (action instanceof CommandAction command) {
            String mode = switch (command.mode()) {
               case CONSOLE -> "console_command";
               case PLAYER_PROXY -> "player_command (velocity)";
               case PLAYER_BACKEND -> "player_command (backend)";
            };
            Text note = Text.of(command.mode() == CommandAction.Mode.PLAYER_BACKEND
               ? "preview.flow.notSimulatedBackend"
               : "preview.flow.notSimulated");
            lines.add(new Line(depth, Text.of("preview.flow.stepCommand", "number", index + 1, "mode", mode, "command", command.command(), "note", note), Result.NOT_SIMULATED));
         } else {
            String detail = entry == null ? "" : ActionLists.describe(entry);
            lines.add(new Line(depth, Text.of("preview.flow.stepAction", "number", index + 1, "name", ActionNames.describe(action) + (detail == null || detail.isBlank() ? "" : " " + detail))));
         }

         if (step.to() != null) {
            lines.add(new Line(depth + 1, Text.of("preview.dry.to", "who", step.to().text())));
         }

         if (step.check() != null) {
            List<ConditionTree> shape = entry == null ? null : ConditionTree.fromList(entry.get("if"));
            lines.add(new Line(depth + 1, Text.of("preview.dry.maybe", "shape", shape == null ? "?" : ConditionTree.describe(shape)), Result.UNKNOWN));
         }

         if (action instanceof FlowAction flow) {
            for (FlowAction.Part part : flow.parts()) {
               Object raw = part.number() > 0 && entry != null ? ActionLists.branch(entry, part.key(), part.number()).get("if") : null;
               List<ConditionTree> shape = raw == null ? null : ConditionTree.fromList(raw);
               lines.add(new Line(depth + 1, flow.runsWhenPressed()
                  ? DryRun.pressedText(part, part.number() > 0 && entry != null ? ActionLists.branch(entry, part.key(), part.number()) : Map.of())
                  : DryRun.partText(flow, part, shape == null ? "" : ConditionTree.describe(shape))));
               addSteps(lines, depth + 2, part.list(), entry == null ? List.of() : ActionLists.inside(entry, part.key(), part.number()), warnings);
            }
         }
      }
   }

   private static void addConsoleSteps(List<Line> lines, int depth, Section section, List<Text> warnings) {
      Section toRun = section == null || !section.isSection("to-run") ? null : section.getSection("to-run");
      if (toRun == null) {
         lines.add(new Line(depth, Text.of("preview.none")));
         return;
      }

      for (String key : toRun.getRoutesAsStrings(false)) {
         if (!toRun.isSection(key)) {
            continue;
         }

         Section step = toRun.getSection(key);
         String executesOn = scalar(step.get("executes-on"));
         String runsOn = scalar(step.get("runs-on"));
         String command = scalar(step.get("command"));
         Text backend = Text.of("backend".equalsIgnoreCase(runsOn) ? "preview.flow.notSimulatedBackendStep" : "preview.flow.notSimulated");
         lines.add(new Line(depth, Text.of("preview.flow.consoleStep", "key", key, "executesOn", executesOn, "runsOn", runsOn, "command", command, "note", backend), Result.NOT_SIMULATED));
      }
   }

   // ---- chain (bounded) ------------------------------------------------------------------------------

   private static void addChain(List<Line> lines, TriggerSet set, Trigger root, ChainSettings chain, List<Text> warnings) {
      List<RunTriggerAction> calls = calls(root);
      if (calls.isEmpty()) {
         return;
      }

      lines.add(new Line(0, chain.isEndless() ? Text.of("preview.flow.chainEndless", "maxDepth", chain.maxDepth())
         : Text.of("preview.flow.chain", "maxDepth", chain.maxDepth(), "maxRuns", chain.maxRuns())));
      Set<String> visited = new LinkedHashSet<>();
      visited.add(key(root.name()));
      int[] budget = {chain.isEndless() ? Integer.MAX_VALUE : chain.maxRuns()};
      walkChain(lines, set, root.name(), 1, chain, visited, budget, warnings, 1);
   }

   private static void walkChain(
      List<Line> lines,
      TriggerSet set,
      String from,
      int depth,
      ChainSettings chain,
      Set<String> visited,
      int[] budget,
      List<Text> warnings,
      int level
   ) {
      Trigger caller = set.find(from);
      if (caller == null) {
         return;
      }

      for (RunTriggerAction call : calls(caller)) {
         String targetName = call.target();
         String targetKey = key(targetName);
         Trigger target = set.find(targetName);

         if (target == null || !target.listensToChain()) {
            Text reason = Text.of(target == null ? "preview.chain.missing" : "preview.chain.noChainEvent");
            lines.add(new Line(depth, Text.of("preview.chain.unresolved", "target", targetName, "reason", reason), Result.FAIL));
            warnings.add(Text.of("preview.flow.warnUnresolved", "target", targetName, "reason", reason));
            continue;
         }

         if (level + 1 > chain.maxDepth()) {
            lines.add(new Line(depth, Text.of("preview.chain.beyondDepth", "target", targetName, "maxDepth", chain.maxDepth()), Result.FAIL));
            warnings.add(Text.of("preview.flow.warnDepth", "from", from, "maxDepth", chain.maxDepth()));
            continue;
         }

         if (visited.contains(targetKey)) {
            lines.add(new Line(depth, Text.of("preview.flow.chainLoop", "target", targetName), Result.UNKNOWN));
            continue;
         }

         if (lines.size() >= DryRun.MOST_LINES) {
            lines.add(new Line(depth, Text.of("preview.chain.notFollowed", "target", targetName), Result.UNKNOWN));
            warnings.add(Text.of("preview.chain.warnNotFollowed"));
            return;
         }

         if (budget[0] <= 0) {
            lines.add(new Line(depth, Text.of("preview.chain.stoppedRuns", "target", targetName, "maxRuns", chain.maxRuns()), Result.UNKNOWN));
            warnings.add(Text.of("preview.chain.warnRuns", "maxRuns", chain.maxRuns()));
            return;
         }

         budget[0]--;
         visited.add(targetKey);
         lines.add(new Line(depth, Text.of("preview.chain.call", "target", targetName)));
         walkChain(lines, set, target.name(), depth + 1, chain, visited, budget, warnings, level + 1);
      }
   }

   private static List<RunTriggerAction> calls(Trigger trigger) {
      return trigger.actions() == null ? List.of() : trigger.actions().callsByItself();
   }

   // ---- helpers --------------------------------------------------------------------------------------

   private static BaseCommand findCommand(List<BaseCommand> commands, String name) {
      for (BaseCommand command : commands) {
         if (command.name != null && command.name.equalsIgnoreCase(name)) {
            return command;
         }
      }

      return null;
   }

   /**
    * The name the draft defines. Normally the target name; a rename moves the section, so fall back to the single
    * top-level section the draft has that the base text does not.
    */
   private static String resolveName(YamlDocument document, String baseText, DraftTarget target) {
      String targetName = target.name();
      Section definitions = DraftRoutes.definitions(document, target.kind());
      if (targetName != null && definitions.isSection(targetName)) {
         return targetName;
      }

      Set<String> base = new LinkedHashSet<>();
      if (baseText != null && !baseText.isBlank()) {
         try {
            YamlDocument baseDocument = DraftDocuments.load(baseText);
            base.addAll(DraftRoutes.definitions(baseDocument, target.kind()).getRoutesAsStrings(false));
         } catch (Exception ignored) {
            // treated as no base
         }
      }

      List<String> candidates = new ArrayList<>();
      for (String key : definitions.getRoutesAsStrings(false)) {
         if (definitions.isSection(key) && !base.contains(key)) {
            candidates.add(key);
         }
      }

      if (candidates.size() == 1) {
         return candidates.get(0);
      }

      return targetName;
   }

   static String formatDelay(long millis) {
      return DurationParser.write(millis);
   }

   private static String scalar(Object raw) {
      return raw == null ? "" : String.valueOf(raw).trim();
   }

   private static String key(String name) {
      return name == null ? "" : name.toLowerCase(Locale.ROOT);
   }
}
