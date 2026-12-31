import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.Action;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.FlowAction;
import com.bachcter.velocityconduit.actions.Later;
import com.bachcter.velocityconduit.actions.LoadBook;
import com.bachcter.velocityconduit.actions.OneAtATime;
import com.bachcter.velocityconduit.actions.WaitingRuns;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.Problems;
import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * M43b, the engine: the one clock and its lanes, lists inside lists, {@code while-running} of triggers and commands, chains
 * without a limit on their runs, the look at everybody spread over its second, and the book that says what all of it costs.
 * Most of it runs against the fake players and the virtual clock of {@link M1Runtime}. Prints one line per check, exit code 1
 * on failure.
 */
public class M43EngineCheck {
   private static final List<String> said = new ArrayList<>();
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static Path directory;
   private static long wall = 1_000_000L;
   private static int stores;
   private static Player steve;
   private static Player alex;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      M1Runtime.online.clear();
      steve = M1Runtime.newPlayer("Steve", new UUID(0L, 1L));
      alex = M1Runtime.newPlayer("Alex", new UUID(0L, 2L));
      directory = Files.createTempDirectory("vc-engine-");
      try {
         section("the clock and its lanes", M43EngineCheck::lanes);
         section("lists inside lists", M43EngineCheck::nested);
         section("while-running, triggers", M43EngineCheck::triggers);
         section("while-running, commands", M43EngineCheck::commands);
         section("chains without a limit", M43EngineCheck::endless);
         section("values laid over values", M43EngineCheck::values);
         section("the load book", M43EngineCheck::book);
         section("what /velocityconduit load says", M43EngineCheck::loadCommand);
         section("a look at 1,000 players and 1,000 triggers", M43EngineCheck::look);
      } finally {
         try (Stream<Path> files = Files.walk(directory)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
         }
      }

      System.out.println("\nM43 engine check: " + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   private interface Section {
      void run() throws Exception;
   }

   private static void section(String name, Section section) {
      System.out.println("-- " + name);
      long began = System.nanoTime();
      try {
         section.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         check(false, name + ": " + error);
      }

      System.out.println("   " + (System.nanoTime() - began) / 1_000_000L + " ms");
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   // ---------------------------------------------------------------- the clock

   private static void lanes() throws Exception {
      ExecutorService threads = Executors.newCachedThreadPool(run -> {
         Thread thread = new Thread(run);
         thread.setDaemon(true);
         return thread;
      });
      List<Throwable> errors = Collections.synchronizedList(new ArrayList<>());
      List<Integer> full = Collections.synchronizedList(new ArrayList<>());
      Later later = new Later(threads, errors::add, full::add);
      try {
         AtomicInteger working = new AtomicInteger();
         AtomicInteger most = new AtomicInteger();
         CountDownLatch all = new CountDownLatch(1_000);
         for (int i = 0; i < 1_000; i++) {
            later.schedule(50L, () -> {
               most.accumulateAndGet(working.incrementAndGet(), Math::max);
               working.decrementAndGet();
               all.countDown();
            });
         }

         check(all.await(20, TimeUnit.SECONDS), "a thousand delays that end in the same moment are all worked off");
         check(most.get() <= 64, "with a few threads, not a thousand (" + most.get() + " at once)");

         // what is slow holds up only itself: on eight threads alone the quick ones would wait for 12 seconds
         CountDownLatch slow = new CountDownLatch(100);
         CountDownLatch quick = new CountDownLatch(100);
         for (int i = 0; i < 100; i++) {
            later.schedule(0L, () -> {
               sleep(1_000L);
               slow.countDown();
            });
         }
         for (int i = 0; i < 100; i++) {
            later.schedule(0L, quick::countDown);
         }

         check(quick.await(4, TimeUnit.SECONDS), "a hundred that wait a second each do not hold up what comes after them");
         check(slow.await(20, TimeUnit.SECONDS), "and they are all done themselves");

         later.schedule(0L, () -> {
            throw new IllegalStateException("on purpose");
         });
         CountDownLatch after = new CountDownLatch(1);
         later.schedule(20L, after::countDown);
         check(after.await(10, TimeUnit.SECONDS) && errors.size() == 1, "one that throws is reported, and the others go on " + errors);

         CountDownLatch open = new CountDownLatch(1);
         CountDownLatch through = new CountDownLatch(300);
         for (int i = 0; i < 300; i++) {
            later.schedule(0L, () -> {
               try {
                  open.await();
               } catch (InterruptedException stop) {
                  Thread.currentThread().interrupt();
               }
               through.countDown();
            });
         }

         for (int i = 0; i < 100 && full.isEmpty(); i++) {
            sleep(100L);
         }
         Later.Load load = later.now();
         for (int i = 0; i < 100 && (load.slow() < 256 || load.behind() > 44); i++) { // on a busy computer the threads begin one after the other
            sleep(100L);
            load = later.now();
         }
         check(!full.isEmpty() && full.get(0) > 0, "when every lane there may be is stuck, it says so, and how many stand behind them " + full);
         check(load.lanes() == 256 && load.slow() == 256 && load.behind() == 44, "and there are never more than 256 threads: " + load);
         open.countDown();
         check(through.await(20, TimeUnit.SECONDS), "and once they come back, the rest is worked off as well");
         for (int i = 0; i < 50 && later.now().lanes() > 0; i++) {
            sleep(100L);
         }
         check(later.now().equals(new Later.Load(0, 0, 0)), "with nothing to do there is no thread: " + later.now());
      } finally {
         later.close();
         threads.shutdownNow();
      }
   }

   private static void sleep(long millis) {
      try {
         Thread.sleep(millis);
      } catch (InterruptedException stop) {
         Thread.currentThread().interrupt();
      }
   }

   // ---------------------------------------------------------------- lists inside lists

   /** Runs its list again and again; what M43d's repeat does, as bare as it can be. */
   private record Again(int times, long pause, ActionSequence list) implements FlowAction {
      @Override
      public Flow begin(ExecutionContext context) {
         int[] turn = {0};
         boolean[] paused = {true};
         return () -> {
            if (turn[0] == this.times) {
               return Turn.OVER;
            }

            if (this.pause > 0L && turn[0] > 0 && paused[0]) {
               paused[0] = false;
               return Turn.askAgainIn(this.pause);
            }

            paused[0] = true;
            turn[0]++;
            return Turn.run(this.list, context.withValues(Map.of("turn", String.valueOf(turn[0]))));
         };
      }

      @Override
      public List<ActionSequence> lists() {
         return List.of(this.list);
      }
   }

   private static ActionSequence list(Object... steps) {
      List<ActionSequence.Step> made = new ArrayList<>();
      for (Object step : steps) {
         made.add(step instanceof Long millis ? ActionSequence.Step.delay(millis) : ActionSequence.Step.of((Action)step));
      }

      return new ActionSequence("test", made, ActionSequence.proxyScheduler(), (message, error) -> said.add(message));
   }

   private static Action says(String text) {
      return context -> M1Runtime.event(text + context.argument("turn"));
   }

   private static void nested() {
      start();
      list(says("a"), new Again(3, 0L, list(says("b"), 1_000L, says("c"))), says("d")).run(ExecutionContext.of(steve));
      M1Runtime.runClock();
      M1Runtime.expect("a list in a list keeps its own place, with its pauses", "t=0 a", "t=0 b1", "t=1000 c1", "t=1000 b2", "t=2000 c2", "t=2000 b3", "t=3000 c3", "t=3000 d");

      start();
      list(new Again(3, 500L, list(says("b"))), says("d")).run(ExecutionContext.of(steve));
      M1Runtime.runClock();
      M1Runtime.expect("an action may pause between its lists", "t=0 b1", "t=500 b2", "t=1000 b3", "t=1000 d");

      // eight levels, each twice
      ActionSequence deep = list(says("x"));
      for (int level = 0; level < 8; level++) {
         deep = list(new Again(2, 0L, deep));
      }
      start();
      deep.run(ExecutionContext.of(steve));
      M1Runtime.runClock();
      check(M1Runtime.events.size() == 256, "eight levels of two turns each are 256 turns (" + M1Runtime.events.size() + ")");

      // a loop without a pause: no stack grows with it, and others get their turn now and then
      start();
      AtomicInteger turns = new AtomicInteger();
      long[] handed = {M1Runtime.sequence};
      onASmallStack(() -> list(new Again(1_000_000, 0L, list((Action)context -> turns.incrementAndGet()))).run(ExecutionContext.of(steve)));
      onASmallStack(M1Runtime::runClock);
      check(turns.get() == 1_000_000, "a million turns without a pause (" + turns.get() + ")");
      check(M1Runtime.sequence - handed[0] >= 1_000L, "and it let others at the thread in between, " + (M1Runtime.sequence - handed[0]) + " times");

      start();
      list(new Again(5, 0L, list(says("b"), 1_000L, says("c"))), says("d")).run(ExecutionContext.of(steve));
      until(1_000L);
      M1Runtime.active = false;
      M1Runtime.runClock();
      M1Runtime.expect("a player who leaves ends all of it", "t=0 b1", "t=1000 c1", "t=1000 b2");
      check(WaitingRuns.all().size() == 0, "and nothing waits for them any more");

      start();
      FlowAction broken = new FlowAction() {
         @Override
         public Flow begin(ExecutionContext context) {
            throw new IllegalStateException("on purpose");
         }

         @Override
         public List<ActionSequence> lists() {
            return List.of();
         }
      };
      list(says("a"), broken, says("d")).run(ExecutionContext.of(steve));
      M1Runtime.expect("one that cannot begin is reported, and the list goes on", "t=0 a", "t=0 d");
      check(said.size() == 1, "with one line in the console " + said);
   }

   private static void onASmallStack(Runnable run) {
      Thread thread = new Thread(null, run, "small", 160L * 1024L);
      thread.start();
      try {
         thread.join();
      } catch (InterruptedException stop) {
         Thread.currentThread().interrupt();
      }
   }

   // ---------------------------------------------------------------- while-running

   private static void triggers() throws Exception {
      String body = "      - {type: message, message: a}\n      - delay: 2s\n      - {type: message, message: b}\n";
      TriggerManager manager = manager("on: command\n    commands: [go]\n    while-running: together\n    actions:\n" + body);
      play(manager, 0L, 1_000L);
      M1Runtime.expect("together: both run side by side", "t=0 message:a", "t=1000 message:a", "t=2000 message:b", "t=3000 message:b");

      manager = manager("on: command\n    commands: [go]\n    while-running: skip\n    actions:\n" + body);
      play(manager, 0L, 1_000L, 2_500L);
      M1Runtime.expect("skip: the new one is left out while the one before runs", "t=0 message:a", "t=2000 message:b", "t=2500 message:a", "t=4500 message:b");
      check(history(manager).contains("SKIPPED runtime.history.skipped.running"), "and the history says why " + history(manager));

      manager = manager("on: command\n    commands: [go]\n    while-running: restart\n    actions:\n" + body);
      play(manager, 0L, 1_000L, 1_500L);
      M1Runtime.expect("restart: the one before ends where it stands", "t=0 message:a", "t=1000 message:a", "t=1500 message:a", "t=3500 message:b");
      check(WaitingRuns.all().size() == 0, "and what it waited for is let go");

      manager = manager("on: command\n    commands: [go]\n    while-running: queue\n    actions:\n" + body);
      play(manager, 0L, 500L, 1_000L);
      M1Runtime.expect("queue: one after the other", "t=0 message:a", "t=2000 message:b", "t=2000 message:a", "t=4000 message:b", "t=4000 message:a", "t=6000 message:b");
      check(standing() == 0, "and nothing is left standing in line " + standing());

      play(manager, 0L, 500L, 1_000L, -1_500L);
      M1Runtime.expect("queue: nobody runs for a player who has left", "t=0 message:a");
      check(standing() == 0 && WaitingRuns.all().size() == 0, "and nothing is kept for them");

      // a pause at the very end counts here: the next one comes after it
      manager = manager("on: command\n    commands: [go]\n    while-running: queue\n    actions:\n      - {type: message, message: a}\n      - delay: 1s\n");
      play(manager, 0L, 100L);
      M1Runtime.expect("queue: a delay at the end keeps the next one away", "t=0 message:a", "t=1000 message:a");

      // what is left out uses up nothing of the limits
      manager = manager("on: command\n    commands: [go]\n    while-running: skip\n    cooldown: 5s\n    actions:\n" + body);
      play(manager, 0L, 1_000L, 5_500L);
      M1Runtime.expect("skip with a cooldown: the one left out does not begin it anew", "t=0 message:a", "t=2000 message:b", "t=5500 message:a", "t=7500 message:b");
      manager = manager("on: command\n    commands: [go]\n    while-running: queue\n    max_times: 2\n    actions:\n" + body);
      play(manager, 0L, 100L, 200L, 300L);
      M1Runtime.expect("queue with max_times: asked when its turn comes", "t=0 message:a", "t=2000 message:b", "t=2000 message:a", "t=4000 message:b");
      check(standing() == 0, "and the line goes on past the ones that are refused");

      // two players do not know of each other
      manager = manager("on: command\n    commands: [go]\n    while-running: skip\n    actions:\n" + body);
      start();
      manager.command(steve, "/go");
      manager.command(alex, "/go");
      M1Runtime.runClock();
      M1Runtime.expect("each player has their own", "t=0 message:a", "t=0 message:a", "t=2000 message:b", "t=2000 message:b");

      // one that starts itself with its last action comes after itself, not beside it
      for (String mode : List.of("skip", "queue", "restart")) {
         manager = manager("on: [command, chain]\n    commands: [go]\n    while-running: " + mode
            + "\n    actions:\n      - {type: message, message: a}\n      - delay: 1s\n      - {type: run_trigger, trigger: t}\n", new ChainSettings(100, 4, 0, 1_000L));
         play(manager, 0L);
         M1Runtime.expect(mode + ": a trigger that calls itself at the end goes on", "t=0 message:a", "t=1000 message:a", "t=2000 message:a", "t=3000 message:a");
      }

      // a trigger that runs for the proxy
      manager = manager("on: interval\n    scope: proxy\n    every: 1s\n    while-running: skip\n    actions:\n      - {type: broadcast, message: a}\n      - delay: 2500ms\n      - {type: broadcast, message: b}\n");
      start();
      M1Runtime.online.remove(alex);
      for (long second = 0L; second <= 5L; second++) {
         until(second * 1_000L);
         manager.tick(List.of(steve), second * 1_000L);
      }
      M1Runtime.runClock();
      M1Runtime.online.add(alex);
      M1Runtime.expect("one without a player as well", "t=1000 message:a", "t=3500 message:b", "t=4000 message:a", "t=6500 message:b");
   }

   private static void commands() throws Exception {
      String body = "    command: /go\n    actions:\n      - {type: message, message: a}\n      - delay: 2s\n      - {type: message, message: b}\n";
      M1Runtime.permissions.clear();
      type("    type: sequence\n" + body, 0L, 1_000L);
      M1Runtime.expect("without the field both run", "t=0 message:a", "t=1000 message:a", "t=2000 message:b", "t=3000 message:b");
      type("    type: sequence\n    while-running: skip\n" + body, 0L, 1_000L, 2_500L);
      String busy = Messages.tr(steve, "chat.command.stillRunning", "command", "/go");
      M1Runtime.expect("skip: the player is told that it still runs", "t=0 message:a", "t=1000 message:" + prefix() + busy, "t=2000 message:b", "t=2500 message:a", "t=4500 message:b");
      type("    type: sequence\n    while-running: restart\n" + body, 0L, 1_000L);
      M1Runtime.expect("restart", "t=0 message:a", "t=1000 message:a", "t=3000 message:b");
      type("    type: sequence\n    while-running: queue\n" + body, 0L, 1_000L);
      M1Runtime.expect("queue", "t=0 message:a", "t=2000 message:b", "t=2000 message:a", "t=4000 message:b");

      // skip: the cooldown is asked only for one that may start
      type("    type: sequence\n    while-running: skip\n    cooldown: 5s\n" + body, 0L, 1_000L, 3_000L, 5_100L);
      check(M1Runtime.events.size() == 6 && M1Runtime.events.get(1).equals("t=1000 message:" + prefix() + busy) && M1Runtime.events.get(3).startsWith("t=3000 message:" + prefix())
         && !M1Runtime.events.get(3).contains(busy) && M1Runtime.events.get(4).equals("t=5100 message:a"), "skip with a cooldown says which of the two it is " + M1Runtime.events);
      check(standing() == 0, "nothing is left standing in line");
   }

   private static String prefix() {
      return M1Runtime.text(com.bachcter.velocityconduit.util.Usefuls.PREFIX);
   }

   /** Types /go at these times. */
   private static void type(String yaml, long... times) throws Exception {
      Problems problems = new Problems();
      CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(List.of(new ConfigManager.Source("commands/test.yml",
         document("commands:\n  go:\n" + yaml).getSection("commands"))), problems, REGISTRIES);
      check(!problems.hasErrors() && parsed.commands().size() == 1, "the command loads " + problems.entries());
      BaseCommand command = parsed.commands().get(0);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.getRoot().addChild(CommandRegisterer.tree(command.name, command, List.of(),
         CommandRegisterer.proxyExecutor(command, new CommandCooldowns(() -> M1Runtime.now * 1_000_000L)), true).build());
      start();
      for (long time : times) {
         until(time);
         dispatcher.execute("go", steve);
      }

      M1Runtime.runClock();
   }

   // ---------------------------------------------------------------- chains without a limit

   private static void endless() throws Exception {
      ChainSettings forGood = new ChainSettings(100, ChainSettings.NO_LIMIT, 0, 1_000L);
      String paused = "on: [command, chain]\n    commands: [go]\n    actions:\n      - {type: message, message: a}\n      - delay: 1s\n      - {type: run_trigger, trigger: t}\n";
      TriggerManager manager = manager(paused, forGood);
      start();
      manager.command(steve, "/go");
      until(3_600_000L);
      check(M1Runtime.events.size() == 3_601, "a loop with a second between its turns made " + M1Runtime.events.size() + " turns in an hour");
      check(said.isEmpty() && slowed() == 0L, "nobody complains, and it is not held up " + said);
      check(WaitingRuns.all().size() == 1 && waiting() == 1, "one thing waits, however long it goes on (" + WaitingRuns.all().size() + ", " + waiting() + " in the book)");
      M1Runtime.active = false;
      manager.disconnected(steve);
      M1Runtime.runClock();
      check(M1Runtime.events.size() == 3_601 && WaitingRuns.all().size() == 0 && waiting() == 0, "it ends with the player who leaves");

      // a tick in every turn is never held up, also with ten triggers in a row
      StringBuilder ring = new StringBuilder("on: [command, chain]\n    commands: [go]\n    actions:\n      - {type: message, message: a}\n      - delay: 50ms\n    then: [t1]\n");
      for (int i = 1; i < 10; i++) {
         ring.append("  t").append(i).append(":\n    on: chain\n    actions:\n      - {type: actionbar, message: b}\n    then: [t").append(i == 9 ? "" : i + 1).append("]\n");
      }
      manager = manager(ring.toString(), forGood);
      start();
      manager.command(steve, "/go");
      until(60_000L);
      check(M1Runtime.events.size() == 1_201 * 10 - 9 && slowed() == 0L, "ten triggers in a ring with one tick of pause make 20 turns a second (" + M1Runtime.events.size() + " runs in a minute)");
      leave(manager);

      // without a pause: a hundred at once, then one in every tick
      manager = manager("on: [command, chain]\n    commands: [go]\n    actions:\n      - {type: message, message: a}\n    then: [t]\n", forGood);
      start();
      manager.command(steve, "/go");
      until(0L);
      int atOnce = M1Runtime.events.size();
      until(10_000L);
      check(atOnce == 100 && M1Runtime.events.size() == 300, "a loop without a pause: " + atOnce + " turns at once, then 20 a second (" + M1Runtime.events.size() + " after ten seconds)");
      check(slowed() > 0L, "the book knows that it was held up, " + slowed() + " times");
      check(said.size() == 1 && said.get(0).contains("'t'") && said.get(0).contains("50ms"), "and the console says it once " + said);
      manager.command(alex, "/go");
      until(20_000L);
      check(said.size() == 1, "not again for the next player");
      leave(manager);

      // the example of the Wiki, in both languages: typed instead of joined, twice, and still one line
      for (String language : List.of("en", "vi")) {
         String page = Files.readString(Path.of("docs/wiki", language, "chains.md")).replace("\r", "");
         int from = page.indexOf("\n  hotbar-tip:\n") + "\n  hotbar-tip:\n    ".length();
         String example = page.substring(from, page.indexOf("```", from)).replace("[join, chain]", "[command, chain]\n    commands: [go]").replace("[hotbar-tip]", "[t]");
         manager = manager(example, forGood);
         start();
         manager.command(steve, "/go");
         until(9_000L);
         manager.command(steve, "/go");
         until(60_000L);
         check(M1Runtime.events.size() == 31 && said.isEmpty() && slowed() == 0L && waiting() == 1, language + ": the loop of the Wiki goes on by itself, one at a time (" + M1Runtime.events.size() + ") " + said + history(manager).stream().distinct().toList());
         leave(manager);
      }

      // it is switched off, or given a limit again, while it runs for both
      manager = manager(paused, forGood);
      start();
      manager.command(steve, "/go");
      manager.command(alex, "/go");
      until(5_500L);
      manager.apply(TriggerSet.EMPTY, forGood);
      M1Runtime.runClock();
      check(M1Runtime.events.size() == 12 && WaitingRuns.all().size() == 0, "a trigger that is switched off ends its loops at their next turn (" + M1Runtime.events.size() + ")");
      check(said.size() == 1, "and one line in the console is enough for all of them " + said);
      manager = manager(paused, forGood);
      TriggerSet set = manager.current();
      start();
      manager.command(steve, "/go");
      manager.command(alex, "/go");
      until(5_500L);
      manager.apply(set, new ChainSettings(100, 4, 0, 1_000L));
      M1Runtime.runClock();
      check(M1Runtime.events.size() == 12 && said.size() == 1 && said.get(0).contains("chain.max-runs (4)"), "a limit that comes back ends them as well " + said);

      // a trigger that starts two turns in every turn
      for (String delay : List.of("", "      - delay: 1s\n")) {
         manager = manager("on: [command, chain]\n    commands: [go]\n    actions:\n" + delay + "      - {type: run_trigger, trigger: t}\n      - {type: run_trigger, trigger: t}\n", forGood);
         start();
         manager.command(steve, "/go");
         M1Runtime.runClock();
         check(said.size() == 1 && said.get(0).contains("10000"), "one that doubles in every turn is stopped" + (delay.isEmpty() ? "" : ", with a pause as well") + " " + said);
         check(WaitingRuns.all().size() == 0 && waiting() == 0, "and leaves nothing behind");
         check(history(manager).contains("STOPPED log.trigger.chainGrows"), "the history says so");
      }

      // a limit of 1.13 counts as before
      manager = manager(paused, new ChainSettings(100, 7, 0, 1_000L));
      play(manager, 0L);
      check(M1Runtime.events.size() == 7 && said.size() == 1 && said.get(0).contains("chain.max-runs (7)") && said.get(0).contains("0"), "with a limit it ends there, and the console says how to raise it " + said);
   }

   private static void leave(TriggerManager manager) {
      M1Runtime.active = false;
      manager.disconnected(steve);
      manager.disconnected(alex);
      M1Runtime.runClock();
   }

   private static LoadBook.Line line() {
      return LoadBook.all().lastHour().stream().filter(line -> line.kind() == LoadBook.Kind.TRIGGER && line.name().equals(name)).findFirst()
         .orElse(new LoadBook.Line(LoadBook.Kind.TRIGGER, name, 0L, 0L, 0L, 0L, 0));
   }

   private static long slowed() {
      return line().slowed();
   }

   private static int waiting() {
      return line().waiting();
   }

   // ---------------------------------------------------------------- the rest

   private static void values() {
      ExecutionContext context = new ExecutionContext(null, name -> "typed " + name).withValues(Map.of("a", "1", "b", "2"));
      for (int i = 0; i < 100_000; i++) {
         context = context.withValues(Map.of("a", String.valueOf(i)));
      }

      check(context.argument("a").equals("99999") && context.argument("b").equals("2") && context.argument("c").equals("typed c"),
         "values laid over values a hundred thousand times are found as fast as the first");
   }

   private static void book() {
      long[] millis = {0L};
      long[] nanos = {0L};
      LoadBook book = new LoadBook(() -> millis[0], () -> nanos[0]);
      LoadBook.Entry outer = book.of(LoadBook.Kind.TRIGGER, "outer");
      LoadBook.Entry inner = book.of(LoadBook.Kind.TRIGGER, "Inner");
      check(book.of(LoadBook.Kind.TRIGGER, "inner") == inner && book.of(LoadBook.Kind.COMMAND, "inner") != inner, "a name is one entry however it is written, a command another");
      outer.ran();
      long first = outer.begin();
      nanos[0] += 10L;
      inner.ran();
      long second = inner.begin();
      nanos[0] += 100L;
      inner.end(second);
      nanos[0] += 5L;
      outer.end(first);
      check(book.lastHour().equals(List.of(
         new LoadBook.Line(LoadBook.Kind.TRIGGER, "Inner", 1L, 100L, 100L, 0L, 0), new LoadBook.Line(LoadBook.Kind.TRIGGER, "outer", 1L, 15L, 15L, 0L, 0))),
         "what one starts is not counted twice " + book.lastHour());

      millis[0] = 59 * 60_000L;
      inner.ran();
      inner.waits();
      check(book.lastHour().stream().mapToLong(LoadBook.Line::runs).sum() == 3L, "all of the last hour is there");
      millis[0] = 61 * 60_000L;
      check(book.lastHour().equals(List.of(new LoadBook.Line(LoadBook.Kind.TRIGGER, "Inner", 1L, 0L, 0L, 0L, 1))), "what is older is gone " + book.lastHour());
      millis[0] = 24 * 60 * 60_000L;
      check(book.lastHour().equals(List.of(new LoadBook.Line(LoadBook.Kind.TRIGGER, "Inner", 0L, 0L, 0L, 0L, 1))), "what still waits is there however long it does");
      inner.goesOn();
      check(book.lastHour().isEmpty(), "and with it the last one goes");
   }

   /** What /velocityconduit load says of an hour that is made up. */
   private static void loadCommand() throws Exception {
      long[] millis = {0L};
      long[] nanos = {0L};
      int[] behind = {0};
      LoadBook book = new LoadBook(() -> millis[0], () -> nanos[0]);
      java.util.function.Supplier<List<String>> asked = () -> {
         List<String> lines = new ArrayList<>();
         com.mojang.brigadier.CommandDispatcher<com.velocitypowered.api.command.CommandSource> commands = new com.mojang.brigadier.CommandDispatcher<>();
         commands.register(new com.bachcter.velocityconduit.commands.LoadCommand(() -> com.bachcter.velocityconduit.actions.LoadNow.of(
            book, new com.bachcter.velocityconduit.actions.Later.Load(behind[0], 9, 4), (kind, name) -> true)).build());
         try {
            commands.execute("load", new com.velocitypowered.api.command.CommandSource() {
               @Override
               public com.velocitypowered.api.permission.Tristate getPermissionValue(String permission) {
                  return com.velocitypowered.api.permission.Tristate.TRUE;
               }

               @Override
               public void sendMessage(net.kyori.adventure.text.Component message) {
                  lines.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(message));
               }
            });
         } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw new IllegalStateException(e);
         }
         return lines;
      };
      millis[0] = 90_000L;
      List<String> said = asked.get();
      check(said.size() == 1 && said.get(0).endsWith("No command and no trigger ran in the last 1 minute 30 seconds."), "nothing ran " + said);

      millis[0] = 200 * 60_000L;
      check(book.covered() == 55 * 60_000L, "the numbers are about nearly an hour, not about all the time " + book.covered());
      for (int at = 0; at < 14; at++) {
         LoadBook.Entry entry = book.of(at == 0 ? LoadBook.Kind.COMMAND : LoadBook.Kind.TRIGGER, "work-" + at);
         entry.ran();
         long began = entry.begin();
         nanos[0] += (at == 0 ? 3_100_000_000L : 20_000_000L - at * 1_000_000L);
         entry.end(began);
         if (at == 1) entry.waits();
         if (at == 13) entry.slowed();
      }

      LoadBook.Entry look = book.of(LoadBook.Kind.LOOK, "");
      long began = look.begin();
      nanos[0] += 40_000L;
      look.end(began);
      said = asked.get();
      check(said.get(0).endsWith("Load in the last 55 minutes: VelocityConduit was at work for 3.3 s, that is 0.1 % of one processor core."), "the hour in one sentence " + said.get(0));
      check(said.get(1).equals(" - /work-0: 1 run, 3.1 s of work, 3.1 s at the longest") && said.get(2).equals(" - work-1: 1 run, 19 ms of work, 19 ms at the longest, 1 waiting"), "what was the most work first " + said.subList(1, 3));
      check(said.size() == 14 && said.get(11).startsWith(" - work-13: 1 run, 7 ms of work, 7 ms at the longest. It calls itself again and again") && said.get(12).equals(" ... and 3 more with less work."),
         "ten of them, and what was slowed down " + said);
      check(said.get(13).endsWith("0.04 ms of work, 0.04 ms at the longest."), "the look at all players last " + said.get(13));
      behind[0] = 30;
      check(asked.get().get(1).startsWith(" 30 tasks stand in line behind 4 slow ones"), "and what is held up at once");
   }

   private static void look() throws Exception {
      StringBuilder yaml = new StringBuilder();
      for (int i = 0; i < 1_000; i++) {
         yaml.append(i == 0 ? "" : "  t" + i + ":\n    ").append("on: conditions_met\n    conditions:\n      - permission: look.").append(i)
            .append("\n    actions:\n      - {type: message, message: \"").append(i).append("\"}\n");
      }

      TriggerManager manager = manager(yaml.toString());
      start();
      List<Player> many = new ArrayList<>();
      long[] asked = new long[3_000_000];
      AtomicInteger count = new AtomicInteger();
      for (int i = 0; i < 1_000; i++) {
         many.add(asking("P" + i, new UUID(1L, i), asked, count));
      }

      many.forEach(player -> manager.connected(player, null));
      M1Runtime.events.clear();
      count.set(0);
      long began = System.nanoTime();
      manager.tick(many, 1_000L);
      long atOnce = System.nanoTime() - began;
      check(count.get() == 1_000_000 && M1Runtime.events.size() == 1_000, "one look asks a million conditions and starts what became true (" + count.get() + ", " + M1Runtime.events.size() + ") in " + atOnce / 1_000_000L + " ms");

      count.set(0);
      M1Runtime.events.clear();
      began = System.nanoTime();
      manager.look(many);
      long spread = System.nanoTime() - began;
      check(count.get() == 1_000_000 && M1Runtime.events.isEmpty(), "spread over its second it asks the same, and what held already does not start again");
      List<Long> stretches = new ArrayList<>();
      long from = asked[0];
      for (int i = 1; i < count.get(); i++) {
         if (asked[i] - asked[i - 1] > 5_000_000L) {
            stretches.add(asked[i - 1] - from);
            from = asked[i];
         }
      }
      Collections.sort(stretches);
      long usual = stretches.isEmpty() ? spread : stretches.get(stretches.size() * 9 / 10);
      check(stretches.size() >= 3 && usual < 100_000_000L, "with rests between: nine of ten stretches are shorter than " + usual / 1_000_000.0 + " ms, " + stretches.size() + " of them in " + spread / 1_000_000L + " ms");
      manager.disconnected(many.get(0));
   }

   /** Has every tenth of the first ten permissions, and writes down when it was asked. */
   private static Player asking(String username, UUID id, long[] asked, AtomicInteger count) {
      Player plain = M1Runtime.newPlayer(username, id);
      M1Runtime.online.remove(plain);
      String own = "look." + id.getLeastSignificantBits();
      return (Player)java.lang.reflect.Proxy.newProxyInstance(M43EngineCheck.class.getClassLoader(), new Class<?>[]{Player.class}, (proxy, method, args) -> {
         if (method.getName().equals("hasPermission")) {
            int at = count.getAndIncrement();
            if (at < asked.length) {
               asked[at] = System.nanoTime();
            }

            return own.equals(args[0]);
         }

         if (method.getName().equals("equals")) {
            return proxy == args[0];
         }

         return java.lang.reflect.Proxy.getInvocationHandler(plain).invoke(plain, method, args);
      });
   }

   // ---------------------------------------------------------------- helpers

   private static String name = "t";

   private static TriggerManager manager(String body) throws Exception {
      return manager(body, ChainSettings.DEFAULTS);
   }

   /** A manager of its own with the trigger 't', whose lines are given. */
   private static TriggerManager manager(String body, ChainSettings chain) throws Exception {
      StateStore store = JsonStateStore.open(directory.resolve("state" + stores++ + ".json"), (delay, task) -> {
      }, (message, error) -> said.add(message), () -> wall + M1Runtime.now);
      TriggerManager manager = new TriggerManager(store, (message, error) -> said.add(message), Later::run, () -> M1Runtime.now, REGISTRIES);
      Problems problems = new Problems();
      // each has a name of its own, so that the book starts anew
      TriggerSet set = manager.parse(List.of(new ConfigManager.Source("triggers/test.yml", document("triggers:\n  t:\n    " + body).getSection("triggers"))), problems, chain);
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries() + "\n" + body);
      }

      manager.apply(set, chain);
      return manager;
   }

   private static YamlDocument document(String yaml) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
   }

   /** The clock goes on to this time, also when nothing happens until then. */
   private static void until(long time) {
      M1Runtime.runUntil(time);
      M1Runtime.now = time;
   }

   private static void start() {
      M1Runtime.reset(true);
      M1Runtime.currentServer = "lobby";
      said.clear();
      forgetTheHour();
   }

   /** The book of the plugin starts anew. */
   private static void forgetTheHour() {
      try {
         java.lang.reflect.Field entries = LoadBook.class.getDeclaredField("entries");
         entries.setAccessible(true);
         ((Map<?, ?>)entries.get(LoadBook.all())).clear();
      } catch (ReflectiveOperationException e) {
         throw new IllegalStateException(e);
      }
   }

   /** Types /go at these times; at a time below zero the player leaves. */
   private static void play(TriggerManager manager, long... times) {
      start();
      for (long time : times) {
         until(Math.abs(time));
         if (time < 0L) {
            M1Runtime.active = false;
            manager.disconnected(steve);
         } else {
            manager.command(steve, "/go");
         }
      }

      M1Runtime.runClock();
   }

   /** The history of the manager, the oldest first. */
   private static List<String> history(TriggerManager manager) {
      List<RunHistory.Entry> newest = new ArrayList<>(manager.history().newest(RunHistory.all(), 1_000));
      Collections.reverse(newest);
      return newest.stream().map(entry -> entry.outcome() + (entry.detail() == null ? "" : " " + entry.detail().key())).collect(Collectors.toList());
   }

   /** How many definitions run or stand in line with while-running, for whoever it may be. */
   private static int standing() throws Exception {
      java.lang.reflect.Field slots = OneAtATime.class.getDeclaredField("slots");
      slots.setAccessible(true);
      return ((Map<?, ?>)slots.get(OneAtATime.all())).size();
   }
}
