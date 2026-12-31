import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import com.velocitypowered.api.proxy.Player;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M4 end to end without a proxy: trigger chains ('then', 'run_trigger', 'on: chain') through the real
 * TriggerManager, TriggerFactory and JsonStateStore, driven with the fake players and the virtual clock of
 * {@link M1Runtime}. Retries and delays run on that virtual clock ({@code M1Runtime.now}); cooldowns run on the store's
 * own clock ({@link #wall}). Runs on Adventure 4.x and 5.x like M1Runtime. Prints one line per failed check,
 * exit code 1 on failure.
 */
public class M4Runtime {
   private static final ChainSettings DEFAULTS = ChainSettings.DEFAULTS;

   /** The clock of every JsonStateStore in this program (epoch millis, advanced by hand). */
   private static long wall;
   private static final List<String> storeErrors = new ArrayList<>();
   /** What TriggerManager reports through its onError callback: chain stops and limits arrive here with no throwable. */
   private static final List<String> managerErrors = new ArrayList<>();
   private static final List<Runnable> storeTasks = new ArrayList<>();
   private static final ActionSequence.Scheduler storeScheduler = (delay, task) -> storeTasks.add(task);
   private static Player steve;
   private static Player alex;

   public static void main(String[] args) {
      Path directory = null;
      try {
         System.out.println("Adventure on the classpath: " + M1Runtime.jarOf(Component.class));
         M1Runtime.installFakePlugin();
         M1Runtime.online.clear();
         steve = M1Runtime.newPlayer("Steve", id(1));
         alex = M1Runtime.newPlayer("Alex", id(2));
         directory = Files.createTempDirectory("m4runtime");
         Path dir = directory;
         thenAfterDelay(dir);
         runTriggerDoesNotWait(dir);
         playerLeaves(dir);
         refusedAbortsEverything(dir);
         retries(dir);
         onceIsFinal(dir);
         loops(dir);
         diamondAndDepth(dir);
         inheritedFacts(dir);
         reloadWhileRunning(dir);
         brokenReferences(dir);
         independentRoots(dir);
         severalBranchesHitTheLimit(dir);
         longLoop(dir);
         check(managerErrors.isEmpty(), "no unexpected manager errors " + managerErrors);
         check(storeErrors.isEmpty(), "no unexpected store errors " + storeErrors);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         M1Runtime.failed++;
      } finally {
         deleteRecursively(directory);
      }

      System.out.println("\n" + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- then and run_trigger

   private static void thenAfterDelay(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "then");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), delay("2s"), m("a2"), "then: [b, c]"),
            block("b", "on: chain", "actions:", m("b")),
            block("c", "on: chain", "actions:", m("c"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("then: runs after every action, delays included, in the listed order", "t=0 message:a1", "t=2000 message:a2", "t=2000 message:b", "t=2000 message:c");
      expectErrors("then: no problems");

      // a trigger that does not start (condition) does not start its 'then' either
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "conditions:", "  - server: survival", "actions:", m("a1"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("then: a trigger refused by its conditions runs nothing, not even its 'then'");
      expectErrors("then: a refused event trigger is not an error");
   }

   private static void runTriggerDoesNotWait(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "run");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), run("b"), m("a2")),
            block("b", "on: chain", "actions:", m("b1"), delay("1s"), m("b2"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("run_trigger: the called trigger starts at once and the caller does not wait for it", "t=0 message:a1", "t=0 message:b1", "t=0 message:a2", "t=1000 message:b2");
      expectErrors("run_trigger: no problems");
   }

   private static void playerLeaves(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "leave");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), delay("2s"), m("a2"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.active = false;
      M1Runtime.runClock();
      M1Runtime.expect("leaving during a delay drops the rest of the trigger and its 'then'", "t=0 message:a1");
      expectErrors("leaving during a delay is not an error");
   }

   // ---------------------------------------------------------------- refusals

   private static void refusedAbortsEverything(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "abort");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), run("b"), delay("5s"), m("a2"), "then: [c]"),
            block("b", "on: chain", "conditions:", "  - server: survival", "actions:", m("b")),
            block("c", "on: chain", "actions:", m("c"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("refused call: the whole chain stops, later steps and 'then' of the caller never run", "t=0 message:a1");
      expectErrors("refused call: reported once, naming root, target and reason", "Chain of trigger 'a'|stopped|trigger 'b' (called from 'a')|conditions did not pass");
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("refused call: the chain of the next player stops there as well", "t=0 message:a1");
      expectErrors("refused call: the console has read it already, so it is not told again");

      // a stopped chain also silences branches that are waiting on a delay; the other roots of the event are separate chains
      ChainSettings noRetries = new ChainSettings(8, 32, 0, 1000L);
      apply(
         manager, noRetries,
         triggers(
            block("a", "on: join", "actions:", run("b"), run("c")),
            block("b", "on: chain", "actions:", m("b1"), delay("5s"), m("b2")),
            block("c", "on: chain", "conditions:", "  - permission: nope", "actions:", m("c"))
         )
      );
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("refused call with retries 0: stops at once, a branch waiting on a delay never continues", "t=0 message:b1");
      check(M1Runtime.queue.isEmpty() && M1Runtime.now == 5000, "retries 0: nothing is left scheduled (now=" + M1Runtime.now + ")");
      expectErrors("retries 0: one stop message", "stopped|trigger 'c'");
   }

   private static void retries(Path dir) throws Exception {
      // conditions are checked again on every retry (the permission is looked up live), retry-delay apart
      TriggerManager manager = newManager(dir, "retries");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", run("b")),
            block("b", "on: chain", "conditions:", "  - permission: vip", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("retry: refused at first, nothing yet");
      M1Runtime.runUntil(1500);
      M1Runtime.expect("retry: still refused after the first retry");
      M1Runtime.permissions.add("vip");
      M1Runtime.runClock();
      M1Runtime.expect("retry: runs on the retry after the condition starts to pass", "t=2000 message:b");
      expectErrors("retry: success is no problem");

      // retries run out: 3 retries, 1s apart, then the chain stops
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("retry exhausted: nothing ran");
      check(M1Runtime.now == 3000, "retry exhausted: the 3rd retry is at 3000 ms and ends the chain (now=" + M1Runtime.now + ")");
      expectErrors("retry exhausted: one stop message", "stopped|conditions did not pass");

      // cooldown clears on its own while a retry waits (store clock)
      StateStore store = manager.store();
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", run("b")),
            block("b", "on: chain", "cooldown: 2s", "actions:", m("b"))
         )
      );
      wall = 10_000_000L;
      long base = wall;
      check(store.tryClaim(id(1), "b", 2000L, 0), "cooldown retry: setup claim");
      wall = base + 500;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown retry: refused while on cooldown");
      wall = base + 2500;
      M1Runtime.runClock();
      M1Runtime.expect("cooldown retry: the retry at 1000 ms finds the cooldown over", "t=1000 message:b");
      check(store.runCount(id(1), "b") == 2, "cooldown retry: the run was counted (" + store.runCount(id(1), "b") + ")");
      expectErrors("cooldown retry: no problems");

      // a player who left while a retry waits: dropped quietly
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", run("b")),
            block("b", "on: chain", "conditions:", "  - permission: nope", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.active = false;
      M1Runtime.runClock();
      M1Runtime.expect("retry: a player who left while waiting is dropped");
      expectErrors("retry: leaving is not an error");
   }

   private static void onceIsFinal(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "once");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), run("b"), "then: [c]"),
            block("b", "on: chain", "once: true", "actions:", m("b")),
            block("c", "on: chain", "actions:", m("c"))
         )
      );
      check(manager.store().tryClaim(id(1), "b", 0L, 1), "once: setup claim");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("once used up: refused for good, no retry, and the chain stops", "t=0 message:a1");
      check(M1Runtime.queue.isEmpty() && M1Runtime.now == 0, "once used up: nothing was scheduled (now=" + M1Runtime.now + ")");
      expectErrors("once used up: one stop message", "stopped|trigger 'b'|once / max_times");
   }

   // ---------------------------------------------------------------- loops

   private static void loops(Path dir) throws Exception {
      // max-runs ends a loop nothing else stops
      TriggerManager manager = newManager(dir, "loops");
      apply(
         manager, new ChainSettings(8, 6, 3, 1000L),
         triggers(
            block("a", "on: [join, chain]", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"), "then: [a]")
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("loop: turns until chain.max-runs (6 runs)", "t=0 message:a", "t=0 message:b", "t=0 message:a", "t=0 message:b", "t=0 message:a", "t=0 message:b");
      expectErrors("loop: the limit is reported once", "reached chain.max-runs (6)");

      // the loop head refuses to start again: the loop just ends, nothing is stopped
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: [join, chain]", "max_times: 3", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"), "then: [a]")
         )
      );
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("loop head used up: the loop ends quietly after 3 turns", "t=0 message:a", "t=0 message:b", "t=0 message:a", "t=0 message:b", "t=0 message:a", "t=0 message:b");
      check(manager.store().runCount(id(2), "a") == 3, "loop head: counted 3 runs (" + manager.store().runCount(id(2), "a") + ")");
      expectErrors("loop head used up: not an error");

      // a later trigger of the loop is refused for good: the loop starts over at its first trigger, until max-runs
      apply(
         manager, new ChainSettings(8, 5, 3, 1000L),
         triggers(
            block("a", "on: [join, chain]", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "max_times: 1", "actions:", m("b"), "then: [a]")
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("loop: a refused later trigger sends the loop back to its first one", "t=0 message:a", "t=0 message:b", "t=0 message:a", "t=0 message:a");
      expectErrors("loop restart: ends at chain.max-runs (5)", "reached chain.max-runs (5)");
   }

   private static void severalBranchesHitTheLimit(Path dir) throws Exception {
      // max-runs 2: the root is run 1, 'b' is run 2, and both 'c' and 'd' are refused by the limit; one message for the event
      TriggerManager manager = newManager(dir, "limits");
      apply(
         manager, new ChainSettings(8, 2, 3, 1000L),
         triggers(
            block("a", "on: join", "actions:", m("a"), "then: [b, c, d]"),
            block("b", "on: chain", "actions:", m("b")),
            block("c", "on: chain", "actions:", m("c")),
            block("d", "on: chain", "actions:", m("d"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("limit: branches that hit max-runs are skipped, the others ran", "t=0 message:a", "t=0 message:b");
      expectErrors("limit: two branches over the limit are reported once", "reached chain.max-runs (2)");
   }

   private static void longLoop(Path dir) throws Exception {
      // far more runs than a Java stack allows on one thread: they continue on fresh stacks, in order
      TriggerManager manager = newManager(dir, "long");
      apply(
         manager, new ChainSettings(8, 400, 3, 1000L),
         triggers(
            block("a", "on: [join, chain]", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"), "then: [a]")
         )
      );
      start("lobby");
      // 160 KB of stack: 400 runs nested inside one another would not fit, but the manager hands the chain over to a
      // fresh stack every 12 nested runs (MAX_NESTING), so each stretch stays well inside the stack. A too-late
      // handoff used to overflow and be swallowed (the chain stopped silently); this is the regression guard.
      Throwable[] failure = {null};
      Thread worker = new Thread(null, () -> {
         try {
            manager.connected(steve, null);
            M1Runtime.runClock();
         } catch (Throwable t) {
            failure[0] = t;
         }
      }, "small-stack", 160 * 1024);
      worker.start();
      worker.join();
      check(failure[0] == null, "long loop: no stack overflow on a small stack (" + failure[0] + ")");
      boolean ordered = M1Runtime.events.size() == 400;
      for (int i = 0; ordered && i < 400; i++) {
         ordered = M1Runtime.events.get(i).equals("t=0 message:" + (i % 2 == 0 ? "a" : "b"));
      }

      check(ordered, "long loop: 400 runs happen in order without a stack overflow (" + M1Runtime.events.size() + " events)");
      expectErrors("long loop: the limit is reported once", "reached chain.max-runs (400)");
   }

   // ---------------------------------------------------------------- shapes, limits, facts

   private static void diamondAndDepth(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "diamond");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a"), "then: [b, c]"),
            block("b", "on: chain", "actions:", m("b"), "then: [d]"),
            block("c", "on: chain", "actions:", m("c"), "then: [d]"),
            block("d", "on: chain", "actions:", m("d"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("diamond: a shared target runs once per caller, depth first", "t=0 message:a", "t=0 message:b", "t=0 message:d", "t=0 message:c", "t=0 message:d");
      expectErrors("diamond: no problems");

      // the depth limit read at run time (it may have changed since the triggers loaded) stops the branch
      TriggerSet set = apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"), "then: [c]"),
            block("c", "on: chain", "actions:", m("c"))
         )
      );
      manager.apply(set, new ChainSettings(2, 32, 3, 1000L));
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("depth: a third level is not run when chain.max-depth is 2", "t=0 message:a", "t=0 message:b");
      expectErrors("depth: the limit is reported once", "reached chain.max-depth (2)");
   }

   private static void inheritedFacts(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "facts");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: first_join", "actions:", m("a"), "then: [b]"),
            block("b", "on: chain", "conditions:", "  - first_join: true", "actions:", m("b %trigger% %first_join% [%previous_server%]")),
            block("c", "on: server_switch", "from: lobby", "actions:", m("c"), "then: [d]"),
            block("d", "on: chain", "conditions:", "  - server: survival", "actions:", m("d %previous_server%->%server_name% (%trigger%)"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("facts: a called trigger sees the original event's variables and first_join", "t=0 message:a", "t=0 message:b first_join true []");
      start("survival");
      manager.connected(steve, "lobby");
      M1Runtime.expect("facts: conditions use the original event (server survival); from/to apply to real events only", "t=0 message:c", "t=0 message:d lobby->survival (server_switch)");
      expectErrors("facts: no problems");
   }

   private static void reloadWhileRunning(Path dir) throws Exception {
      // the target is looked up when the call happens, so a reload that removed it stops the chain with a message
      TriggerManager manager = newManager(dir, "reload");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), delay("2s"), run("b")),
            block("b", "on: chain", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runUntil(1000);
      apply(manager, DEFAULTS, triggers(block("a", "on: join", "actions:", m("a1"), delay("2s"), run("b"))));
      M1Runtime.runClock();
      M1Runtime.expect("reload: a target that disappeared while waiting stops the chain", "t=0 message:a1");
      expectErrors("reload: reported once", "stopped|trigger 'b'|does not exist, is disabled or has errors");

      // an event keeps the limits it started with; the next event uses the new ones
      apply(
         manager, new ChainSettings(8, 3, 3, 1000L),
         triggers(
            block("a", "on: [join, chain]", "actions:", m("a"), delay("1s"), "then: [b]"),
            block("b", "on: chain", "actions:", m("b"), delay("1s"), "then: [a]")
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runUntil(500);
      manager.apply(manager.current(), new ChainSettings(8, 100, 3, 1000L));
      M1Runtime.runClock();
      M1Runtime.expect("reload: a running chain keeps its max-runs (3)", "t=0 message:a", "t=1000 message:b", "t=2000 message:a");
      expectErrors("reload: old limit reported once", "reached chain.max-runs (3)");
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      check(M1Runtime.events.size() == 100, "reload: the next event uses the new max-runs (100 runs, got " + M1Runtime.events.size() + ")");
      expectErrors("reload: new limit reported once", "reached chain.max-runs (100)");
   }

   private static void brokenReferences(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "broken");
      apply(
         manager, DEFAULTS,
         triggers(
            block("a", "on: join", "actions:", m("a1"), run("b")),
            block("b", "on: disconnect", "actions:", m("b"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("broken reference: a target that does not listen to chain stops the chain", "t=0 message:a1");
      expectErrors("broken reference: reported once", "stopped|trigger 'b'|does not listen to 'chain'");
   }

   private static void independentRoots(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "roots");
      apply(
         manager, DEFAULTS,
         triggers(
            block("x", "on: join", "actions:", run("ghost")),
            block("y", "on: join", "actions:", m("y"))
         )
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("roots: every trigger an event starts has its own chain; one stopping does not stop the others", "t=0 message:y");
      expectErrors("roots: only the broken chain reports", "Chain of trigger 'x'|does not exist");
   }

   // ---------------------------------------------------------------- helpers

   private static UUID id(long n) {
      return new UUID(0L, n);
   }

   private static TriggerManager newManager(Path dir, String name) {
      wall = 1_000_000L;
      StateStore store = JsonStateStore.open(dir.resolve(name + ".json"), storeScheduler, (message, error) -> storeErrors.add(message), () -> wall);
      return new TriggerManager(store, (message, error) -> managerErrors.add(message));
   }

   private static String m(String text) {
      return "  - type: message\n    message: \"" + text + "\"";
   }

   private static String delay(String time) {
      return "  - delay: " + time;
   }

   private static String run(String target) {
      return "  - type: run_trigger\n    trigger: " + target;
   }

   /** One trigger block of a 'triggers:' section; every given line (entries may hold several) is indented. */
   private static String block(String name, String... lines) {
      StringBuilder yaml = new StringBuilder("  " + name + ":\n");
      for (String line : lines) {
         for (String part : line.split("\n")) {
            yaml.append("    ").append(part).append('\n');
         }
      }

      return yaml.toString();
   }

   private static String triggers(String... blocks) {
      return "triggers:\n" + String.join("", blocks);
   }

   private static void start(String server) {
      M1Runtime.reset(true);
      M1Runtime.currentServer = server;
   }

   /** Parses and applies; warnings are fine (a broken reference is a warning), errors are not. */
   private static TriggerSet apply(TriggerManager manager, ChainSettings chain, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, chain);
      if (problems.hasErrors()) {
         throw new IllegalStateException("test triggers have errors: " + problems.entries() + "\n" + yaml);
      }

      manager.apply(set, chain);
      return set;
   }

   /**
    * The messages TriggerManager reported since the last call must be exactly these, in order; a fragment may hold
    * several pieces separated by '|' that must all appear. The list is cleared afterwards.
    */
   private static void expectErrors(String name, String... fragments) {
      boolean ok = managerErrors.size() == fragments.length;
      for (int i = 0; ok && i < fragments.length; i++) {
         for (String piece : fragments[i].split("\\|")) {
            ok &= managerErrors.get(i).contains(piece);
         }
      }

      check(ok, name + (ok ? "" : "\n          expected: " + List.of(fragments) + "\n          actual:   " + managerErrors));
      managerErrors.clear();
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   private static void deleteRecursively(Path root) {
      if (root == null) {
         return;
      }

      try (Stream<Path> walk = Files.walk(root)) {
         walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
      } catch (Exception ignored) {
      }
   }
}
