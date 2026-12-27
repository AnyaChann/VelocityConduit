package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionNames;
import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.AnimationAction;
import com.bachcter.velocityconduit.actions.BroadcastAction;
import com.bachcter.velocityconduit.actions.LastingAction;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.actions.ServerShortcutAction;
import com.bachcter.velocityconduit.actions.SoundAction;
import com.bachcter.velocityconduit.actions.VisibleAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.schema.FieldKind;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.types.commands.AliasCommand;
import com.bachcter.velocityconduit.types.commands.ConsoleCommand;
import com.bachcter.velocityconduit.types.commands.ServerCommand;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Usefuls;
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
   /** An animation is played to its end, which is mostly what one wants to see of it, but not a countdown of an hour. */
   public static final long MAX_PLAYED = 60_000L;

   /**
    * One thing that is shown, or a wait.
    *
    * @param type   the action type as in the file ({@code title}, {@code delay})
    * @param action what is shown; null for a wait
    * @param millis how long the wait is, or how long the thing stays on the screen, as written; 0 when it does not say
    * @param fields what is written there, for a page that draws it; empty for a wait
    */
   public record Step(String type, VisibleAction action, long millis, Map<String, String> fields) {
      public boolean isWait() {
         return this.action == null;
      }

      /** The longest time a preview gives it. */
      public long limit() {
         return this.isWait() ? MAX_WAIT : this.action instanceof LastingAction ? MAX_PLAYED : MAX_SHOWN;
      }

      /** The time the preview gives it. */
      public long previewMillis() {
         return Math.min(this.millis, this.limit());
      }

      public boolean cut() {
         return this.millis > this.previewMillis();
      }

      /** M41: whether it is an animation that begins together with the next one, which starts them both. */
      public boolean joins() {
         return this.action instanceof AnimationAction animation && animation.animation() == null;
      }

      /** Whether a real run shows it to more than one player. */
      public boolean forOthers() {
         return this.action instanceof BroadcastAction || this.action instanceof AnimationAction animation && animation.forOthers();
      }
   }

   /** One entry of a list as the editor shows it: the line that names it, and its fields as text. */
   public record Written(String line, Map<String, String> fields) {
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
   private final List<String> filled;
   private final Function<String, Function<String, String>> values;

   private ShowPlan(
      String name, String part, List<String> parts, Reading read, List<String> filled, List<String> examples, Function<String, Function<String, String>> values
   ) {
      this.name = name;
      this.part = part;
      this.parts = List.copyOf(parts);
      this.steps = List.copyOf(read.steps);
      this.leftOut = List.copyOf(read.leftOut);
      this.examples = List.copyOf(examples);
      this.filled = List.copyOf(filled);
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

   /** M41: the same for every value of the run its texts have, for a page that draws them; the viewer's name is null. */
   public Map<String, String> filled() {
      Function<String, String> filled = this.values.apply(null);
      Map<String, String> out = new LinkedHashMap<>();
      this.filled.forEach(name -> out.put(name, filled.apply(name)));
      return out;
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
    * @param part    the subcommand to show, or null or "" for the definition itself
    * @param written one action of a list as the editor shows it
    */
   public static ShowPlan of(
      DraftValidator.Context context, DraftTarget target, YamlDocument document, String baseText, String part, Function<Map<String, Object>, Written> written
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
         ? command(context, target, copy, name, section, part == null ? "" : part, written)
         : trigger(context, target, copy, name, section, written);
   }

   /**
    * M41: a list that somebody is still making and that is in no definition yet. A value only a real run knows stands there
    * as {@code <its name>}.
    */
   public static ShowPlan of(DraftValidator.Context context, List<Map<String, Object>> list, Function<Map<String, Object>, Written> written) throws NotShown {
      List<CommandParameter> unknown = PlaceholderRegistry.references(list.toString()).stream()
         .filter(one -> one.argument() == null && !Usefuls.placeholders().isKnown(one.name())).map(PlaceholderRegistry.Reference::name).distinct()
         .map(name -> new CommandParameter(name, "string")).toList();
      Problems problems = new Problems();
      ActionSequence sequence = ActionParser.parse("", list, unknown, "", problems, false, List.of(), false, context.registries().actions());
      if (sequence == null) {
         throw new NotShown(problems.entries().stream().filter(one -> one.level() == Problems.Level.ERROR).findFirst().map(Problems.Entry::text).orElse(Text.of("diag.show.faulty")));
      }

      Reading read = new Reading(written, list);
      read.sequence(sequence);
      List<String> named = read.named(null, unknown.stream().map(one -> one.name).toList());
      return new ShowPlan("", "", List.of(), read, named, named, viewer -> value -> "<" + value + ">");
   }

   private static ShowPlan command(
      DraftValidator.Context context, DraftTarget target, YamlDocument copy, String name, Section section, String part, Function<Map<String, Object>, Written> written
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

      Reading read = new Reading(written, ActionLists.readList(shown.get("actions")));
      read.command(command, FieldCodec.display(FieldKind.MULTILINE_TEXT, shown.get("message")));
      List<CommandParameter> parameters = command.parameters == null ? List.of() : command.parameters;
      List<String> named = read.named(shown.get("message"), parameters.stream().map(one -> one.name).toList());
      Set<String> players = parameters.stream().filter(ShowPlan::isPlayer).map(one -> one.name).collect(java.util.stream.Collectors.toSet());
      return new ShowPlan(name, part, parts, read, named, named.stream().filter(one -> !players.contains(one)).toList(),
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
      DraftValidator.Context context, DraftTarget target, YamlDocument copy, String name, Section section, Function<Map<String, Object>, Written> written
   ) throws NotShown {
      Trigger trigger = DraftValidator.parse(context, target, copy).triggers().find(name);
      if (trigger == null || !target.sourceName().equalsIgnoreCase(trigger.file())) {
         throw new NotShown(Text.of("diag.show.faulty"));
      }

      Reading read = new Reading(written, ActionLists.readList(section.get("actions")));
      read.sequence(trigger.actions());
      Map<String, String> known = new LinkedHashMap<>();
      known.put("trigger", trigger.on().stream().findFirst().map(type -> type.id).orElse(""));
      known.put("first_join", String.valueOf(trigger.on().contains(TriggerType.FIRST_JOIN)));
      if (trigger.commands() != null && !trigger.commands().isEmpty()) {
         known.put("command", trigger.commands().get(0));
      }

      List<String> named = read.named(null, eventValues(context, trigger));
      return new ShowPlan(name, "", List.of(), read, named, named.stream().filter(value -> !known.containsKey(value)).toList(),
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
      private final Function<Map<String, Object>, Written> written;
      private final List<Map<String, Object>> list;
      private final List<Step> steps = new ArrayList<>();
      private final List<LeftOut> leftOut = new ArrayList<>();
      private final StringBuilder texts = new StringBuilder();

      private Reading(Function<Map<String, Object>, Written> written, List<Map<String, Object>> list) {
         this.written = written;
         this.list = list;
      }

      /** @param message the text of a command that has one instead of a list */
      private void command(BaseCommand command, String message) {
         Map<String, String> says = Map.of("message", message);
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
               this.one(one, one instanceof VisibleAction ? "" : ((ServerCommand)command).server().text(), says);
            }
         } else if (action instanceof ActionSequence sequence) {
            this.sequence(sequence);
         } else if (action != null) {
            this.one(action, "", says);
         }

         if (command.sound != null && !command.sound.isBlank()) {
            // a command plays its sound as soon as it has run, which is before the first wait is over
            int at = 0;
            while (at < this.steps.size() && !this.steps.get(at).isWait()) {
               at++;
            }
            this.steps.add(at, new Step("sound", new SoundAction(command.sound, 1.0F, 1.0F), 0L, Map.of("sound", command.sound)));
         }
      }

      private void sequence(ActionSequence sequence) {
         // every written entry is one step, in the same order; the calls of 'then' follow them
         for (int index = 0; index < sequence.steps().size(); index++) {
            ActionSequence.Step step = sequence.steps().get(index);
            Map<String, Object> entry = index < this.list.size() ? this.list.get(index) : null;
            if (step.isDelay()) {
               this.steps.add(new Step("delay", null, step.delayMillis(), Map.of()));
            } else {
               Written shown = entry != null ? this.written.apply(entry) : new Written(step.action() instanceof RunTriggerAction call ? call.target() : "", Map.of());
               this.one(step.action(), shown.line(), shown.fields());
               if (entry != null && step.action() instanceof VisibleAction) {
                  this.texts.append(entry.values()).append('\n');
               }
            }
         }
         this.trimWaits();
      }

      private void one(Action action, String line, Map<String, String> fields) {
         String type = ActionNames.typeOf(action);
         if (action instanceof VisibleAction visible) {
            this.steps.add(new Step(type, visible, visible.shownMillis(), fields));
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

      /** Those of the names that stand in a text which is shown. */
      private List<String> named(Object message, Collection<String> names) {
         String text = this.texts + String.valueOf(message);
         return Set.copyOf(names).stream().filter(name -> text.contains("%" + name + "%")).sorted().toList();
      }
   }
}
