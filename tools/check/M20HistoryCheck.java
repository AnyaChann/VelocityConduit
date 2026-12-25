import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.HistoryCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M20: the trigger run history. The real TriggerManager, driven with fake players (as M17ICheck does), records every
 * decision: ran, skipped with the reason (server filter, the failing condition as written, cooldown, once / max_times,
 * proxy conditions, chain refusals and retries), failed (an action's failure outcome) and stopped (a chain target that
 * disappeared, a chain limit). Identical decisions merge; the size is bounded; a chance condition is evaluated once.
 * Then /velocityconduit history renders it, filters it and explains a trigger that has no entries.
 */
public final class M20HistoryCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static void section(String name) {
      System.out.println("-- " + name);
   }

   /** Runs scheduled work (delays, chain retries) only when drained, so a check can change things in between. */
   private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
   private static final ActionSequence.Scheduler QUEUED = (delay, task) -> QUEUE.add(task);

   private static void drain() {
      for (int guard = 0; !QUEUE.isEmpty() && guard < 1000; guard++) {
         QUEUE.poll().run();
      }
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M20HistoryCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, String server, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M20HistoryCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "isActive": return Boolean.TRUE;
            case "hasPermission": return Boolean.FALSE;
            case "getCurrentServer": return server == null ? Optional.empty() : Optional.of(on(server));
            case "sendMessage":
               if (args != null && args.length > 0 && args[0] instanceof Component component) {
                  received.add(PlainTextComponentSerializer.plainText().serialize(component));
               }
               return null;
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            case "toString": return "FakePlayer[" + name + "]";
            default:
               Class<?> type = method.getReturnType();
               if (type == boolean.class) return false;
               if (type == int.class || type == long.class) return 0;
               if (type == Optional.class) return Optional.empty();
               return null;
         }
      });
   }

   private static TriggerSet triggers(ChainSettings chain, String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, chain);
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries().toString());
      }

      return set;
   }

   /** The newest entry of one trigger, or null. */
   private static RunHistory.Entry latest(TriggerManager manager, String trigger) {
      List<RunHistory.Entry> found = manager.history().newest(RunHistory.forTrigger(trigger), 1);
      return found.isEmpty() ? null : found.get(0);
   }

   private static String detail(RunHistory.Entry entry) {
      return entry == null || entry.detail() == null ? "" : entry.detail().english();
   }

   private static boolean is(RunHistory.Entry entry, RunHistory.Outcome outcome, String event) {
      return entry != null && entry.outcome() == outcome && event.equals(entry.event());
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m20");
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), QUEUED, (message, error) -> { });
      com.bachcter.velocityconduit.state.PlayerVars.install(store);
      AtomicLong now = new AtomicLong(1_800_000_000_000L);
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, QUEUED, now::get, RegistrySet.builtIns().build());
      ChainSettings chain = ChainSettings.DEFAULTS;
      String[] yaml = {
         "triggers:",
         "  plain:",
         "    on: join",
         "    actions:",
         "      - type: message",
         "        message: \"plain\"",
         "  only-survival:",
         "    on: join",
         "    conditions:",
         "      - server: [survival]",
         "    actions:",
         "      - type: message",
         "        message: \"survival\"",
         "  any-group:",
         "    on: join",
         "    conditions:",
         "      - any:",
         "          - server: survival",
         "          - permission: vip.node",
         "    actions:",
         "      - type: message",
         "        message: \"any\"",
         "  not-lobby:",
         "    on: join",
         "    conditions:",
         "      - not:",
         "          - server: lobby",
         "    actions:",
         "      - type: message",
         "        message: \"not\"",
         "  once-only:",
         "    on: join",
         "    once: true",
         "    actions:",
         "      - type: message",
         "        message: \"once\"",
         "  cooled:",
         "    on: join",
         "    cooldown: 1h",
         "    actions:",
         "      - type: message",
         "        message: \"cooled\"",
         "  bad-action:",
         "    on: join",
         "    actions:",
         "      - type: set_var",
         "        name: label",
         "        op: set",
         "        value: hello",
         "      - type: set_var",
         "        name: label",
         "        op: add",
         "  switcher:",
         "    on: server_switch",
         "    from: lobby",
         "    to: survival",
         "    actions:",
         "      - type: message",
         "        message: \"switched\"",
         "  coin:",
         "    on: brand_received",
         "    conditions:",
         "      - chance: 50%",
         "    actions:",
         "      - type: message",
         "        message: \"heads\"",
         "  chain-root:",
         "    on: kicked",
         "    actions:",
         "      - type: message",
         "        message: \"root\"",
         "    then: [chain-child]",
         "  chain-child:",
         "    on: chain",
         "    actions:",
         "      - type: message",
         "        message: \"child\"",
         "  picky-root:",
         "    on: locale_change",
         "    actions:",
         "      - type: message",
         "        message: \"picky root\"",
         "    then: [picky-child]",
         "  picky-child:",
         "    on: chain",
         "    conditions:",
         "      - server: [survival]",
         "    actions:",
         "      - type: message",
         "        message: \"picky child\"",
         "  crowd:",
         "    on: proxy_start",
         "    proxy_conditions:",
         "      - online_players: {min: 1}",
         "    actions:",
         "      - type: broadcast",
         "        message: \"crowd\"",
      };
      manager.apply(triggers(chain, yaml), chain);

      section("ran and skipped, with the reason");
      List<String> got = new CopyOnWriteArrayList<>();
      Player alex = player("Alex", "lobby", got);
      manager.connected(alex, null);
      drain();
      RunHistory.Entry plain = latest(manager, "plain");
      check(is(plain, RunHistory.Outcome.RAN, "join") && plain.detail() == null && "Alex".equals(plain.player())
            && alex.getUniqueId().equals(plain.playerId()) && plain.count() == 1,
         "a trigger that starts is recorded as ran, with the player and the event");
      RunHistory.Entry survival = latest(manager, "only-survival");
      check(is(survival, RunHistory.Outcome.SKIPPED, "join") && detail(survival).equals("condition not met: server: [survival]"),
         "a failing condition is named as written: " + detail(survival));
      RunHistory.Entry any = latest(manager, "any-group");
      check(detail(any).equals("condition not met: any: [server: survival; permission: vip.node]"),
         "an 'any' group that failed lists each entry as it failed: " + detail(any));
      RunHistory.Entry not = latest(manager, "not-lobby");
      check(detail(not).equals("condition not met: not: [{server: lobby}]"), "a 'not' group that failed names itself: " + detail(not));
      check(is(latest(manager, "once-only"), RunHistory.Outcome.RAN, "join") && is(latest(manager, "cooled"), RunHistory.Outcome.RAN, "join"),
         "limited triggers run the first time");
      RunHistory.Entry bad = latest(manager, "bad-action");
      check(is(bad, RunHistory.Outcome.FAILED, "join") && detail(bad).startsWith("action set_var failed: ") && !detail(bad).contains("has none"),
         "an action's failure outcome is recorded with the action's YAML type and its reason: " + detail(bad));
      check(manager.history().count(RunHistory.forTrigger("bad-action")) == 2, "the run and the failure are two entries");
      check(manager.history().count(RunHistory.forTrigger("switcher")) == 0, "a trigger whose event did not happen has no entry");

      section("limits, and merging identical decisions");
      manager.disconnected(alex);
      now.addAndGet(5_000L);
      manager.connected(alex, null);
      drain();
      RunHistory.Entry once = latest(manager, "once-only");
      check(is(once, RunHistory.Outcome.SKIPPED, "join") && detail(once).equals("already ran 1 of 1 times (once / max_times)"),
         "once: the second join is skipped and says how often it ran: " + detail(once));
      RunHistory.Entry cooled = latest(manager, "cooled");
      check(is(cooled, RunHistory.Outcome.SKIPPED, "join") && detail(cooled).equals("on cooldown (1h between runs)"),
         "cooldown: skipped, with the cooldown as written: " + detail(cooled));
      RunHistory.Entry plainAgain = latest(manager, "plain");
      check(plainAgain.count() == 2 && manager.history().count(RunHistory.forTrigger("plain")) == 1,
         "the same decision twice is one entry counted twice, not two entries");
      RunHistory.Entry survivalAgain = latest(manager, "only-survival");
      check(survivalAgain.count() == 2 && survivalAgain.first() == survival.first() && survivalAgain.last() == survival.first() + 5_000L,
         "a merged entry keeps its first time and takes the newest as its last");

      section("server filter, resource pack and proxy conditions");
      Player creative = player("Cy", "creative", new CopyOnWriteArrayList<>());
      manager.connected(creative, "lobby");
      RunHistory.Entry move = latest(manager, "switcher");
      check(is(move, RunHistory.Outcome.SKIPPED, "server_switch") && detail(move).equals("the move lobby → creative does not match from / to"),
         "a move that from / to does not ask for is a skip that names the move: " + detail(move));
      Player onSurvival = player("Sue", "survival", new CopyOnWriteArrayList<>());
      manager.connected(onSurvival, "lobby");
      check(is(latest(manager, "switcher"), RunHistory.Outcome.RAN, "server_switch"), "the matching move runs");
      manager.proxyEvent(TriggerType.PROXY_START, 0, Map.of());
      RunHistory.Entry crowd = latest(manager, "crowd");
      check(is(crowd, RunHistory.Outcome.SKIPPED, "proxy_start") && crowd.player() == null && crowd.playerId() == null
            && detail(crowd).equals("proxy_conditions not met (0 players online)"),
         "a proxy-wide trigger refused by proxy_conditions is recorded for the proxy: " + detail(crowd));
      manager.proxyEvent(TriggerType.PROXY_START, 3, Map.of());
      // the broadcast itself has no proxy to talk to here, so a failure may follow the run: look for the run
      check(manager.history().newest(RunHistory.forTrigger("crowd"), 5).stream()
            .anyMatch(entry -> entry.outcome() == RunHistory.Outcome.RAN && entry.player() == null && "proxy_start".equals(entry.event())),
         "and recorded as ran, for the proxy, when they pass");

      section("chains: started by, retries, a target that disappeared, a limit");
      manager.kicked(alex, "lobby", "bye");
      drain();
      RunHistory.Entry child = latest(manager, "chain-child");
      check(is(child, RunHistory.Outcome.RAN, "chain") && detail(child).equals("started by 'chain-root'"),
         "a chained trigger is recorded on 'chain' with its caller: " + detail(child));
      manager.localeChanged(alex, java.util.Locale.ENGLISH);
      manager.localeChanged(alex, java.util.Locale.FRENCH);
      RunHistory.Entry retry = latest(manager, "picky-child");
      check(is(retry, RunHistory.Outcome.SKIPPED, "chain")
            && detail(retry).equals("condition not met: server: [survival] (called by 'picky-root'); trying again in 1s"),
         "a refused chain call that will be retried says so: " + detail(retry));
      drain();
      RunHistory.Entry stopped = latest(manager, "picky-child");
      check(is(stopped, RunHistory.Outcome.SKIPPED, "chain")
            && detail(stopped).equals("condition not met: server: [survival] (called by 'picky-root'); the chain stopped here"),
         "after the last retry the refusal stops the chain: " + detail(stopped));
      check(manager.history().newest(RunHistory.forTrigger("picky-child"), 5).stream().anyMatch(entry -> entry.count() == 3),
         "the three identical retry skips are one entry counted three times");
      // a reload removes the target between the call and its retry
      manager.localeChanged(alex, java.util.Locale.GERMAN);
      String[] withoutChild = java.util.Arrays.stream(yaml).toArray(String[]::new);
      List<String> trimmed = new ArrayList<>();
      boolean skipping = false;
      for (String line : withoutChild) {
         if (line.equals("  picky-child:")) {
            skipping = true;
         } else if (skipping && line.startsWith("  ") && !line.startsWith("    ")) {
            skipping = false;
         }
         if (!skipping) {
            trimmed.add(line.equals("    then: [picky-child]") ? "    then: [chain-child]" : line);
         }
      }
      TriggerSet reloaded = triggers(chain, trimmed.toArray(String[]::new));
      // the queued retry still names picky-child; the live set no longer has it
      manager.apply(reloaded, chain);
      drain();
      RunHistory.Entry gone = latest(manager, "picky-child");
      check(is(gone, RunHistory.Outcome.STOPPED, "chain") && detail(gone).contains("does not exist"),
         "a target that a reload removed before its retry stops the chain: " + detail(gone));
      manager.apply(triggers(chain, yaml), chain);
      ChainSettings tight = new ChainSettings(8, 1, 0, 1000L);
      manager.apply(triggers(tight, yaml), tight);
      manager.kicked(onSurvival, "lobby", "bye");
      drain();
      RunHistory.Entry limited = latest(manager, "chain-child");
      check(is(limited, RunHistory.Outcome.STOPPED, "chain") && detail(limited).startsWith("chain.max-runs (1) reached"),
         "a chain limit is recorded on the trigger it kept from running: " + detail(limited));
      manager.apply(triggers(chain, yaml), chain);

      section("a chance condition is evaluated once");
      int before = manager.history().newest(RunHistory.forTrigger("coin"), 5).stream().mapToInt(RunHistory.Entry::count).sum();
      for (int round = 0; round < 200; round++) {
         manager.brandReceived(alex);
      }
      List<RunHistory.Entry> coin = manager.history().newest(RunHistory.forTrigger("coin"), 5);
      int ran = coin.stream().filter(entry -> entry.outcome() == RunHistory.Outcome.RAN).mapToInt(RunHistory.Entry::count).sum();
      int skipped = coin.stream().filter(entry -> entry.outcome() == RunHistory.Outcome.SKIPPED).mapToInt(RunHistory.Entry::count).sum();
      check(before == 0 && ran + skipped == 200 && ran > 0 && skipped > 0, "each roll is exactly one decision: " + ran + " ran, " + skipped + " skipped");
      check(coin.stream().filter(entry -> entry.outcome() == RunHistory.Outcome.SKIPPED).allMatch(entry -> detail(entry).equals("condition not met: chance: 50%")),
         "a lost roll is reported as the chance condition, not as a generic failure");

      section("bounded, newest first");
      RunHistory small = new RunHistory(now::get);
      for (int index = 0; index < RunHistory.CAPACITY + 100; index++) {
         now.incrementAndGet();
         small.record("t" + index, null, null, "interval", RunHistory.Outcome.RAN, null);
      }
      check(small.count(RunHistory.all()) == RunHistory.CAPACITY, "at most " + RunHistory.CAPACITY + " entries are kept");
      check(small.count(RunHistory.forTrigger("t0")) == 0 && small.count(RunHistory.forTrigger("t99")) == 0
            && small.count(RunHistory.forTrigger("t100")) == 1 && small.count(RunHistory.forTrigger("t" + (RunHistory.CAPACITY + 99))) == 1, "the oldest go first");
      small.record("t100", null, null, "interval", RunHistory.Outcome.RAN, null);
      check(small.newest(RunHistory.all(), 1).get(0).trigger().equals("t100") && small.newest(RunHistory.all(), 1).get(0).count() == 2,
         "a repeated decision moves to the newest position");
      small.record("another", null, null, "interval", RunHistory.Outcome.RAN, null);
      check(small.count(RunHistory.all()) == RunHistory.CAPACITY && small.count(RunHistory.forTrigger("t101")) == 0, "a new entry past the limit still drops the oldest");
      RunHistory few = new RunHistory(now::get);
      few.record("t100", null, null, "interval", RunHistory.Outcome.RAN, null);
      few.record("T100", null, null, "interval", RunHistory.Outcome.RAN, Text.of("runtime.history.ran.chain", "caller", "x"));
      check(few.count(RunHistory.forTrigger("t100")) == 2, "a different detail is a different entry; trigger names ignore case");
      check(small.clear() == RunHistory.CAPACITY && small.count(RunHistory.all()) == 0, "clear empties it and says how many there were");

      section("a busy trigger shortens its own past, not that of the others (M40f)");
      small.record("restart-warning", null, null, "schedule", RunHistory.Outcome.FAILED, null);
      for (int number = 0; number < 10; number++) small.record("welcome", new UUID(1L, number), "P" + number, "join", RunHistory.Outcome.RAN, null);
      for (int number = 0; number < 3 * RunHistory.CAPACITY; number++) small.record("tip", new UUID(2L, number), "P" + number, "interval", RunHistory.Outcome.RAN, null);
      check(small.count(RunHistory.forTrigger("restart-warning")) == 1 && small.count(RunHistory.forTrigger("welcome")) == 10,
         "one reminder for " + 3 * RunHistory.CAPACITY + " players leaves every line of the quiet triggers");
      check(small.count(RunHistory.all()) == RunHistory.CAPACITY && small.count(RunHistory.forTrigger("tip")) == RunHistory.CAPACITY - 11,
         "it fills what the others leave, and the whole stays within " + RunHistory.CAPACITY);
      List<RunHistory.Entry> newestTips = small.newest(RunHistory.forTrigger("tip"), 2);
      check(newestTips.get(0).player().equals("P" + (3 * RunHistory.CAPACITY - 1)) && newestTips.get(1).player().equals("P" + (3 * RunHistory.CAPACITY - 2)), "and it keeps its newest");
      for (int number = 0; number < RunHistory.CAPACITY; number++) small.record("vote", new UUID(3L, number), "P" + number, "interval", RunHistory.Outcome.RAN, null);
      check(Math.abs(small.count(RunHistory.forTrigger("tip")) - small.count(RunHistory.forTrigger("vote"))) <= 1 && small.count(RunHistory.forTrigger("welcome")) == 10,
         "two busy ones share the room: " + small.count(RunHistory.forTrigger("tip")) + " and " + small.count(RunHistory.forTrigger("vote")));
      small.record("welcome", new UUID(1L, 3), "P3", "join", RunHistory.Outcome.RAN, null);
      List<RunHistory.Entry> mixed = small.newest(RunHistory.all(), 3);
      check(mixed.get(0).trigger().equals("welcome") && mixed.get(0).count() == 2 && mixed.get(1).trigger().equals("vote") && mixed.get(2).trigger().equals("vote"),
         "newest first goes across all triggers");
      small.clear();

      section("/velocityconduit history");
      List<String> said = new CopyOnWriteArrayList<>();
      ConsoleCommandSource console = (ConsoleCommandSource) Proxy.newProxyInstance(M20HistoryCheck.class.getClassLoader(), new Class<?>[] {ConsoleCommandSource.class}, (p, m, a) -> {
         if (m.getName().equals("sendMessage") && a != null && a.length > 0 && a[0] instanceof Component component) {
            said.add(PlainTextComponentSerializer.plainText().serialize(component));
            return null;
         }
         if (m.getName().equals("hasPermission")) return true;
         Class<?> type = m.getReturnType();
         return type == boolean.class ? false : null;
      });
      ProxyServer proxy = (ProxyServer) Proxy.newProxyInstance(M20HistoryCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getPlayer" -> a[0] instanceof String name && name.equalsIgnoreCase("Alex") ? Optional.of(alex) : Optional.empty();
         case "getAllPlayers" -> List.of(alex);
         default -> null;
      });
      HistoryCommand command = new HistoryCommand(proxy, store, manager.history(), () -> manager.current().all(), now::get, ZoneOffset.UTC);
      command.show(console, null, null);
      String all = said.get(said.size() - 1);
      check(all.contains("Trigger history, newest first (15 of ") && all.split("\n").length == 1 + HistoryCommand.PAGE + 1,
         "the whole history: a title, " + HistoryCommand.PAGE + " lines and a note about the older ones");
      command.show(console, "only-survival", null);
      String one = said.get(said.size() - 1);
      check(one.contains("History of 'only-survival'") && one.contains(" skipped only-survival Alex (join) - condition not met: server: [survival] ×2"),
         "one trigger: time, outcome, trigger, player, event, reason and the merge count:\n" + one);
      command.show(console, "switcher", null);
      check(said.get(said.size() - 1).contains("ran switcher Sue (server_switch)"), "a run has no reason");
      command.show(console, "crowd", null);
      check(said.get(said.size() - 1).contains("skipped crowd proxy (proxy_start)"), "a proxy-wide trigger shows 'proxy' instead of a player");
      command.show(console, "no-such-trigger", null);
      check(said.get(said.size() - 1).contains("No loaded trigger is named 'no-such-trigger'"), "an unknown trigger: says it is not loaded");
      manager.history().clear();
      command.show(console, "plain", null);
      String quiet = said.get(said.size() - 1);
      check(quiet.contains("Nothing recorded for 'plain'") && quiet.contains("listens to: join"), "a loaded trigger with no entries: says which events it waits for");
      manager.connected(player("Bea", "lobby", new CopyOnWriteArrayList<>()), null);
      command.show(console, null, "Alex");
      check(said.get(said.size() - 1).contains("Nothing recorded for Alex"), "a player filter only shows that player's entries");
      command.show(console, null, "Bea");
      check(said.get(said.size() - 1).contains("Trigger history of Bea") && said.get(said.size() - 1).contains(" plain Bea (join)"),
         "a player the history has seen is found by name");
      check(command.show(console, null, "Nobody") == 0 && said.get(said.size() - 1).contains("No online or previously seen player"),
         "an unknown player is refused");
      command.clear(console);
      check(said.get(said.size() - 1).contains("Cleared the trigger history")
            && manager.history().count(RunHistory.all()) == 0, "clear empties it");

      store.close();
      System.out.println();
      System.out.println("M20HistoryCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
