import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PruneTask;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.DurationParser;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * Pure-logic checks for M3: durations in days, trigger conditions, once / cooldown / max_times validation,
 * state.prune-after, and the version 2 JsonStateStore (atomic claims, cooldowns on a virtual clock, reading version 1
 * files, pruning). Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class M3Check {
   private static final long DAY = 86_400_000L;
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      Path directory = null;
      try {
         directory = Files.createTempDirectory("m3check");
         Path dir = directory;
         section("durations", M3Check::durations);
         section("conditions: evaluation", M3Check::conditionsEvaluate);
         section("conditions: depth", M3Check::conditionsDepth);
         section("conditions: errors", M3Check::conditionErrors);
         section("conditions: warnings", M3Check::conditionWarnings);
         section("limit fields", M3Check::limitFields);
         section("prune-after setting", M3Check::pruneSetting);
         section("shipped config", M3Check::shippedConfig);
         section("store: claims", () -> storeClaims(dir));
         section("store: version 1", () -> storeVersion1(dir));
         section("store: version 2 entries", () -> storeVersion2Entries(dir));
         section("store: prune", () -> storePrune(dir));
         section("prune task", () -> pruneTask(dir));
         section("store: races", () -> storeRaces(dir));
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      } finally {
         deleteRecursively(directory);
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- helpers

   private static final String ACTIONS = "    actions:\n      - type: message\n        message: hi\n";

   private static TriggerSet load(Problems problems, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Section root = document.contains("triggers") ? document.getSection("triggers") : document;
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", root)), problems);
   }

   /** One trigger called x with the given event(s) and extra lines (indented as trigger fields). */
   private static String trigger(String on, String... extraLines) {
      StringBuilder yaml = new StringBuilder("triggers:\n  x:\n    on: " + on + "\n");
      for (String line : extraLines) {
         yaml.append("    ").append(line).append('\n');
      }

      return yaml.append(ACTIONS).toString();
   }

   /** A join trigger with a 'conditions' list; every line gets the indentation of an entry under 'conditions:'. */
   private static String conditional(String... lines) {
      String[] all = new String[lines.length + 1];
      all[0] = "conditions:";
      for (int i = 0; i < lines.length; i++) {
         all[i + 1] = "  " + lines[i];
      }

      return trigger("join", all);
   }

   /** The only trigger of a clean load. */
   private static Trigger loaded(String yaml) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, yaml);
      if (set.all().size() != 1 || problems.hasErrors()) {
         throw new IllegalStateException("expected one clean trigger but got " + set.all().size() + ": " + describe(problems) + "\n" + yaml);
      }

      return set.all().get(0);
   }

   private static ConditionContext ctx(String user, String server, String previous, boolean first, String... permissions) {
      Set<String> granted = Set.of(permissions);
      return new ConditionContext(user, server, previous, first, granted::contains);
   }

   private static boolean passes(Trigger trigger, ConditionContext context) {
      return trigger.condition().test(context);
   }

   private static String describe(Problems problems) {
      return problems.entries().isEmpty() ? "(no problems)" : problems.entries().toString();
   }

   private static boolean has(Problems problems, Problems.Level level, String fragment) {
      return problems.entries().stream().anyMatch(e -> e.level() == level && e.toString().toLowerCase(Locale.ROOT).contains(fragment.toLowerCase(Locale.ROOT)));
   }

   private static void expectError(String name, String yaml, String fragment) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, yaml);
      boolean ok = set.all().isEmpty() && set.skipped() == 1 && has(problems, Problems.Level.ERROR, fragment);
      check(ok, "error: " + name + (ok ? "" : "  -> " + describe(problems) + " loaded=" + set.all().size() + " skipped=" + set.skipped()));
   }

   private static void expectWarning(String name, String yaml, String fragment) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, yaml);
      boolean ok = set.all().size() == 1 && !problems.hasErrors() && has(problems, Problems.Level.WARN, fragment);
      check(ok, "warning: " + name + (ok ? "" : "  -> " + describe(problems)));
   }

   // ---------------------------------------------------------------- durations

   private static void durations() {
      check(Duration.ofDays(1).equals(DurationParser.parse("1d")), "duration: 1d");
      check(Duration.ofDays(7).equals(DurationParser.parse("7D")), "duration: the unit is case-insensitive");
      check(Duration.ofHours(36).equals(DurationParser.parse("1.5d")), "duration: 1.5d is 36h");
      check(Duration.ofHours(36).equals(DurationParser.parse("36 h")), "duration: whitespace before the unit is allowed");
      check(Duration.ofDays(365).equals(DurationParser.parse("365d")), "duration: 365d");
      check(Duration.ofMillis(500).equals(DurationParser.parse("500ms")) && Duration.ofMinutes(2).equals(DurationParser.parse("2m")), "duration: the old units still work");
      check(
         DurationParser.parse("30") == null
            && DurationParser.parse("d") == null
            && DurationParser.parse("10x") == null
            && DurationParser.parse("-1d") == null
            && DurationParser.parse("") == null
            && DurationParser.parse(null) == null,
         "duration: a unit is required and junk is rejected"
      );
      check(DurationParser.parse("99999999d") == null, "duration: absurd values are rejected instead of overflowing");
      check(DurationParser.EXAMPLES.contains("7d"), "duration: the examples mention days");
   }

   // ---------------------------------------------------------------- conditions

   private static void conditionsEvaluate() throws Exception {
      Trigger server = loaded(conditional("- server: lobby"));
      check(passes(server, ctx("Steve", "lobby", null, false)), "condition server: passes on that server");
      check(!passes(server, ctx("Steve", "survival", null, false)), "condition server: fails on another server");
      check(!passes(server, ctx("Steve", null, null, false)), "condition server: fails when the player has no server (leaving)");
      Trigger serverList = loaded(conditional("- server: [Lobby, SURVIVAL]"));
      check(
         passes(serverList, ctx("Steve", "survival", null, false)) && passes(serverList, ctx("Steve", "lobby", null, false)) && !passes(serverList, ctx("Steve", "hub", null, false)),
         "condition server: a list means any of them, case-insensitive"
      );

      Trigger permission = loaded(conditional("- permission: vc.vip"));
      check(
         passes(permission, ctx("Steve", "lobby", null, false, "vc.vip"))
            && !passes(permission, ctx("Steve", "lobby", null, false))
            && !passes(permission, ctx("Steve", "lobby", null, false, "vc.other")),
         "condition permission: needs exactly that node"
      );
      Trigger permissions = loaded(conditional("- permission: [a.one, b.two]"));
      check(
         passes(permissions, ctx("Steve", "lobby", null, false, "b.two")) && !passes(permissions, ctx("Steve", "lobby", null, false)),
         "condition permission: a list means any of them"
      );

      Trigger first = loaded(conditional("- first_join: true"));
      Trigger notFirst = loaded(conditional("- first_join: false"));
      check(
         passes(first, ctx("S", "lobby", null, true))
            && !passes(first, ctx("S", "lobby", null, false))
            && !passes(notFirst, ctx("S", "lobby", null, true))
            && passes(notFirst, ctx("S", "lobby", null, false)),
         "condition first_join: true and false"
      );

      Trigger name = loaded(conditional("- username: \"^Admin_.*\""));
      check(
         passes(name, ctx("Admin_Bob", "lobby", null, false)) && !passes(name, ctx("admin_bob", "lobby", null, false)) && !passes(name, ctx("XAdmin_Bob", "lobby", null, false)),
         "condition username: the whole name must match, case-sensitive"
      );
      Trigger exact = loaded(conditional("- username: Steve"));
      check(
         passes(exact, ctx("Steve", "lobby", null, false)) && !passes(exact, ctx("Steve2", "lobby", null, false)) && !passes(exact, ctx(null, "lobby", null, false)),
         "condition username: a plain name matches only itself (and never null)"
      );

      Trigger spelled = loaded(conditional("- First-Join: true", "- SERVER: lobby"));
      check(
         passes(spelled, ctx("S", "lobby", null, true)) && !passes(spelled, ctx("S", "lobby", null, false)),
         "condition names ignore case and accept '-' for '_'"
      );

      Trigger both = loaded(conditional("- server: lobby", "- permission: vc.vip"));
      check(
         passes(both, ctx("S", "lobby", null, false, "vc.vip")) && !passes(both, ctx("S", "lobby", null, false)) && !passes(both, ctx("S", "survival", null, false, "vc.vip")),
         "several conditions are an implicit AND"
      );

      Trigger any = loaded(conditional("- any:", "    - server: lobby", "    - permission: vc.vip"));
      check(
         passes(any, ctx("S", "lobby", null, false)) && passes(any, ctx("S", "survival", null, false, "vc.vip")) && !passes(any, ctx("S", "survival", null, false)),
         "any: one inner condition is enough"
      );

      Trigger all = loaded(conditional("- all:", "    - server: lobby", "    - first_join: true"));
      check(
         passes(all, ctx("S", "lobby", null, true)) && !passes(all, ctx("S", "lobby", null, false)) && !passes(all, ctx("S", "hub", null, true)),
         "all: every inner condition is needed"
      );

      Trigger notBoth = loaded(conditional("- not:", "    - server: lobby", "    - permission: vc.vip"));
      check(
         !passes(notBoth, ctx("S", "lobby", null, false, "vc.vip"))
            && passes(notBoth, ctx("S", "lobby", null, false))
            && passes(notBoth, ctx("S", "hub", null, false, "vc.vip")),
         "not: negates the AND of its inner conditions"
      );

      Trigger notGuest = loaded(conditional("- not:", "    username: \"^Guest.*\""));
      check(
         passes(notGuest, ctx("Steve", "lobby", null, false)) && !passes(notGuest, ctx("Guest1", "lobby", null, false)),
         "not: also accepts one condition without a list"
      );

      Trigger nested = loaded(conditional("- server: lobby", "- any:", "    - not:", "        - permission: vc.banned", "    - username: \"^Admin_.*\""));
      check(
         passes(nested, ctx("Steve", "lobby", null, false))
            && !passes(nested, ctx("Steve", "lobby", null, false, "vc.banned"))
            && passes(nested, ctx("Admin_X", "lobby", null, false, "vc.banned"))
            && !passes(nested, ctx("Steve", "survival", null, false)),
         "conditions nest: server AND (NOT banned OR admin)"
      );
   }

   private static String[] nots(int levels) {
      List<String> lines = new ArrayList<>();
      for (int level = 0; level < levels; level++) {
         lines.add(" ".repeat(4 * level) + "- not:");
      }

      lines.add(" ".repeat(4 * levels) + "- server: lobby");
      return lines.toArray(new String[0]);
   }

   private static void conditionsDepth() throws Exception {
      Trigger eight = loaded(conditional(nots(8)));
      check(
         passes(eight, ctx("S", "lobby", null, false)) && !passes(eight, ctx("S", "hub", null, false)),
         "conditions: eight nested levels are allowed (an even number of 'not' cancels out)"
      );
      expectError("nine nested levels", conditional(nots(9)), "nested more than 8");
   }

   private static void conditionErrors() throws Exception {
      expectError("unknown condition", conditional("- weather: sunny"), "unknown condition 'weather'");
      expectError("two keys in one entry", conditional("- server: lobby", "  permission: x"), "exactly one key");
      expectError("entry is not a map", conditional("- lobby"), "must be a condition");
      expectError("conditions is not a list", trigger("join", "conditions: lobby"), "must be a list");
      expectError("server without a value", conditional("- server:"), "needs at least one value");
      expectError("server with an empty list", conditional("- server: []"), "needs at least one value");
      expectError("server with a nested list", conditional("- server: [[a]]"), "must be a name or a list of names");
      expectError("permission as a map", conditional("- permission:", "    a: b"), "must be a name or a list of names");
      expectError("first_join is not a boolean", conditional("- first_join: maybe"), "must be true or false");
      expectError("invalid regular expression", conditional("- username: \"[abc\""), "not a valid regular expression");
      expectError("username as a list", conditional("- username: [a, b]"), "must be a regular expression");
      expectError("any without conditions", conditional("- any: []"), "has no conditions");
      expectError("all with a plain text", conditional("- all: lobby"), "must contain a list of conditions");
      expectError("an error deep inside names the whole path", conditional("- any:", "    - bogus: 1"), "condition 1 > condition 1");
      expectError("an error in the second entry names its position", conditional("- server: lobby", "- bogus: 1"), "x > condition 2");

      Problems problems = new Problems();
      TriggerSet set = load(problems, conditional("- bogus: 1", "- first_join: maybe"));
      check(set.skipped() == 1 && problems.errors() == 2, "every broken condition is reported, not just the first (" + problems.errors() + " errors)");
   }

   private static void conditionWarnings() throws Exception {
      expectWarning("empty conditions list", trigger("join", "conditions: []"), "empty");
      expectWarning("permission on a disconnect trigger", trigger("disconnect", "conditions:", "  - permission: vc.x"), "disconnect trigger");
      expectWarning("server on a disconnect trigger", trigger("disconnect", "conditions:", "  - server: lobby"), "disconnect trigger");
      expectWarning(
         "permission nested in any on a trigger that also listens to disconnect",
         trigger("[join, disconnect]", "conditions:", "  - any:", "      - permission: vc.x", "      - username: Steve"),
         "disconnect trigger"
      );

      Problems quiet = new Problems();
      TriggerSet joined = load(quiet, conditional("- permission: vc.x", "- server: lobby"));
      check(joined.all().size() == 1 && quiet.size() == 0, "permission and server conditions on a join trigger raise no warning " + describe(quiet));

      Problems fine = new Problems();
      TriggerSet usernameOnly = load(fine, trigger("disconnect", "conditions:", "  - username: Steve"));
      check(usernameOnly.all().size() == 1 && fine.size() == 0, "a username condition on a disconnect trigger is fine " + describe(fine));
   }

   // ---------------------------------------------------------------- once / max_times / cooldown

   private static void limitFields() throws Exception {
      Trigger once = loaded(trigger("join", "once: true"));
      check(once.maxTimes() == 1 && once.cooldownMillis() == 0 && once.limited(), "once: true means max_times 1");
      Trigger notOnce = loaded(trigger("join", "once: false"));
      check(notOnce.maxTimes() == 0 && !notOnce.limited(), "once: false is no limit");
      Trigger three = loaded(trigger("join", "max_times: 3"));
      check(three.maxTimes() == 3 && three.limited(), "max_times: 3");
      check(loaded(trigger("join", "cooldown: 10s")).cooldownMillis() == 10_000L, "cooldown: 10s");
      check(loaded(trigger("join", "cooldown: 1d")).cooldownMillis() == DAY, "cooldown: 1d");
      check(loaded(trigger("join", "cooldown: 1.5m")).cooldownMillis() == 90_000L, "cooldown: 1.5m");
      Trigger combined = loaded(trigger("join", "cooldown: 5s", "max_times: 2"));
      check(combined.cooldownMillis() == 5000L && combined.maxTimes() == 2 && combined.limited(), "cooldown and max_times can be combined");
      Trigger plain = loaded(trigger("join"));
      check(!plain.limited() && plain.maxTimes() == 0 && plain.cooldownMillis() == 0 && plain.condition() == Condition.ALWAYS, "a trigger without limits or conditions is not limited");

      Trigger named = loaded("triggers:\n  Daily-Reward:\n    on: join\n" + ACTIONS);
      check(named.stateKey().equals("daily-reward") && named.name().equals("Daily-Reward"), "the state key is the lower-case trigger name (" + named.stateKey() + ")");

      expectError("once and max_times together", trigger("join", "once: true", "max_times: 2"), "cannot be combined");
      expectError("once is not a boolean", trigger("join", "once: maybe"), "field 'once' must be true or false");
      expectError("max_times 0", trigger("join", "max_times: 0"), "'max_times' must be a whole number from 1 to");
      expectError("max_times negative", trigger("join", "max_times: -2"), "from 1 to");
      expectError("max_times with a fraction", trigger("join", "max_times: 1.5"), "from 1 to");
      expectError("max_times as text", trigger("join", "max_times: abc"), "from 1 to");
      expectError("max_times too large", trigger("join", "max_times: 1000001"), "from 1 to");
      expectError("cooldown without a unit", trigger("join", "cooldown: 10"), "invalid cooldown");
      expectError("cooldown with an unknown unit", trigger("join", "cooldown: 10x"), "invalid cooldown");
      expectError("cooldown of zero", trigger("join", "cooldown: 0s"), "cooldown must be above 0");
      expectError("cooldown longer than ten years", trigger("join", "cooldown: 4000d"), "at most 3650d");
      expectError("cooldown as a list", trigger("join", "cooldown: [1s]"), "invalid cooldown");
      expectWarning("'then' naming a trigger that does not exist (M4)", trigger("join", "then: [other]"), "does not exist");

      Problems problems = new Problems();
      TriggerSet set = load(problems, trigger("join", "max_times: 0", "cooldown: 10"));
      check(set.skipped() == 1 && problems.errors() == 2, "a bad max_times and a bad cooldown are both reported (" + problems.errors() + " errors)");
   }

   // ---------------------------------------------------------------- state.prune-after

   private static void pruneOk(String name, Object raw, Duration expected) {
      Problems problems = new Problems();
      Duration actual = ConfigManager.parsePruneAfter(raw, problems);
      boolean ok = (expected == null ? actual == null : expected.equals(actual)) && problems.size() == 0;
      check(ok, "prune-after: " + name + (ok ? "" : "  -> " + actual + " " + describe(problems)));
   }

   private static void pruneError(String name, Object raw, String fragment) {
      Problems problems = new Problems();
      Duration actual = ConfigManager.parsePruneAfter(raw, problems);
      boolean ok = actual == null && problems.errors() == 1 && has(problems, Problems.Level.ERROR, fragment);
      check(ok, "prune-after: " + name + (ok ? "" : "  -> " + actual + " " + describe(problems)));
   }

   private static void pruneSetting() {
      pruneOk("missing means off", null, null);
      pruneOk("'off' means off", "off", null);
      pruneOk("'OFF' means off", "OFF", null);
      pruneOk("'false' means off", "false", null);
      pruneOk("a YAML false means off", Boolean.FALSE, null);
      pruneOk("'none' means off", "none", null);
      pruneOk("'never' means off", "never", null);
      pruneOk("blank means off", "   ", null);
      pruneOk("365d", "365d", Duration.ofDays(365));
      pruneOk("1d is the smallest allowed", "1d", Duration.ofDays(1));
      pruneOk("48h", "48h", Duration.ofHours(48));
      pruneOk("1.5d", "1.5d", Duration.ofHours(36));
      pruneError("a YAML true is not a duration", Boolean.TRUE, "must be a duration");
      pruneError("a word", "soon", "invalid 'state.prune-after'");
      pruneError("a bare number", 30, "invalid 'state.prune-after'");
      pruneError("a compound duration", "23h59m", "invalid 'state.prune-after'");
      pruneError("less than a day", "12h", "at least 1d");
      pruneError("zero", "0d", "at least 1d");
   }

   private static void shippedConfig() throws Exception {
      try (InputStream in = M3Check.class.getResourceAsStream("/config.yaml")) {
         check(in != null, "shipped config.yaml is on the classpath");
         if (in != null) {
            YamlDocument document = YamlDocument.create(in);
            Problems problems = new Problems();
            boolean ok = document.contains("state.prune-after") && ConfigManager.parsePruneAfter(document.get("state.prune-after"), problems) == null && problems.size() == 0;
            check(ok, "shipped config.yaml: state.prune-after is present and off " + describe(problems));
         }
      }
   }

   // ---------------------------------------------------------------- JsonStateStore

   private static JsonStateStore open(Path file, List<Runnable> scheduled, List<String> errors, AtomicLong clock) {
      ActionSequence.Scheduler scheduler = (delay, task) -> scheduled.add(task);
      return JsonStateStore.open(file, scheduler, (message, error) -> errors.add(message), clock::get);
   }

   private static void storeClaims(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      AtomicLong clock = new AtomicLong(1000);
      Path file = directory.resolve("claims.json");
      UUID a = UUID.randomUUID();
      UUID b = UUID.randomUUID();
      UUID c = UUID.randomUUID();
      JsonStateStore store = open(file, scheduled, errors, clock);

      check(store.lastSeen(a) == -1L, "lastSeen of an unknown player is -1");
      store.markSeen(a);
      check(store.lastSeen(a) == 1000L, "markSeen sets lastSeen to now");
      clock.set(5000);
      store.touch(a);
      check(store.lastSeen(a) == 5000L, "touch moves lastSeen forward");
      store.touch(c);
      check(store.hasSeen(c) && store.lastSeen(c) == 5000L, "touch of an unknown player creates them");

      clock.set(6000);
      check(store.tryClaim(a, "welcome", 0, 1), "claim: the first run of a once-trigger is allowed");
      check(!store.tryClaim(a, "welcome", 0, 1), "claim: the second run of a once-trigger is refused");
      check(store.runCount(a, "welcome") == 1, "claim: a refused claim is not counted");
      check(store.tryClaim(a, "daily", 0, 1), "claim: triggers are counted separately");
      store.markSeen(b);
      check(store.tryClaim(b, "welcome", 0, 1), "claim: players are counted separately");

      boolean[] thrice = new boolean[4];
      for (int i = 0; i < 4; i++) {
         thrice[i] = store.tryClaim(a, "thrice", 0, 3);
      }

      check(thrice[0] && thrice[1] && thrice[2] && !thrice[3] && store.runCount(a, "thrice") == 3, "claim: max_times 3 allows exactly three runs");
      for (int i = 0; i < 10; i++) {
         store.tryClaim(a, "free", 0, 0);
      }

      check(store.runCount(a, "free") == 10, "claim: without a limit every run is counted");

      clock.set(10_000);
      check(store.tryClaim(a, "tick", 1000, 0), "cooldown: the first run is allowed");
      clock.set(10_999);
      check(!store.tryClaim(a, "tick", 1000, 0) && store.runCount(a, "tick") == 1, "cooldown: refused one millisecond before it ends");
      clock.set(11_000);
      check(store.tryClaim(a, "tick", 1000, 0) && store.runCount(a, "tick") == 2, "cooldown: allowed exactly when it ends");
      clock.set(11_500);
      check(!store.tryClaim(a, "tick", 1000, 0), "cooldown: refused right after a run");
      clock.set(12_000);
      check(store.tryClaim(a, "tick", 1000, 0), "cooldown: a refused claim does not restart the cooldown");

      clock.set(20_000);
      boolean firstBoth = store.tryClaim(a, "both", 1000, 2);
      clock.set(21_000);
      boolean secondBoth = store.tryClaim(a, "both", 1000, 2);
      clock.set(30_000);
      boolean thirdBoth = store.tryClaim(a, "both", 1000, 2);
      check(firstBoth && secondBoth && !thirdBoth && store.runCount(a, "both") == 2, "claim: max_times still applies after the cooldown has passed");

      check(store.resetTriggers(a, "welcome") && store.runCount(a, "welcome") == 0, "reset: one trigger is forgotten");
      check(store.tryClaim(a, "welcome", 0, 1), "reset: the trigger can run again");
      check(!store.resetTriggers(a, "never-ran"), "reset: nothing to reset reports false");
      check(store.resetTriggers(a, null) && store.runCount(a, "daily") == 0 && store.runCount(a, "thrice") == 0 && store.hasSeen(a), "reset: null forgets every trigger but keeps the player");
      check(!store.resetTriggers(a, null), "reset: a second reset of everything reports false");
      check(!store.resetTriggers(UUID.randomUUID(), null), "reset: an unknown player reports false");

      check(store.forget(c) && !store.hasSeen(c), "forget: the player is gone");
      check(!store.forget(c), "forget: forgetting twice reports false");
      check(store.markSeen(c), "forget: a forgotten player counts as new again");

      clock.set(100_000);
      store.tryClaim(a, "persisted", 60_000, 5);
      long claimedAt = clock.get();
      store.flush();
      String text = Files.readString(file);
      check(text.contains("\"version\": 2") && text.contains("\"triggers\"") && text.contains("\"count\"") && text.contains("persisted"), "file: version 2 with per-trigger counters");
      JsonStateStore reopened = open(file, scheduled, errors, clock);
      check(reopened.runCount(a, "persisted") == 1 && reopened.hasSeen(b) && reopened.lastSeen(a) == store.lastSeen(a), "file: counters and lastSeen survive a restart");
      check(!reopened.tryClaim(a, "persisted", 60_000, 5), "file: a cooldown survives a restart");
      clock.set(claimedAt + 60_000);
      check(reopened.tryClaim(a, "persisted", 60_000, 5) && reopened.runCount(a, "persisted") == 2, "file: and it ends on time after the restart");
      check(errors.isEmpty(), "store: no unexpected errors " + errors);
   }

   private static void storeVersion1(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      AtomicLong clock = new AtomicLong(1_000_000);
      Path file = directory.resolve("v1.json");
      Path backup = directory.resolve("v1.json.v1-backup");
      UUID a = UUID.randomUUID();
      UUID b = UUID.randomUUID();
      String original = "{\"version\":1,\"seen\":{\"" + a + "\":12345,\"" + b + "\":67890}}";
      Files.writeString(file, original);

      JsonStateStore store = open(file, scheduled, errors, clock);
      check(store.hasSeen(a) && store.hasSeen(b) && store.seenCount() == 2, "v1: the players are read");
      check(store.lastSeen(a) == 12345L && store.lastSeen(b) == 67890L, "v1: the first-seen time becomes lastSeen");
      check(Files.exists(backup) && Files.readString(backup).equals(original), "v1: the old file is copied to .v1-backup unchanged");
      check(scheduled.size() == 1, "v1: the upgrade is scheduled as a write (" + scheduled.size() + ")");
      scheduled.get(0).run();
      String upgraded = Files.readString(file);
      check(upgraded.contains("\"version\": 2") && upgraded.contains("\"players\"") && !upgraded.contains("\"seen\""), "v1: the file is rewritten as version 2");
      check(Files.readString(backup).equals(original), "v1: the backup keeps the old content");
      JsonStateStore again = open(file, scheduled, errors, clock);
      check(again.lastSeen(a) == 12345L && again.hasSeen(b) && errors.isEmpty(), "v1: the upgraded file reads back " + errors);

      Files.writeString(file, "{\"version\":1,\"seen\":{\"" + a + "\":1}}");
      JsonStateStore third = open(file, scheduled, errors, clock);
      check(Files.readString(backup).equals(original) && third.hasSeen(a), "v1: an existing backup is never overwritten");
   }

   private static void storeVersion2Entries(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      AtomicLong clock = new AtomicLong(0);
      Path file = directory.resolve("v2partial.json");
      UUID good = UUID.randomUUID();
      UUID noFirst = UUID.randomUUID();
      UUID badRun = UUID.randomUUID();
      Files.writeString(
         file,
         "{\"version\":2,\"players\":{"
            + "\"" + good + "\":{\"first\":1,\"last\":2,\"triggers\":{\"t\":{\"count\":2,\"last\":3}}},"
            + "\"" + noFirst + "\":{\"last\":2},"
            + "\"not-a-uuid\":{\"first\":1},"
            + "\"" + badRun + "\":{\"first\":1,\"triggers\":{\"t\":{\"count\":\"many\",\"last\":3}}}"
            + "}}"
      );

      JsonStateStore store = open(file, scheduled, errors, clock);
      check(store.runCount(good, "t") == 2 && store.lastSeen(good) == 2L, "v2: a valid entry is read with its counters");
      check(!store.hasSeen(noFirst) && !store.hasSeen(badRun) && store.seenCount() == 1, "v2: incomplete or invalid entries are skipped");
      check(errors.size() == 3 && errors.stream().allMatch(m -> m.contains("invalid entry")) && Files.exists(file), "v2: every skipped entry is reported and the file is kept " + errors);

      Path lastless = directory.resolve("v2lastless.json");
      UUID only = UUID.randomUUID();
      Files.writeString(lastless, "{\"version\":2,\"players\":{\"" + only + "\":{\"first\":777}}}");
      JsonStateStore withoutLast = open(lastless, scheduled, errors, clock);
      check(withoutLast.lastSeen(only) == 777L, "v2: a missing 'last' defaults to 'first'");
   }

   private static void storePrune(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      AtomicLong clock = new AtomicLong(0);
      Path file = directory.resolve("prune.json");
      JsonStateStore store = open(file, scheduled, errors, clock);
      UUID old = UUID.randomUUID();
      UUID online = UUID.randomUUID();
      UUID edge = UUID.randomUUID();
      UUID fresh = UUID.randomUUID();

      clock.set(1000);
      store.touch(old);
      clock.set(2000);
      store.touch(online);
      clock.set(10_000);
      store.touch(edge);
      clock.set(50_000);
      store.touch(fresh);
      clock.set(60_000);

      int removed = store.prune(10_000, id -> id.equals(online));
      check(
         removed == 1 && !store.hasSeen(old) && store.hasSeen(online) && store.hasSeen(edge) && store.hasSeen(fresh),
         "prune: removes old players who are offline; online players and the cutoff itself stay (" + removed + " removed)"
      );
      check(store.prune(10_000, id -> id.equals(online)) == 0, "prune: a second run removes nothing");
      store.flush();
      JsonStateStore reopened = open(file, scheduled, errors, clock);
      check(!reopened.hasSeen(old) && reopened.hasSeen(online) && reopened.seenCount() == 3, "prune: the removal is saved");

      UUID gone = UUID.randomUUID();
      clock.set(100_000);
      store.markSeen(gone);
      store.tryClaim(gone, "once", 0, 1);
      clock.set(500_000);
      int before = store.seenCount();
      int all = store.prune(400_000, id -> false);
      check(all == before && store.seenCount() == 0 && store.runCount(gone, "once") == 0, "prune: a removed player takes their counters with them");
      check(store.markSeen(gone) && store.tryClaim(gone, "once", 0, 1), "prune: the removed player counts as new and may run a once-trigger again");
   }

   private static void pruneTask(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      AtomicLong clock = new AtomicLong(0);
      JsonStateStore store = open(directory.resolve("prunetask.json"), scheduled, errors, clock);
      UUID gone = UUID.randomUUID();
      UUID stays = UUID.randomUUID();
      store.touch(gone);
      clock.set(90 * DAY);
      store.touch(stays);
      clock.set(100 * DAY);

      List<String> infos = new ArrayList<>();
      List<String> failures = new ArrayList<>();
      Duration[] setting = {null};
      PruneTask task = new PruneTask(store, () -> setting[0], id -> false, clock::get, infos::add, (message, error) -> failures.add(message));

      task.run();
      check(store.seenCount() == 2 && infos.isEmpty(), "prune task: does nothing while prune-after is off");
      setting[0] = Duration.ofDays(30);
      task.run();
      check(
         !store.hasSeen(gone) && store.hasSeen(stays) && infos.size() == 1 && infos.get(0).contains("Removed 1 player(s)") && infos.get(0).contains("30d"),
         "prune task: removes players away longer than prune-after and says so " + infos
      );
      task.run();
      check(infos.size() == 1, "prune task: a run with nothing to remove is silent");
      setting[0] = Duration.ofHours(36);
      task.run();
      check(!store.hasSeen(stays) && infos.size() == 2 && infos.get(1).contains("36h"), "prune task: reads the setting on every run (36h this time) " + infos);

      store.touch(UUID.randomUUID());
      PruneTask failing = new PruneTask(
         store,
         () -> Duration.ofDays(1),
         id -> {
            throw new IllegalStateException("boom");
         },
         clock::get,
         infos::add,
         (message, error) -> failures.add(message)
      );
      boolean threw = false;
      try {
         failing.run();
      } catch (Throwable t) {
         threw = true;
      }

      check(!threw && failures.size() == 1 && failures.get(0).contains("Pruning"), "prune task: a failure is reported, never thrown " + failures);
   }

   private static void race(int threads, Runnable action) throws Exception {
      CountDownLatch start = new CountDownLatch(1);
      CountDownLatch done = new CountDownLatch(threads);

      for (int i = 0; i < threads; i++) {
         new Thread(() -> {
            try {
               start.await();
               action.run();
            } catch (InterruptedException ignored) {
            } finally {
               done.countDown();
            }
         }).start();
      }

      start.countDown();
      done.await();
   }

   private static void storeRaces(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      AtomicLong clock = new AtomicLong(1000);
      JsonStateStore store = open(directory.resolve("races.json"), java.util.Collections.synchronizedList(new ArrayList<>()), errors, clock);
      UUID id = UUID.randomUUID();
      store.markSeen(id);

      AtomicInteger once = new AtomicInteger();
      race(32, () -> {
         if (store.tryClaim(id, "once", 0, 1)) {
            once.incrementAndGet();
         }
      });
      check(once.get() == 1 && store.runCount(id, "once") == 1, "race: 32 simultaneous claims of a once-trigger have exactly one winner (" + once.get() + ")");

      AtomicInteger five = new AtomicInteger();
      race(64, () -> {
         if (store.tryClaim(id, "five", 0, 5)) {
            five.incrementAndGet();
         }
      });
      check(five.get() == 5 && store.runCount(id, "five") == 5, "race: max_times 5 lets exactly five of 64 claims through (" + five.get() + ")");

      AtomicInteger cooled = new AtomicInteger();
      race(32, () -> {
         if (store.tryClaim(id, "cool", 3_600_000, 0)) {
            cooled.incrementAndGet();
         }
      });
      check(cooled.get() == 1, "race: a cooldown lets exactly one of 32 simultaneous claims through (" + cooled.get() + ")");

      UUID busy = UUID.randomUUID();
      store.markSeen(busy);
      int threads = 16;
      race(threads, () -> {
         for (int i = 0; i < 50; i++) {
            store.touch(busy);
            store.tryClaim(busy, "free", 0, 0);
         }
      });
      check(store.runCount(busy, "free") == threads * 50, "race: touch and claims interleave without losing a count (" + store.runCount(busy, "free") + " of " + threads * 50 + ")");
      check(errors.isEmpty(), "race: no errors " + errors);
   }

   // ---------------------------------------------------------------- plumbing

   private static void deleteRecursively(Path root) {
      if (root == null) {
         return;
      }

      try (Stream<Path> walk = Files.walk(root)) {
         walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
      } catch (Exception ignored) {
      }
   }

   private interface Body {
      void run() throws Exception;
   }

   /** One group of checks. An exception fails the group but never hides the groups after it. */
   private static void section(String name, Body body) {
      try {
         body.run();
      } catch (Throwable t) {
         failed++;
         System.out.println("  FAIL  group '" + name + "' threw " + t);
         t.printStackTrace(System.out);
      }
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
