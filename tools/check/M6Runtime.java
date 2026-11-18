import com.velocitypowered.api.command.CommandManager;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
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
import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M6 end to end without a proxy: the 'console_command' / 'player_command' actions against a recording command manager,
 * and 'on: interval' through the real TriggerManager, TriggerFactory and JsonStateStore, driven by {@code tick} with
 * a virtual clock (timers, late ticks, players coming and going, reloads, conditions, limits, chains). Uses the fake
 * players and scheduler of {@link M1Runtime}. Runs on Adventure 4.x and 5.x like M1Runtime. Prints one line per failed
 * check, exit code 1 on failure.
 */
public class M6Runtime {
   private static final ChainSettings DEFAULTS = ChainSettings.DEFAULTS;
   private static long wall;
   private static long clockNow;
   private static boolean failCommands;
   private static final List<String> storeErrors = new ArrayList<>();
   private static final List<String> managerErrors = new ArrayList<>();
   private static final List<Runnable> storeTasks = new ArrayList<>();
   private static final ActionSequence.Scheduler storeScheduler = (delay, task) -> storeTasks.add(task);
   private static Player steve;
   private static Player alex;
   /** The players the fake proxy lists as online in a scenario: those that joined in it (like getAllPlayers()). */
   private static final List<Player> joined = new ArrayList<>();

   public static void main(String[] args) {
      Path directory = null;
      try {
         System.out.println("Adventure on the classpath: " + M1Runtime.jarOf(Component.class));
         M1Runtime.installFakePlugin();
         installRecordingProxy();
         M1Runtime.online.clear();
         steve = M1Runtime.newPlayer("Steve", id(1));
         alex = M1Runtime.newPlayer("Alex", id(2));
         directory = Files.createTempDirectory("m6runtime");
         Path dir = directory;
         consoleCommands(dir);
         playerCommands(dir);
         commandsAndLeavingPlayers(dir);
         failingCommand(dir);
         firstRunAfterOneInterval(dir);
         startOnJoin(dir);
         waitsForAServer(dir);
         lateTickDoesNotCatchUp(dir);
         playersHaveTheirOwnTimers(dir);
         leavingAndRejoining(dir);
         gonePlayersAreForgotten(dir);
         staleTimers(dir);
         reloads(dir);
         conditions(dir);
         limits(dir);
         chains(dir);
         withOtherEvents(dir);
         neverThrows(dir);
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

   // ---------------------------------------------------------------- the commands

   private static void consoleCommands(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "console");
      apply(manager, triggers(block("c", "on: join", "actions:", cmd("console_command", "send %player_name% lobby"), cmd("console_command", "/say hi %player_name%"))));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("console_command: placeholders are filled and a leading slash is removed", "t=0 console:send Steve lobby", "t=0 console:say hi Steve");
   }

   private static void playerCommands(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "player");
      apply(manager, triggers(block("p", "on: join", "actions:",
         cmd("player_command", "server lobby"),
         cmd("player_command", "/server survival"),
         cmd("player_command", "/spawn", "runs-on: backend"),
         cmd("player_command", "server %server_name%", "runs-on: Velocity"))));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("player_command: runs as the player on the proxy by default, backend sends a chat line",
         "t=0 player:Steve:server lobby", "t=0 player:Steve:server survival", "t=0 chat:/spawn", "t=0 player:Steve:server lobby");
   }

   private static void commandsAndLeavingPlayers(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "leaving");
      apply(manager, triggers(block("bye", "on: disconnect", "actions:",
         cmd("player_command", "server lobby"), cmd("player_command", "/spawn", "runs-on: backend"), cmd("console_command", "log %player_name% left"), m("bye %player_name%"))));
      M1Runtime.reset(false);
      M1Runtime.currentServer = "lobby";
      manager.disconnected(steve);
      M1Runtime.expect("a player who already left runs no player_command, but the console command and the message still run",
         "t=0 console:log Steve left", "t=0 message:bye Steve");

      apply(manager, triggers(block("blank", "on: join", "actions:", cmd("console_command", "%previous_server%"), m("after"))));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("a command that is empty once the placeholders are filled is skipped, the next step still runs", "t=0 message:after");
   }

   private static void failingCommand(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "failing");
      apply(manager, triggers(block("f", "on: join", "actions:", cmd("console_command", "boom"), m("still here"))));
      start("lobby");
      failCommands = true;
      manager.connected(steve, null);
      failCommands = false;
      M1Runtime.expect("a command that fails does not stop the trigger", "t=0 console:boom", "t=0 message:still here");
      check(M1Runtime.warnings.stream().anyMatch(w -> w.contains("The command 'boom' of a trigger failed")), "and the failure is logged " + M1Runtime.warnings);
   }

   // ---------------------------------------------------------------- the interval clock

   private static final String TICK = "tick %player_name% %trigger%";

   private static String interval(String name, String every, String... more) {
      List<String> lines = new ArrayList<>(List.of("on: interval", "every: " + every));
      lines.addAll(List.of(more));
      lines.add("actions:");
      lines.add(m(TICK));
      return block(name, lines.toArray(new String[0]));
   }

   private static void firstRunAfterOneInterval(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "first");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      tick(manager, 0);
      tick(manager, 9_999);
      M1Runtime.expect("interval: nothing runs before one 'every' has passed since the join");
      tick(manager, 10_000);
      M1Runtime.expect("interval: it runs when 'every' has passed, with %trigger% = interval", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      tick(manager, 10_001);
      tick(manager, 19_999);
      M1Runtime.expect("interval: and not again before the next 'every'");
      tick(manager, 20_000);
      tick(manager, 30_000);
      M1Runtime.expect("interval: it keeps running", "t=0 message:tick Steve interval", "t=0 message:tick Steve interval");
   }

   private static void startOnJoin(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "startjoin");
      apply(manager, triggers(interval("t", "10s", "start: join")));
      start("lobby");
      join(manager, steve, 0);
      tick(manager, 0);
      M1Runtime.expect("start: join: the first run comes at once", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      tick(manager, 9_999);
      tick(manager, 10_000);
      M1Runtime.expect("start: join: then every 'every'", "t=0 message:tick Steve interval");
   }

   private static void waitsForAServer(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "noserver");
      apply(manager, triggers(interval("t", "10s")));
      start(null);
      join(manager, steve, 0);
      tick(manager, 12_000);
      M1Runtime.expect("a player who is not on a server yet is skipped");
      M1Runtime.currentServer = "lobby";
      tick(manager, 12_500);
      M1Runtime.expect("and runs as soon as they are on one, because the timer was already due", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      M1Runtime.active = false;
      tick(manager, 30_000);
      M1Runtime.expect("a player who is no longer active is skipped");
   }

   private static void lateTickDoesNotCatchUp(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "late");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      tick(manager, 35_000);
      M1Runtime.expect("a late tick runs the trigger once, not three times", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      tick(manager, 44_999);
      M1Runtime.expect("the next run is one 'every' after the late one");
      tick(manager, 45_000);
      M1Runtime.expect("and happens then", "t=0 message:tick Steve interval");
   }

   private static void playersHaveTheirOwnTimers(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "players");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      join(manager, alex, 4_000);
      tick(manager, 10_000);
      M1Runtime.expect("each player's timer starts when that player joins: Steve first", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      tick(manager, 14_000);
      M1Runtime.expect("and Alex four seconds later", "t=0 message:tick Alex interval");
   }

   private static void leavingAndRejoining(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "rejoin");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      clockNow = 5_000;
      manager.disconnected(steve);
      join(manager, steve, 6_000);
      tick(manager, 10_000);
      M1Runtime.expect("leaving drops the timer; joining again starts a fresh one");
      tick(manager, 16_000);
      M1Runtime.expect("so the first run is one 'every' after the new join", "t=0 message:tick Steve interval");
   }

   private static void gonePlayersAreForgotten(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "gone");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      clockNow = 10_000;
      wall = 1_010_000L;
      manager.tick(List.of(alex), 10_000);
      M1Runtime.expect("a player who is not online any more is not run");
      joined.add(alex);
      tick(manager, 10_100);
      M1Runtime.expect("and when they show up again without a join, the timer starts from then");
      tick(manager, 20_100);
      M1Runtime.expect("so the run comes one 'every' later", "t=0 message:tick Steve interval", "t=0 message:tick Alex interval");
   }

   /**
    * Timers must not outlive their player or their trigger. Both cases are only visible when the player is still listed
    * by the proxy right after leaving, and when a trigger comes back under the same name.
    */
   private static void staleTimers(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "stale-left");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      clockNow = 5_000;
      manager.disconnected(steve);
      // the proxy may still list the player for a moment after the disconnect
      tick(manager, 10_000);
      M1Runtime.expect("a player who just disconnected is not run, even if still listed and active");

      TriggerManager again = newManager(dir, "stale-trigger");
      apply(again, triggers(interval("t", "10s"), interval("u", "1h")));
      start("lobby");
      join(again, steve, 0);
      tick(again, 10_000);
      M1Runtime.expect("a trigger runs once its interval has passed (t, the one that is removed next)", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      apply(again, triggers(interval("u", "1h")));
      tick(again, 15_000);
      apply(again, triggers(interval("t", "10s"), interval("u", "1h")));
      tick(again, 50_000);
      M1Runtime.expect("a trigger that is removed and comes back does not remember its old timer");
      tick(again, 60_000);
      M1Runtime.expect("it runs one 'every' after it came back", "t=0 message:tick Steve interval");
   }

   private static void reloads(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "reload");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      tick(manager, 10_000);
      M1Runtime.expect("reload: runs as set", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();

      apply(manager, triggers(interval("t", "20s")));
      tick(manager, 10_500);
      tick(manager, 20_000);
      tick(manager, 30_499);
      M1Runtime.expect("reload: a changed 'every' starts counting again from the first tick that sees it");
      tick(manager, 30_500);
      M1Runtime.expect("reload: and runs one new 'every' later", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();

      apply(manager, triggers(block("other", "on: join", "actions:", m("x"))));
      tick(manager, 60_000);
      M1Runtime.expect("reload: a removed trigger no longer runs");
      apply(manager, triggers(interval("t", "20s")));
      tick(manager, 61_000);
      M1Runtime.expect("reload: a trigger that comes back is not run at once");
      tick(manager, 81_000);
      M1Runtime.expect("reload: it runs one 'every' after the reload tick", "t=0 message:tick Steve interval");
   }

   private static void conditions(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "conditions");
      apply(manager, triggers(interval("t", "10s", "conditions:", "  - server: lobby")));
      start("lobby");
      join(manager, steve, 0);
      M1Runtime.currentServer = "survival";
      tick(manager, 10_000);
      M1Runtime.expect("a condition that fails skips that run");
      M1Runtime.currentServer = "lobby";
      tick(manager, 15_000);
      M1Runtime.expect("the timer went on: it is not tried again before the next 'every'");
      tick(manager, 20_000);
      M1Runtime.expect("and it runs once the condition passes", "t=0 message:tick Steve interval");
   }

   private static void limits(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "limits");
      apply(manager, triggers(interval("twice", "10s", "max_times: 2")));
      start("lobby");
      join(manager, steve, 0);
      for (long t = 10_000; t <= 40_000; t += 10_000) {
         tick(manager, t);
      }

      M1Runtime.expect("max_times: it stops after two runs", "t=0 message:tick Steve interval", "t=0 message:tick Steve interval");

      TriggerManager cooling = newManager(dir, "cooling");
      apply(cooling, triggers(interval("slow", "10s", "cooldown: 25s")));
      start("lobby");
      join(cooling, steve, 0);
      for (long t = 10_000; t <= 40_000; t += 10_000) {
         tick(cooling, t);
         if (t == 30_000) {
            M1Runtime.expect("cooldown: runs at 10s, is refused at 20s and 30s", "t=0 message:tick Steve interval");
            M1Runtime.events.clear();
         }
      }

      M1Runtime.expect("cooldown: and runs again at 40s", "t=0 message:tick Steve interval");
   }

   private static void chains(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "chains");
      apply(manager, triggers(
         block("a", "on: interval", "every: 10s", "then: [b]", "actions:", m(TICK)),
         block("b", "on: chain", "actions:", m("chained %player_name% %trigger%"))));
      start("lobby");
      join(manager, steve, 0);
      tick(manager, 10_000);
      M1Runtime.expect("an interval trigger starts its own chain; %trigger% stays interval",
         "t=0 message:tick Steve interval", "t=0 message:chained Steve interval");
   }

   private static void withOtherEvents(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "both");
      apply(manager, triggers(block("both", "on: [join, interval]", "every: 10s", "actions:", m("run %trigger%"))));
      start("lobby");
      join(manager, steve, 0);
      M1Runtime.expect("on: [join, interval]: the join event runs it", "t=0 message:run join");
      M1Runtime.events.clear();
      tick(manager, 10_000);
      M1Runtime.expect("and the interval runs it too", "t=0 message:run interval");
   }

   private static void neverThrows(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "throws");
      apply(manager, triggers(interval("t", "10s")));
      start("lobby");
      join(manager, steve, 0);
      join(manager, alex, 0);
      M1Runtime.failOn = "getCurrentServer";
      tick(manager, 10_000);
      M1Runtime.failOn = null;
      check(managerErrors.size() == 2 && managerErrors.get(0).contains("Interval triggers failed for Steve") && managerErrors.get(1).contains("Interval triggers failed for Alex"),
         "a failing player is reported, not thrown, and the next player is still handled " + managerErrors);
      managerErrors.clear();

      TriggerManager empty = newManager(dir, "empty");
      apply(empty, triggers(block("x", "on: join", "actions:", m("x"))));
      tick(empty, 1_000);
      M1Runtime.expect("with no interval trigger a tick does nothing");

      TriggerManager system = newManager(dir, "system");
      apply(system, triggers(interval("t", "10s")));
      system.tick(M1Runtime.online);
      M1Runtime.expect("tick(players) without a time uses the manager's clock and does not throw");
   }

   // ---------------------------------------------------------------- helpers

   private static UUID id(long n) {
      return new UUID(0L, n);
   }

   private static TriggerManager newManager(Path dir, String name) {
      wall = 1_000_000L;
      clockNow = 0L;
      StateStore store = JsonStateStore.open(dir.resolve(name + ".json"), storeScheduler, (message, error) -> storeErrors.add(message), () -> wall);
      return new TriggerManager(store, (message, error) -> managerErrors.add(message), ActionSequence.proxyScheduler(), () -> clockNow);
   }

   private static void join(TriggerManager manager, Player player, long time) {
      clockNow = time;
      wall = 1_000_000L + time;
      if (!joined.contains(player)) {
         joined.add(player);
      }

      manager.connected(player, null);
   }

   private static void tick(TriggerManager manager, long time) {
      clockNow = time;
      wall = 1_000_000L + time;
      manager.tick(List.copyOf(joined), time);
   }

   /** One action line of a trigger, for the given type and command, and any extra fields. */
   private static String cmd(String type, String command, String... extra) {
      StringBuilder yaml = new StringBuilder("  - type: " + type + "\n    command: \"" + command + "\"");
      for (String line : extra) {
         yaml.append("\n    ").append(line);
      }

      return yaml.toString();
   }

   private static String m(String text) {
      return "  - type: message\n    message: \"" + text + "\"";
   }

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
      joined.clear();
      M1Runtime.reset(true);
      M1Runtime.currentServer = server;
   }

   private static TriggerSet apply(TriggerManager manager, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, DEFAULTS);
      if (problems.hasErrors()) {
         throw new IllegalStateException("test triggers have errors: " + problems.entries() + "\n" + yaml);
      }

      manager.apply(set, DEFAULTS);
      return set;
   }

   /** Replaces the fake proxy with one that also has a recording command manager and console. */
   private static void installRecordingProxy() throws Exception {
      ProxyServer base = VelocityConduit.instance.getProxy();
      ClassLoader loader = M1Runtime.loader();
      ConsoleCommandSource console = (ConsoleCommandSource)Proxy.newProxyInstance(loader, new Class<?>[]{ConsoleCommandSource.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "hashCode":
               return System.identityHashCode(proxy);
            case "equals":
               return proxy == args[0];
            case "toString":
               return "FakeConsole";
            default:
               return M1Runtime.neutral(method.getReturnType());
         }
      });
      CommandManager commands = (CommandManager)Proxy.newProxyInstance(loader, new Class<?>[]{CommandManager.class}, (proxy, method, args) -> {
         if (method.getName().equals("executeAsync") && args != null && args.length == 2) {
            CommandSource source = (CommandSource)args[0];
            M1Runtime.event((source == console ? "console:" : "player:" + ((Player)source).getUsername() + ":") + args[1]);
            CompletableFuture<Boolean> result = new CompletableFuture<>();
            if (failCommands) {
               result.completeExceptionally(new IllegalStateException("simulated command failure"));
            } else {
               result.complete(true);
            }

            return result;
         }

         return M1Runtime.neutral(method.getReturnType());
      });
      ProxyServer wrapped = (ProxyServer)Proxy.newProxyInstance(loader, new Class<?>[]{ProxyServer.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getCommandManager":
               return commands;
            case "getConsoleCommandSource":
               return console;
            default:
               try {
                  return method.invoke(base, args);
               } catch (InvocationTargetException e) {
                  throw e.getCause();
               }
         }
      });
      M1Runtime.setField(VelocityConduit.instance, "proxy", wrapped);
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
