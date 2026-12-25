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
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M6b end to end without a proxy: the triggers that run for the proxy and have no player ('on: schedule', and
 * 'on: interval' with 'scope: proxy') through the real TriggerManager, TriggerFactory and JsonStateStore, driven by
 * {@code tick} with real epoch times (the clock of the real task is one tick a second). Covers the minute a schedule
 * names, days and time zones, daylight saving time in both directions, a trigger loaded or reloaded during its minute,
 * late and skipped ticks, the timers of a proxy interval, broadcast and console_command with nobody online, delays
 * with no player, a failing command, and the way these triggers sit next to the ones that run per player. Uses the
 * fake players and scheduler of {@link M1Runtime}. Runs on Adventure 4.x and 5.x like M1Runtime. Prints one line per
 * failed check, exit code 1 on failure.
 */
public class M6bRuntime {
   private static final ChainSettings DEFAULTS = ChainSettings.DEFAULTS;
   private static long wall;
   private static long clockNow;
   private static String failCommand;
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
         installRecordingProxy();
         M1Runtime.online.clear();
         steve = M1Runtime.newPlayer("Steve", id(1));
         alex = M1Runtime.newPlayer("Alex", id(2));
         directory = Files.createTempDirectory("m6bruntime");
         Path dir = directory;
         theMinute(dir);
         everySecond(dir);
         loadedDuringTheMinute(dir);
         lateAndSkippedTicks(dir);
         weekdaysInAZone(dir);
         severalTimes(dir);
         sameMinute(dir);
         daylightSavingEnds(dir);
         daylightSavingStarts(dir);
         scheduleReloads(dir);
         proxyIntervalTimers(dir);
         proxyIntervalReloads(dir);
         nobodyOnline(dir);
         onePerRecipient(dir);
         delaysWithoutAPlayer(dir);
         placeholders(dir);
         oneFailureDoesNotStopTheRest(dir);
         besideThePlayerTriggers(dir);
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

   // ---------------------------------------------------------------- the schedule clock

   private static void theMinute(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "minute");
      apply(manager, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(manager, utc(5, 21, 29, 0));
      tick(manager, utc(5, 21, 29, 59) + 999);
      M1Runtime.expect("schedule: nothing runs in the minute before");
      tick(manager, utc(5, 21, 30, 0));
      M1Runtime.expect("schedule: it runs when the clock enters the minute, with %trigger% = schedule", "t=0 console:ran s schedule");
      M1Runtime.events.clear();
      tick(manager, utc(5, 21, 30, 1));
      tick(manager, utc(5, 21, 30, 30));
      tick(manager, utc(5, 21, 30, 59) + 999);
      tick(manager, utc(5, 21, 31, 0));
      tick(manager, utc(5, 21, 45, 0));
      M1Runtime.expect("schedule: and not again during the minute or after it");
   }

   private static void everySecond(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "seconds");
      apply(manager, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      for (long time = utc(5, 21, 28, 0); time <= utc(5, 21, 32, 0); time += 1_000) {
         tick(manager, time);
      }

      M1Runtime.expect("schedule: with the real clock (a tick a second) it runs exactly once", "t=0 console:ran s schedule");
   }

   private static void loadedDuringTheMinute(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "loaded");
      apply(manager, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(manager, utc(5, 21, 30, 10));
      tick(manager, utc(5, 21, 30, 50));
      tick(manager, utc(5, 21, 31, 0));
      M1Runtime.expect("schedule: a trigger first seen during its own minute does not run for that minute");
      tick(manager, utc(6, 21, 29, 50));
      tick(manager, utc(6, 21, 30, 0));
      M1Runtime.expect("schedule: it runs the next day", "t=0 console:ran s schedule");
   }

   private static void lateAndSkippedTicks(Path dir) throws Exception {
      TriggerManager late = newManager(dir, "late");
      apply(late, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(late, utc(5, 21, 29, 0));
      tick(late, utc(5, 21, 30, 40));
      tick(late, utc(5, 21, 30, 50));
      M1Runtime.expect("schedule: a tick that comes late but inside the minute runs it once", "t=0 console:ran s schedule");

      TriggerManager skipped = newManager(dir, "skipped");
      apply(skipped, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(skipped, utc(5, 21, 29, 0));
      tick(skipped, utc(5, 21, 32, 0));
      tick(skipped, utc(5, 21, 33, 0));
      M1Runtime.expect("schedule: a minute that no tick saw (the proxy was busy) is made up for once, a few minutes later", "t=0 console:ran s schedule");

      TriggerManager stalled = newManager(dir, "stalled");
      apply(stalled, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(stalled, utc(5, 21, 29, 0));
      tick(stalled, utc(5, 21, 36, 0));
      tick(stalled, utc(5, 21, 37, 0));
      M1Runtime.expect("schedule: and no longer after more than five");
   }

   private static void weekdaysInAZone(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "days");
      String zone = "Asia/Ho_Chi_Minh";
      apply(manager, triggers(sched("s", zone, "\"03:55\"", "days: [mon, thu]")));
      start("lobby");
      List<Integer> ranOn = new ArrayList<>();
      // 2026-10-04 is a Sunday; the days are read in the trigger's zone
      for (int day = 4; day <= 10; day++) {
         M1Runtime.events.clear();
         tick(manager, t(zone, 10, day, 3, 54, 30));
         tick(manager, t(zone, 10, day, 3, 55, 0));
         tick(manager, t(zone, 10, day, 3, 56, 0));
         if (!M1Runtime.events.isEmpty()) {
            ranOn.add(day);
            check(M1Runtime.events.equals(List.of("t=0 console:ran s schedule")), "schedule: once on day " + day + " " + M1Runtime.events);
         }
      }

      check(ranOn.equals(List.of(5, 8)), "schedule: only on Monday 5th and Thursday 8th " + ranOn);

      TriggerManager utcTicks = newManager(dir, "days-utc");
      apply(utcTicks, triggers(sched("s", zone, "\"03:55\"", "days: [mon]")));
      start("lobby");
      tick(utcTicks, utc(4, 20, 54, 30));
      tick(utcTicks, utc(4, 20, 55, 0));
      M1Runtime.expect("schedule: 20:55 UTC on a Sunday is 03:55 on Monday in Ho Chi Minh City, so it runs", "t=0 console:ran s schedule");
      M1Runtime.events.clear();
      tick(utcTicks, utc(5, 3, 54, 30));
      tick(utcTicks, utc(5, 3, 55, 0));
      M1Runtime.expect("schedule: 03:55 UTC is 10:55 there: it does not");
   }

   private static void severalTimes(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "several");
      apply(manager, triggers(sched("s", "UTC", "[\"23:59\", \"03:55\", \"12:00\"]")));
      start("lobby");
      int runs = 0;
      for (long time = utc(5, 0, 0, 0); time < utc(6, 0, 0, 0); time += 60_000) {
         tick(manager, time);
         if (!M1Runtime.events.isEmpty()) {
            runs++;
            M1Runtime.events.clear();
         }
      }

      check(runs == 3, "schedule: three times a day, three runs " + runs);
   }

   private static void sameMinute(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "same");
      apply(manager, triggers(sched("a", "UTC", "\"21:30\""), sched("b", "UTC", "\"21:30\"")));
      start("lobby");
      tick(manager, utc(5, 21, 29, 0));
      tick(manager, utc(5, 21, 30, 0));
      M1Runtime.expect("two schedules for the same minute both run, once, in file order", "t=0 console:ran a schedule", "t=0 console:ran b schedule");
   }

   private static void daylightSavingEnds(Path dir) throws Exception {
      String zone = "Europe/Berlin";
      // 2026-10-25: at 03:00 the clocks go back to 02:00, so 02:30 happens twice (00:30 UTC and 01:30 UTC)
      TriggerManager repeated = newManager(dir, "autumn-repeated");
      apply(repeated, triggers(sched("s", zone, "\"02:30\"")));
      start("lobby");
      check(runsOver(repeated, t(zone, 10, 25, 0, 0, 0), t(zone, 10, 26, 0, 0, 0)) == 1, "daylight saving ends: a local time that comes twice runs once");
      M1Runtime.expect("daylight saving ends: and it is the first of the two", "t=0 console:ran s schedule");

      TriggerManager ordinary = newManager(dir, "autumn-ordinary");
      apply(ordinary, triggers(sched("s", zone, "\"04:30\"")));
      start("lobby");
      check(runsOver(ordinary, t(zone, 10, 25, 0, 0, 0), t(zone, 10, 26, 0, 0, 0)) == 1, "daylight saving ends: an ordinary time runs once on that day");

      TriggerManager nextDay = newManager(dir, "autumn-next");
      apply(nextDay, triggers(sched("s", zone, "\"02:30\"")));
      start("lobby");
      runsOver(nextDay, t(zone, 10, 25, 0, 0, 0), t(zone, 10, 26, 0, 0, 0));
      check(runsOver(nextDay, t(zone, 10, 26, 0, 1, 0), t(zone, 10, 27, 0, 0, 0)) == 1, "daylight saving ends: the repeated time runs again the next day");
   }

   private static void daylightSavingStarts(Path dir) throws Exception {
      String zone = "Europe/Berlin";
      // 2026-03-29: at 02:00 the clocks jump to 03:00, so 02:30 does not exist that day
      TriggerManager skipped = newManager(dir, "spring-skipped");
      apply(skipped, triggers(sched("s", zone, "\"02:30\"")));
      start("lobby");
      check(runsOver(skipped, t(zone, 3, 29, 0, 0, 0), t(zone, 3, 30, 0, 0, 0)) == 0, "daylight saving starts: a local time that is skipped does not run that day");
      check(runsOver(skipped, t(zone, 3, 30, 0, 1, 0), t(zone, 3, 31, 0, 0, 0)) == 1, "daylight saving starts: it is back the next day");

      TriggerManager after = newManager(dir, "spring-after");
      apply(after, triggers(sched("s", zone, "\"03:30\"")));
      start("lobby");
      check(runsOver(after, t(zone, 3, 29, 0, 0, 0), t(zone, 3, 30, 0, 0, 0)) == 1, "daylight saving starts: the time after the jump runs once");
   }

   private static void scheduleReloads(Path dir) throws Exception {
      TriggerManager changed = newManager(dir, "reload-changed");
      apply(changed, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(changed, utc(5, 21, 28, 0));
      apply(changed, triggers(sched("s", "UTC", "\"21:31\"")));
      tick(changed, utc(5, 21, 30, 0));
      M1Runtime.expect("reload: a changed 'at' is used at once, so the old minute no longer runs it");
      tick(changed, utc(5, 21, 31, 0));
      M1Runtime.expect("reload: and the new minute does", "t=0 console:ran s schedule");

      TriggerManager removed = newManager(dir, "reload-removed");
      apply(removed, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(removed, utc(5, 21, 28, 0));
      apply(removed, triggers(block("other", "on: join", "actions:", m("x"))));
      tick(removed, utc(5, 21, 29, 0));
      apply(removed, triggers(sched("s", "UTC", "\"21:30\"")));
      tick(removed, utc(5, 21, 30, 0));
      tick(removed, utc(5, 21, 31, 0));
      M1Runtime.expect("reload: a trigger removed and added back is first seen in its minute, so it does not run for it");
      tick(removed, utc(6, 21, 30, 0));
      M1Runtime.expect("reload: it runs the next day", "t=0 console:ran s schedule");

      TriggerManager swapped = newManager(dir, "reload-swapped");
      apply(swapped, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      tick(swapped, utc(5, 21, 28, 0));
      apply(swapped, triggers(pint("s", "10s")));
      tick(swapped, utc(5, 21, 29, 0));
      tick(swapped, utc(5, 21, 29, 10));
      M1Runtime.expect("reload: the same name turned into an interval runs as an interval", "t=0 console:ran s interval");
   }

   // ---------------------------------------------------------------- the interval clock for the proxy

   private static void proxyIntervalTimers(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "proxy-interval");
      apply(manager, triggers(pint("p", "10s")));
      start("lobby");
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      tick(manager, base + 9_999);
      M1Runtime.expect("proxy interval: nothing runs before one 'every' has passed since the first tick");
      tick(manager, base + 10_000);
      M1Runtime.expect("proxy interval: it runs after one 'every', with %trigger% = interval", "t=0 console:ran p interval");
      M1Runtime.events.clear();
      tick(manager, base + 10_001);
      tick(manager, base + 19_999);
      M1Runtime.expect("proxy interval: and not before the next one");
      tick(manager, base + 20_000);
      M1Runtime.expect("proxy interval: it keeps running", "t=0 console:ran p interval");
      M1Runtime.events.clear();
      tick(manager, base + 50_000);
      M1Runtime.expect("proxy interval: a late tick runs it once, not four times", "t=0 console:ran p interval");
      M1Runtime.events.clear();
      tick(manager, base + 59_999);
      M1Runtime.expect("proxy interval: the next run is one 'every' after the late one");
      tick(manager, base + 60_000);
      M1Runtime.expect("proxy interval: and happens then", "t=0 console:ran p interval");
   }

   private static void proxyIntervalReloads(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "proxy-reload");
      apply(manager, triggers(pint("p", "10s")));
      start("lobby");
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      tick(manager, base + 10_000);
      M1Runtime.events.clear();

      apply(manager, triggers(pint("p", "20s")));
      tick(manager, base + 10_500);
      tick(manager, base + 30_499);
      M1Runtime.expect("reload: a changed 'every' starts counting again from the first tick that sees it");
      tick(manager, base + 30_500);
      M1Runtime.expect("reload: and runs one new 'every' later", "t=0 console:ran p interval");
      M1Runtime.events.clear();

      apply(manager, triggers(block("other", "on: join", "actions:", m("x"))));
      tick(manager, base + 60_000);
      M1Runtime.expect("reload: a removed trigger no longer runs");
      apply(manager, triggers(pint("p", "20s")));
      tick(manager, base + 61_000);
      M1Runtime.expect("reload: a trigger that comes back is not run at once");
      tick(manager, base + 81_000);
      M1Runtime.expect("reload: it runs one 'every' after the tick that saw it", "t=0 console:ran p interval");
   }

   // ---------------------------------------------------------------- what the actions do with no player

   private static void nobodyOnline(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "nobody");
      apply(manager, triggers(block("n", "on: interval", "scope: proxy", "every: 10s", "actions:", bc("hello everyone"), con("ran n %trigger%"))));
      start("lobby");
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      tick(manager, base + 10_000);
      M1Runtime.expect("with nobody online the broadcast reaches nobody, and the console command still runs", "t=0 console:ran n interval");
       M1Runtime.online.add(steve);
       tick(manager, base + 20_000);
       M1Runtime.expect("the same broadcast does reach a player once one is online, so the earlier silence was only for lack of recipients",
          "t=0 console:ran n interval", "t=0 message:hello everyone", "t=0 console:ran n interval");
   }

   private static void onePerRecipient(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "recipients");
      apply(manager, triggers(block("b", "on: interval", "scope: proxy", "every: 10s", "actions:", bc("hello everyone"))));
      start("lobby");
      M1Runtime.online.add(steve);
      M1Runtime.online.add(alex);
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      tick(manager, base + 10_000);
      M1Runtime.expect("a broadcast of a proxy interval is sent once to each player (2 messages), not once for each player to everyone (4)",
         "t=0 message:hello everyone", "t=0 message:hello everyone");
   }

   private static void delaysWithoutAPlayer(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "delays");
      apply(manager, triggers(block("restart", "on: schedule", "at: \"03:55\"", "timezone: Asia/Ho_Chi_Minh", "actions:", bc("restart in 5s"), delay("5s"), con("ran restart %trigger%"), bc("restarting"))));
      start("lobby");
      M1Runtime.online.add(steve);
      String zone = "Asia/Ho_Chi_Minh";
      tick(manager, t(zone, 10, 5, 3, 54, 0));
      tick(manager, t(zone, 10, 5, 3, 55, 0));
      M1Runtime.expect("a schedule starts at once and waits at the delay", "t=0 message:restart in 5s");
      M1Runtime.runUntil(4_999);
      M1Runtime.expect("the rest has not run a millisecond early", "t=0 message:restart in 5s");
      M1Runtime.runUntil(5_000);
      M1Runtime.expect("and runs after the delay with no player to ask about", "t=0 message:restart in 5s", "t=5000 console:ran restart schedule", "t=5000 message:restarting");

      TriggerManager empty = newManager(dir, "delays-empty");
      apply(empty, triggers(block("restart", "on: schedule", "at: \"03:55\"", "timezone: UTC", "actions:", bc("a"), delay("5s"), con("later"))));
      start("lobby");
      tick(empty, utc(5, 3, 54, 0));
      tick(empty, utc(5, 3, 55, 0));
      M1Runtime.runUntil(5_000);
      M1Runtime.expect("the delay goes on when the server is empty", "t=5000 console:later");
   }

   private static void placeholders(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "placeholders");
      apply(manager, triggers(block("p", "on: interval", "scope: proxy", "every: 10s", "actions:", con("say %proxy_total_players% online (%trigger%)"), bc("%proxy_total_players% online"))));
      start("lobby");
      M1Runtime.online.add(steve);
      M1Runtime.online.add(alex);
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      tick(manager, base + 10_000);
      M1Runtime.expect("%proxy_total_players% and %trigger% are filled without a player",
         "t=0 console:say 2 online (interval)", "t=0 message:2 online", "t=0 message:2 online");
   }

   private static void oneFailureDoesNotStopTheRest(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "failing");
      apply(manager, triggers(
         block("a", "on: interval", "scope: proxy", "every: 10s", "actions:", con("boom"), con("after boom")),
         block("b", "on: interval", "scope: proxy", "every: 10s", "actions:", con("fine"))));
      start("lobby");
      long base = utc(5, 12, 0, 0);
      tick(manager, base);
      failCommand = "boom";
      tick(manager, base + 10_000);
      failCommand = null;
      M1Runtime.expect("a command that fails stops neither its trigger nor the next one", "t=0 console:boom", "t=0 console:after boom", "t=0 console:fine");
       check(M1Runtime.warnings.stream().noneMatch(w -> w.contains("'after boom'") || w.contains("'fine'")), "only the failing command is logged, not the ones that worked " + M1Runtime.warnings);
      check(M1Runtime.warnings.stream().anyMatch(w -> w.contains("The command 'boom' of a trigger failed")), "and the failure is logged " + M1Runtime.warnings);
   }

   // ---------------------------------------------------------------- next to the triggers that have a player

   private static void besideThePlayerTriggers(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "beside");
      apply(manager, triggers(
         sched("clock", "UTC", "\"21:30\""),
         pint("pi", "10s"),
         block("pl", "on: interval", "every: 10s", "actions:", m("tick %player_name% %trigger%")),
         block("j", "on: join", "actions:", m("join %player_name%"))));
      start("lobby");
      long base = utc(5, 12, 0, 0);
      join(manager, steve, base);
      M1Runtime.expect("a player joining runs only the join trigger, not the ones for the proxy", "t=0 message:join Steve");
      M1Runtime.events.clear();
      tick(manager, base);
      tick(manager, base + 9_999);
      M1Runtime.expect("nothing before one 'every'");
      tick(manager, base + 10_000);
      M1Runtime.expect("an interval for the proxy runs once and an interval per player runs for each player, the one for the proxy first",
         "t=0 console:ran pi interval", "t=0 message:tick Steve interval");
      M1Runtime.events.clear();
      manager.disconnected(steve);
      tick(manager, base + 20_000);
      M1Runtime.expect("when everybody has left, the one for the proxy still runs", "t=0 console:ran pi interval");
   }

   private static void neverThrows(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "throws");
      apply(manager, triggers(sched("s", "UTC", "\"21:30\"")));
      start("lobby");
      clockNow = utc(5, 21, 30, 0);
      manager.tick(M1Runtime.online);
      M1Runtime.expect("tick(players) without a time uses the manager's clock and does not throw");

      TriggerManager empty = newManager(dir, "no-triggers");
      apply(empty, triggers(block("x", "on: join", "actions:", m("x"))));
      tick(empty, utc(5, 21, 30, 0));
      tick(empty, utc(5, 21, 31, 0));
      M1Runtime.expect("with no trigger for the proxy a tick does nothing");
   }

   // ---------------------------------------------------------------- helpers

   private static UUID id(long n) {
      return new UUID(0L, n);
   }

   private static long t(String zone, int month, int day, int hour, int minute, int second) {
      return ZonedDateTime.of(2026, month, day, hour, minute, second, 0, ZoneId.of(zone)).toInstant().toEpochMilli();
   }

   /** A moment in October 2026 in UTC, as epoch milliseconds (the 5th is a Monday). */
   private static long utc(int day, int hour, int minute, int second) {
      return t("UTC", 10, day, hour, minute, second);
   }

   private static TriggerManager newManager(Path dir, String name) {
      wall = 1_000_000L;
      clockNow = 0L;
      StateStore store = JsonStateStore.open(dir.resolve(name + ".json"), storeScheduler, (message, error) -> storeErrors.add(message), () -> wall);
      return new TriggerManager(store, (message, error) -> managerErrors.add(message), ActionSequence.proxyScheduler(), () -> clockNow);
   }

   private static void join(TriggerManager manager, Player player, long time) {
      clockNow = time;
      wall = time;
      if (!M1Runtime.online.contains(player)) {
         M1Runtime.online.add(player);
      }

      manager.connected(player, null);
   }

   private static void tick(TriggerManager manager, long time) {
      clockNow = time;
      wall = time;
      manager.tick(List.copyOf(M1Runtime.online), time);
   }

   /** Ticks every minute from one moment to another (both included) and returns how many events that produced. */
   private static int runsOver(TriggerManager manager, long from, long to) {
      M1Runtime.events.clear();
      for (long time = from; time <= to; time += 60_000) {
         tick(manager, time);
      }

      return M1Runtime.events.size();
   }

   /** A schedule trigger in the given zone; 'at' is the YAML text of the value; its one action says its name and %trigger%. */
   private static String sched(String name, String zone, String at, String... more) {
      List<String> lines = new ArrayList<>(List.of("on: schedule", "at: " + at, "timezone: " + zone));
      lines.addAll(List.of(more));
      lines.add("actions:");
      lines.add(con("ran " + name + " %trigger%"));
      return block(name, lines.toArray(new String[0]));
   }

   /** An interval trigger for the proxy; its one action says its name and %trigger%. */
   private static String pint(String name, String every, String... more) {
      List<String> lines = new ArrayList<>(List.of("on: interval", "scope: proxy", "every: " + every));
      lines.addAll(List.of(more));
      lines.add("actions:");
      lines.add(con("ran " + name + " %trigger%"));
      return block(name, lines.toArray(new String[0]));
   }

   private static String con(String command) {
      return "  - type: console_command\n    command: \"" + command + "\"";
   }

   private static String bc(String message) {
      return "  - type: broadcast\n    message: \"" + message + "\"";
   }

   private static String delay(String time) {
      return "  - delay: " + time;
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
      M1Runtime.reset(true);
      M1Runtime.online.clear();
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
            if (args[1].equals(failCommand)) {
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
