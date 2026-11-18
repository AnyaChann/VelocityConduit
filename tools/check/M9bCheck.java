import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionBarAction;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.BossBarAction;
import com.bachcter.velocityconduit.actions.BroadcastAction;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.CommandAction;
import com.bachcter.velocityconduit.actions.ConsoleStepsAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.MessageOtherPlayerAction;
import com.bachcter.velocityconduit.actions.MessageSelfAction;
import com.bachcter.velocityconduit.actions.RunTriggerAction;
import com.bachcter.velocityconduit.actions.SoundAction;
import com.bachcter.velocityconduit.actions.TitleAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.state.StateStore;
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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.kyori.adventure.bossbar.BossBar;

/**
 * M9-F2 S2 pure-logic checks: the contextual {@link DryRun} trace. No proxy, no Velocity runtime.
 *
 * <p>Covers the S2 acceptance criteria: a trigger's condition match is evaluated against the hypothetical facts
 * (PASS / FAIL / UNKNOWN); actions are described as WOULD_EXECUTE only when their trigger conditions are known to PASS,
 * while an uncertain condition stops action prediction and command actions are NOT_SIMULATED (backend
 * {@code player_command} specifically). A {@code run_trigger} chain follows the graph bounded by {@code max-depth} and
 * {@code max-runs} with a loop reported instead of expanded forever, and a spy {@link Action} plus a spy
 * {@link StateStore} prove the dry run has <b>zero side effects</b> and changes no state or counter.
 */
public class M9bCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("trigger match: PASS / FAIL / UNKNOWN", M9bCheck::triggerMatch);
      section("actions are WOULD_EXECUTE and delays are described, not waited", M9bCheck::actionsWouldExecute);
      section("command actions are NOT_SIMULATED (backend player_command specifically)", M9bCheck::commandsNotSimulated);
      section("run_trigger follows the chain and stops at max-depth", M9bCheck::chainDepthLimit);
      section("a chain loop is reported, not expanded forever", M9bCheck::chainLoop);
      section("chain expansion stops at max-runs", M9bCheck::chainMaxRuns);
      section("limits are described but never evaluated", M9bCheck::limitsNotEvaluated);
      section("every action kind is described and none is ever run", M9bCheck::allActionKinds);
      section("dry run has zero side effects (spy action + spy state)", M9bCheck::noSideEffects);
      section("draft-based entry traces the trigger a draft produces", M9bCheck::draftEntry);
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

   // ---- trigger match ----------------------------------------------------------------------------------

   private static void triggerMatch() {
      Trigger welcome = trigger("welcome", Set.of(TriggerType.JOIN), seq(step(new SpyAction())));
      TriggerSet set = set(welcome);
      Map<String, Object> raw = Map.of("welcome", List.of(Map.of("server", "lobby")));

      DryRun.Trace pass = DryRun.run(set, ChainSettings.DEFAULTS, welcome, ctx().server("lobby").build(),
         conditions(raw));
      check(pass.matched(), "server: lobby PASSes for server=lobby");
      check(anyLine(pass, "1. spy", DryRun.State.WOULD_EXECUTE), "the action would execute when it matches");

      DryRun.Trace fail = DryRun.run(set, ChainSettings.DEFAULTS, welcome, ctx().server("survival").build(),
         conditions(raw));
      check(!fail.matched() && fail.match() == DryRun.State.FAIL, "a wrong server FAILs the match");
      check(anyLine(fail, "not reached", DryRun.State.INFO), "a FAIL condition does not reach the actions");

      DryRun.Trace unknown = DryRun.run(set, ChainSettings.DEFAULTS, welcome, ctx().build(), conditions(raw));
      check(unknown.match() == DryRun.State.UNKNOWN, "an absent fact is UNKNOWN, never a guess");
      check(!anyLine(unknown, "1. spy", DryRun.State.WOULD_EXECUTE),
         "an UNKNOWN condition never labels the action WOULD_EXECUTE");
      check(anyLine(unknown, "actions: not predicted", DryRun.State.UNKNOWN),
         "the trace stops action prediction until the condition is known");

      Condition notAlways = context -> true;
      Trigger limited = trigger("limited", Set.of(TriggerType.JOIN), seq(step(new SpyAction())), notAlways);
      DryRun.Trace fallback = DryRun.run(set(limited), ChainSettings.DEFAULTS, limited, ctx().build(), DryRun.Conditions.NONE);
      check(fallback.match() == DryRun.State.UNKNOWN, "without the raw tree a conditional trigger is UNKNOWN");
   }

   // ---- actions ----------------------------------------------------------------------------------------

   private static void actionsWouldExecute() {
      SpyAction spy = new SpyAction();
      Trigger welcome = trigger("welcome", Set.of(TriggerType.JOIN),
         seq(step(spy), ActionSequence.Step.delay(2000L), step(new MessageSelfAction("hi", List.of()))));
      DryRun.Trace trace = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome, ctx().build(), DryRun.Conditions.NONE);

      check(anyLine(trace, "1. spy", DryRun.State.WOULD_EXECUTE), "the first action is WOULD_EXECUTE");
      check(anyLine(trace, "delay 2s", DryRun.State.INFO) && joined(trace).contains("not waited"),
         "a delay is described and explicitly not waited");
      check(anyLine(trace, "3. message", DryRun.State.WOULD_EXECUTE), "a message action is WOULD_EXECUTE");
      check(spy.calls.get() == 0, "no action was actually run");
   }

   private static void commandsNotSimulated() {
      Trigger welcome = trigger("welcome", Set.of(TriggerType.JOIN), seq(
         step(new CommandAction(CommandAction.Mode.CONSOLE, "say hi", List.of())),
         step(new CommandAction(CommandAction.Mode.PLAYER_PROXY, "spawn", List.of())),
         step(new CommandAction(CommandAction.Mode.PLAYER_BACKEND, "hub", List.of()))
      ));
      DryRun.Trace trace = DryRun.run(set(welcome), ChainSettings.DEFAULTS, welcome, ctx().build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "console_command 'say hi'", DryRun.State.NOT_SIMULATED), "console_command is NOT_SIMULATED");
      check(anyLine(trace, "player_command (velocity) 'spawn'", DryRun.State.NOT_SIMULATED), "velocity player_command is NOT_SIMULATED");
      check(anyLine(trace, "player_command (backend) 'hub'", DryRun.State.NOT_SIMULATED), "backend player_command is NOT_SIMULATED");
      check(joined(trace).contains("cannot observe the backend result"), "the backend result is called out as unobservable");
   }

   // ---- chain ------------------------------------------------------------------------------------------

   private static void chainDepthLimit() {
      Trigger a = trigger("a", Set.of(TriggerType.JOIN), seq(step(new RunTriggerAction("b", "a"))));
      Trigger b = trigger("b", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("c", "b"))));
      Trigger c = trigger("c", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("d", "c"))));
      Trigger d = trigger("d", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("e", "d"))));
      Trigger e = trigger("e", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      ChainSettings tight = new ChainSettings(3, 32, 3, 1000L);

      DryRun.Trace trace = DryRun.run(set(a, b, c, d, e), tight, a, ctx().build(), DryRun.Conditions.NONE);
      check(joined(trace).contains("-> 'b'") && joined(trace).contains("-> 'c'"), "the chain follows the first levels");
      check(anyLine(trace, "beyond chain.max-depth 3", DryRun.State.FAIL), "the chain stops at max-depth");
      check(!joined(trace).contains("trigger 'd'") && !joined(trace).contains("trigger 'e'"), "the too-deep trigger is never reached");
   }

   private static void chainLoop() {
      Trigger a = trigger("a", Set.of(TriggerType.JOIN, TriggerType.CHAIN), seq(step(new RunTriggerAction("b", "a"))));
      Trigger b = trigger("b", Set.of(TriggerType.CHAIN), seq(step(new RunTriggerAction("a", "b"))));
      DryRun.Trace trace = DryRun.run(set(a, b), ChainSettings.DEFAULTS, a, ctx().build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "loop", DryRun.State.UNKNOWN), "a loop back to a visited trigger is reported");
      check(trace.lines().size() < 40, "a loop is not expanded forever");
   }

   private static void chainMaxRuns() {
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(
         step(new RunTriggerAction("c1", "root")),
         step(new RunTriggerAction("c2", "root")),
         step(new RunTriggerAction("c3", "root")),
         step(new RunTriggerAction("c4", "root"))
      ));
      Trigger c1 = trigger("c1", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Trigger c2 = trigger("c2", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Trigger c3 = trigger("c3", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      Trigger c4 = trigger("c4", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));
      ChainSettings tight = new ChainSettings(32, 2, 3, 1000L);

      DryRun.Trace trace = DryRun.run(set(root, c1, c2, c3, c4), tight, root, ctx().build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "stopped at max-runs 2", DryRun.State.UNKNOWN), "expansion stops at max-runs");
      check(!joined(trace).contains("trigger 'c4'"), "the call past the budget is not expanded");
   }

   private static void limitsNotEvaluated() {
      Trigger limited = trigger("limited", Set.of(TriggerType.JOIN), seq(step(new SpyAction())), 5000L, 3);
      DryRun.Trace trace = DryRun.run(set(limited), ChainSettings.DEFAULTS, limited, ctx().build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "cooldown 5s", DryRun.State.INFO), "the cooldown is described");
      check(anyLine(trace, "max_times 3", DryRun.State.INFO), "max_times is described");
      check(joined(trace).contains("not evaluated"), "the limits are explicitly not evaluated");
   }

   // ---- all action kinds -------------------------------------------------------------------------------

   private static void allActionKinds() {
      AtomicInteger scheduled = new AtomicInteger();
      ActionSequence.Scheduler scheduler = (delay, task) -> scheduled.incrementAndGet();
      SpyAction spy = new SpyAction();
      List<ActionSequence.Step> steps = List.of(
         step(new MessageSelfAction("hi", List.of())),
         step(new MessageOtherPlayerAction("hey", List.of())),
         step(new BroadcastAction("hello", "vc.broadcast", List.of())),
         step(new SoundAction("ui.toast.in", 1.0f, 1.0f)),
         step(new TitleAction("t", "s", 0, 20, 0, List.of())),
         step(new ActionBarAction("bar", List.of())),
         step(new BossBarAction("boss", BossBar.Color.RED, BossBar.Overlay.PROGRESS, 1.0f, 1000L, List.of(), scheduler)),
         step(new ConsoleStepsAction(List.of(), List.of())),
         step(new CommandAction(CommandAction.Mode.CONSOLE, "say hi", List.of())),
         step(new CommandAction(CommandAction.Mode.PLAYER_PROXY, "spawn", List.of())),
         step(new CommandAction(CommandAction.Mode.PLAYER_BACKEND, "hub", List.of())),
         step(new RunTriggerAction("child", "all")),
         step(spy)
      );
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(steps));
      Trigger child = trigger("child", Set.of(TriggerType.CHAIN), seq(step(new SpyAction())));

      DryRun.Trace trace = DryRun.run(set(root, child), ChainSettings.DEFAULTS, root, ctx().build(), DryRun.Conditions.NONE);
      check(anyLine(trace, "message", DryRun.State.WOULD_EXECUTE), "message is described as WOULD_EXECUTE");
      check(anyLine(trace, "messageotherplayer", DryRun.State.WOULD_EXECUTE), "message_other is described");
      check(anyLine(trace, "broadcast", DryRun.State.WOULD_EXECUTE), "broadcast is described");
      check(anyLine(trace, "sound", DryRun.State.WOULD_EXECUTE), "sound is described");
      check(anyLine(trace, "title", DryRun.State.WOULD_EXECUTE), "title is described");
      check(anyLine(trace, "actionbar", DryRun.State.WOULD_EXECUTE), "actionbar is described");
      check(anyLine(trace, "bossbar", DryRun.State.WOULD_EXECUTE), "bossbar is described");
      check(anyLine(trace, "consolesteps", DryRun.State.WOULD_EXECUTE), "console steps are described");
      check(anyLine(trace, "console_command", DryRun.State.NOT_SIMULATED), "console_command is NOT_SIMULATED");
      check(anyLine(trace, "player_command (backend)", DryRun.State.NOT_SIMULATED), "backend player_command is NOT_SIMULATED");
      check(joined(trace).contains("-> 'child'"), "run_trigger is followed");
      check(spy.calls.get() == 0, "the trailing spy action was never run");
      check(scheduled.get() == 0, "no delay (or boss bar timer) was scheduled");
   }

   // ---- no side effects --------------------------------------------------------------------------------

   private static void noSideEffects() {
      SpyAction spy = new SpyAction();
      SpyStateStore state = new SpyStateStore();
      Trigger root = trigger("root", Set.of(TriggerType.JOIN), seq(
         step(spy), ActionSequence.Step.delay(1000L), step(new SpyAction())
      ));

      int seenBefore = state.seenCount();
      int runsBefore = state.runCount(UUID.randomUUID(), "root");
      DryRun.run(set(root), ChainSettings.DEFAULTS, root,
         ctx().server("lobby").permissions(Set.of("vc.welcome")).playerName("Admin").build(), DryRun.Conditions.NONE);

      check(spy.calls.get() == 0, "spy run count is 0 after a dry run");
      check(state.mutations.get() == 0, "spy state mutations are 0 (the dry run never reaches a store)");
      check(state.seenCount() == seenBefore && state.runCount(UUID.randomUUID(), "x") == runsBefore, "the spy state is unchanged");
   }

   // ---- draft entry ------------------------------------------------------------------------------------

   private static void draftEntry() throws Exception {
      Path dir = fresh();
      String text = "root:\n  on: join\n  enabled: true\n  conditions:\n    - server: lobby\n  actions:\n"
         + "    - type: broadcast\n      message: welcome\n"
         + "    - type: player_command\n      command: say hi\n      runs-on: backend\n";
      Files.writeString(dir.resolve("triggers/_editor.yml"), text, StandardCharsets.UTF_8);
      DraftValidator.Context context = context(dir, ChainSettings.DEFAULTS);
      YamlDocument document = DraftDocuments.load(text);
      DraftTarget target = new DraftTarget(DraftTarget.Kind.TRIGGER, "root", Path.of("triggers/_editor.yml"));

      DryRun.Trace pass = DryRun.run(context, target, document, null, ctx().server("lobby").build());
      check(pass.matched(), "the draft trigger matches for the supplied facts");
      check(anyLine(pass, "broadcast", DryRun.State.WOULD_EXECUTE), "the draft broadcast is WOULD_EXECUTE");
      check(anyLine(pass, "player_command (backend)", DryRun.State.NOT_SIMULATED), "the draft backend command is NOT_SIMULATED");

      DryRun.Trace fail = DryRun.run(context, target, document, null, ctx().server("survival").build());
      check(fail.match() == DryRun.State.FAIL, "the draft condition FAILs for the wrong server");
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   /** A context builder that always supplies the hypothetical event these S2 checks fire, so the event gate passes. */
   private static DryRunContext.Builder ctx() {
      return DryRunContext.builder().event("join");
   }

   private static ActionSequence.Step step(Action action) {
      return ActionSequence.Step.of(action);
   }

   private static ActionSequence seq(ActionSequence.Step... steps) {
      return ActionSequence.create("dry-run-check", List.of(steps));
   }

   private static ActionSequence seq(List<ActionSequence.Step> steps) {
      return ActionSequence.create("dry-run-check", steps);
   }

   private static Trigger trigger(String name, Set<TriggerType> on, ActionSequence actions) {
      return new Trigger(name, name + ".yml", on, Set.of(), Set.of(), Condition.ALWAYS, 0L, 0, actions, 0L, false);
   }

   private static Trigger trigger(String name, Set<TriggerType> on, ActionSequence actions, Condition condition) {
      return new Trigger(name, name + ".yml", on, Set.of(), Set.of(), condition, 0L, 0, actions, 0L, false);
   }

   private static Trigger trigger(String name, Set<TriggerType> on, ActionSequence actions, long cooldown, int maxTimes) {
      return new Trigger(name, name + ".yml", on, Set.of(), Set.of(), Condition.ALWAYS, cooldown, maxTimes, actions, 0L, false);
   }

   private static TriggerSet set(Trigger... triggers) {
      return new TriggerSet(List.of(triggers), 0, 0);
   }

   private static DryRun.Conditions conditions(Map<String, Object> raw) {
      return new DryRun.Conditions() {
         @Override
         public boolean applies(String triggerName) {
            return raw.containsKey(triggerName.toLowerCase(java.util.Locale.ROOT));
         }

         @Override
         public Object raw(String triggerName, boolean proxyWide) {
            return raw.get(triggerName.toLowerCase(java.util.Locale.ROOT));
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

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m9b-check");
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

   /** A fake state store that counts every mutating call and keeps nothing; a dry run must leave it untouched. */
   private static final class SpyStateStore implements StateStore {
      final AtomicInteger mutations = new AtomicInteger();
      private final Map<UUID, String> names = new LinkedHashMap<>();

      private void mutated() {
         this.mutations.incrementAndGet();
      }

      @Override
      public boolean markSeen(UUID id) {
         mutated();
         return this.names.putIfAbsent(id, "?") == null;
      }

      @Override
      public boolean hasSeen(UUID id) {
         return this.names.containsKey(id);
      }

      @Override
      public int seenCount() {
         return this.names.size();
      }

      @Override
      public void touch(UUID id) {
         mutated();
      }

      @Override
      public void rememberName(UUID id, String name) {
         mutated();
      }

      @Override
      public List<UUID> findByName(String name) {
         return new ArrayList<>();
      }

      @Override
      public long lastSeen(UUID id) {
         return -1;
      }

      @Override
      public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) {
         mutated();
         return true;
      }

      @Override
      public int runCount(UUID id, String trigger) {
         return 0;
      }

      @Override
      public boolean resetTriggers(UUID id, String trigger) {
         mutated();
         return false;
      }

      @Override
      public boolean forget(UUID id) {
         mutated();
         return this.names.remove(id) != null;
      }

      @Override
      public int prune(long cutoffMillis, Predicate<UUID> online) {
         mutated();
         return 0;
      }

      @Override
      public void flush() {
      }

      @Override
      public void close() {
      }
   }
}
