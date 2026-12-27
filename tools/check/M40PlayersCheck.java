import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.HistoryCommand;
import com.bachcter.velocityconduit.commands.StateCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.Suggest;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M40f: a proxy with a thousand players online. Two looks at the triggers never run at the same time and nobody gets a
 * message twice; a late look runs what was due once; a trigger that never comes back does not hold up the others; one
 * reminder for everyone leaves the history of the other triggers alone; and a command offers the names that fit, at most
 * fifty. Counts what happened; the few time limits are many times what this takes. Needs no proxy.
 */
public final class M40PlayersCheck {
   private static final int PLAYERS = 1000;
   private static int passed;
   private static int failed;
   private static Path directory;
   private static int stores;

   /** How many messages each player got. */
   private static final Map<UUID, AtomicInteger> SENT = new ConcurrentHashMap<>();
   /** What a player's permission check does first; a check puts a wait in here. */
   private static volatile java.util.function.BiConsumer<Integer, String> asked = (number, permission) -> { };
   private static volatile boolean inVain;

   public static void main(String[] args) throws Exception {
      directory = Files.createTempDirectory("m40players");
      try {
         section("one look at a time");
         oneLookAtATime();
         section("a late look");
         lateLook();
         lateSchedule();
         section("a trigger that never comes back");
         stuckTrigger();
         section("the history");
         history();
         section("names while typing");
         names();
         section("what it costs");
         cost();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         failed++;
      } finally {
         try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
         }
      }

      System.out.println("\nM40PlayersCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- the clock

   private static void oneLookAtATime() throws Exception {
      World world = new World("""
         tip:
           on: interval
           every: 10m
           actions:
             - type: message
               message: "Vote for us"
         """);
      List<Player> online = world.join(PLAYERS);
      int rounds = 40, threads = 4, wrong = 0;
      Thread[] looks = new Thread[threads];
      CyclicBarrier together = new CyclicBarrier(threads);
      for (int round = 1; round <= rounds; round++) {
         world.now.addAndGet(600_000L);
         for (int index = 0; index < threads; index++) {
            looks[index] = new Thread(() -> {
               try {
                  together.await();
               } catch (Exception impossible) {
                  throw new IllegalStateException(impossible);
               }
               world.manager.tick(online);
            });
            looks[index].start();
         }
         for (Thread look : looks) look.join();
         int expected = round;
         wrong += (int) online.stream().filter(player -> sent(player) != expected).count();
      }
      check(wrong == 0, threads + " looks at the same moment, " + rounds + " times: each of the " + PLAYERS + " players got each message once (" + wrong + " did not)");
      check(world.errors.isEmpty(), "nothing went wrong meanwhile " + world.errors);

      // a look that is busy with the first player while the next one is due
      CountDownLatch entered = new CountDownLatch(1), leave = new CountDownLatch(1);
      World slow = new World("""
         tip:
           on: interval
           every: 10m
           conditions:
             - permission: slow
           actions:
             - type: message
               message: "Vote for us"
         """);
      List<Player> few = slow.join(5);
      slow.now.addAndGet(600_000L);
      asked = (number, permission) -> {
         if (number == 0) {
            entered.countDown();
            await(leave);
         }
      };
      Thread first = new Thread(() -> slow.manager.tick(few));
      first.start();
      await(entered);
      for (int second = 0; second < 3; second++) {
         slow.now.addAndGet(1000L);
         slow.manager.tick(few);
      }
      check(few.stream().allMatch(player -> sent(player) == 0), "the looks that come while one is busy do nothing");
      leave.countDown();
      first.join();
      asked = (number, permission) -> { };
      check(few.stream().allMatch(player -> sent(player) == 1), "the busy one finishes its work");
      slow.now.addAndGet(1000L);
      slow.manager.tick(few);
      check(few.stream().allMatch(player -> sent(player) == 1) && slow.errors.isEmpty(), "and the next finds nothing left to do, without a word in the log " + slow.errors);
   }

   private static void lateLook() throws Exception {
      World world = new World("""
         tip:
           on: interval
           every: 1m
           actions:
             - type: message
               message: "Vote for us"
         """);
      List<Player> online = world.join(3);
      world.now.addAndGet(7 * 60_000L);
      world.manager.tick(online);
      world.manager.tick(online);
      check(online.stream().allMatch(player -> sent(player) == 1), "an interval that was due seven times runs once");
      world.now.addAndGet(60_000L);
      world.manager.tick(online);
      check(online.stream().allMatch(player -> sent(player) == 2), "and goes on from there");
   }

   private static void lateSchedule() throws Exception {
      String yaml = """
         news:
           on: schedule
           at: ["21:30", "21:31"]
           timezone: UTC
           actions:
             - type: broadcast
               message: "News"
         """;
      check(runsAt(yaml, "21:29:59", "21:30:00", "21:30:01") == 1, "a schedule runs when its minute begins");
      check(runsAt(yaml, "21:29:58", "21:32:10", "21:32:11") == 1, "two of its minutes passed while a look was busy: it runs once");
      check(runsAt(yaml, "21:29:58", "21:30:30", "21:31:20") == 2, "each of its minutes runs once when both are seen");
      check(runsAt(yaml, "21:29:58", "21:36:00") == 1 && runsAt(yaml, "21:29:58", "21:37:00") == 0, "up to five minutes late, and no later");
      check(runsAt(yaml, "21:32:00", "21:32:01") == 0 && runsAt(yaml, "21:30:10", "21:30:59") == 0, "what passed before the trigger was loaded, or began then, is not made up for");
      check(runsAt(yaml, "21:31:30", "21:29:00", "21:30:00") == 1, "a clock that is set back does not confuse it");
   }

   /** How often a trigger runs when the looks come at these times of one day (UTC). */
   private static int runsAt(String yaml, String... times) throws Exception {
      World world = new World(yaml);
      for (String time : times) {
         world.now.set(ZonedDateTime.of(LocalDateTime.parse("2026-12-25T" + time), ZoneOffset.UTC).toInstant().toEpochMilli());
         world.manager.tick(List.of());
      }
      return world.manager.history().newest(RunHistory.forTrigger("news"), 1).stream().mapToInt(RunHistory.Entry::count).sum();
   }

   private static void stuckTrigger() throws Exception {
      String yaml = """
         slow:
           on: conditions_met
           conditions:
             - permission: slow
           actions:
             - type: message
               message: "You may"
         tip:
           on: interval
           every: 5s
           actions:
             - type: message
               message: "Vote for us"
         """;
      World world = new World(yaml);
      List<Player> online = world.join(20);
      Set<Integer> waiting = ConcurrentHashMap.newKeySet();
      CountDownLatch[] leave = {new CountDownLatch(1)};
      asked = (number, permission) -> {
         if (number == 3 && permission.equals("slow") && leave[0].getCount() > 0) {
            waiting.add(number);
            await(leave[0]);
         }
      };
      Thread hung = new Thread(() -> world.manager.tick(online), "the look that hangs");
      hung.start();
      until(() -> !waiting.isEmpty());
      int before = total(online);
      for (int second = 1; second <= 10; second++) {
         world.now.addAndGet(1000L);
         world.manager.tick(online);
      }
      check(total(online) == before && world.errors.isEmpty(), "for ten seconds the other looks wait for it");
      world.now.addAndGet(1000L);
      world.manager.tick(online);
      check(world.errors.size() == 1 && world.errors.get(0).contains("'slow'") && world.errors.get(0).contains("triggers/test.yml") && world.errors.get(0).contains("Player_3") && world.errors.get(0).contains("10 seconds"),
         "then the log says which trigger, in which file and for whom " + world.errors);
      check(Arrays.stream(world.causes.get(0).getStackTrace()).anyMatch(line -> line.getMethodName().equals("await")), "and shows where it hangs");
      check(online.stream().allMatch(player -> tips(player, world) == 1), "the others go on: everyone got the reminder once");
      for (int second = 0; second < 5; second++) {
         world.now.addAndGet(1000L);
         world.manager.tick(online);
      }
      check(online.stream().allMatch(player -> tips(player, world) == 2) && world.errors.size() == 1, "and keep going, with that one line in the log " + world.errors.size());

      leave[0].countDown();
      hung.join();
      int late = (int) online.stream().filter(player -> runs(player, world, "slow") > 0).count();
      check(late < online.size(), "when it comes back it stops there (" + late + " players), for the looks after it to go on");
      world.now.addAndGet(1000L);
      world.manager.tick(online);
      check(online.stream().allMatch(player -> runs(player, world, "slow") == 1), "and the trigger runs again: everyone got its message once");

      // it hangs again, and this time the admin changes the file and reloads
      leave[0] = new CountDownLatch(1);
      waiting.clear();
      world.manager.apply(triggers(yaml.replace("slow:\n", "slower:\n").replace("\"You may\"", "\"You may now\"")), ChainSettings.DEFAULTS);
      Thread again = new Thread(() -> world.manager.tick(online), "the look that hangs again");
      again.start();
      until(() -> !waiting.isEmpty());
      for (int second = 1; second <= 12; second++) {
         world.now.addAndGet(1000L);
         world.manager.tick(online);
      }
      check(world.errors.size() == 2 && world.errors.get(1).contains("'slower'"), "the next one that hangs is named too " + world.errors);
      asked = (number, permission) -> { };
      world.manager.apply(triggers(yaml.replace("slow:\n", "slower:\n").replace("\"You may\"", "\"You may again\"")), ChainSettings.DEFAULTS);
      world.now.addAndGet(1000L);
      world.manager.tick(online);
      check(online.stream().skip(3).allMatch(player -> runs(player, world, "slower") >= 1), "after a reload it runs at once, though the old look still hangs");
      leave[0].countDown();
      again.join();
      world.now.addAndGet(1000L);
      world.manager.tick(online);
      check(world.errors.size() == 2, "and that look ends quietly " + world.errors.size());
   }

   // ---------------------------------------------------------------- the history and the names

   private static void history() throws Exception {
      World world = new World("""
         tip:
           on: interval
           every: 10m
           actions:
             - type: message
               message: "Vote for us"
         """);
      List<Player> online = world.join(PLAYERS);
      RunHistory history = world.manager.history();
      history.record("restart-warning", null, null, "schedule", RunHistory.Outcome.FAILED, null);
      List<Player> others = players(PLAYERS, 21 * PLAYERS);
      for (int round = 0; round < 22; round++) {
         List<Player> crowd = round == 0 ? online : others.subList((round - 1) * PLAYERS, round * PLAYERS);
         for (Player player : crowd) world.manager.connected(player, null);
         world.now.addAndGet(600_000L);
         world.manager.tick(crowd);
      }
      check(history.count(RunHistory.forTrigger("tip")) > 4 * PLAYERS, "one reminder ran for " + 22 * PLAYERS + " players; the last " + history.count(RunHistory.forTrigger("tip")) + " are kept");
      check(history.count(RunHistory.forTrigger("restart-warning")) == 1, "the warning that failed before all of them is still there");
      check(history.count(RunHistory.all()) == RunHistory.CAPACITY, "the whole history keeps its limit of " + RunHistory.CAPACITY);
   }

   private static void names() throws Exception {
      World world = new World("tip:\n  on: join\n  actions:\n    - type: message\n      message: \"x\"\n");
      List<Player> online = world.join(PLAYERS);
      check(offered("", online).size() == Suggest.MOST, "with nothing typed, " + Suggest.MOST + " of " + PLAYERS + " names are offered");
      check(offered("player_99", online).equals(List.of("Player_99", "Player_990", "Player_991", "Player_992", "Player_993", "Player_994", "Player_995", "Player_996", "Player_997", "Player_998", "Player_999")),
         "then those that begin with what was typed, however it is written " + offered("player_99", online));
      check(offered("nobody", online).isEmpty() && offered("ayer_1", online).isEmpty(), "and none when no name begins like that");
      List<String> all = offered("", online);
      check(all.equals(all.stream().sorted(String.CASE_INSENSITIVE_ORDER).toList()), "in alphabetical order");

      ProxyServer proxy = (ProxyServer) Proxy.newProxyInstance(M40PlayersCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (self, method, args) -> switch (method.getName()) {
         case "getAllPlayers" -> online;
         case "getPlayer" -> Optional.empty();
         default -> null;
      });
      CommandSource console = (CommandSource) Proxy.newProxyInstance(M40PlayersCheck.class.getClassLoader(), new Class<?>[] {CommandSource.class}, (self, method, args) ->
         method.getReturnType() == boolean.class ? (Object) true : null);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.literal("vc");
      root.then(new HistoryCommand(proxy, world.store, world.manager.history(), () -> world.manager.current().all()).build());
      root.then(new StateCommand(proxy, world.store, () -> world.manager.current().all()).build());
      dispatcher.register(root);
      for (String typed : List.of("vc history player ", "vc state reset ", "vc state forget ")) {
         int none = dispatcher.getCompletionSuggestions(dispatcher.parse(typed, console)).get().getList().size();
         List<String> some = dispatcher.getCompletionSuggestions(dispatcher.parse(typed + "PLAYER_12", console)).get().getList().stream().map(Suggestion::getText).toList();
         check(none == Suggest.MOST && some.size() == 11 && some.get(0).equals("Player_12"), "/" + typed.trim() + " offers " + none + " names, and " + some.size() + " after PLAYER_12");
      }

      // every completion with names goes through the one that filters and limits; what is left are fixed words
      Pattern direct = Pattern.compile("builder(?:\\s*\\.|::)suggest\\(?([^;]*)");
      Set<String> found = new TreeSet<>();
      try (Stream<Path> files = Files.walk(Path.of("src/main/java"))) {
         for (Path file : files.filter(path -> path.toString().endsWith(".java") && !path.endsWith("Suggest.java")).toList()) {
            Matcher matcher = direct.matcher(Files.readString(file, StandardCharsets.UTF_8));
            while (matcher.find()) {
               String what = matcher.group(1).strip();
               if (!what.startsWith("\"") && !what.startsWith("action)") && !what.startsWith("mode)")) found.add(file.getFileName() + ": " + what);
            }
         }
      }
      check(found.isEmpty(), "no command offers names past that limit " + found);
   }

   private static List<String> offered(String typed, List<Player> online) throws Exception {
      SuggestionsBuilder builder = new SuggestionsBuilder("/x " + typed, 3);
      return Suggest.names(builder, online.stream().map(Player::getUsername)).get().getList().stream().map(Suggestion::getText).toList();
   }

   // ---------------------------------------------------------------- the cost

   private static void cost() throws Exception {
      StringBuilder yaml = new StringBuilder();
      for (int index = 0; index < 100; index++) {
         yaml.append(index % 2 == 0
            ? "met" + index + ":\n  on: conditions_met\n  conditions:\n    - server: arena\n    - permission: vip\n  actions:\n    - type: message\n      message: \"x\"\n"
            : "every" + index + ":\n  on: interval\n  every: " + (index < 20 ? "10m" : "10h") + "\n  actions:\n    - type: message\n      message: \"<aqua>Hello %player_name%\"\n");
      }
      World world = new World(yaml.toString());
      List<Player> online = world.join(PLAYERS);
      long quiet = Long.MAX_VALUE;
      for (int look = 0; look < 30; look++) {
         world.now.addAndGet(1000L);
         long start = System.nanoTime();
         world.manager.tick(online);
         quiet = Math.min(quiet, System.nanoTime() - start);
      }
      check(quiet < 250_000_000L, "a look with 100 triggers and nothing due takes " + quiet / 10_000L / 100.0 + " ms (at most 250)");
      int before = total(online);
      world.now.addAndGet(600_000L);
      long start = System.nanoTime();
      world.manager.tick(online);
      long due = System.nanoTime() - start;
      check(total(online) - before == 10 * PLAYERS, "ten reminders due at once reach all " + PLAYERS + " players");
      check(due < 10_000_000_000L, "that look takes " + due / 1_000_000L + " ms (at most 10,000)");
      check(world.errors.isEmpty(), "nothing went wrong " + world.errors);
   }

   // ---------------------------------------------------------------- a proxy to look at

   private static final class World {
      final AtomicLong now = new AtomicLong(1_000_000L);
      final List<String> errors = new CopyOnWriteArrayList<>();
      final List<Throwable> causes = new CopyOnWriteArrayList<>();
      final StateStore store;
      final TriggerManager manager;

      World(String yaml) throws Exception {
         this.store = JsonStateStore.open(directory.resolve("state" + ++stores + ".json"), (delay, task) -> { }, (message, error) -> this.errors.add(message));
         this.manager = new TriggerManager(this.store, (message, error) -> {
            this.errors.add(message);
            this.causes.add(error);
         }, (delay, task) -> task.run(), this.now::get, RegistrySet.builtIns().build());
         this.manager.apply(triggers(yaml), ChainSettings.DEFAULTS);
      }

      List<Player> join(int count) {
         List<Player> online = players(0, count);
         for (Player player : online) this.manager.connected(player, null);
         return online;
      }
   }

   private static TriggerSet triggers(String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("triggers:\n" + yaml.indent(2)).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors()) throw new IllegalStateException(problems.entries().toString());
      return set;
   }

   private static List<Player> players(int from, int count) {
      SENT.clear();
      return IntStream.range(from, from + count).mapToObj(M40PlayersCheck::player).toList();
   }

   private static Player player(int number) {
      String name = "Player_" + number;
      UUID id = new UUID(7L, number);
      ServerInfo info = new ServerInfo(number % 2 == 0 ? "lobby" : "survival", new InetSocketAddress("127.0.0.1", 25566));
      Optional<ServerConnection> connection = Optional.of((ServerConnection) Proxy.newProxyInstance(M40PlayersCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class},
         (self, method, args) -> method.getName().equals("getServerInfo") ? info : null));
      AtomicInteger sent = SENT.computeIfAbsent(id, key -> new AtomicInteger());
      return (Player) Proxy.newProxyInstance(M40PlayersCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (self, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername", "toString": return name;
            case "isActive": return true;
            case "getCurrentServer": return connection;
            case "hashCode": return number;
            case "equals": return self == args[0];
            case "hasPermission":
               asked.accept(number, (String) args[0]);
               return true;
            case "sendMessage":
               if (args != null && args.length > 0 && args[0] instanceof Component) sent.incrementAndGet();
               return null;
            default:
               Class<?> type = method.getReturnType();
               return type == boolean.class ? (Object) false : type == int.class ? (Object) 0 : type == long.class ? (Object) 0L : type == Optional.class ? Optional.empty() : null;
         }
      });
   }

   private static int sent(Player player) {
      return SENT.get(player.getUniqueId()).get();
   }

   private static int total(List<Player> online) {
      return online.stream().mapToInt(M40PlayersCheck::sent).sum();
   }

   private static int runs(Player player, World world, String trigger) {
      return world.manager.history().newest(RunHistory.forTrigger(trigger), Integer.MAX_VALUE).stream()
         .filter(entry -> player.getUniqueId().equals(entry.playerId()) && entry.outcome() == RunHistory.Outcome.RAN).mapToInt(RunHistory.Entry::count).sum();
   }

   private static int tips(Player player, World world) {
      return runs(player, world, "tip");
   }

   /** Waits for the other look; once that was in vain the check is lost, and nothing waits any more. */
   private static void await(CountDownLatch latch) {
      try {
         if (inVain || !latch.await(20, TimeUnit.SECONDS)) {
            inVain = true;
            throw new IllegalStateException("waited in vain");
         }
      } catch (InterruptedException interrupted) {
         throw new IllegalStateException(interrupted);
      }
   }

   private static void until(java.util.function.BooleanSupplier done) throws InterruptedException {
      for (int turn = 0; turn < 2000 && !inVain && !done.getAsBoolean(); turn++) Thread.sleep(10L);
      if (!done.getAsBoolean()) throw new IllegalStateException("waited in vain");
   }

   private static void section(String title) {
      System.out.println("-- " + title);
   }

   private static void check(boolean ok, String name) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }
}
