import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSchedule;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-logic checks for M6b: the 'schedule' trigger type, {@link TriggerSchedule} (times, weekdays, time zones, daylight
 * saving time), the 'at' / 'days' / 'timezone' / 'scope' fields, what a trigger that runs for the proxy cannot have
 * (it has no player), and the shipped examples. How they run is in M6bRuntime. Needs no proxy. Prints one line per check,
 * exit code 1 on failure.
 */
public class M6bCheck {
   private static int passed;
   private static int failed;
   /** Actions a trigger for the proxy can have. */
   private static final String BROADCAST = "    actions:\n      - type: broadcast\n        message: hi\n";

   public static void main(String[] args) {
      try {
         section("trigger type", M6bCheck::triggerType);
         section("TriggerSchedule: matching", M6bCheck::matching);
         section("TriggerSchedule: daylight saving time", M6bCheck::daylightSaving);
         section("schedule: syntax", M6bCheck::scheduleSyntax);
         section("schedule: errors and warnings", M6bCheck::scheduleProblems);
         section("interval with scope: proxy", M6bCheck::proxyInterval);
         section("what a trigger for the proxy cannot have", M6bCheck::proxyRestrictions);
         section("fields on the wrong trigger", M6bCheck::wrongPlace);
         section("shipped files", M6bCheck::shipped);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }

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

   // ---------------------------------------------------------------- the type

   private static void triggerType() {
      check(TriggerType.parse("schedule") == TriggerType.SCHEDULE, "schedule is a trigger type");
      check(TriggerType.parse(" Schedule ") == TriggerType.SCHEDULE, "case and spaces are forgiven");
      check(TriggerType.SCHEDULE.id.equals("schedule"), "its id is schedule");
      check(TriggerType.validValues().contains("schedule"), "validValues lists it (" + TriggerType.validValues() + ")");
      check(TriggerType.parse("scheduled") == null && TriggerType.parse("cron") == null, "near misses are not accepted");
   }

   // ---------------------------------------------------------------- TriggerSchedule

   private static ZonedDateTime utc(int day, int hour, int minute, int second, int nano) {
      return ZonedDateTime.of(2026, 10, day, hour, minute, second, nano, ZoneOffset.UTC);
   }

   private static TriggerSchedule schedule(String zone, Set<DayOfWeek> days, int... hourMinutePairs) {
      java.util.ArrayList<LocalTime> times = new java.util.ArrayList<>();
      for (int i = 0; i < hourMinutePairs.length; i += 2) {
         times.add(LocalTime.of(hourMinutePairs[i], hourMinutePairs[i + 1]));
      }

      return new TriggerSchedule(times, days, ZoneId.of(zone));
   }

   private static void matching() {
      TriggerSchedule every = schedule("UTC", Set.of(), 21, 30);
      // 2026-10-05 is a Monday
      check(every.matches(utc(5, 21, 30, 0, 0)), "the first instant of the minute matches");
      check(every.matches(utc(5, 21, 30, 59, 999_000_000)), "so does the last one");
      check(!every.matches(utc(5, 21, 29, 59, 999_000_000)), "the minute before does not");
      check(!every.matches(utc(5, 21, 31, 0, 0)), "the minute after does not");
      check(every.matches(utc(6, 21, 30, 10, 0)) && every.matches(utc(11, 21, 30, 10, 0)), "no days means every day");

      TriggerSchedule several = schedule("UTC", Set.of(), 3, 55, 12, 0, 23, 59);
      check(several.matches(utc(5, 3, 55, 0, 0)) && several.matches(utc(5, 12, 0, 0, 0)) && several.matches(utc(5, 23, 59, 30, 0)), "each listed time matches");
      check(!several.matches(utc(5, 3, 56, 0, 0)) && !several.matches(utc(5, 12, 1, 0, 0)), "and nothing between");

      TriggerSchedule midnight = schedule("UTC", Set.of(), 0, 0);
      check(midnight.matches(utc(6, 0, 0, 0, 0)) && !midnight.matches(utc(5, 23, 59, 59, 0)), "00:00 is the first minute of the day");

      TriggerSchedule monThu = schedule("UTC", EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY), 21, 30);
      check(monThu.matches(utc(5, 21, 30, 0, 0)) && monThu.matches(utc(8, 21, 30, 0, 0)), "Monday and Thursday match");
      check(!monThu.matches(utc(6, 21, 30, 0, 0)) && !monThu.matches(utc(10, 21, 30, 0, 0)) && !monThu.matches(utc(11, 21, 30, 0, 0)), "the other days do not");
      check(!monThu.matches(utc(5, 21, 31, 0, 0)), "and the time still has to match on a listed day");

      // Ho Chi Minh City is UTC+7 all year
      TriggerSchedule vietnam = schedule("Asia/Ho_Chi_Minh", EnumSet.of(DayOfWeek.MONDAY), 3, 55);
      check(vietnam.matches(utc(4, 20, 55, 0, 0)), "03:55 Monday in UTC+7 is 20:55 on Sunday in UTC, and matches");
      check(!vietnam.matches(utc(5, 3, 55, 0, 0)), "03:55 UTC on Monday is 10:55 there, and does not");
      check(vietnam.matches(utc(11, 20, 55, 0, 0)), "20:55 UTC on a Sunday is Monday there, which is listed: matches");
      ZonedDateTime elsewhere = ZonedDateTime.of(2026, 10, 4, 12, 55, 0, 0, ZoneOffset.ofHours(-8));
      check(vietnam.matches(elsewhere) == (elsewhere.withZoneSameInstant(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalTime().equals(LocalTime.of(3, 55))),
         "a moment in any other zone is converted before it is compared");
      check(vietnam.matches(ZonedDateTime.of(2026, 10, 4, 13, 55, 0, 0, ZoneOffset.ofHours(-7))), "13:55 on Sunday in UTC-7 is 03:55 Monday in UTC+7");

      boolean immutable = true;
      try {
         several.times().add(LocalTime.NOON);
         immutable = false;
      } catch (UnsupportedOperationException expected) {
      }

      try {
         monThu.days().add(DayOfWeek.FRIDAY);
         immutable = false;
      } catch (UnsupportedOperationException expected) {
      }

      check(immutable, "the times and days it returns cannot be changed");
   }

   private static int matchesDuring(TriggerSchedule schedule, ZonedDateTime from, int minutes) {
      int count = 0;
      for (int i = 0; i < minutes; i++) {
         if (schedule.matches(from.plusMinutes(i))) {
            count++;
         }
      }

      return count;
   }

   private static void daylightSaving() {
      // Europe/Berlin: on 2026-03-29 the clocks jump from 02:00 to 03:00; on 2026-10-25 they go back from 03:00 to 02:00
      ZonedDateTime springDay = ZonedDateTime.of(2026, 3, 29, 0, 0, 0, 0, ZoneId.of("Europe/Berlin"));
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 2, 30), springDay, 24 * 60) == 0, "a local time that is skipped when the clocks go forward never matches that day");
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 3, 30), springDay, 24 * 60) == 1, "the time after the jump matches once");
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 2, 30), springDay.plusDays(1), 24 * 60) == 1, "and the skipped time is back the next day");

      ZonedDateTime autumnDay = ZonedDateTime.of(2026, 10, 25, 0, 0, 0, 0, ZoneId.of("Europe/Berlin"));
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 2, 30), autumnDay, 24 * 60) == 1, "a local time that comes twice when the clocks go back matches the first time only");
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 2, 10, 2, 30, 2, 50), autumnDay, 24 * 60) == 3, "and so do three times in that hour, each of them once");
      check(matchesDuring(schedule("Europe/Berlin", Set.of(), 4, 30), autumnDay, 24 * 60) == 1, "an ordinary time matches once on that day");
      check(matchesDuring(schedule("UTC", Set.of(), 2, 30), autumnDay, 24 * 60) == 1, "UTC has no daylight saving time");
   }

   // ---------------------------------------------------------------- the factory

   private static TriggerSet load(Problems problems, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", document.getSection("triggers"))), problems);
   }

   private static String trigger(String body) {
      return "triggers:\n  a:\n" + body;
   }

   /** A schedule trigger with the given extra field lines (already without indentation) and a broadcast. */
   private static Trigger schedule(Problems problems, String... fields) throws Exception {
      StringBuilder yaml = new StringBuilder("    on: schedule\n");
      for (String field : fields) {
         yaml.append("    ").append(field).append('\n');
      }

      return load(problems, trigger(yaml + BROADCAST)).find("a");
   }

   /** An interval trigger with scope proxy and the given extra field lines. */
   private static Trigger proxyInterval(Problems problems, String... fields) throws Exception {
      StringBuilder yaml = new StringBuilder("    on: interval\n    scope: proxy\n");
      for (String field : fields) {
         yaml.append("    ").append(field).append('\n');
      }

      return load(problems, trigger(yaml + BROADCAST)).find("a");
   }

   private static void scheduleSyntax() throws Exception {
      Problems one = new Problems();
      Trigger t = schedule(one, "at: \"21:30\"");
      check(t != null && t.proxyWide() && t.schedule() != null && t.on().equals(EnumSet.of(TriggerType.SCHEDULE)) && one.size() == 0, "at: \"21:30\" is valid and runs for the proxy " + describe(one));
      check(t != null && t.schedule().times().equals(List.of(LocalTime.of(21, 30))) && t.schedule().days().isEmpty(), "one time, every day");
      check(t != null && t.schedule().zone().equals(ZoneId.systemDefault()), "the zone is the proxy machine's own when 'timezone' is left out");
      check(t != null && t.everyMillis() == 0L && !t.startOnJoin() && t.maxTimes() == 0 && t.cooldownMillis() == 0L, "no interval and no limits");

      Problems bare = new Problems();
      Trigger unquoted = schedule(bare, "at: 21:30");
      check(unquoted != null && unquoted.schedule().times().equals(List.of(LocalTime.of(21, 30))) && bare.size() == 0, "a time without quotes is read as a time too " + describe(bare));

      Problems oneDigit = new Problems();
      Trigger early = schedule(oneDigit, "at: \"9:05\"");
      check(early != null && early.schedule().times().equals(List.of(LocalTime.of(9, 5))) && oneDigit.size() == 0, "an hour with one digit is accepted " + describe(oneDigit));

      Problems edges = new Problems();
      Trigger bounds = schedule(edges, "at: [\"23:59\", \"00:00\"]");
      check(bounds != null && bounds.schedule().times().equals(List.of(LocalTime.MIDNIGHT, LocalTime.of(23, 59))) && edges.size() == 0, "00:00 and 23:59 are the limits, and the list is sorted " + describe(edges));

      Problems list = new Problems();
      Trigger many = schedule(list, "at: [\"21:30\", \"03:55\", \"12:00\"]");
      check(many != null && many.schedule().times().equals(List.of(LocalTime.of(3, 55), LocalTime.of(12, 0), LocalTime.of(21, 30))) && list.size() == 0, "several times are sorted " + describe(list));

      Problems twice = new Problems();
      Trigger dup = schedule(twice, "at: [\"21:30\", \"21:30\"]");
      check(dup != null && dup.schedule().times().size() == 1 && twice.errors() == 0 && has(twice, Problems.Level.WARN, "listed twice"), "a time listed twice is kept once, with a warning " + describe(twice));

      Problems oneDay = new Problems();
      Trigger monday = schedule(oneDay, "at: \"21:30\"", "days: mon");
      check(monday != null && monday.schedule().days().equals(EnumSet.of(DayOfWeek.MONDAY)) && oneDay.size() == 0, "days: mon " + describe(oneDay));

      Problems names = new Problems();
      Trigger full = schedule(names, "at: \"21:30\"", "days: [Monday, THU, wednesday]");
      check(full != null && full.schedule().days().equals(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY)) && names.size() == 0, "full names, short names and any case " + describe(names));

      Problems weekdays = new Problems();
      Trigger work = schedule(weekdays, "at: \"08:00\"", "days: weekdays");
      check(work != null && work.schedule().days().equals(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY)) && weekdays.size() == 0, "weekdays is Monday to Friday " + describe(weekdays));

      Problems weekend = new Problems();
      Trigger off = schedule(weekend, "at: \"10:00\"", "days: [weekend]");
      check(off != null && off.schedule().days().equals(EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)) && weekend.size() == 0, "weekend is Saturday and Sunday " + describe(weekend));

      Problems combined = new Problems();
      Trigger mix = schedule(combined, "at: \"10:00\"", "days: [weekdays, sat, fri]");
      check(mix != null && mix.schedule().days().equals(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.SATURDAY)) && combined.size() == 0, "names can be combined and overlap " + describe(combined));

      Problems zone = new Problems();
      Trigger vietnam = schedule(zone, "at: \"03:55\"", "timezone: Asia/Ho_Chi_Minh");
      check(vietnam != null && vietnam.schedule().zone().equals(ZoneId.of("Asia/Ho_Chi_Minh")) && zone.size() == 0, "timezone: Asia/Ho_Chi_Minh " + describe(zone));
      Problems utc = new Problems();
      Trigger utcTrigger = schedule(utc, "at: \"03:55\"", "timezone: UTC");
      check(utcTrigger != null && utcTrigger.schedule().zone().equals(ZoneId.of("UTC")) && utc.size() == 0, "timezone: UTC " + describe(utc));

      Problems explicit = new Problems();
      Trigger proxy = schedule(explicit, "scope: proxy", "at: \"21:30\"");
      check(proxy != null && proxy.proxyWide() && explicit.size() == 0, "scope: proxy on a schedule is allowed (it only says what is already true) " + describe(explicit));

      Problems everything = new Problems();
      TriggerSet set = load(everything, trigger("    on: schedule\n    at: \"21:30\"\n    days: [mon]\n    timezone: UTC\n    actions:\n"
         + "      - type: broadcast\n        message: \"%proxy_total_players% online (%trigger%)\"\n"
         + "      - delay: 5s\n"
         + "      - type: console_command\n        command: \"say %proxy_total_players%\"\n"));
      Trigger all = set.find("a");
      check(all != null && all.actions().steps().size() == 3 && everything.size() == 0, "broadcast, console_command and delay are allowed, with %proxy_total_players% and %trigger% " + describe(everything));
      check(set.proxyWide().contains(all) && !set.playerIntervals().contains(all) && set.get(TriggerType.SCHEDULE).contains(all), "the set lists it as a trigger for the proxy and under 'schedule'");
   }

   private static void scheduleProblems() throws Exception {
      Problems missing = new Problems();
      check(schedule(missing) == null && has(missing, Problems.Level.ERROR, "needs 'at'"), "a schedule needs 'at' " + describe(missing));

      Problems empty = new Problems();
      check(schedule(empty, "at: []") == null && has(empty, Problems.Level.ERROR, "'at' is empty"), "an empty list of times " + describe(empty));

      Problems number = new Problems();
      check(schedule(number, "at: 2130") == null && has(number, Problems.Level.ERROR, "is a number"), "2130 is a number, not a time " + describe(number));

      for (String bad : new String[]{"24:00", "12:60", "9:5", "noon", "21:30:00", "-1:00", "21.30", "", "1230"}) {
         Problems problems = new Problems();
         check(schedule(problems, "at: \"" + bad + "\"") == null && problems.errors() >= 1, "'" + bad + "' is not a valid time " + describe(problems));
      }

      Problems oneBad = new Problems();
      check(schedule(oneBad, "at: [\"21:30\", \"25:00\", \"99:99\"]") == null && oneBad.errors() == 2, "every bad time in a list is reported, not only the first " + describe(oneBad));

      Problems section = new Problems();
      check(schedule(section, "at:\n      x: 1") == null && section.errors() >= 1, "a section is not a time " + describe(section));

      Problems badDay = new Problems();
      check(schedule(badDay, "at: \"21:30\"", "days: [mon, funday]") == null && has(badDay, Problems.Level.ERROR, "invalid day 'funday'"), "an unknown day " + describe(badDay));

      Problems noDays = new Problems();
      check(schedule(noDays, "at: \"21:30\"", "days: []") == null && has(noDays, Problems.Level.ERROR, "'days' is empty"), "an empty list of days " + describe(noDays));

      Problems number2 = new Problems();
      check(schedule(number2, "at: \"21:30\"", "days: 1") == null && has(number2, Problems.Level.ERROR, "invalid day"), "a day number is not accepted " + describe(number2));

      Problems badZone = new Problems();
      check(schedule(badZone, "at: \"21:30\"", "timezone: Mars/Olympus") == null && has(badZone, Problems.Level.ERROR, "unknown time zone 'Mars/Olympus'"), "an unknown time zone " + describe(badZone));

      Problems zoneList = new Problems();
      check(schedule(zoneList, "at: \"21:30\"", "timezone: [UTC]") == null && has(zoneList, Problems.Level.ERROR, "'timezone' must be"), "a list is not a time zone " + describe(zoneList));

      Problems all = new Problems();
      check(schedule(all, "at: \"25:00\"", "days: [x]", "timezone: Nowhere") == null && all.errors() == 3, "a bad 'at', 'days' and 'timezone' are all reported at once " + describe(all));

      Problems sideways = new Problems();
      check(schedule(sideways, "scope: sideways", "at: \"21:30\"") == null && has(sideways, Problems.Level.ERROR, "invalid 'scope'"), "an unknown scope " + describe(sideways));

      Problems player = new Problems();
      check(schedule(player, "scope: player", "at: \"21:30\"") == null && has(player, Problems.Level.ERROR, "always runs for the proxy"), "a schedule cannot run per player " + describe(player));

      Problems everyOnSchedule = new Problems();
      Trigger t = schedule(everyOnSchedule, "at: \"21:30\"", "every: 10m");
      check(t != null && t.everyMillis() == 0L && everyOnSchedule.errors() == 0 && has(everyOnSchedule, Problems.Level.WARN, "'every' only applies to interval"), "'every' on a schedule is ignored with a warning " + describe(everyOnSchedule));

      Problems startOnSchedule = new Problems();
      Trigger s = schedule(startOnSchedule, "at: \"21:30\"", "start: join");
      check(s != null && !s.startOnJoin() && startOnSchedule.errors() == 0 && has(startOnSchedule, Problems.Level.WARN, "'start' only applies"), "'start' on a schedule is ignored with a warning " + describe(startOnSchedule));

      Problems typo = new Problems();
      schedule(typo, "at: \"21:30\"", "dayz: [mon]");
      check(has(typo, Problems.Level.WARN, "dayz"), "a typo still gets the unknown-field warning " + describe(typo));
   }

   private static void proxyInterval() throws Exception {
      Problems ok = new Problems();
      Trigger t = proxyInterval(ok, "every: 30m");
      check(t != null && t.proxyWide() && t.schedule() == null && t.everyMillis() == 1_800_000L && t.on().equals(EnumSet.of(TriggerType.INTERVAL)) && ok.size() == 0,
         "scope: proxy makes an interval a trigger for the proxy " + describe(ok));

      Problems caps = new Problems();
      Trigger upper = load(caps, trigger("    on: interval\n    scope: PROXY\n    every: 1m\n" + BROADCAST)).find("a");
      check(upper != null && upper.proxyWide() && caps.size() == 0, "scope ignores case " + describe(caps));

      Problems player = new Problems();
      Trigger each = load(player, trigger("    on: interval\n    scope: player\n    every: 1m\n    actions:\n      - type: message\n        message: hi\n")).find("a");
      check(each != null && !each.proxyWide() && player.size() == 0, "scope: player is the default, spelled out " + describe(player));

      Problems none = new Problems();
      Trigger plain = load(none, trigger("    on: interval\n    every: 1m\n    actions:\n      - type: message\n        message: hi\n")).find("a");
      check(plain != null && !plain.proxyWide() && plain.schedule() == null, "without scope an interval runs per player");

      Problems missing = new Problems();
      check(proxyInterval(missing) == null && has(missing, Problems.Level.ERROR, "needs 'every'"), "it still needs 'every' " + describe(missing));

      Problems tooShort = new Problems();
      check(proxyInterval(tooShort, "every: 999ms") == null && has(tooShort, Problems.Level.ERROR, "between 1s and 7d"), "and 'every' keeps its limits " + describe(tooShort));

      Problems start = new Problems();
      Trigger started = proxyInterval(start, "every: 1m", "start: join");
      check(started != null && !started.startOnJoin() && start.errors() == 0 && has(start, Problems.Level.WARN, "'start' only applies"), "'start' is ignored with a warning " + describe(start));

      Problems set = new Problems();
      TriggerSet loaded = load(set, "triggers:\n"
         + "  per-player:\n    on: interval\n    every: 1m\n    actions:\n      - type: message\n        message: hi\n"
         + "  for-proxy:\n    on: interval\n    scope: proxy\n    every: 1m\n" + BROADCAST
         + "  clock:\n    on: schedule\n    at: \"21:30\"\n" + BROADCAST
         + "  joiner:\n    on: join\n" + BROADCAST);
      check(loaded.proxyWide().stream().map(Trigger::name).sorted().toList().equals(List.of("clock", "for-proxy")), "the set keeps the triggers for the proxy apart " + names(loaded.proxyWide()));
      check(loaded.playerIntervals().stream().map(Trigger::name).toList().equals(List.of("per-player")), "from the intervals that run per player " + names(loaded.playerIntervals()));
      check(set.size() == 0, "and the file loads cleanly " + describe(set));
   }

   private static void proxyRestrictions() throws Exception {
      for (String body : new String[]{"conditions:\n      - server: lobby", "once: true", "max_times: 3", "cooldown: 5m"}) {
         String field = body.substring(0, body.indexOf(':'));
         Problems problems = new Problems();
         Trigger t = schedule(problems, "at: \"21:30\"", body);
         check(t == null && problems.errors() == 1 && has(problems, Problems.Level.ERROR, "'" + field + "'"), "'" + field + "' needs a player: error on a trigger for the proxy " + describe(problems));
      }

      Problems then = new Problems();
      check(load(then, "triggers:\n  a:\n    on: schedule\n    at: \"21:30\"\n    then: [b]\n" + BROADCAST + "  b:\n    on: chain\n" + BROADCAST).find("a") == null
         && has(then, Problems.Level.ERROR, "cannot start a chain"), "'then' is an error " + describe(then));

      Problems more = new Problems();
      Trigger two = load(more, trigger("    on: [schedule, join]\n    at: \"21:30\"\n" + BROADCAST)).find("a");
      check(two == null && has(more, Problems.Level.ERROR, "exactly one thing"), "a schedule cannot also listen to join " + describe(more));

      Problems chain = new Problems();
      Trigger chained = load(chain, trigger("    on: [interval, chain]\n    scope: proxy\n    every: 1m\n" + BROADCAST)).find("a");
      check(chained == null && has(chain, Problems.Level.ERROR, "exactly one thing"), "nor can a proxy interval also be a chain target " + describe(chain));

      for (String type : new String[]{"message", "title", "actionbar", "bossbar", "sound", "player_command", "run_trigger"}) {
         String fields = switch (type) {
            case "message", "actionbar", "bossbar" -> "        message: hi\n";
            case "title" -> "        title: hi\n";
            case "sound" -> "        sound: ui.toast.in\n";
            case "player_command" -> "        command: spawn\n";
            default -> "        trigger: x\n";
         };
         Problems problems = new Problems();
         Trigger t = load(problems, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: " + type + "\n" + fields)).find("a");
         check(t == null && has(problems, Problems.Level.ERROR, type.equals("run_trigger") ? "type run_trigger needs a player" : "type '" + type + "' needs 'to'"), type + " needs a player or 'to', so it is an error here " + describe(problems));
      }

      Problems delayOnly = new Problems();
      check(load(delayOnly, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - delay: 5s\n")).find("a") == null && delayOnly.errors() >= 1, "a delay alone is still not enough " + describe(delayOnly));

      Problems broadcast = new Problems();
      check(load(broadcast, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: broadcast\n        message: \"hello %player_name%\"\n")).find("a") == null
         && has(broadcast, Problems.Level.ERROR, "%player_name%"), "%player_name% in a broadcast has nobody to fill it " + describe(broadcast));

      for (String placeholder : new String[]{"player_id", "player_ping", "server_name", "server_online_players"}) {
         Problems problems = new Problems();
         Trigger t = load(problems, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: console_command\n        command: \"say %" + placeholder + "%\"\n")).find("a");
         check(t == null && has(problems, Problems.Level.ERROR, "%" + placeholder + "%"), "%" + placeholder + "% in a command needs a player too " + describe(problems));
      }

      Problems twice = new Problems();
      load(twice, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: broadcast\n        message: \"%player_name% and %player_name%\"\n"));
      check(twice.errors() == 1, "the same placeholder is reported once " + describe(twice));

      Problems unknown = new Problems();
      Trigger u = load(unknown, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: broadcast\n        message: \"%previous_server% %nothing%\"\n")).find("a");
      check(u != null && unknown.errors() == 0 && has(unknown, Problems.Level.WARN, "previous_server") && has(unknown, Problems.Level.WARN, "nothing"),
         "a placeholder that is no variable here earns a warning, not an error " + describe(unknown));

      Problems ok = new Problems();
      Trigger fine = load(ok, trigger("    on: schedule\n    at: \"21:30\"\n    actions:\n      - type: console_command\n        command: \"/say %proxy_total_players% players, %trigger%\"\n")).find("a");
      check(fine != null && ok.errors() == 0 && has(ok, Problems.Level.WARN, "starts with '/'"), "%proxy_total_players% and %trigger% are fine; the usual slash warning still applies " + describe(ok));

      Problems perPlayer = new Problems();
      Trigger join = load(perPlayer, trigger("    on: join\n    conditions:\n      - server: lobby\n    once: true\n    actions:\n      - type: message\n        message: \"hi %player_name%\"\n")).find("a");
      check(join != null && !join.proxyWide() && perPlayer.size() == 0, "a trigger for players keeps all of that " + describe(perPlayer));
   }

   private static void wrongPlace() throws Exception {
      for (String field : new String[]{"at: \"21:30\"", "days: [mon]", "timezone: UTC"}) {
         String key = field.substring(0, field.indexOf(':'));
         Problems problems = new Problems();
         Trigger t = load(problems, trigger("    on: join\n    " + field + "\n" + BROADCAST)).find("a");
         check(t != null && t.schedule() == null && !t.proxyWide() && problems.errors() == 0 && has(problems, Problems.Level.WARN, "'" + key + "' only applies to schedule"),
            "'" + key + "' on a join trigger is ignored with a warning " + describe(problems));
      }

      Problems scope = new Problems();
      Trigger t = load(scope, trigger("    on: join\n    scope: proxy\n" + BROADCAST)).find("a");
      check(t != null && !t.proxyWide() && scope.errors() == 0 && has(scope, Problems.Level.WARN, "'scope' only applies"), "'scope: proxy' on a join trigger is ignored with a warning, and it stays per player " + describe(scope));

      Problems unknown = new Problems();
      load(unknown, trigger("    on: join\n    scope: sideways\n" + BROADCAST));
      check(unknown.errors() == 0, "a bad scope on a trigger that has no use for it is only ignored " + describe(unknown));
   }

   // ---------------------------------------------------------------- the example files of the releases up to 1.9.1

   private static void shipped() throws Exception {
      try (InputStream stream = new java.io.FileInputStream("tools/check/fixtures/example-triggers.yaml")) {
         YamlDocument document = YamlDocument.create(stream);
         var triggers = document.getSection("triggers");
         check(triggers.contains("announcement") && triggers.contains("restart-warning"), "the examples of the releases up to 1.9.1 have the proxy interval and the schedule examples");
         check(!triggers.getSection("announcement").getBoolean("enabled", true) && !triggers.getSection("restart-warning").getBoolean("enabled", true), "and they are switched off");
         triggers.getSection("announcement").set("enabled", true);
         triggers.getSection("restart-warning").set("enabled", true);

         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
         Trigger announcement = set.find("announcement");
         check(announcement != null && announcement.proxyWide() && announcement.everyMillis() == 1_800_000L && announcement.schedule() == null && problems.size() == 0,
            "the proxy interval example is valid when enabled, every 30m " + describe(problems));
         Trigger restart = set.find("restart-warning");
         check(restart != null && restart.proxyWide() && restart.schedule() != null && restart.schedule().times().equals(List.of(LocalTime.of(3, 55)))
            && restart.schedule().days().equals(EnumSet.of(DayOfWeek.MONDAY, DayOfWeek.THURSDAY)) && restart.schedule().zone().equals(ZoneId.of("Asia/Ho_Chi_Minh")),
            "the schedule example is valid when enabled: 03:55 Monday and Thursday, Asia/Ho_Chi_Minh " + describe(problems));
         List<ActionSequence.Step> steps = restart == null ? List.of() : restart.actions().steps();
         check(steps.size() == 3 && !steps.get(0).isDelay() && steps.get(1).isDelay() && !steps.get(2).isDelay(), "and it is broadcast, delay, broadcast");
      }
   }

   private static String names(List<Trigger> triggers) {
      return triggers.stream().map(Trigger::name).toList().toString();
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static boolean has(Problems problems, Problems.Level level, String fragment) {
      return problems.entries().stream().anyMatch(e -> e.level() == level && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
   }

   private static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }
}
