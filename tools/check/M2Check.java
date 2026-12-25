import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Pure-logic checks for M2: TriggerType, TriggerFactory (validation, filters), the shipped and the earlier example triggers and
 * JsonStateStore. Needs no proxy. Prints one line per check, exit code 1 on failure.
 */
public class M2Check {
   private static int passed;
   private static int failed;

   public static void main(String[] args) {
      Path directory = null;
      try {
         triggerTypes();
         factoryValid();
         factoryErrors();
         factoryWarnings();
         factoryAcrossFiles();
         shippedDefaults();
         directory = Files.createTempDirectory("m2check");
         stateStore(directory);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      } finally {
         deleteRecursively(directory);
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- TriggerType

   private static void triggerTypes() {
      check(TriggerType.parse("join") == TriggerType.JOIN, "TriggerType 'join'");
      check(TriggerType.parse("JOIN") == TriggerType.JOIN, "TriggerType is case-insensitive");
      check(TriggerType.parse("First-Join") == TriggerType.FIRST_JOIN, "TriggerType accepts '-' for '_'");
      check(TriggerType.parse("first join") == TriggerType.FIRST_JOIN, "TriggerType accepts a space for '_'");
      check(TriggerType.parse("server_switch") == TriggerType.SERVER_SWITCH, "TriggerType 'server_switch'");
      check(TriggerType.parse(" Disconnect ") == TriggerType.DISCONNECT, "TriggerType trims and lower-cases");
      check(TriggerType.parse("leave") == null && TriggerType.parse("") == null && TriggerType.parse(null) == null, "TriggerType rejects unknown, blank and null");
      String valid = TriggerType.validValues();
      check(valid.contains("join") && valid.contains("first_join") && valid.contains("server_switch") && valid.contains("disconnect"), "validValues lists all four (" + valid + ")");
   }

   // ---------------------------------------------------------------- TriggerFactory

   private static final String MSG = "      - type: message\n        message: hi\n";

   private static TriggerSet load(Problems problems, String... files) throws Exception {
      List<ConfigManager.Source> sources = new ArrayList<>();
      for (int i = 0; i < files.length; i++) {
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(files[i].getBytes(StandardCharsets.UTF_8)));
         Section root = document.contains("triggers") ? document.getSection("triggers") : document;
         sources.add(new ConfigManager.Source("triggers/t" + (i + 1) + ".yml", root));
      }

      return TriggerFactory.parse(sources, problems);
   }

   private static String one(String body) {
      return "triggers:\n  x:\n" + body;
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
      check(ok, "factory error: " + name + (ok ? "" : "  -> " + describe(problems) + " loaded=" + set.all().size() + " skipped=" + set.skipped()));
   }

   private static void expectWarning(String name, String yaml, String fragment) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = load(problems, yaml);
      boolean ok = set.all().size() == 1 && !problems.hasErrors() && has(problems, Problems.Level.WARN, fragment);
      check(ok, "factory warning: " + name + (ok ? "" : "  -> " + describe(problems)));
   }

   private static void factoryValid() throws Exception {
      String yaml = """
         triggers:
           welcome:
             on: first_join
             actions:
               - type: message
                 message: "Hi %player_name% %first_join% %trigger% %previous_server%"
           multi:
             on: [join, disconnect, Server-Switch]
             from: Lobby
             to: [Survival, creative]
             actions:
               - type: actionbar
                 message: "x"
           anywhere:
             on: server_switch
             actions:
               - type: message
                 message: "moved"
         """;
      Problems problems = new Problems();
      TriggerSet set = load(problems, yaml);
      check(set.all().size() == 3 && problems.size() == 0, "factory: valid triggers load with no problems, trigger variables are known " + describe(problems));
      check(names(set.get(TriggerType.FIRST_JOIN)).equals(List.of("welcome")), "index: first_join -> welcome " + names(set.get(TriggerType.FIRST_JOIN)));
      check(names(set.get(TriggerType.JOIN)).equals(List.of("multi")), "index: join -> multi (list form, mixed case)");
      check(names(set.get(TriggerType.DISCONNECT)).equals(List.of("multi")), "index: disconnect -> multi");
      check(names(set.get(TriggerType.SERVER_SWITCH)).equals(List.of("multi", "anywhere")), "index: server_switch -> multi, anywhere (load order)");

      Trigger multi = set.get(TriggerType.JOIN).get(0);
      check(multi.matchesServers("LOBBY", "survival"), "filter: from/to are case-insensitive");
      check(multi.matchesServers("lobby", "Creative"), "filter: any of the listed 'to' servers");
      check(!multi.matchesServers("hub", "creative"), "filter: wrong 'from' is rejected");
      check(!multi.matchesServers("lobby", "hub"), "filter: wrong 'to' is rejected");
      check(!multi.matchesServers(null, "creative"), "filter: a 'from' filter rejects an unknown origin");
      Trigger anywhere = set.get(TriggerType.SERVER_SWITCH).get(1);
      check(anywhere.matchesServers("a", "b") && anywhere.matchesServers(null, null), "filter: no from/to matches every move");

      Problems normalised = new Problems();
      TriggerSet set2 = load(normalised, one("    on: [\"first join\", FIRST_JOIN, first-join]\n    actions:\n" + MSG));
      check(set2.all().size() == 1 && set2.all().get(0).on().size() == 1 && normalised.size() == 0, "factory: spellings of one trigger collapse to a single entry " + describe(normalised));

      Problems noWrapper = new Problems();
      TriggerSet set3 = load(noWrapper, "x:\n  on: join\n  actions:\n" + MSG.replace("      ", "    "));
      check(set3.all().size() == 1 && noWrapper.size() == 0, "factory: the 'triggers:' wrapper is optional " + describe(noWrapper));

      Problems disabledProblems = new Problems();
      TriggerSet disabledSet = load(disabledProblems, one("    enabled: false\n"));
      check(disabledSet.all().isEmpty() && disabledSet.disabled() == 1 && disabledSet.skipped() == 0 && disabledProblems.size() == 0, "factory: a disabled trigger is not validated " + describe(disabledProblems));
   }

   private static List<String> names(List<Trigger> triggers) {
      return triggers.stream().map(Trigger::name).toList();
   }

   private static void factoryErrors() throws Exception {
      expectError("missing 'on'", one("    actions:\n" + MSG), "missing required field 'on'");
      expectError("unknown trigger in 'on'", one("    on: leave\n    actions:\n" + MSG), "invalid trigger 'leave'");
      expectError("one bad entry in an 'on' list", one("    on: [join, leave]\n    actions:\n" + MSG), "invalid trigger 'leave'");
      expectError("'on' is empty", one("    on: []\n    actions:\n" + MSG), "is empty");
      expectError("'on' is a section", one("    on:\n      a: b\n    actions:\n" + MSG), "invalid trigger");
      expectError("missing 'actions'", one("    on: join\n"), "missing required field 'actions'");
      expectError("'actions' is not a list", one("    on: join\n    actions: oops\n"), "must be a list");
      expectError("'actions' is empty", one("    on: join\n    actions: []\n"), "empty");
      expectError("bad action reports file, trigger and entry", one("    on: join\n    actions:\n" + MSG + "      - type: nope\n"), "triggers/t1.yml > x > action 2");
      expectError("'from' is a section", one("    on: server_switch\n    from:\n      a: b\n    actions:\n" + MSG), "server name");
      expectError("invalid trigger name", "triggers:\n  \"bad name\":\n    on: join\n    actions:\n" + MSG, "invalid trigger name");
      expectError("not a section", "triggers:\n  x: 5\n", "not a trigger definition");
   }

   private static void factoryWarnings() throws Exception {
      expectWarning("join and first_join together", one("    on: [join, first_join]\n    actions:\n" + MSG), "twice");
      expectWarning("from/to without server_switch", one("    on: join\n    from: lobby\n    actions:\n" + MSG), "only apply to server_switch");
      expectWarning("unknown field", one("    on: join\n    colour: red\n    actions:\n" + MSG), "unknown field 'colour'");
      expectWarning("'then' naming a trigger that does not exist (M4)", one("    on: join\n    then: [other]\n    actions:\n" + MSG), "calls trigger 'other', which does not exist");
      expectWarning("unknown placeholder in an action", one("    on: join\n    actions:\n      - type: message\n        message: \"%nope%\"\n"), "unknown placeholder %nope%");
   }

   private static void factoryAcrossFiles() throws Exception {
      String a = "triggers:\n  welcome:\n    on: join\n    actions:\n" + MSG;
      String b = "triggers:\n  other:\n    on: disconnect\n    actions:\n" + MSG;
      Problems problems = new Problems();
      TriggerSet set = load(problems, a, b);
      check(set.all().size() == 2 && problems.size() == 0, "factory: triggers from several files all load " + describe(problems));

      String duplicate = "triggers:\n  Welcome:\n    on: join\n    actions:\n" + MSG;
      Problems duplicates = new Problems();
      TriggerSet merged = load(duplicates, a, duplicate);
      boolean ok = merged.all().size() == 1 && merged.skipped() == 1 && has(duplicates, Problems.Level.ERROR, "duplicate trigger name") && has(duplicates, Problems.Level.ERROR, "triggers/t1.yml");
      check(ok, "factory: a duplicate name (any case) in another file is an error naming the first file " + describe(duplicates));

      String broken = "triggers:\n  bad:\n    on: nope\n    actions:\n" + MSG + "  good:\n    on: join\n    actions:\n" + MSG;
      Problems mixed = new Problems();
      TriggerSet mixedSet = load(mixed, broken);
      check(names(mixedSet.all()).equals(List.of("good")) && mixedSet.skipped() == 1 && mixed.errors() == 1, "factory: one bad trigger does not drop the good ones " + describe(mixed));
   }

   private static void shippedDefaults() throws Exception {
      try (InputStream stream = M2Check.class.getResourceAsStream("/default-triggers.yaml")) {
         check(stream != null, "default-triggers.yaml is on the classpath");
         if (stream != null) {
            everyTriggerLoads("default-triggers.yaml", stream.readAllBytes(), 0); // M40a: it holds none
         }
      }

      // The longer example file a server from 1.9.1 or before still has.
      everyTriggerLoads("example-triggers.yaml", Files.readAllBytes(Path.of("tools/check/fixtures/example-triggers.yaml")), 10);
   }

   private static void everyTriggerLoads(String file, byte[] text, int atLeast) throws Exception {
      YamlDocument document = YamlDocument.create(new java.io.ByteArrayInputStream(text));
      Section triggers = document.getSection("triggers");
      int count = 0;
      for (Object key : triggers.getKeys()) {
         triggers.getSection(String.valueOf(key)).set("enabled", true);
         count++;
      }

      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", triggers)), problems);
      check(count >= atLeast && set.all().size() == count && problems.size() == 0, file + ": all " + count + " examples are valid when enabled, with no warnings " + describe(problems));

      Problems asShipped = new Problems();
      YamlDocument shipped = YamlDocument.create(new java.io.ByteArrayInputStream(text));
      TriggerSet shippedSet = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/default.yaml", shipped.getSection("triggers"))), asShipped);
      check(shippedSet.all().isEmpty() && shippedSet.disabled() == count && shippedSet.skipped() == 0 && asShipped.size() == 0, file + ": every example ships disabled and is valid " + describe(asShipped));
   }

   // ---------------------------------------------------------------- JsonStateStore

   private static void stateStore(Path directory) throws Exception {
      List<String> errors = new ArrayList<>();
      List<Long> delays = new ArrayList<>();
      List<Runnable> scheduled = new ArrayList<>();
      ActionSequence.Scheduler scheduler = (delay, task) -> {
         delays.add(delay);
         scheduled.add(task);
      };
      Path file = directory.resolve("state.json");
      UUID a = UUID.randomUUID();
      UUID b = UUID.randomUUID();
      UUID c = UUID.randomUUID();

      JsonStateStore store = JsonStateStore.open(file, scheduler, (message, error) -> errors.add(message));
      check(store.seenCount() == 0 && !Files.exists(file), "store: a missing file means an empty store");
      check(store.markSeen(a), "store: first markSeen is true");
      check(!store.markSeen(a), "store: second markSeen is false");
      check(store.hasSeen(a) && !store.hasSeen(b) && store.seenCount() == 1, "store: hasSeen / seenCount");
      check(store.markSeen(b), "store: another player is new");
      check(scheduled.size() == 1 && delays.get(0) == 2000L, "store: a burst of changes schedules one debounced write " + delays);
      check(!Files.exists(file), "store: nothing is written on the calling thread");

      scheduled.get(0).run();
      check(Files.exists(file) && !Files.exists(directory.resolve("state.json.tmp")), "store: the scheduled write creates the file and leaves no temp file");
      String text = Files.readString(file);
      check(text.contains(a.toString()) && text.contains(b.toString()) && text.contains("\"version\""), "store: file is JSON with version and both players");
      check(text.contains("\"_warning\"") && text.contains("managed automatically by VelocityConduit"),
         "store: state.json contains its safety warning in valid JSON");

      JsonStateStore reopened = JsonStateStore.open(file, scheduler, (message, error) -> errors.add(message));
      check(reopened.hasSeen(a) && reopened.hasSeen(b) && !reopened.markSeen(a) && reopened.seenCount() == 2, "store: state survives a restart");

      check(store.markSeen(c) && scheduled.size() == 2, "store: a later change schedules the next write");
      store.close();
      check(Files.readString(file).contains(c.toString()), "store: close() writes pending changes without waiting for the scheduler");
      int before = scheduled.size();
      check(store.markSeen(UUID.randomUUID()) && scheduled.size() == before, "store: nothing is scheduled after close()");

      // an unreadable file is kept aside, never silently overwritten
      Path corrupt = directory.resolve("corrupt.json");
      Files.writeString(corrupt, "{ this is not json");
      errors.clear();
      JsonStateStore fromCorrupt = JsonStateStore.open(corrupt, scheduler, (message, error) -> errors.add(message));
      check(fromCorrupt.seenCount() == 0 && errors.size() == 1 && errors.get(0).contains("unreadable"), "store: a corrupt file is reported and the store starts empty " + errors);
      check(!Files.exists(corrupt) && listing(directory, "corrupt.json.corrupt-").size() == 1, "store: the corrupt file is moved aside, not deleted");

      Path noSeen = directory.resolve("noseen.json");
      Files.writeString(noSeen, "{\"version\":1}");
      errors.clear();
      JsonStateStore withoutSeen = JsonStateStore.open(noSeen, scheduler, (message, error) -> errors.add(message));
      check(withoutSeen.seenCount() == 0 && errors.size() == 1 && listing(directory, "noseen.json.corrupt-").size() == 1, "store: a file without 'seen' counts as corrupt " + errors);

      // a bad entry does not cost the good ones
      Path partial = directory.resolve("partial.json");
      Files.writeString(partial, "{\"version\":1,\"seen\":{\"not-a-uuid\":1,\"" + a + "\":5}}");
      errors.clear();
      JsonStateStore withBad = JsonStateStore.open(partial, scheduler, (message, error) -> errors.add(message));
      check(withBad.hasSeen(a) && withBad.seenCount() == 1 && errors.size() == 1 && errors.get(0).contains("invalid entry") && Files.exists(partial), "store: an invalid entry is skipped, valid ones are kept " + errors);

      // a failed write is reported and retried
      Path blocker = directory.resolve("blocker");
      Files.writeString(blocker, "i am a file, not a directory");
      errors.clear();
      scheduled.clear();
      JsonStateStore failing = JsonStateStore.open(blocker.resolve("state.json"), scheduler, (message, error) -> errors.add(message));
      failing.markSeen(UUID.randomUUID());
      scheduled.get(0).run();
      check(errors.size() == 1 && errors.get(0).contains("Could not save") && scheduled.size() == 2, "store: a failed write is reported and a retry is scheduled " + errors);

      // racing joins: exactly one winner
      JsonStateStore racing = JsonStateStore.open(directory.resolve("race.json"), scheduler, (message, error) -> errors.add(message));
      UUID same = UUID.randomUUID();
      int threads = 32;
      CountDownLatch start = new CountDownLatch(1);
      CountDownLatch done = new CountDownLatch(threads);
      AtomicInteger winners = new AtomicInteger();
      AtomicInteger distinct = new AtomicInteger();
      for (int i = 0; i < threads; i++) {
         new Thread(() -> {
            try {
               start.await();
               if (racing.markSeen(same)) {
                  winners.incrementAndGet();
               }

               if (racing.markSeen(UUID.randomUUID())) {
                  distinct.incrementAndGet();
               }
            } catch (InterruptedException ignored) {
            } finally {
               done.countDown();
            }
         }).start();
      }

      start.countDown();
      done.await();
      check(winners.get() == 1, "store: 32 racing markSeen of one player have exactly one winner (" + winners.get() + ")");
      check(racing.seenCount() == 1 + distinct.get() && distinct.get() == threads, "store: concurrent distinct players are all kept (" + racing.seenCount() + ")");

      // Existing valid state files from older versions should gain the embedded warning on the next write.
      Path oldState = directory.resolve("old-state-no-warning.json");
      Files.writeString(oldState, "{\"version\":2,\"players\":{}}", StandardCharsets.UTF_8);
      scheduled.clear();
      JsonStateStore migrated = JsonStateStore.open(oldState, scheduler, (message, error) -> errors.add(message));
      check(scheduled.size() == 1, "store: an existing state file without the warning schedules a metadata-only rewrite");
      scheduled.get(0).run();
      String migratedState = Files.readString(oldState, StandardCharsets.UTF_8);
      check(migratedState.contains("\"_warning\"") && migrated.seenCount() == 0,
         "store: adding the warning preserves an existing state file's player data");
   }

   private static List<Path> listing(Path directory, String prefix) throws Exception {
      try (Stream<Path> files = Files.list(directory)) {
         return files.filter(path -> path.getFileName().toString().startsWith(prefix)).toList();
      }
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
