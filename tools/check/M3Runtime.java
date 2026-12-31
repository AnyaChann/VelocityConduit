import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.commands.StateCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PruneTask;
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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M3 end to end without a proxy: real TriggerManager + TriggerFactory + JsonStateStore + PruneTask + ConfigManager,
 * driven with the fake players / scheduler of {@link M1Runtime}. The state store runs on its own virtual wall clock
 * ({@link #wall}) so cooldowns and pruning take no real time. Runs on Adventure 4.x and 5.x like M1Runtime.
 * Prints one line per failed check, exit code 1 on failure.
 */
public class M3Runtime {
   private static final long SECOND = 1000L;
   private static final long DAY = 86_400_000L;

   /** The clock of every JsonStateStore in this program (epoch millis, advanced by hand). */
   private static long wall;
   private static final List<String> storeErrors = new ArrayList<>();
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
         directory = Files.createTempDirectory("m3runtime");
         Path dir = directory;
         conditions(dir);
         limits(dir);
         persistence(dir);
         pruning(dir);
         leavingRefreshes(dir);
         stateCommand(dir);
         failingStore(dir);
         versionOneFile(dir);
         configSetting(dir.resolve("plugin"));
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

   // ---------------------------------------------------------------- conditions through the manager

   private static void conditions(Path dir) throws Exception {
      wall = 1_000_000L;
      TriggerManager manager = newManager(newStore(dir.resolve("conditions.json")));
      apply(
         manager,
         triggers(
            trigger("on-lobby", "join", "lobby-only", "conditions:", "  - server: lobby"),
            trigger("vip", "join", "vip", "conditions:", "  - permission: vip.use"),
            trigger("admins", "join", "admin", "conditions:", "  - username: \"^Admin_.*\""),
            trigger("newbie", "join", "newbie", "conditions:", "  - first_join: true"),
            trigger("not-guest", "join", "not-guest", "conditions:", "  - not:", "      - username: \"^Guest_.*\""),
            trigger("either", "join", "either", "conditions:", "  - any:", "      - server: survival", "      - permission: vip.use")
         )
      );

      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect(
         "conditions: first join on lobby without permissions",
         "t=0 message:lobby-only",
         "t=0 message:newbie",
         "t=0 message:not-guest"
      );

      start("survival");
      M1Runtime.permissions.add("vip.use");
      manager.connected(steve, null);
      M1Runtime.expect(
         "conditions: second join on survival with a permission (newbie is gone, vip and any appear)",
         "t=0 message:vip",
         "t=0 message:not-guest",
         "t=0 message:either"
      );

      Player guest = M1Runtime.newPlayer("Guest_Bob", id(10));
      start("lobby");
      manager.connected(guest, null);
      M1Runtime.expect("conditions: not(username) keeps guests out", "t=0 message:lobby-only", "t=0 message:newbie");

      Player admin = M1Runtime.newPlayer("Admin_Eve", id(11));
      start("survival");
      manager.connected(admin, null);
      M1Runtime.expect(
         "conditions: username regex, first_join and any(server survival)",
         "t=0 message:admin",
         "t=0 message:newbie",
         "t=0 message:not-guest",
         "t=0 message:either"
      );

      // a condition on server_switch sees the new server, and from/to still filter first
      apply(
         manager,
         triggers(trigger("to-survival-vip", "server_switch", "switched", "from: lobby", "conditions:", "  - server: survival", "  - permission: vip.use"))
      );
      start("survival");
      M1Runtime.permissions.add("vip.use");
      manager.connected(steve, "lobby");
      M1Runtime.expect("conditions: server_switch with from, server and permission", "t=0 message:switched");
      start("survival");
      manager.connected(steve, "lobby");
      M1Runtime.expect("conditions: server_switch without the permission does not run");
      start("survival");
      M1Runtime.permissions.add("vip.use");
      manager.connected(steve, "creative");
      M1Runtime.expect("conditions: server_switch from the wrong server does not run");
   }

   // ---------------------------------------------------------------- once / max_times / cooldown

   private static void limits(Path dir) throws Exception {
      wall = 5_000_000L;
      JsonStateStore store = newStore(dir.resolve("limits.json"));
      TriggerManager manager = newManager(store);

      // a condition that fails does not use up the limit
      apply(manager, triggers(trigger("once-lobby", "join", "ran", "once: true", "conditions:", "  - server: lobby")));
      start("survival");
      manager.connected(steve, null);
      M1Runtime.expect("once: skipped by a condition, so nothing runs and nothing is counted");
      check(store.runCount(id(1), "once-lobby") == 0, "once: a failed condition is not counted");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("once: runs when the condition passes", "t=0 message:ran");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("once: a second run is refused");
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.expect("once: every player has their own counter", "t=0 message:ran");

      // max_times
      apply(manager, triggers(trigger("three", "join", "three", "max_times: 3")));
      for (int run = 1; run <= 3; run++) {
         start("lobby");
         manager.connected(steve, null);
         M1Runtime.expect("max_times 3: run " + run + " is allowed", "t=0 message:three");
      }

      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("max_times 3: the fourth run is refused");
      check(store.runCount(id(1), "three") == 3, "max_times: the counter stops at 3 (" + store.runCount(id(1), "three") + ")");

      // cooldown, on the virtual clock; refused attempts must not push the cooldown further out
      apply(manager, triggers(trigger("cool", "join", "cool", "cooldown: 10s")));
      long base = wall;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown: first run", "t=0 message:cool");
      wall = base + 9_999;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown: 1 ms before the end it is refused");
      wall = base + 10 * SECOND;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown: exactly when it ends it runs again", "t=0 message:cool");
      wall = base + 19 * SECOND;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown: counted from the last run, not from the refused attempt");
      wall = base + 20 * SECOND;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("cooldown: runs again 10s after the second run", "t=0 message:cool");
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.expect("cooldown: another player is not affected", "t=0 message:cool");

      // one counter per trigger, shared by all of its events
      apply(manager, triggers(trigger("shared", "[join, disconnect]", "shared", "max_times: 2")));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("shared counter: join counts", "t=0 message:shared");
      start("lobby");
      manager.disconnected(steve);
      M1Runtime.expect("shared counter: disconnect counts too", "t=0 message:shared");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("shared counter: the third run (any event) is refused");

      // a run counts when it starts, not when the actions finish
      apply(
         manager,
         "triggers:\n  slow:\n    on: join\n    once: true\n    actions:\n      - type: message\n        message: \"now\"\n      - delay: 3s\n"
            + "      - type: message\n        message: \"later\"\n"
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.active = false;
      M1Runtime.runClock();
      M1Runtime.expect("counted at start: the player leaves during the delay", "t=0 message:now");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.runClock();
      M1Runtime.expect("counted at start: leaving early did not give a second chance");

      // an admin can reset the counters of one trigger or of all of them
      apply(manager, triggers(trigger("three", "join", "three", "max_times: 3"), trigger("cool", "join", "cool", "cooldown: 10s")));
      check(store.resetTriggers(id(1), "three"), "reset: one trigger of a player is cleared");
      check(!store.resetTriggers(id(1), "three"), "reset: clearing it again changes nothing");
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("reset: 'three' runs again, 'cool' (still counted) does not", "t=0 message:three");
      check(store.resetTriggers(id(1), null), "reset: all triggers of a player are cleared");
      wall += 5 * SECOND;
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("reset: after clearing everything both run", "t=0 message:three", "t=0 message:cool");
   }

   // ---------------------------------------------------------------- limits survive a restart

   private static void persistence(Path dir) throws Exception {
      wall = 20_000_000L;
      Path file = dir.resolve("persist.json");
      String yaml = triggers(trigger("welcome", "first_join", "welcome", "once: true"), trigger("daily", "join", "daily", "cooldown: 1d"));

      JsonStateStore store = newStore(file);
      TriggerManager manager = newManager(store);
      apply(manager, yaml);
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("persistence: first run", "t=0 message:welcome", "t=0 message:daily");
      store.flush();
      boolean version2 = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt() == 2;
      check(version2, "persistence: state.json is written as version 2");

      // restart one hour later: the cooldown is still running
      wall += 3_600_000L;
      JsonStateStore restarted = newStore(file);
      TriggerManager manager2 = newManager(restarted);
      apply(manager2, yaml);
      start("lobby");
      manager2.connected(steve, null);
      M1Runtime.expect("persistence: after a restart the daily cooldown is still running and the player is known");

      // restart two days later: the cooldown is over
      wall += 2 * DAY;
      JsonStateStore restarted2 = newStore(file);
      TriggerManager manager3 = newManager(restarted2);
      apply(manager3, yaml);
      start("lobby");
      manager3.connected(steve, null);
      M1Runtime.expect("persistence: after the cooldown the trigger runs again", "t=0 message:daily");

      // forgetting a player makes them new again
      check(restarted2.forget(id(1)), "forget: a stored player is removed");
      check(!restarted2.forget(id(1)), "forget: removing an unknown player changes nothing");
      start("lobby");
      manager3.connected(steve, null);
      M1Runtime.expect("forget: the player gets first_join again and their counters start from zero", "t=0 message:welcome", "t=0 message:daily");
   }

   // ---------------------------------------------------------------- prune-after

   private static void pruning(Path dir) throws Exception {
      wall = 1 * DAY;
      JsonStateStore store = newStore(dir.resolve("prune.json"));
      TriggerManager manager = newManager(store);
      apply(manager, triggers(trigger("welcome", "first_join", "welcome", "once: true")));

      Player zed = M1Runtime.newPlayer("Zed", id(3));
      Player bob = M1Runtime.newPlayer("Bob", id(4));
      for (Player player : List.of(steve, alex, zed)) {
         start("lobby");
         manager.connected(player, null);
      }

      wall = 300 * DAY;
      start("lobby");
      manager.connected(bob, null);
      check(store.seenCount() == 4, "prune: four players are stored");

      // Zed and Alex left long ago; Steve is still online since day 1; Bob joined recently
      M1Runtime.online.clear();
      M1Runtime.online.add(steve);
      M1Runtime.online.add(bob);
      List<String> infos = new ArrayList<>();
      List<String> failures = new ArrayList<>();
      Duration[] setting = {null};
      PruneTask task = new PruneTask(
         store,
         () -> setting[0],
         uuid -> M1Runtime.online.stream().anyMatch(player -> player.getUniqueId().equals(uuid)),
         () -> wall,
         infos::add,
         (message, error) -> failures.add(message)
      );

      wall = 400 * DAY;
      task.run();
      check(store.seenCount() == 4 && infos.isEmpty(), "prune: with prune-after off nothing is removed and nothing is logged");

      setting[0] = Duration.ofDays(365);
      task.run();
      check(store.seenCount() == 2, "prune: Alex and Zed (away 399 days) are removed, online Steve and recent Bob stay (" + store.seenCount() + ")");
      check(infos.size() == 1 && infos.get(0).contains("2 player") && infos.get(0).contains("365d"), "prune: the removal is logged with the count and the setting " + infos);
      check(store.hasSeen(id(1)) && store.hasSeen(id(4)) && !store.hasSeen(id(2)) && !store.hasSeen(id(3)), "prune: exactly the right players were removed");

      infos.clear();
      task.run();
      check(infos.isEmpty(), "prune: a second run with nothing to remove logs nothing");

      // a pruned player who returns is new again: first_join fires, once-counters are fresh
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.expect("prune: a removed player who comes back counts as new", "t=0 message:welcome");

      // the setting is read on every run: switching it off again stops pruning without any rescheduling
      wall = 900 * DAY;
      setting[0] = null;
      task.run();
      check(store.seenCount() == 3 && failures.isEmpty(), "prune: switched off again, nothing is removed " + failures);

      // a throwing store is reported, never thrown
      StateStore exploding = (StateStore)Proxy.newProxyInstance(StateStore.class.getClassLoader(), new Class<?>[]{StateStore.class}, (proxy, method, args) -> {
         throw new IllegalStateException("disk on fire");
      });
      List<String> errors = new ArrayList<>();
      boolean threw = false;
      try {
         new PruneTask(exploding, () -> Duration.ofDays(30), uuid -> false, () -> wall, infos::add, (message, error) -> errors.add(message)).run();
      } catch (Throwable t) {
         threw = true;
      }

      check(!threw && errors.size() == 1, "prune: a failing store is reported, not thrown " + errors);
   }

   /** Someone online for over a year must not be pruned the moment they leave: leaving refreshes their last-seen time. */
   private static void leavingRefreshes(Path dir) throws Exception {
      wall = 1 * DAY;
      JsonStateStore store = newStore(dir.resolve("leaving.json"));
      TriggerManager manager = newManager(store);
      apply(manager, triggers(trigger("welcome", "first_join", "welcome", "once: true")));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.online.clear();
      M1Runtime.online.add(steve);

      wall = 400 * DAY;
      PruneTask task = new PruneTask(store, () -> Duration.ofDays(365), uuid -> M1Runtime.online.stream().anyMatch(p -> p.getUniqueId().equals(uuid)), () -> wall, message -> { }, (message, error) -> storeErrors.add(message));
      task.run();
      check(store.hasSeen(id(1)), "leaving: a player who has been online for 399 days is not pruned while online");

      manager.disconnected(steve);
      M1Runtime.online.clear();
      check(store.lastSeen(id(1)) == 400 * DAY, "leaving: disconnecting records the time they left (" + store.lastSeen(id(1)) + ")");
      wall = 401 * DAY;
      task.run();
      check(store.hasSeen(id(1)), "leaving: one day after leaving they are still stored, not pruned for their old join time");

      wall = 400 * DAY + 366 * DAY;
      task.run();
      check(!store.hasSeen(id(1)), "leaving: 366 days after leaving they are pruned");
   }

   // ---------------------------------------------------------------- /velocityconduit state ... (real Brigadier tree)

   private static final List<String> replies = new ArrayList<>();

   private static CommandSource newSource() {
      return (CommandSource)Proxy.newProxyInstance(M1Runtime.loader(), new Class<?>[]{CommandSource.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "sendMessage":
               replies.add(M1Runtime.text(M1Runtime.firstComponent(args)));
               return null;
            case "hasPermission":
               return true;
            default:
               return M1Runtime.neutral(method.getReturnType());
         }
      });
   }

   /** A proxy that only knows the fake online players (by UUID or by name, ignoring case). */
   private static ProxyServer newLookupProxy() {
      return (ProxyServer)Proxy.newProxyInstance(M1Runtime.loader(), new Class<?>[]{ProxyServer.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getPlayer":
               Object key = args[0];
               return M1Runtime.online.stream().filter(p -> key instanceof UUID uuid ? p.getUniqueId().equals(uuid) : p.getUsername().equalsIgnoreCase((String)key)).findFirst();
            case "getAllPlayers":
               return List.copyOf(M1Runtime.online);
            default:
               return M1Runtime.neutral(method.getReturnType());
         }
      });
   }

   private static String run(CommandDispatcher<CommandSource> dispatcher, CommandSource source, String line) throws Exception {
      replies.clear();
      dispatcher.execute("velocityconduit " + line, source);
      return String.join(" | ", replies);
   }

   private static List<String> suggestions(CommandDispatcher<CommandSource> dispatcher, CommandSource source, String line) throws Exception {
      return dispatcher.getCompletionSuggestions(dispatcher.parse("velocityconduit " + line, source)).get().getList().stream().map(s -> s.getText()).toList();
   }

   private static void stateCommand(Path dir) throws Exception {
      wall = 50_000_000L;
      Path file = dir.resolve("command.json");
      JsonStateStore store = newStore(file);
      TriggerManager manager = newManager(store);
      apply(manager, triggers(trigger("welcome", "first_join", "welcome", "once: true"), trigger("daily", "join", "daily", "cooldown: 1d")));
      // M43c: a command counts as well, and so does a way to type it
      Path file2 = dir.resolve("counted.yaml");
      java.nio.file.Files.writeString(file2, "commands:\n  kit:\n    command: /kit\n    once: true\n    actions: [{type: message, message: a}]\n    usages: [{arguments: \"[n:number]\", max_times: 2, actions: [{type: message, message: b}]}]\n"
         + "    subcommands: {gold: {once: true, type: message_self, message: c}}\n");
      List<com.bachcter.velocityconduit.types.BaseCommand> counted = com.bachcter.velocityconduit.CommandsManager.parseCommands(
         List.of(new ConfigManager.Source("counted.yaml", YamlDocument.create(file2.toFile()).getSection("commands"))), new Problems()).commands();
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit").then(new StateCommand(newLookupProxy(), store, () -> manager.current().all(), () -> counted).build()));
      CommandSource console = newSource();

      M1Runtime.online.clear();
      M1Runtime.online.add(steve);
      start("lobby");
      manager.connected(steve, null);
      check(store.runCount(id(1), "welcome") == 1 && store.runCount(id(1), "daily") == 1, "state command: setup counted both triggers");

      // an online player, named from the console
      String reply = run(dispatcher, console, "state reset Steve welcome");
      check(reply.contains("Reset trigger 'welcome' for Steve.") && store.runCount(id(1), "welcome") == 0 && store.runCount(id(1), "daily") == 1, "state reset: one trigger of an online player (" + reply + ")");
      for (String key : List.of("command:kit", "command:kit <n>", "command:kit gold")) store.tryClaim(id(1), key, 0L, 5);
      reply = run(dispatcher, console, "state reset Steve /KIT");
      check(reply.contains("Reset the command /KIT for Steve.") && store.runCount(id(1), "command:kit") == 0 && store.runCount(id(1), "command:kit <n>") == 0 && store.runCount(id(1), "command:kit gold") == 1, "state reset: one command with the ways to type it (" + reply + ")");
      reply = run(dispatcher, console, "state reset Steve /kit gold");
      check(reply.contains("Reset the command /kit gold") && store.runCount(id(1), "command:kit gold") == 0 && store.runCount(id(1), "daily") == 1, "state reset: a subcommand (" + reply + ")");
      check(suggestions(dispatcher, console, "state reset Steve /").equals(List.of("/kit", "/kit gold")), "state reset: the commands that count are offered " + suggestions(dispatcher, console, "state reset Steve /"));
      reply = run(dispatcher, console, "state reset steve");
      check(reply.contains("Reset any trigger or command for Steve.") && store.runCount(id(1), "daily") == 0, "state reset: all triggers, name typed in lower case (" + reply + ")");

      // the player leaves: this is the case that did not work when only UUIDs were stored
      manager.disconnected(steve);
      M1Runtime.online.clear();
      store.tryClaim(id(1), "welcome", 0L, 0);
      reply = run(dispatcher, console, "state reset steve welcome");
      check(reply.contains("Reset trigger 'welcome' for steve.") && store.runCount(id(1), "welcome") == 0, "state reset: an offline player by the name recorded when they left (" + reply + ")");
      reply = run(dispatcher, console, "state reset STEVE welcome");
      check(reply.contains("Nothing to reset") && reply.contains("STEVE"), "state reset: nothing recorded any more says so (" + reply + ")");

      reply = run(dispatcher, console, "state forget Steve");
      check(reply.contains("Forgot Steve: their next join counts as a first join.") && !store.hasSeen(id(1)), "state forget: an offline player by name (" + reply + ")");
      reply = run(dispatcher, console, "state forget Steve");
      check(reply.contains("No online or previously seen player named 'Steve'"), "state forget: a forgotten player is no longer known by name (" + reply + ")");
      M1Runtime.online.add(steve);
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("state forget: the forgotten player gets first_join again", "t=0 message:welcome", "t=0 message:daily");

      reply = run(dispatcher, console, "state forget Steve");
      check(reply.contains("They are online") && !store.hasSeen(id(1)), "state forget: an online player is forgotten with a reminder (" + reply + ")");

      reply = run(dispatcher, console, "state reset Nobody");
      check(reply.contains("No online or previously seen player named 'Nobody'"), "state reset: an unknown name is reported (" + reply + ")");

      // a UUID works for a player who was stored without a name
      store.markSeen(id(20));
      reply = run(dispatcher, console, "state forget " + id(20));
      check(reply.contains("Forgot " + id(20)) && !store.hasSeen(id(20)), "state forget: a UUID for a player without a recorded name (" + reply + ")");

      // two stored players with the same name: the most recently seen one is used, and the sender is told
      store.markSeen(id(30));
      store.rememberName(id(30), "Twin");
      wall += DAY;
      store.markSeen(id(31));
      store.rememberName(id(31), "Twin");
      reply = run(dispatcher, console, "state forget twin");
      check(reply.contains("2 stored players are named 'twin'") && reply.contains(id(31).toString()) && store.hasSeen(id(30)) && !store.hasSeen(id(31)), "state forget: a shared name picks the most recent player and says so (" + reply + ")");

      // incomplete commands print usage instead of Velocity's "unknown command"
      reply = run(dispatcher, console, "state");
      check(reply.contains("Usage:") && reply.contains("state reset") && reply.contains("state forget"), "usage: bare 'state' lists both sub commands (" + reply + ")");
      reply = run(dispatcher, console, "state reset");
      check(reply.contains("Usage:") && reply.contains("state reset <player|uuid> [trigger|/command]") && !reply.contains("state forget"), "usage: 'state reset' without a player (" + reply + ")");
      reply = run(dispatcher, console, "state forget");
      check(reply.contains("Usage:") && reply.contains("state forget <player|uuid>") && !reply.contains("state reset"), "usage: 'state forget' without a player (" + reply + ")");
      // extra arguments print the usage too, and change nothing
      reply = run(dispatcher, console, "state reset Steve welcome abc");
      check(reply.contains("Too many arguments.") && reply.contains("state reset <player|uuid> [trigger|/command]") && !reply.contains("state forget") && !reply.contains("Reset ") && !reply.contains("Nothing to reset"), "extra arguments: 'state reset <player> <trigger> abc' (" + reply + ")");
      reply = run(dispatcher, console, "state forget Steve abc");
      check(reply.contains("Too many arguments.") && reply.contains("state forget <player|uuid>") && !reply.contains("state reset") && !reply.contains("Forgot") && !reply.contains("not in the trigger state"), "extra arguments: 'state forget <player> abc' (" + reply + ")");
      reply = run(dispatcher, console, "state reset Nobody welcome");
      check(reply.contains("No online or previously seen player") && !reply.contains("Too many"), "extra arguments: a normal 'state reset <player> <trigger>' is unaffected (" + reply + ")");
      reply = run(dispatcher, console, "state forget Nobody");
      check(reply.contains("No online or previously seen player") && !reply.contains("Too many"), "extra arguments: a normal 'state forget <player>' is unaffected (" + reply + ")");

      // tab completion: online names, then trigger names
      M1Runtime.online.clear();
      M1Runtime.online.add(alex);
      List<String> players = suggestions(dispatcher, console, "state reset ");
      check(players.equals(List.of("Alex")), "tab completion: online player names " + players);
      List<String> names = suggestions(dispatcher, console, "state reset Alex ");
      check(names.equals(List.of("/kit", "/kit gold", "daily", "welcome")), "tab completion: the triggers, and the commands that count " + names);
      check(suggestions(dispatcher, console, "state ").containsAll(List.of("reset", "forget")), "tab completion: the sub commands");

      // names survive a restart and follow a rename
      manager.connected(alex, null);
      store.flush();
      JsonStateStore restarted = newStore(file);
      check(restarted.findByName("ALEX").equals(List.of(id(2))), "names: a recorded name is found again after a restart " + restarted.findByName("ALEX"));
      restarted.rememberName(id(2), "Alexa");
      check(restarted.findByName("Alex").isEmpty() && restarted.findByName("alexa").equals(List.of(id(2))), "names: a renamed player is found by the new name only");
      restarted.rememberName(id(2), " ");
      restarted.rememberName(id(999), "Ghost");
      check(restarted.findByName("Ghost").isEmpty() && restarted.findByName("Alexa").equals(List.of(id(2))), "names: blank names and unknown players are ignored");

      // state.json written before names existed (same version 2) still loads without a complaint
      Path older = dir.resolve("no-names.json");
      Files.writeString(
         older,
         "{\"version\":2,\"players\":{\"" + id(5) + "\":{\"first\":1,\"last\":2},\"" + id(6) + "\":{\"first\":1,\"last\":2,\"name\":{\"odd\":1}}}}",
         StandardCharsets.UTF_8
      );
      int errorsBefore = storeErrors.size();
      JsonStateStore withoutNames = newStore(older);
      check(withoutNames.hasSeen(id(5)) && withoutNames.hasSeen(id(6)) && storeErrors.size() == errorsBefore, "names: a version 2 file without names, or with a broken name, loads cleanly " + storeErrors);
      check(withoutNames.findByName("x").isEmpty(), "names: nothing is found by name until players are recorded again");
   }

   // ---------------------------------------------------------------- a store that fails on claims

   private static void failingStore(Path dir) throws Exception {
      wall = 30_000_000L;
      JsonStateStore real = newStore(dir.resolve("flaky.json"));
      StateStore flaky = (StateStore)Proxy.newProxyInstance(StateStore.class.getClassLoader(), new Class<?>[]{StateStore.class}, (proxy, method, args) -> {
         if (method.getName().equals("tryClaim")) {
            throw new IllegalStateException("claim failed");
         }

         try {
            return method.invoke(real, args);
         } catch (InvocationTargetException e) {
            throw e.getCause();
         }
      });
      List<String> errors = new ArrayList<>();
      TriggerManager manager = new TriggerManager(flaky, (message, error) -> errors.add(message));
      apply(manager, triggers(trigger("limited", "join", "limited", "once: true"), trigger("plain", "join", "plain")));
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("failing claim: the broken trigger is skipped but the next one still runs", "t=0 message:plain");
      check(errors.size() == 1 && errors.get(0).contains("limited") && errors.get(0).contains("triggers/test.yml"), "failing claim: the error names trigger and file " + errors);
   }

   // ---------------------------------------------------------------- upgrading a version 1 state.json

   private static void versionOneFile(Path dir) throws Exception {
      wall = 40_000_000L;
      Path file = dir.resolve("v1.json");
      String original = "{\"version\":1,\"seen\":{\"" + id(1) + "\":1234}}";
      Files.writeString(file, original, StandardCharsets.UTF_8);

      JsonStateStore store = newStore(file);
      TriggerManager manager = newManager(store);
      apply(
         manager,
         triggers(trigger("welcome", "first_join", "welcome", "once: true"), trigger("hello", "join", "hello", "cooldown: 1h"))
      );
      start("lobby");
      manager.connected(steve, null);
      M1Runtime.expect("version 1 file: a player from the old file is not a first join", "t=0 message:hello");
      start("lobby");
      manager.connected(alex, null);
      M1Runtime.expect("version 1 file: a new player still is", "t=0 message:welcome", "t=0 message:hello");

      store.flush();
      boolean upgraded = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject().get("version").getAsInt() == 2;
      Path backup = dir.resolve("v1.json.v1-backup");
      check(upgraded, "version 1 file: rewritten as version 2 on the first save");
      check(Files.exists(backup) && Files.readString(backup, StandardCharsets.UTF_8).equals(original), "version 1 file: the original is kept as .v1-backup, unchanged");
   }

   // ---------------------------------------------------------------- state.prune-after in config.yaml

   private static void configSetting(Path data) throws Exception {
      M1Runtime.setField(VelocityConduit.instance, "dataDirectory", data);
      ConfigManager config = new ConfigManager(VelocityConduit.instance);
      Problems first = new Problems();
      check(config.reload(first, true) && first.size() == 0 && config.getPruneAfter() == null, "config: pruning is off by default " + first.entries());

      Path file = data.resolve("config.yaml");
      write(file, "30d");
      Problems enabled = new Problems();
      boolean applied = config.reload(enabled, false);
      check(applied && enabled.size() == 0 && Duration.ofDays(30).equals(config.getPruneAfter()), "config: prune-after 30d is read " + enabled.entries() + " -> " + config.getPruneAfter());

      for (String bad : new String[]{"5h", "banana", "true", "0d"}) {
         write(file, bad);
         Problems problems = new Problems();
         boolean reloaded = config.reload(problems, false);
         boolean named = problems.entries().stream().anyMatch(e -> e.toString().contains("state.prune-after"));
         check(!reloaded && named && Duration.ofDays(30).equals(config.getPruneAfter()), "config: prune-after '" + bad + "' aborts the reload and keeps the running value " + problems.entries());
      }

      write(file, "off");
      Problems off = new Problems();
      check(config.reload(off, false) && config.getPruneAfter() == null && off.size() == 0, "config: prune-after off switches pruning off again " + off.entries());
      write(file, "[1, 2]");
      Problems list = new Problems();
      check(!config.reload(list, false), "config: a list is not a duration " + list.entries());
   }

   private static void write(Path file, String pruneAfter) throws Exception {
      Files.writeString(file, "settings:\n  useLegacyColours: false\nstate:\n  prune-after: " + pruneAfter + "\n", StandardCharsets.UTF_8);
   }

   // ---------------------------------------------------------------- helpers

   private static UUID id(long n) {
      return new UUID(0L, n);
   }

   private static JsonStateStore newStore(Path file) {
      return JsonStateStore.open(file, storeScheduler, (message, error) -> storeErrors.add(message), () -> wall);
   }

   private static TriggerManager newManager(StateStore store) {
      return new TriggerManager(store, (message, error) -> managerErrors.add(message));
   }

   /** One trigger block (indented for a 'triggers:' section) that sends a message; extra lines are trigger fields. */
   private static String trigger(String name, String on, String message, String... extraLines) {
      StringBuilder yaml = new StringBuilder("  " + name + ":\n    on: " + on + "\n");
      for (String line : extraLines) {
         yaml.append("    ").append(line).append('\n');
      }

      return yaml.append("    actions:\n      - type: message\n        message: \"").append(message).append("\"\n").toString();
   }

   private static String triggers(String... blocks) {
      return "triggers:\n" + String.join("", blocks);
   }

   private static void start(String server) {
      M1Runtime.reset(true);
      M1Runtime.currentServer = server;
   }

   private static void apply(TriggerManager manager, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems);
      if (problems.size() > 0) {
         throw new IllegalStateException("test triggers are not clean: " + problems.entries() + "\n" + yaml);
      }

      manager.apply(set);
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
