package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionNames;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.actions.ServerShortcutAction;
import com.bachcter.velocityconduit.actions.SoundAction;
import com.bachcter.velocityconduit.actions.VisibleAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.types.commands.AliasCommand;
import com.bachcter.velocityconduit.types.commands.ConsoleCommand;
import com.bachcter.velocityconduit.types.commands.ServerCommand;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * M40b: what <i>Show me</i> plays for one player: the part of a definition that can be seen or heard, and what is left out
 * because it would really happen. It is read by the same parser a reload uses, from a draft or from the saved file, and
 * whether the definition is switched on, its conditions and its limits do not matter: nothing of them is asked or changed.
 */
public final class ShowPlan {
   /** Longer waits are cut to this, so a preview is not something to sit through. */
   public static final long MAX_WAIT = 5_000L;
   /** What stays longer on the screen is taken away after this. */
   public static final long MAX_SHOWN = 10_000L;

   /**
    * One thing that is shown, or a wait.
    *
    * @param type   the action type as in the file ({@code title}, {@code delay})
    * @param action what is shown; null for a wait
    * @param millis how long the wait is, or how long the thing stays on the screen, as written; 0 when it does not say
    */
   public record Step(String type, VisibleAction action, long millis) {
      public boolean isWait() {
         return this.action == null;
      }

      /** The time the preview gives it. */
      public long previewMillis() {
         return Math.min(this.millis, this.isWait() ? MAX_WAIT : MAX_SHOWN);
      }

      public boolean cut() {
         return this.millis > this.previewMillis();
      }
   }

   /** Something that is not played: its action type and, when there is one, the line that names it. */
   public record LeftOut(String type, String line) {
   }

   private final String name;
   private final String part;
   private final List<String> parts;
   private final List<Step> steps;
   private final List<LeftOut> leftOut;
   private final List<String> examples;
   private final Function<String, Function<String, String>> values;

   private ShowPlan(String name, String part, List<String> parts, Reading read, List<String> examples, Function<String, Function<String, String>> values) {
      this.name = name;
      this.part = part;
      this.parts = List.copyOf(parts);
      this.steps = List.copyOf(read.steps);
      this.leftOut = List.copyOf(read.leftOut);
      this.examples = List.copyOf(examples);
      this.values = values;
   }

   public String name() {
      return this.name;
   }

   /** The subcommand this is the plan of; "" for the command itself and for a trigger. */
   public String part() {
      return this.part;
   }

   /** The subcommands that can be shown as well. */
   public List<String> parts() {
      return this.parts;
   }

   public List<Step> steps() {
      return this.steps;
   }

   public List<LeftOut> leftOut() {
      return this.leftOut;
   }

   /** The values only a real run knows and this preview fills with {@code <their name>}. */
   public List<String> examples() {
      return this.examples;
   }

   /** What stands for a value of the run when {@code viewer} is shown it. */
   public Function<String, String> valuesFor(String viewer) {
      return this.values.apply(viewer);
   }

   /** Why there is no plan. */
   public static final class NotShown extends Exception {
      private final transient Text text;

      NotShown(Text text) {
         super(text.english());
         this.text = text;
      }

      public Text text() {
         return this.text;
      }
   }

   /**
    * @param part the subcommand to show, or null or "" for the definition itself
    * @param line names one action of a list as the editor does (its command, its server ...)
    */
   public static ShowPlan of(
      DraftValidator.Context context, DraftTarget target, YamlDocument document, String baseText, String part, Function<Map<String, Object>, String> line
   ) throws Exception {
      String name = DryRun.resolveName(document, baseText, target);
      // a copy: showing something must not change the draft it is read from
      YamlDocument copy = DraftDocuments.load(document.dump());
      Section section = name == null ? null : DraftRoutes.section(copy, target.kind(), name);
      if (section == null) {
         throw new NotShown(Text.of("diag.show.missing"));
      }

      section.set("enabled", true);
      return target.kind() == DraftTarget.Kind.COMMAND
         ? command(context, target, copy, name, section, part == null ? "" : part, line)
         : trigger(context, target, copy, name, section, line);
   }

   private static ShowPlan command(
      DraftValidator.Context context, DraftTarget target, YamlDocument copy, String name, Section section, String part, Function<Map<String, Object>, String> line
   ) throws NotShown {
      Section shown = section;
      List<String> parts = new ArrayList<>();
      if (section.isSection("subcommands")) {
         Section subcommands = section.getSection("subcommands");
         for (String key : subcommands.getRoutesAsStrings(false)) {
            if (subcommands.isSection(key)) {
               parts.add(key);
            }
         }
         if (parts.contains(part)) {
            shown = subcommands.getSection(part);
            shown.set("enabled", true);
         }
      }
      if (!part.isEmpty() && shown == section) {
         throw new NotShown(Text.of("diag.show.missing"));
      }

      // alone, so that a name or an alias another command has does not matter
      Section definitions = DraftRoutes.definitions(copy, target.kind());
      for (String key : definitions.getRoutesAsStrings(false)) {
         if (!key.equals(name)) {
            definitions.remove(key);
         }
      }
      CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(
         List.of(new ConfigManager.Source(target.sourceName(), definitions)), new Problems(), context.registries());
      BaseCommand command = parsed.commands().stream().filter(one -> one.name.equals(name)).findFirst().orElse(null);
      if (command != null && !part.isEmpty()) {
         command = parsed.subcommands().getOrDefault(name, List.of()).stream().filter(one -> one.name.equalsIgnoreCase(part)).findFirst().orElse(null);
      }
      if (command == null) {
         throw new NotShown(Text.of("diag.show.faulty"));
      }

      Reading read = new Reading(line, ActionLists.readList(shown.get("actions")));
      read.command(command);
      List<CommandParameter> parameters = command.parameters == null ? List.of() : command.parameters;
      return new ShowPlan(name, part, parts, read, read.examples(shown.get("message"), parameters.stream().filter(one -> !isPlayer(one)).map(one -> one.name).toList()),
         viewer -> value -> {
            for (CommandParameter parameter : parameters) {
               if (parameter.name.equals(value)) {
                  return isPlayer(parameter) ? viewer : "<" + value + ">";
               }
            }
            return "";
         });
   }

   private static boolean isPlayer(CommandParameter parameter) {
      return parameter.baseType().equalsIgnoreCase("player") || parameter.name.equals("otherPlayer");
   }

   private static ShowPlan trigger(
      DraftValidator.Context context, DraftTarget target, YamlDocument copy, String name, Section section, Function<Map<String, Object>, String> line
   ) throws NotShown {
      Trigger trigger = DraftValidator.parse(context, target, copy).triggers().find(name);
      if (trigger == null || !target.sourceName().equalsIgnoreCase(trigger.file())) {
         throw new NotShown(Text.of("diag.show.faulty"));
      }

      Reading read = new Reading(line, ActionLists.readList(section.get("actions")));
      read.sequence(trigger.actions());
      Map<String, String> known = new LinkedHashMap<>();
      known.put("trigger", trigger.on().stream().findFirst().map(type -> type.id).orElse(""));
      known.put("first_join", String.valueOf(trigger.on().contains(TriggerType.FIRST_JOIN)));
      if (trigger.commands() != null && !trigger.commands().isEmpty()) {
         known.put("command", trigger.commands().get(0));
      }

      return new ShowPlan(name, "", List.of(), read, read.examples(null, eventValues(context, trigger).stream().filter(value -> !known.containsKey(value)).toList()),
         viewer -> value -> known.getOrDefault(value, "<" + value + ">"));
   }

   /** Every value a run of the trigger can carry: the plugin's own and those of its events. */
   private static List<String> eventValues(DraftValidator.Context context, Trigger trigger) {
      List<String> names = new ArrayList<>();
      for (CommandParameter parameter : trigger.proxyWide() ? ActionSlotRegistry.PROXY_TRIGGER_VARIABLES : ActionSlotRegistry.TRIGGER_VARIABLES) {
         names.add(parameter.name);
      }
      for (TriggerType type : trigger.on()) {
         var event = context.registries().events().find(type.id);
         if (event != null) {
            names.addAll(event.provides());
         }
      }
      return names.stream().distinct().toList();
   }

   /** Sorts a definition's actions into what is shown and what is left out. */
   private static final class Reading {
      private final Function<Map<String, Object>, String> line;
      private final List<Map<String, Object>> written;
      private final List<Step> steps = new ArrayList<>();
      private final List<LeftOut> leftOut = new ArrayList<>();
      private final StringBuilder texts = new StringBuilder();

      private Reading(Function<Map<String, Object>, String> line, List<Map<String, Object>> written) {
         this.line = line;
         this.written = written;
      }

      private void command(BaseCommand command) {
         Action action = command.action();
         if (command instanceof ConsoleCommand steps) {
            for (ConsoleCommandType step : steps.steps()) {
               boolean console = step.getExecutesOn() == ConsoleCommandType.ConsoleExecutesOn.CONSOLE;
               this.leftOut.add(new LeftOut(console ? "console_command" : "player_command", step.getCommand()));
            }
         } else if (command instanceof AliasCommand alias) {
            this.leftOut.add(new LeftOut("player_command", alias.runs()));
         } else if (action instanceof ServerShortcutAction shortcut) {
            for (Action one : shortcut.parts()) {
               this.one(one, one instanceof VisibleAction ? "" : ((ServerCommand)command).server().text());
            }
         } else if (action instanceof ActionSequence sequence) {
            this.sequence(sequence);
         } else if (action != null) {
            this.one(action, "");
         }

         if (command.sound != null && !command.sound.isBlank()) {
            // a command plays its sound as soon as it has run, which is before the first wait is over
            int at = 0;
            while (at < this.steps.size() && !this.steps.get(at).isWait()) {
               at++;
            }
            this.steps.add(at, new Step("sound", new SoundAction(command.sound, 1.0F, 1.0F), 0L));
         }
      }

      private void sequence(ActionSequence sequence) {
         // every written entry is one step, in the same order; the calls of 'then' follow them
         for (int index = 0; index < sequence.steps().size(); index++) {
            ActionSequence.Step step = sequence.steps().get(index);
            Map<String, Object> entry = index < this.written.size() ? this.written.get(index) : null;
            if (step.isDelay()) {
               this.steps.add(new Step("delay", null, step.delayMillis()));
            } else {
               this.one(step.action(), entry != null ? this.line.apply(entry) : step.action() instanceof RunTriggerAction call ? call.target() : "");
               if (entry != null && step.action() instanceof VisibleAction) {
                  this.texts.append(entry.values()).append('\n');
               }
            }
         }
         this.trimWaits();
      }

      private void one(Action action, String line) {
         String type = ActionNames.typeOf(action);
         if (action instanceof VisibleAction visible) {
            this.steps.add(new Step(type, visible, visible.shownMillis()));
         } else {
            this.leftOut.add(new LeftOut(type, line == null ? "" : line));
         }
      }

      /** Waits that nothing visible follows are nothing to wait for; two in a row (what stood between is left out) stay two. */
      private void trimWaits() {
         while (!this.steps.isEmpty() && this.steps.get(this.steps.size() - 1).isWait()) {
            this.steps.remove(this.steps.size() - 1);
         }
      }

      private List<String> examples(Object message, Collection<String> names) {
         String text = this.texts + String.valueOf(message);
         return Set.copyOf(names).stream().filter(name -> text.contains("%" + name + "%")).sorted().toList();
      }
   }
}
