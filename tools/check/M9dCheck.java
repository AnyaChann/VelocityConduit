import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * M9-F2 R2 pure-logic checks: the review fixes for the contextual dry run.
 *
 * <p>Covers the board's R2 acceptance criteria and the R5 follow-up. (P0) the hypothetical event is matched against the root trigger's
 * {@code on}, a wrong event FAILs and traces no action, an absent event stays UNDETERMINED with nothing predicted, and a
 * {@code run_trigger} chain follows the same semantics as the runtime (a target must listen to {@code chain}, conditions
 * are checked, depth and runs are bounded). (P1) cycle detection uses only the triggers on the current recursion path, so
 * two calls that converge on the same trigger are not a loop while a real cycle is stopped; a {@code server_switch}
 * trigger with from/to filters is reported NOT_SIMULATED. The dry run executes no action, reads no state, mutates no
 * draft and writes no file.
 */
public class M9dCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("P0 event match: PASS / FAIL / not supplied", M9dCheck::eventMatch);
      section("P0 a wrong event FAILs and traces no action", M9dCheck::eventMismatchNoActions);
      section("R5 event 'chain' is not an event-start at the root", M9dCheck::eventChainNotAnEventStart);
      section("P0 run_trigger follows the runtime chain semantics", M9dCheck::chainSemantics);
      section("P1 converging calls are not a cycle", M9dCheck::convergenceNotCycle);
      section("P1 a real cycle is reported and stopped", M9dCheck::realCycle);
      section("P1 max-depth and max-runs bound the chain separately", M9dCheck::depthAndRuns);
      section("a not-simulatable condition is NOT_SIMULATED, never a guess", M9dCheck::notSimulatedCondition);
      section("server_switch from/to is NOT_SIMULATED", M9dCheck::serverSwitchDisclosure);
      section("dry run executes nothing, reads no state, writes no file", M9dCheck::noSideEffects);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private interface Body {
      void run() throws Exception;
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

   // ---- P0 event match ---------------------------------------------------------------------------------

   private static void eventMatch() {
      Trigger welcome = trigger("welcome", Set.of(TriggerType.JOIN), seq(step(new SpyAction())));

      DryRun.Trace pass = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(pass.match() == DryRun.State.PASS && pass.matched(), "a matching event PASSes the gate");
      check(anyLine(pass, "event: 'join' matches", DryRun.State.PASS), "the event match is shown as a PASS line");
      check(anyLine(pass, "1. spy", DryRun.State.WOULD_EXECUTE), "a matching event traces the actions");

      DryRun.Trace absent = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome, DryRunContext.empty(), DryRun.Conditions.NONE);
      check(absent.match() == DryRun.State.UNDETERMINED, "an absent event is UNDETERMINED");
      check(anyLine(absent, "not supplied", DryRun.State.UNDETERMINED), "the missing event is stated, never concluded");
      check(!anyLine(absent, "1. spy", DryRun.State.WOULD_EXECUTE), "an undetermined event predicts no action");
      check(joined(absent).contains("not predicted"), "the undetermined trace says the actions are not predicted");
   }

   private static void eventMismatchNoActions() {
      Trigger welcome = trigger("welcome", Set.of(TriggerType.JOIN), seq(step(new SpyAction())));
      DryRun.Trace wrong = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome,
         DryRunContext.builder().event("server_switch").build(), DryRun.Conditions.NONE);

      check(wrong.match() == DryRun.State.FAIL && !wrong.matched(), "a wrong event FAILs the match");
      check(anyLine(wrong, "does not match on: join", DryRun.State.FAIL), "the mismatch names the on list");
      check(!anyLine(wrong, "1. spy", DryRun.State.WOULD_EXECUTE), "no action is marked WOULD_EXECUTE");
      check(joined(wrong).contains("not reached (the event does not match"), "the actions are not reached");

      DryRun.Trace bogus = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome,
         DryRunContext.builder().event("not_a_real_event").build(), DryRun.Conditions.NONE);
      check(bogus.match() == DryRun.State.UNDETERMINED, "an unknown event name is UNDETERMINED, not a guess");
   }

   // ---- R5 event 'chain' at the root -------------------------------------------------------------------

   /**
    * {@code chain} is a trigger type but not an event, so the runtime never starts a root trigger with it
    * ({@code TriggerManager.attempt} is the only path). The root dry-run input {@code event chain} must therefore not
    * mark the actions WOULD_EXECUTE: it is NOT_SIMULATED with a message, whether 'chain' is the only {@code on} value
    * or sits alongside a real event. A real event on a mixed list still PASSes, and a caller still starts a chain.
    */
   private static void eventChainNotAnEventStart() {
      Trigger chainOnly = trigger("chainOnly", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      DryRun.Trace only = DryRun.run(set(chainOnly), ChainSettings.DEFAULTS, chainOnly,
         DryRunContext.builder().event("chain").build(), DryRun.Conditions.NONE);
      check(only.match() == DryRun.State.NOT_SIMULATED && !only.matched(), "a chain-only root with event chain is NOT_SIMULATED");
      check(!anyLine(only, "1. spy", DryRun.State.WOULD_EXECUTE), "no action is marked WOULD_EXECUTE for event chain");
      check(anyLine(only, "not an event-start", DryRun.State.NOT_SIMULATED), "the gate states chain is not an event-start");
      check(anyLine(only, "not an event-start", DryRun.State.INFO), "the events line marks chain as not an event-start");
      check(only.notes().stream().anyMatch(note -> note.contains("run_trigger")), "a note points at the run_trigger/then caller");

      DryRun.Trace wrongEvent = DryRun.run(set(chainOnly), ChainSettings.DEFAULTS, chainOnly,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(wrongEvent.match() == DryRun.State.FAIL && !wrongEvent.matched(), "a chain-only root does not match event join");

      Trigger mixed = trigger("mixed", Set.of(TriggerType.JOIN, TriggerType.CHAIN), seq(step(new SpyAction())));
      DryRun.Trace byJoin = DryRun.run(set(mixed), ChainSettings.DEFAULTS, mixed,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(byJoin.match() == DryRun.State.PASS && byJoin.matched(), "a mixed on list still PASSes for its real event join");
      check(anyLine(byJoin, "1. spy", DryRun.State.WOULD_EXECUTE), "a real event on a mixed list traces the actions");

      DryRun.Trace byChain = DryRun.run(set(mixed), ChainSettings.DEFAULTS, mixed,
         DryRunContext.builder().event("chain").build(), DryRun.Conditions.NONE);
      check(byChain.match() == DryRun.State.NOT_SIMULATED && !byChain.matched(),
         "a mixed on list does not PASS for event chain (chain is not an event-start)");
      check(!anyLine(byChain, "1. spy", DryRun.State.WOULD_EXECUTE), "event chain on a mixed list marks no action WOULD_EXECUTE");

      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(step(new RunTriggerAction("child", "root"))));
      Trigger child = trigger("child", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      DryRun.Trace called = DryRun.run(set(root, child), ChainSettings.DEFAULTS, root,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(joined(called).contains("trigger 'child'"), "a chain reached through run_trigger is still traced");
      check(anyLine(called, "1. spy", DryRun.State.WOULD_EXECUTE), "the called chain trigger still traces its action");
   }

   // ---- P0 chain semantics -----------------------------------------------------------------------------

   private static void chainSemantics() {
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(step(new RunTriggerAction("child", "root"))));
      Trigger child = trigger("child", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      DryRun.Trace ok = DryRun.run(set(root, child), ChainSettings.DEFAULTS, root,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(joined(ok).contains("-> 'child'") && joined(ok).contains("trigger 'child'"), "a chain trigger is followed");

      Trigger notChain = trigger("plain", Set.of(TriggerType.JOIN), seq(step(new SpyAction())));
      Trigger bad = trigger("bad", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("plain", "bad")),
         step(new SpyAction())
      ));
      DryRun.Trace unresolved = DryRun.run(set(bad, notChain), ChainSettings.DEFAULTS, bad,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(unresolved.lines().stream().anyMatch(l -> l.state() == DryRun.State.FAIL && l.text().contains("does not listen to 'chain'")),
         "a target that does not listen to 'chain' is UNRESOLVED (FAIL), matching the runtime");
      check(unresolved.lines().stream().noneMatch(line -> line.text().startsWith("trigger 'plain'")),
         "the non-chain target is never entered");
      check(!anyLine(unresolved, "2. spy", DryRun.State.WOULD_EXECUTE),
         "a broken run_trigger prevents definite prediction of the caller's later actions");
      check(anyLine(unresolved, "remaining actions: not reached", DryRun.State.FAIL),
         "the trace explains that the runtime stops the chain at an unresolved call");

      Trigger missing = trigger("missing", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("ghost", "missing")),
         step(new SpyAction())
      ));
      DryRun.Trace gone = DryRun.run(set(missing), ChainSettings.DEFAULTS, missing,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(joined(gone).contains("UNRESOLVED") && joined(gone).contains("does not exist"), "a missing target is UNRESOLVED");
      check(!anyLine(gone, "2. spy", DryRun.State.WOULD_EXECUTE),
         "a missing target prevents definite prediction of later caller actions");

      Trigger refusingRoot = trigger("refusingRoot", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("refusingChild", "refusingRoot")),
         step(new SpyAction())
      ));
      Trigger refusingChild = trigger("refusingChild", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Map<String, Object> rawChildConditions = Map.of("refusingChild", List.of(Map.of("server", "lobby")));
      DryRun.Trace refused = DryRun.run(set(refusingRoot, refusingChild), ChainSettings.DEFAULTS, refusingRoot,
         DryRunContext.builder().event("join").server("survival").build(), conditions(rawChildConditions));
      check(anyLine(refused, "conditions:", DryRun.State.FAIL), "a chain child with failing conditions is shown as refused");
      check(!anyLine(refused, "1. spy", DryRun.State.WOULD_EXECUTE),
         "the refused child does not predict its own actions");
      check(!anyLine(refused, "2. spy", DryRun.State.WOULD_EXECUTE),
         "a refused chain child prevents definite prediction of later caller actions");
      check(anyLine(refused, "remaining actions: not predicted", DryRun.State.UNKNOWN),
         "the remainder is not predicted when the called trigger did not start");
   }

   // ---- P1 cycle detection -----------------------------------------------------------------------------

   private static void convergenceNotCycle() {
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("shared", "root")),
         step(new RunTriggerAction("shared", "root"))
      ));
      Trigger shared = trigger("shared", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));

      DryRun.Trace trace = DryRun.run(set(root, shared), ChainSettings.DEFAULTS, root,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(count(joined(trace), "trigger 'shared'") == 2, "two converging calls both enter the shared trigger");
      check(!joined(trace).contains("real cycle"), "a diamond is not mistaken for a cycle");
      check(trace.notes().stream().noneMatch(note -> note.contains("cycle")), "no cycle note is recorded for a diamond");
   }

   private static void realCycle() {
      Trigger a = trigger("a", Set.of(TriggerType.JOIN, TriggerType.CHAIN), seq(step(new RunTriggerAction("b", "a"))));
      Trigger b = trigger("b", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("a", "b"))));

      DryRun.Trace trace = DryRun.run(set(a, b), ChainSettings.DEFAULTS, a,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "real cycle", DryRun.State.UNKNOWN), "a real cycle back to a path trigger is reported");
      check(trace.notes().stream().anyMatch(note -> note.contains("real cycle")), "the cycle is recorded as a note");
      check(trace.lines().size() < 40, "a real cycle is not expanded forever");
   }

   private static void depthAndRuns() {
      Trigger a = trigger("a", Set.of(TriggerType.JOIN), seq(step(new RunTriggerAction("b", "a"))));
      Trigger b = trigger("b", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("c", "b"))));
      Trigger c = trigger("c", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("d", "c"))));
      Trigger d = trigger("d", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));

      ChainSettings depthTwo = new ChainSettings(2, 32, 3, 1000L);
      DryRun.Trace deep = DryRun.run(set(a, b, c, d), depthTwo, a,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(joined(deep).contains("trigger 'b'"), "the second level is traced");
      check(anyLine(deep, "beyond chain.max-depth 2", DryRun.State.FAIL), "the chain stops at max-depth");
      check(!joined(deep).contains("trigger 'c'"), "the too-deep trigger is never reached");

      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("c1", "root")),
         step(new RunTriggerAction("c2", "root")),
         step(new RunTriggerAction("c3", "root"))
      ));
      Trigger c1 = trigger("c1", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Trigger c2 = trigger("c2", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Trigger c3 = trigger("c3", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));

      ChainSettings twoRuns = new ChainSettings(32, 2, 3, 1000L);
      DryRun.Trace runs = DryRun.run(set(root, c1, c2, c3), twoRuns, root,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(anyLine(runs, "stopped at max-runs 2", DryRun.State.UNKNOWN), "expansion stops at max-runs");
      check(joined(runs).contains("trigger 'c1'") && !joined(runs).contains("trigger 'c3'"),
         "the call past the budget is not expanded (the root run counts too, like the runtime)");
   }

   // ---- conditions / disclosure ------------------------------------------------------------------------

   private static void notSimulatedCondition() {
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(step(new SpyAction())));
      Map<String, Object> raw = Map.of("root", List.of(Map.of("weather", "sunny")));

      DryRun.Trace trace = DryRun.run(set(root), ChainSettings.DEFAULTS, root,
         DryRunContext.builder().event("join").build(), conditions(raw));
      check(trace.match() == DryRun.State.NOT_SIMULATED && !trace.matched(), "an unmodelled condition is NOT_SIMULATED");
      check(anyLine(trace, "conditions:", DryRun.State.NOT_SIMULATED), "the condition line is NOT_SIMULATED");
      check(!anyLine(trace, "1. spy", DryRun.State.WOULD_EXECUTE),
         "an unmodelled condition never labels the action WOULD_EXECUTE");
      check(anyLine(trace, "actions: not predicted", DryRun.State.NOT_SIMULATED),
         "the trace explains that actions are not predicted for an unmodelled condition");
   }

   private static void serverSwitchDisclosure() {
      Trigger switchTrigger = new Trigger(
         "switcher", "switcher.yml", Set.of(TriggerType.SERVER_SWITCH), Set.of("lobby"), Set.of("survival"),
         Condition.ALWAYS, 0L, 0, seq(step(new SpyAction())), 0L, false
      );

      DryRun.Trace trace = DryRun.run(set(switchTrigger), ChainSettings.DEFAULTS, switchTrigger,
         DryRunContext.builder().event("server_switch").server("survival").build(), DryRun.Conditions.NONE);
      check(trace.match() == DryRun.State.NOT_SIMULATED && !trace.matched(),
         "a server_switch with from/to is NOT_SIMULATED, never an implied PASS");
      check(anyLine(trace, "server switch from/to: NOT_SIMULATED", DryRun.State.NOT_SIMULATED),
         "the trace states the server filters are NOT_SIMULATED");
      check(!anyLine(trace, "1. spy", DryRun.State.WOULD_EXECUTE),
         "server_switch from/to filters prevent definite action prediction");
      check(anyLine(trace, "actions: not predicted", DryRun.State.NOT_SIMULATED),
         "the trace explains that server-switch actions are not predicted");
      check(trace.notes().stream().anyMatch(note -> note.contains("NOT_SIMULATED")),
         "a note warns not to read the trace as verifying every condition");

      Trigger mixedSwitch = new Trigger(
         "mixedSwitch", "mixedSwitch.yml", Set.of(TriggerType.JOIN, TriggerType.SERVER_SWITCH),
         Set.of("lobby"), Set.of("survival"), Condition.ALWAYS, 0L, 0, seq(step(new SpyAction())), 0L, false
      );
      DryRun.Trace join = DryRun.run(set(mixedSwitch), ChainSettings.DEFAULTS, mixedSwitch,
         DryRunContext.builder().event("join").build(), DryRun.Conditions.NONE);
      check(join.match() == DryRun.State.PASS && anyLine(join, "1. spy", DryRun.State.WOULD_EXECUTE),
         "server_switch from/to filters do not block a different matching root event");

      Trigger switchNoFilters = trigger("open", Set.of(TriggerType.SERVER_SWITCH), seq(step(new SpyAction())));
      DryRun.Trace open = DryRun.run(set(switchNoFilters), ChainSettings.DEFAULTS, switchNoFilters,
         DryRunContext.builder().event("server_switch").build(), DryRun.Conditions.NONE);
      check(open.match() == DryRun.State.PASS, "a server_switch with no from/to filters still PASSes");
   }

   // ---- no side effects --------------------------------------------------------------------------------

   private static void noSideEffects() throws Exception {
      SpyAction spy = new SpyAction();
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(step(spy), ActionSequence.Step.delay(1000L), step(spy)));
      DryRun.run(set(root), ChainSettings.DEFAULTS, root,
         DryRunContext.builder().event("join").server("lobby").build(), DryRun.Conditions.NONE);
      check(spy.calls.get() == 0, "no action was executed");

      Path dir = fresh();
      Path file = dir.resolve("triggers/_editor.yml");
      String text = "root:\n  on: join\n  enabled: true\n  conditions:\n    - server: lobby\n  actions:\n"
         + "    - type: broadcast\n      message: welcome\n";
      Files.writeString(file, text, StandardCharsets.UTF_8);
      DraftValidator.Context context = context(dir, ChainSettings.DEFAULTS);
      YamlDocument document = DraftDocuments.load(text);
      DraftTarget target = new DraftTarget(DraftTarget.Kind.TRIGGER, "root", Path.of("triggers/_editor.yml"));
      byte[] before = Files.readAllBytes(file);

      DryRun.Trace trace = DryRun.run(context, target, document, null,
         DryRunContext.builder().event("join").server("lobby").build());
      check(trace.matched(), "the draft trigger fires for the supplied event and facts");
      check(java.util.Arrays.equals(before, Files.readAllBytes(file)), "the dry run wrote no file");
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private static ActionSequence.Step step(Action action) {
      return ActionSequence.Step.of(action);
   }

   private static ActionSequence seq(ActionSequence.Step... steps) {
      return ActionSequence.create("dry-run-check", List.of(steps));
   }

   private static Trigger trigger(String name, Set<TriggerType> on, ActionSequence actions) {
      return new Trigger(name, name + ".yml", on, Set.of(), Set.of(), Condition.ALWAYS, 0L, 0, actions, 0L, false);
   }

   private static TriggerSet set(Trigger... triggers) {
      return new TriggerSet(List.of(triggers), 0, 0);
   }

   private static DryRun.Conditions conditions(Map<String, Object> raw) {
      return new DryRun.Conditions() {
         @Override
         public boolean applies(String triggerName) {
            return raw.keySet().stream().anyMatch(name -> name.equalsIgnoreCase(triggerName));
         }

         @Override
         public Object raw(String triggerName, boolean proxyWide) {
            return raw.entrySet().stream()
               .filter(entry -> entry.getKey().equalsIgnoreCase(triggerName))
               .map(Map.Entry::getValue)
               .findFirst()
               .orElse(null);
         }
      };
   }

   private static boolean anyLine(DryRun.Trace trace, String needle, DryRun.State state) {
      for (DryRun.Line line : trace.lines()) {
         if (line.state() == state && line.text().contains(needle)) {
            return true;
         }
      }

      return false;
   }

   private static String joined(DryRun.Trace trace) {
      return String.join("\n", trace.render());
   }

   private static int count(String haystack, String needle) {
      int found = 0;
      int index = haystack.indexOf(needle);
      while (index >= 0) {
         found++;
         index = haystack.indexOf(needle, index + needle.length());
      }

      return found;
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m9d-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      return dir;
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      Section definitions = document.contains("triggers") ? document.getSection("triggers") : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static DraftValidator.Context context(Path dir, ChainSettings chain) throws Exception {
      List<ConfigManager.Source> triggers = new ArrayList<>();
      try (var listing = Files.list(dir.resolve("triggers"))) {
         for (Path file : listing.sorted().toList()) {
            triggers.add(source(dir, file));
         }
      }

      return new DraftValidator.Context(List.of(), triggers, chain);
   }

   /** A fake action that counts how often it runs; a dry run must never call it. */
   private static final class SpyAction implements Action {
      final AtomicInteger calls = new AtomicInteger();

      @Override
      public void run(ExecutionContext context) {
         this.calls.incrementAndGet();
      }
   }
}
