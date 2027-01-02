package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionNames;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChooseAction;
import com.bachcter.velocityconduit.actions.FlowAction;
import com.bachcter.velocityconduit.actions.ForEachAction;
import com.bachcter.velocityconduit.actions.RandomAction;
import com.bachcter.velocityconduit.actions.RepeatAction;
import com.bachcter.velocityconduit.actions.StopAction;
import com.bachcter.velocityconduit.actions.WaitForAction;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.i18n.LanguageCatalog;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.triggers.Wants;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * M9-F2 S2: a <b>contextual dry run</b> of a trigger. It traces the path the trigger would take for the hypothetical
 * facts of a {@link DryRunContext} and describes every step <b>without executing anything</b>.
 *
 * <p>It reuses only pure models: {@link DryRunConditions} for the tri-state condition result, the parsed
 * {@link TriggerSet} the real loader builds, and the project's {@link ChainSettings} to bound a {@code run_trigger}
 * chain. It never calls an {@link Action}'s {@code run}, never touches a scheduler, never reads or writes a
 * {@code StateStore}, and never reaches for the proxy. Stateful limits ({@code cooldown}, {@code max_times}, a loop
 * counter) are only <em>described</em>; the dry run does not evaluate them and changes no counter.
 *
 * <p>The root trigger's hypothetical event is matched against its {@code on} first: a trigger that cannot fire for the
 * event is {@link State#FAIL} and traces no action. An absent event is {@link State#UNDETERMINED}: the conditions are
 * checked and one that refuses makes it {@link State#FAIL}, but no action is predicted. The event {@code chain} is
 * {@link State#NOT_SIMULATED} in the same way: it is a trigger type, not an
 * event that starts a trigger ({@code TriggerType.CHAIN}), and the runtime only enters a {@code chain} trigger through
 * a parent's {@code run_trigger}/{@code then} call, which the root dry run does not model. A {@code server_switch}
 * trigger with {@code from}/{@code to} filters is {@link State#NOT_SIMULATED} because the dry run models no server move.
 *
 * <p>An action is labelled {@link State#WOULD_EXECUTE} only after its trigger's conditions are known to pass.
 * If conditions are {@code UNKNOWN} or {@code NOT_SIMULATED}, action prediction stops rather than presenting a
 * conditional path as certain. Command actions are {@link State#NOT_SIMULATED} because the proxy cannot simulate them
 * (a {@code player_command} with {@code runs-on: backend} is called out specifically). A chained trigger is traced
 * recursively, bounded by
 * {@code chain.max-depth} and {@code chain.max-runs}. Cycle detection uses only the triggers on the current recursion
 * path (added on entry, removed on exit), so a real cycle is reported and stopped while two calls that converge on the
 * same trigger are not mistaken for one.
 */
public final class DryRun {
   /** A step outcome. {@code PASS}/{@code FAIL}/{@code UNKNOWN}/{@code NOT_SIMULATED} mirror the condition evaluator. */
   public enum State {
      PASS,
      FAIL,
      UNKNOWN,
      NOT_SIMULATED,
      /** The dry run cannot conclude: no hypothetical event was supplied, so whether the trigger fires is unknown. */
      UNDETERMINED,
      /** An action that would run for these hypothetical facts (it is never actually run). */
      WOULD_EXECUTE,
      /** A descriptive step with no pass/fail claim. */
      INFO
   }

   /**
    * One rendered line of the trace. {@code depth} is an indentation level for the chat renderer.
    *
    * @param action     M36e: the YAML entry of the action the line is about, for a view that draws it like the editor's
    *                   own rows; null on any other line, and when the raw entry is not at hand
    * @param conditions the raw condition list the line is about; null on any other line
    * @param asks       M44d: those of its conditions whose answer is not known or was supposed
    */
   public record Line(int depth, State state, Text message, Map<String, Object> action, Object conditions, List<DryRunConditions.Ask> asks) {
      public Line(int depth, State state, Text message, Map<String, Object> action, Object conditions) {
         this(depth, state, message, action, conditions, List.of());
      }

      /** A line about conditions. */
      static Line about(int depth, State state, Text message, Object raw, DryRunContext context) {
         boolean open = state != State.PASS && state != State.FAIL; // once it is settled, only what was supposed is of interest
         return new Line(depth, state, message, null, raw, DryRunConditions.asks(raw, context).stream().filter(ask -> open || ask.holds() != null).toList());
      }

      public Line(int depth, State state, Text message) {
         this(depth, state, message, null, null);
      }

      public Line(int depth, Text message) {
         this(depth, State.INFO, message);
      }

      /** The line's text in English. */
      public String text() {
         return this.message.english();
      }

      public String render() {
         return this.render(LanguageCatalog.DEFAULT_LANGUAGE);
      }

      public String render(String language) {
         String indent = "  ".repeat(Math.max(0, this.depth));
         String text = this.message.render(language);
         return this.state == State.INFO ? indent + text : indent + "[" + Messages.format(language, "preview.state." + this.state.name()) + "] " + text;
      }
   }

   /**
    * The whole trace.
    *
    * @param name   the trigger traced
    * @param match  the root trigger's outcome: the hypothetical event must match its {@code on}, then its conditions and
    *               any modeled server filters must pass. {@code PASS} means the modeled root checks pass; {@code FAIL}
    *               means a modeled check refuses it; {@code UNKNOWN}, {@code NOT_SIMULATED}, or {@code UNDETERMINED}
    *               means the dry run cannot make a definite action prediction
    * @param lines  the ordered path
    * @param notes  unresolved references, loops and limit notes, in the order they were found
    * @param ways   M43c: of a command that can be typed in several ways, each of them with what the line is to it
    */
   public record Trace(String name, State match, List<Line> lines, List<Text> noteTexts, List<CommandDryRun.Way> ways) {
      public Trace {
         lines = List.copyOf(lines);
         noteTexts = List.copyOf(noteTexts);
         ways = List.copyOf(ways);
      }

      public Trace(String name, State match, List<Line> lines, List<Text> noteTexts) {
         this(name, match, lines, noteTexts, List.of());
      }

      /** The notes in English. */
      public List<String> notes() {
         return this.noteTexts.stream().map(Text::english).toList();
      }

      /** Whether the root trigger would fire for these facts (the event matched and the conditions passed). */
      public boolean matched() {
         return this.match == State.PASS;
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

         if (!this.noteTexts.isEmpty()) {
            out.add(Messages.format(language, "preview.notes"));
            for (Text note : this.noteTexts) {
               out.add("  ! " + note.render(language));
            }
         }

         return out;
      }
   }

   /** Supplies the raw YAML of a trigger the dry run may trace: its {@code conditions}/{@code proxy_conditions} tree and its actions. */
   public interface Conditions {
      Conditions NONE = new Conditions() {
         @Override
         public boolean applies(String triggerName) {
            return false;
         }

         @Override
         public Object raw(String triggerName, boolean proxyWide) {
            return null;
         }
      };

      /** Whether this source can read the trigger's raw condition tree. */
      boolean applies(String triggerName);

      /** The raw conditions value (null when the trigger has none); only called when {@link #applies} is true. */
      Object raw(String triggerName, boolean proxyWide);

      /** The entries of the trigger's {@code actions} in the order written, so a line can name what it is set to. */
      default List<Map<String, Object>> actions(String triggerName) {
         return List.of();
      }
   }

   private static final Object UNAVAILABLE = new Object();
   /**
    * A chain may go on for as long as {@code chain.max-runs} says, a view of it may not: it follows no further call once it
    * has this many lines, or is this many calls deep.
    */
   static final int MOST_LINES = 5_000;
   private static final int MOST_LEVELS = 200;

   /** M31: the facts a dry run can be told (the rest, such as the clock or a variable, it cannot assume). */
   private static final Set<com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact> ASKED = java.util.EnumSet.of(
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.PLAYER_NAME,
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.SERVER,
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.PERMISSIONS,
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.FIRST_JOIN,
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.AUTH_METHOD,
      com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact.ONLINE_PLAYERS);

   private DryRun() {
   }

   /**
    * Traces a trigger the real loader built. The chain settings bound the {@code run_trigger} walk; {@code conditions}
    * lets the caller pass the raw condition trees (from the draft YAML), or {@link Conditions#NONE} to fall back to the
    * parsed {@link Trigger#condition()} (a trigger with conditions then reports UNKNOWN, never a guess).
    */
   public static Trace run(TriggerSet set, ChainSettings chain, Trigger root, DryRunContext context, Conditions conditions) {
      Walk walk = new Walk(set, chain, context, conditions);
      walk.trigger(root, 0, 1);
      return new Trace(root.name(), walk.rootMatch, walk.lines, List.copyOf(walk.notes));
   }

   /**
    * Dry-runs the trigger a draft produces. This parses the draft in context exactly as a reload would (using the real
    * loader as the only authority) and then traces the resulting trigger.
    *
    * @param baseText the file text captured at open (used only to name a brand-new/renamed definition); may be null
    */
   public static Trace run(
      DraftValidator.Context context, DraftTarget target, YamlDocument document, String baseText, DryRunContext dry
   ) {
      DraftValidator.Parsed parsed = DraftValidator.parse(context, target, document);
      if (parsed.problems().hasErrors()) {
         List<Line> lines = new ArrayList<>();
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.notValid")));
         for (var entry : parsed.problems().entries()) {
            lines.add(new Line(1, entry.level() == Problems.Level.ERROR ? State.FAIL : State.UNKNOWN, Messages.text(entry)));
         }

         return new Trace(target.name(), State.FAIL, lines, List.of());
      }

      String name = resolveName(document, baseText, target);
      if (target.kind() != DraftTarget.Kind.TRIGGER) {
         // M31: a command is traced from the line a player types, through the very tree the proxy registers
         return CommandDryRun.run(parsed, context.chain(), rawTriggers(null, context.triggerSources()), name, dry, DraftRoutes.section(document, target.kind(), name));
      }

      Trigger root = name == null ? null : parsed.triggers().find(name);
      if (root == null) {
         List<Line> lines = new ArrayList<>();
         lines.add(new Line(0, State.FAIL, Text.of("preview.dry.triggerDisabled", "name", name)));
         return new Trace(name, State.FAIL, lines, List.of());
      }

      return run(parsed.triggers(), context.chain(), root, dry, rawTriggers(document, context.triggerSources()));
   }

   // ---- trace ----------------------------------------------------------------------------------------

   /** Result of the path walk, used to avoid predicting caller actions after an unresolved chain branch. */
   private enum PathOutcome {
      CONTINUE,
      STOPPED,
      NOT_PREDICTED,
      /** M43d: a {@code stop} ends the list; whoever called this trigger goes on. */
      ENDED,
      /** M43d: a {@code stop} leaves the {@code repeat} around it, or its turn. */
      TURN_ENDED
   }

   private static final class Walk {
      private final TriggerSet set;
      private final ChainSettings chain;
      /** Of somebody else while the list of a {@code for_each} is looked at. */
      private DryRunContext context;
      private final Conditions conditions;
      private final List<Line> lines = new ArrayList<>();
      private final Set<Text> notes = new LinkedHashSet<>();
      /** The triggers on the current recursion path only (added on entry, removed on exit), so a real cycle is told
       * apart from two separate calls that converge on the same trigger. */
      private final Set<String> onPath = new LinkedHashSet<>();
      private State rootMatch = State.PASS;
      private int budget;
      /** How many menus or dialogs we are inside of. */
      private int pressed;

      private Walk(TriggerSet set, ChainSettings chain, DryRunContext context, Conditions conditions) {
         this.set = set;
         this.chain = chain;
         this.context = context;
         this.conditions = conditions;
         this.budget = chain.isEndless() ? Integer.MAX_VALUE : Math.max(0, chain.maxRuns());
      }

      private PathOutcome trigger(Trigger trigger, int depth, int level) {
         String key = triggerKey(trigger.name());
         this.onPath.add(key);
         try {
            if (level == 1) {
               // the run the event itself starts is counted too, exactly like the runtime's ChainRun.takeRun()
               takeRun();
            }

            this.lines.add(new Line(depth, Text.of("preview.flow.triggerHeader", "name", trigger.name())));

            List<String> events = new ArrayList<>();
            for (TriggerType type : trigger.on()) {
               events.add(type.id);
            }

            String eventList = String.join(", ", events);
            // 'chain' is a trigger type but not an event that starts a trigger: it is shown, but marked so a reader does
            // not take it for one of the events an event-started root can match (the runtime only enters it via a caller).
            this.lines.add(new Line(depth, trigger.listensToChain()
               ? Text.of("preview.dry.eventsChain", "list", eventList)
               : Text.of("preview.flow.events", "list", eventList)));
            this.lines.add(new Line(depth, Text.of("preview.flow.scope", "scope", Text.of(trigger.proxyWide() ? "preview.scope.proxy" : "preview.scope.player"))));
            addLimits(trigger, depth);

            // P0: the hypothetical event must be one of the events the trigger listens to. Only the root trigger is
            // event-started; a trigger reached through run_trigger is started by the chain instead (checked in chain()).
            State gate = level == 1 ? eventGate(trigger, eventList, depth) : State.PASS;
            if (gate == State.FAIL) {
               this.rootMatch = State.FAIL;
               this.lines.add(new Line(depth, Text.of("preview.dry.actionsEventMismatch")));
               return PathOutcome.STOPPED;
            }

            Object raw = this.conditions.applies(trigger.name())
               ? this.conditions.raw(trigger.name(), trigger.proxyWide())
               : UNAVAILABLE;
            FlowPreview.Result result = raw == UNAVAILABLE
               ? (trigger.condition() == Condition.ALWAYS ? FlowPreview.Result.PASS : FlowPreview.Result.UNKNOWN)
               : DryRunConditions.evaluate(raw, this.context);

            Object shape = raw == UNAVAILABLE ? Text.of("preview.dry.conditionUnavailable") : describeConditions(raw);
            this.lines.add(Line.about(depth, state(result), Text.of("preview.dry.conditions", "shape", shape, "result", Text.of("preview.state." + result.name())),
               raw == UNAVAILABLE ? null : raw, this.context));

            if (result == FlowPreview.Result.FAIL) {
               if (level == 1) {
                  this.rootMatch = State.FAIL;
               }

               this.lines.add(new Line(depth, Text.of("preview.dry.actionsConditionsFail")));
               // A refused child may end a loop differently from an ordinary broken chain. Do not predict the
               // caller's later actions when that branch has not started.
               return level == 1 ? PathOutcome.STOPPED : PathOutcome.NOT_PREDICTED;
            }

            // If the conditions are not known to PASS, no action in this trigger is labelled WOULD_EXECUTE.
            // This is deliberately conservative: a dry run must not turn missing facts into a definite prediction.
            if (result != FlowPreview.Result.PASS) {
               if (level == 1) {
                  this.rootMatch = gate == State.PASS ? state(result) : gate;
               }

               if (raw != UNAVAILABLE) {
                  this.lines.addAll(missing(raw, this.context, depth));
               }
               this.lines.add(new Line(depth, state(result),
                  Text.of("preview.dry.actionsConditionsUnknown", "result", Text.of("preview.state." + result.name()))));
               this.notes.add(Text.of("preview.dry.noteConditions", "name", trigger.name()));
               return PathOutcome.NOT_PREDICTED;
            }

            // M36e: with no event assumed (or 'chain', which starts nothing by itself) the conditions are still checked, so
            // a condition that refuses is found; when they pass, whether the trigger runs stays open.
            if (gate != State.PASS) {
               this.rootMatch = gate;
               this.lines.add(new Line(depth, gate,
                  Text.of(gate == State.NOT_SIMULATED ? "preview.dry.actionsChainRoot" : "preview.dry.actionsUndetermined")));
               return PathOutcome.NOT_PREDICTED;
            }

            if (level == 1) {
               // P1: a server_switch trigger with from/to filters cannot be verified by the dry run (it simulates no
               // previous/current server), so the overall outcome is NOT_SIMULATED, never an implied PASS.
               if (serverFilters(trigger)) {
                  this.rootMatch = State.NOT_SIMULATED;
                  this.lines.add(new Line(depth, State.NOT_SIMULATED,
                     Text.of("preview.dry.serverSwitch")));
                  this.notes.add(Text.of("preview.dry.noteServerSwitch", "name", trigger.name()));
                  this.lines.add(new Line(depth, State.NOT_SIMULATED,
                     Text.of("preview.dry.actionsServerSwitch")));
                  return PathOutcome.NOT_PREDICTED;
               } else {
                  this.rootMatch = state(result);
               }
            }

            this.lines.add(new Line(depth, Text.of("preview.dry.actions")));
            return steps(trigger.actions(), this.conditions.actions(trigger.name()), depth + 1, level);
         } finally {
            this.onPath.remove(key);
         }
      }

      /**
       * Matches the hypothetical event against the root trigger's {@code on}. Returns {@link State#UNDETERMINED} when no
       * event was supplied (the dry run must not conclude), {@link State#FAIL} when it cannot fire for the event, and
       * {@link State#PASS} when it can.
       */
      private State eventGate(Trigger trigger, String eventList, int depth) {
         String event = this.context == null ? null : this.context.event();
         if (event == null || event.isBlank()) {
            this.lines.add(new Line(depth, State.UNDETERMINED,
               Text.of("preview.dry.eventMissing")));
            this.notes.add(Text.of("preview.dry.noteEventMissing"));
            return State.UNDETERMINED;
         }

         TriggerType type = TriggerType.parse(event);
         if (type == null) {
            this.lines.add(new Line(depth, State.UNDETERMINED,
               Text.of("preview.dry.eventUnknown", "event", event)));
            this.notes.add(Text.of("preview.dry.noteEventUnknown", "event", event, "valid", TriggerType.validValues()));
            return State.UNDETERMINED;
         }

         // 'chain' is a valid trigger type, but not an event: the runtime never starts a trigger with it, only a
         // run_trigger/then call from a parent trigger (TriggerManager.attempt). The root dry run models no caller, so it
         // cannot conclude whether the trigger would run; it says so instead of marking the actions WOULD_EXECUTE.
         if (type == TriggerType.CHAIN) {
            this.lines.add(new Line(depth, State.NOT_SIMULATED,
               Text.of("preview.dry.eventChain")));
            this.notes.add(Text.of("preview.dry.noteEventChain"));
            return State.NOT_SIMULATED;
         }

         boolean matches = trigger.on().contains(type);
         this.lines.add(new Line(depth, matches ? State.PASS : State.FAIL,
            Text.of(matches ? "preview.dry.eventMatches" : "preview.dry.eventNoMatch", "event", event, "list", eventList)));
         if (!matches) {
            this.notes.add(Text.of("preview.dry.noteEventNoMatch", "event", event, "list", eventList));
         } else {
            this.alsoWaitsFor(trigger, type, depth);
         }

         return matches ? State.PASS : State.FAIL;
      }

      /** M43e: what the event has to bring along; a dry run imagines the event, not what somebody wrote or sent. */
      private void alsoWaitsFor(Trigger trigger, TriggerType type, int depth) {
         Wants wants = trigger.wants();
         String commands = String.join(", ", trigger.commands().stream().map(name -> "/" + name).toList());
         Text what = switch (type) {
            case COMMAND -> only("preview.dry.only.command", commands);
            case COMMAND_DONE -> only("preview.dry.only.command_done", commands);
            case CHAT -> only("preview.dry.only.chat", String.join(", ", wants.words()));
            case PLUGIN_MESSAGE -> only("preview.dry.only.plugin_message", wants.channel());
            case COOKIE -> only("preview.dry.only.cookie", wants.cookie());
            default -> null;
         };
         if (what != null) {
            this.lines.add(new Line(depth, what));
         }
      }

      private static Text only(String key, String list) {
         return list == null || list.isEmpty() ? null : Text.of(key, "list", list);
      }

      /** Whether this hypothetical server_switch event uses from/to filters the dry run does not model. */
      private boolean serverFilters(Trigger trigger) {
         String event = this.context == null ? null : this.context.event();
         return TriggerType.parse(event) == TriggerType.SERVER_SWITCH
            && trigger.on().contains(TriggerType.SERVER_SWITCH)
            && (!trigger.from().isEmpty() || !trigger.to().isEmpty());
      }

      /** @param entries the raw entries the steps were built from; the calls of {@code then} come after them */
      private PathOutcome steps(ActionSequence sequence, List<Map<String, Object>> entries, int depth, int level) {
         if (sequence == null || sequence.steps().isEmpty()) {
            this.lines.add(new Line(depth, Text.of("preview.none")));
            return PathOutcome.CONTINUE;
         }

         int number = 0;
         for (ActionSequence.Step step : sequence.steps()) {
            number++;
            Map<String, Object> entry = number <= entries.size() ? entries.get(number - 1) : null;
            FlowPreview.Result allowed = step.check() == null ? FlowPreview.Result.PASS : this.ask(entry == null ? null : entry.get("if"));
            if (allowed == FlowPreview.Result.FAIL) {
               Text what = step.isDelay() ? Text.of("preview.dry.stepDelay", "number", number, "delay", FlowPreview.formatDelay(step.delayMillis()))
                  : Text.of("preview.flow.stepAction", "number", number, "name", ActionNames.typeOf(step.action()));
               this.lines.add(new Line(depth, State.FAIL, what, entry, null));
               this.condition(depth + 1, State.FAIL, "preview.dry.leftOut", entry.get("if"));
               continue;
            }

            if (step.isDelay()) {
               this.lines.add(new Line(depth, State.INFO, Text.of("preview.dry.stepDelay", "number", number, "delay", FlowPreview.formatDelay(step.delayMillis())), entry, null));
               this.maybe(allowed, entry, depth + 1);
               continue;
            }

            Action action = step.action();
            if (action instanceof FlowAction flow) {
               this.lines.add(new Line(depth, State.WOULD_EXECUTE, Text.of("preview.flow.stepAction", "number", number, "name", ActionNames.typeOf(action)), entry, null));
               this.maybe(allowed, entry, depth + 1);
               PathOutcome outcome = this.flow(flow, entry == null ? Map.of() : entry, depth + 1, level);
               if (outcome != PathOutcome.CONTINUE && allowed != FlowPreview.Result.PASS) {
                  this.lines.add(new Line(depth + 1, State.UNKNOWN, Text.of("preview.dry.mayEnd")));
                  continue;
               }

               if (outcome != PathOutcome.CONTINUE) {
                  boolean ends = outcome == PathOutcome.ENDED || outcome == PathOutcome.TURN_ENDED;
                  if (number < sequence.steps().size()) {
                     this.lines.add(ends ? new Line(depth, State.INFO, Text.of("preview.dry.remainingEnded"))
                        : outcome == PathOutcome.STOPPED ? new Line(depth, State.FAIL, Text.of("preview.dry.remainingStopped"))
                        : new Line(depth, State.UNKNOWN, Text.of("preview.dry.remainingUnknown")));
                  }
                  return outcome;
               }
            } else if (action instanceof RunTriggerAction call) {
               this.lines.add(new Line(depth, State.INFO, Text.of("preview.flow.stepRunTrigger", "number", number, "target", call.target()), entry, null));
               this.maybe(allowed, entry, depth + 1);
               PathOutcome called = chain(call.target(), depth + 1, level + 1);
               if (called == PathOutcome.ENDED) {
                  called = PathOutcome.CONTINUE; // it has ended, and nothing broke
               }

               if (called != PathOutcome.CONTINUE && allowed == FlowPreview.Result.PASS) {
                  // said only when there is an action left to say it about
                  if (number < sequence.steps().size()) {
                     this.lines.add(called == PathOutcome.STOPPED
                        ? new Line(depth, State.FAIL, Text.of("preview.dry.remainingStopped"))
                        : new Line(depth, State.UNKNOWN, Text.of("preview.dry.remainingUnknown")));
                  }

                  return called;
               }
            } else if (action instanceof CommandAction command) {
               this.lines.add(new Line(depth, State.NOT_SIMULATED, Text.of("preview.flow.stepAction", "number", number, "name", commandLabel(command)), entry, null));
               this.addressed(step, depth + 1);
               this.maybe(allowed, entry, depth + 1);
            } else if (action instanceof com.bachcter.velocityconduit.actions.ServerCommandAction command) {
               this.lines.add(new Line(depth, State.NOT_SIMULATED, Text.of("preview.flow.stepAction", "number", number, "name", Text.of("preview.dry.commandServer",
                  "command", command.command(), "server", command.server() == null ? Text.of("preview.dry.theirServer") : command.server())), entry, null));
               this.addressed(step, depth + 1);
               this.maybe(allowed, entry, depth + 1);
            } else {
               this.lines.add(new Line(depth, State.WOULD_EXECUTE, Text.of("preview.flow.stepAction", "number", number, "name", ActionNames.typeOf(action)), entry, null));
               this.addressed(step, depth + 1);
               this.maybe(allowed, entry, depth + 1);
            }
         }

         return PathOutcome.CONTINUE;
      }

      // ---- M43d: actions that hold lists

      /** @param raw conditions as they are written, or null when they are not at hand */
      private FlowPreview.Result ask(Object raw) {
         return raw == null ? FlowPreview.Result.UNKNOWN : DryRunConditions.evaluate(raw, this.context);
      }

      private void condition(int depth, State state, String key, Object raw) {
         this.lines.add(Line.about(depth, state, Text.of(key, "shape", raw == null ? "?" : describeConditions(raw)), raw, this.context));
      }

      /** Says that nobody can tell whether the action runs, or that it was supposed to. */
      private void maybe(FlowPreview.Result allowed, Map<String, Object> entry, int depth) {
         Object raw = entry == null ? null : entry.get("if");
         if (allowed != FlowPreview.Result.PASS) {
            this.condition(depth, state(allowed), "preview.dry.maybe", raw);
         } else if (raw != null && DryRunConditions.asks(raw, this.context).stream().anyMatch(ask -> ask.holds() != null)) {
            this.condition(depth, State.PASS, "preview.dry.supposed", raw);
         }
      }

      private void addressed(ActionSequence.Step step, int depth) {
         if (step.to() != null) {
            this.lines.add(new Line(depth, State.INFO, Text.of("preview.dry.to", "who", step.to().text())));
         }
      }

      private PathOutcome flow(FlowAction action, Map<String, Object> entry, int depth, int level) {
         if (action instanceof StopAction stop) {
            return stop.what() == StopAction.What.ALL ? PathOutcome.ENDED : PathOutcome.TURN_ENDED;
         }

         if (action instanceof ChooseAction) {
            return this.choose(action, entry, depth, level);
         }

         if (action.runsWhenPressed()) {
            this.pressed(action, entry, depth, level);
            return PathOutcome.CONTINUE; // the list goes on without waiting for a click
         }

         DryRunContext own = this.context;
         PathOutcome all = PathOutcome.CONTINUE;
         for (FlowAction.Part part : action.parts()) {
            State state = State.INFO;
            Object raw = null;
            boolean certain = action instanceof RepeatAction;
            if (action instanceof RepeatAction repeat && repeat.check() != null) {
               raw = entry.get("while");
               state = state(this.ask(raw));
               certain = state == State.PASS;
            } else if (action instanceof WaitForAction) {
               raw = entry.get("until");
               state = state(this.ask(raw));
               if (state == State.PASS) {
                  this.lines.add(Line.about(depth, State.PASS, Text.of("preview.dry.branch.already"), raw, this.context));
                  return PathOutcome.CONTINUE;
               }
               this.lines.add(Line.about(depth, State.UNKNOWN, Text.of("preview.dry.branch.waits"), raw, this.context));
               state = State.INFO;
               raw = null;
            } else if (action instanceof ForEachAction each) {
               raw = entry.get("matching");
               if (each.players().others()) {
                  this.context = own.somebodyElse();
               }
               state = raw == null ? State.INFO : state(this.ask(raw));
            }

            this.lines.add(Line.about(depth, state, partText(action, part, ""), raw, this.context));
            if (state == State.FAIL && !(action instanceof ForEachAction)) {
               continue;
            }

            PathOutcome outcome = this.steps(part.list(), ActionLists.inside(entry, part.key(), part.number()), depth + 1, level);
            this.context = own;
            if (outcome == PathOutcome.TURN_ENDED && action instanceof RepeatAction || action instanceof ForEachAction) {
               continue; // it is over with that turn, or with that player
            }

            if (outcome != PathOutcome.CONTINUE) {
               if (certain) {
                  all = outcome;
               } else if (!(action instanceof WaitForAction)) {
                  this.lines.add(new Line(depth, State.UNKNOWN, Text.of("preview.dry.mayEnd")));
               }
            }
         }

         if (action instanceof RepeatAction repeat && repeat.isForGood() && all == PathOutcome.CONTINUE
            && repeat.lists().get(0).everyStep().stream().noneMatch(step -> step.action() instanceof StopAction)) {
            this.lines.add(new Line(depth, State.INFO, Text.of("preview.dry.forGood")));
            return PathOutcome.ENDED;
         }

         return all;
      }

      /** M43f: what each item of a menu and each button of a dialog would do; whatever comes of it, the list around it goes on. */
      private void pressed(FlowAction action, Map<String, Object> entry, int depth, int level) {
         this.pressed++;
         for (FlowAction.Part part : action.parts()) {
            Map<String, Object> piece = part.number() > 0 ? ActionLists.branch(entry, part.key(), part.number()) : Map.of();
            Object raw = piece.get("if");
            FlowPreview.Result seen = raw == null ? FlowPreview.Result.PASS : this.ask(raw);
            this.lines.add(Line.about(depth, raw == null ? State.INFO : state(seen), pressedText(part, piece), raw, this.context));
            if (seen != FlowPreview.Result.FAIL) {
               this.steps(part.list(), ActionLists.inside(entry, part.key(), part.number()), depth + 1, level);
            }
         }
         this.pressed--;
      }

      /** The first branch whose conditions hold; from one on that nobody can tell, all of them are possible. */
      private PathOutcome choose(FlowAction action, Map<String, Object> entry, int depth, int level) {
         boolean certain = true;
         for (FlowAction.Part part : action.parts()) {
            Object raw = part.number() > 0 ? ActionLists.branch(entry, part.key(), part.number()).get("if") : null;
            FlowPreview.Result result = part.number() > 0 ? this.ask(raw) : FlowPreview.Result.PASS;
            this.lines.add(Line.about(depth, part.number() > 0 ? state(result) : State.INFO, partText(action, part, raw == null ? "?" : describeConditions(raw)), raw, this.context));
            if (result == FlowPreview.Result.FAIL) {
               continue;
            }

            PathOutcome outcome = this.steps(part.list(), ActionLists.inside(entry, part.key(), part.number()), depth + 1, level);
            if (certain && result == FlowPreview.Result.PASS) {
               return outcome;
            }

            certain = false;
            if (outcome != PathOutcome.CONTINUE) {
               this.lines.add(new Line(depth, State.UNKNOWN, Text.of("preview.dry.mayEnd")));
            }

            if (result == FlowPreview.Result.PASS) {
               return PathOutcome.CONTINUE; // nobody gets past this one
            }
         }

         return PathOutcome.CONTINUE;
      }

      private PathOutcome chain(String targetName, int depth, int level) {
         Trigger target = this.set.find(targetName);
         if (target == null || !target.listensToChain()) {
            Text reason = Text.of(target == null ? "preview.chain.missing" : "preview.chain.noChainEvent");
            this.lines.add(new Line(depth, State.FAIL, Text.of("preview.chain.unresolved", "target", targetName, "reason", reason)));
            this.notes.add(Text.of("preview.dry.noteUnresolved", "target", targetName, "reason", reason));
            return PathOutcome.STOPPED;
         }

         if (level > this.chain.maxDepth()) {
            this.lines.add(new Line(depth, State.FAIL,
               Text.of("preview.chain.beyondDepth", "target", targetName, "maxDepth", this.chain.maxDepth())));
            this.notes.add(Text.of("preview.dry.noteDepth", "maxDepth", this.chain.maxDepth()));
            return PathOutcome.CONTINUE;
         }

         // P1: only a trigger already on the current recursion path is a real cycle. Two sibling calls that converge on
         // the same trigger (a diamond) are traced twice, not mistaken for a loop.
         String key = triggerKey(target.name());
         if (this.onPath.contains(key) && this.pressed > 0) {
            this.lines.add(new Line(depth, State.INFO, Text.of("preview.dry.again", "target", targetName))); // somebody has to press something first: no loop
            return PathOutcome.CONTINUE;
         }

         if (this.onPath.contains(key)) {
            this.lines.add(new Line(depth, State.UNKNOWN,
               Text.of("preview.dry.cycle", "target", targetName)));
            this.notes.add(Text.of("preview.dry.noteCycle", "target", targetName));
            return PathOutcome.NOT_PREDICTED;
         }

         if (this.lines.size() >= MOST_LINES || level > MOST_LEVELS) {
            this.lines.add(new Line(depth, State.UNKNOWN, Text.of("preview.chain.notFollowed", "target", targetName)));
            this.notes.add(Text.of("preview.chain.warnNotFollowed"));
            return PathOutcome.CONTINUE;
         }

         // P1: the run budget is managed separately from the cycle set and the depth bound.
         if (!takeRun()) {
            this.lines.add(new Line(depth, State.UNKNOWN,
               Text.of("preview.chain.stoppedRuns", "target", targetName, "maxRuns", this.chain.maxRuns())));
            this.notes.add(Text.of("preview.chain.warnRuns", "maxRuns", this.chain.maxRuns()));
            return PathOutcome.CONTINUE;
         }

         return trigger(target, depth, level);
      }

      /** Counts one run against {@code chain.max-runs}; false once the budget is used up. */
      private boolean takeRun() {
         if (this.budget <= 0) {
            return false;
         }

         this.budget--;
         return true;
      }

      private void addLimits(Trigger trigger, int depth) {
         List<Object> parts = new ArrayList<>();
         if (trigger.everyMillis() > 0) {
            parts.add("every " + FlowPreview.formatDelay(trigger.everyMillis()));
         }

         if (trigger.schedule() != null) {
            parts.add("schedule");
         }

         if (trigger.cooldownMillis() > 0) {
            parts.add("cooldown " + FlowPreview.formatDelay(trigger.cooldownMillis()));
         }

         if (trigger.maxTimes() > 0) {
            parts.add(trigger.maxTimes() == 1 ? Text.of("preview.dry.maxTimesOnce") : "max_times " + trigger.maxTimes());
         }

         if (trigger.whileRunning() != OneAtATime.Mode.TOGETHER) {
            parts.add(OneAtATime.FIELD + " " + trigger.whileRunning().id);
         }

         if (!parts.isEmpty()) {
            this.lines.add(new Line(depth, Text.of("preview.dry.limits", "list", Text.join(", ", parts))));
         }
      }
   }

   /**
    * M31: traces a command's action list (a {@code sequence} command) exactly as a trigger's: each action would run,
    * a command action is not simulated, a {@code run_trigger} is followed into the trigger it calls.
    *
    * @param entries the raw entries the sequence was built from; empty when they are not at hand
    * @return the state of the path: {@code PASS} when it completed, {@code FAIL} when a chain call stops it,
    *         {@code UNKNOWN} when a called trigger's path cannot be predicted
    */
   static State traceSequence(TriggerSet set, ChainSettings chain, DryRunContext context, Conditions conditions, ActionSequence sequence, List<Map<String, Object>> entries,
                              int depth, List<Line> lines, List<Text> notes) {
      Walk walk = new Walk(set, chain, context, conditions);
      PathOutcome outcome = walk.steps(sequence, entries, depth, 1);
      lines.addAll(walk.lines);
      notes.addAll(walk.notes);
      return outcome == PathOutcome.STOPPED ? State.FAIL : outcome == PathOutcome.NOT_PREDICTED ? State.UNKNOWN : State.PASS;
   }

   // ---- helpers --------------------------------------------------------------------------------------

   private static State state(FlowPreview.Result result) {
      return switch (result) {
         case PASS -> State.PASS;
         case FAIL -> State.FAIL;
         case UNKNOWN -> State.UNKNOWN;
         case NOT_SIMULATED -> State.NOT_SIMULATED;
      };
   }

   /** M43f: what has to be pressed for a list of a menu or a dialog to run. */
   static Text pressedText(FlowAction.Part part, Map<String, Object> piece) {
      if (part.number() == 0) {
         return Text.of("preview.dry.branch.closed");
      }

      Object name = part.key().equals("items") ? piece.get("name") == null ? piece.get("item") : piece.get("name") : piece.get("button");
      String plain = name == null ? "" : net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(
         com.bachcter.velocityconduit.util.Usefuls.serializeColours(name instanceof List<?> list ? String.valueOf(list.isEmpty() ? "" : list.get(0)) : String.valueOf(name))).trim();
      return Text.of(part.key().equals("items") ? "preview.dry.branch.item" : "preview.dry.branch.button", "number", part.number(), "name", plain);
   }

   /** M43d: what a list inside an action is. @param shape the conditions of a branch, as text */
   static Text partText(FlowAction action, FlowAction.Part part, Object shape) {
      if (action instanceof RandomAction random) {
         int all = random.branches().stream().mapToInt(RandomAction.Branch::weight).sum();
         double share = 100.0 * random.branches().get(part.number() - 1).weight() / all;
         return Text.of("preview.dry.branch.chance", "number", part.number(), "percent", new java.text.DecimalFormat(share < 1 ? "0.##" : "0.#", java.text.DecimalFormatSymbols.getInstance(Locale.ROOT)).format(share));
      }

      if (action instanceof RepeatAction repeat) {
         Text times = repeat.times() != null ? Text.of("preview.dry.branch.times", "times", repeat.times())
            : Text.of(repeat.check() != null ? "preview.dry.branch.while" : "preview.dry.branch.forGood");
         return repeat.every() > 0L ? Text.of("preview.dry.branch.every", "what", times, "every", FlowPreview.formatDelay(repeat.every())) : times;
      }

      if (action instanceof ForEachAction each) {
         return Text.of("preview.dry.branch.each", "who", each.players().text());
      }

      return switch (part.key()) {
         case "branches" -> Text.of("preview.dry.branch.if", "number", part.number(), "shape", shape);
         case "else" -> Text.of("preview.dry.branch.else");
         default -> Text.of("preview.dry.branch.otherwise", "within", action instanceof WaitForAction wait ? FlowPreview.formatDelay(wait.within()) : "");
      };
   }

   private static Text commandLabel(CommandAction command) {
      return switch (command.mode()) {
         case CONSOLE -> Text.of("preview.dry.command", "mode", "console_command", "command", command.command());
         case PLAYER_PROXY -> Text.of("preview.dry.command", "mode", "player_command (velocity)", "command", command.command());
         case PLAYER_BACKEND -> Text.of("preview.dry.commandBackend", "mode", "player_command (backend)", "command", command.command());
      };
   }

   private static Object describeConditions(Object raw) {
      List<ConditionTree> nodes = ConditionTree.fromList(raw);
      return nodes == null ? Text.of("preview.dry.unrecognisedShape") : ConditionTree.describe(nodes);
   }

   /** M31: which facts are missing: the ones the form asks for, and the ones a dry run cannot assume. */
   private static List<Line> missing(Object raw, DryRunContext context, int depth) {
      List<Object> ask = new ArrayList<>();
      List<Object> cannot = new ArrayList<>();
      for (com.bachcter.velocityconduit.triggers.ConditionRegistry.Fact fact : DryRunConditions.missingFacts(raw, context)) {
         (ASKED.contains(fact) ? ask : cannot).add(Text.of("preview.fact." + fact.name()));
      }

      List<Line> lines = new ArrayList<>();
      if (!ask.isEmpty()) {
         lines.add(new Line(depth, State.UNKNOWN, Text.of("preview.dry.missingFacts", "list", Text.join(", ", ask))));
      }

      if (!cannot.isEmpty()) {
         lines.add(new Line(depth, State.NOT_SIMULATED, Text.of("preview.dry.unassumableFacts", "list", Text.join(", ", cannot))));
      }

      return lines;
   }

   /** M43c: the conditions of a command, answered as those of a trigger are. @param raw as they are written */
   static State askConditions(Object raw, DryRunContext context, List<Line> lines) {
      FlowPreview.Result result = DryRunConditions.evaluate(raw, context);
      lines.add(Line.about(0, state(result), Text.of("preview.dry.conditions", "shape", describeConditions(raw), "result", Text.of("preview.state." + result.name())), raw, context));
      if (result != FlowPreview.Result.PASS && result != FlowPreview.Result.FAIL) {
         lines.addAll(missing(raw, context, 0));
         lines.add(new Line(0, state(result), Text.of("preview.dry.actionsConditionsUnknown", "result", Text.of("preview.state." + result.name()))));
      }

      return state(result);
   }

   /** The entries of a definition's {@code actions} as written; empty when it has no such list. */
   static List<Map<String, Object>> rawActions(Section section) {
      return section != null && section.get("actions") instanceof List<?> list ? ActionLists.readList(list) : List.of();
   }

   /**
    * The raw YAML of the triggers a trace may reach: those of the draft's own file first (null for a command, whose file
    * holds none), then those of the other files as they are saved, for a chain that leaves the file.
    */
   private static Conditions rawTriggers(YamlDocument draft, List<com.bachcter.velocityconduit.configs.ConfigManager.Source> sources) {
      Map<String, Section> sections = new LinkedHashMap<>();
      if (draft != null) {
         collectSections(DraftRoutes.definitions(draft, DraftTarget.Kind.TRIGGER), sections);
      }

      for (com.bachcter.velocityconduit.configs.ConfigManager.Source source : sources == null ? List.<com.bachcter.velocityconduit.configs.ConfigManager.Source>of() : sources) {
         collectSections(source.definitions(), sections);
      }

      return new Conditions() {
         @Override
         public boolean applies(String triggerName) {
            return sections.containsKey(triggerKey(triggerName));
         }

         @Override
         public Object raw(String triggerName, boolean proxyWide) {
            Section section = sections.get(triggerKey(triggerName));
            return section == null ? null : section.get(proxyWide ? "proxy_conditions" : "conditions");
         }

         @Override
         public List<Map<String, Object>> actions(String triggerName) {
            return rawActions(sections.get(triggerKey(triggerName)));
         }
      };
   }

   private static void collectSections(Section definitions, Map<String, Section> into) {
      for (String route : definitions.getRoutesAsStrings(false)) {
         if (definitions.isSection(route)) {
            into.putIfAbsent(triggerKey(route), definitions.getSection(route));
         }
      }
   }

   /** The definition a document is about: the target's own, or the one that is new in it (a draft that renames). */
   static String resolveName(YamlDocument document, String baseText, DraftTarget target) {
      String targetName = target.name();
      Section definitions = DraftRoutes.definitions(document, target.kind());
      if (targetName != null && definitions.isSection(targetName)) {
         return targetName;
      }

      Set<String> base = new LinkedHashSet<>();
      if (baseText != null && !baseText.isBlank()) {
         try {
            base.addAll(DraftRoutes.definitions(DraftDocuments.load(baseText), target.kind()).getRoutesAsStrings(false));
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

      return candidates.size() == 1 ? candidates.get(0) : targetName;
   }

   private static String triggerKey(String name) {
      return name == null ? "" : name.toLowerCase(Locale.ROOT);
   }
}
