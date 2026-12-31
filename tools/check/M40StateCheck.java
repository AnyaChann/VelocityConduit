import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.commands.StateCommand;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.SqliteStateStore;
import com.bachcter.velocityconduit.state.StateFiles;
import com.bachcter.velocityconduit.state.StateStore;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ProxyServer;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.RandomAccessFile;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M40f: how the players' state is kept. The database (SqliteStateStore) answers exactly like the JSON file it replaces,
 * whatever is asked in whatever order and however few players fit into memory; it takes state.json over, leaves a copy
 * an older version reads, and takes back what that version made of it; what was saved survives a killed process; and a
 * damaged, locked, full or unreadable file never makes a known player count as new.
 */
public final class M40StateCheck {
   private static final long START = 1_766_600_000_000L;
   private static final ActionSequence.Scheduler NEVER = (delay, task) -> { };
   private static final AtomicInteger passed = new AtomicInteger();
   private static final AtomicInteger failed = new AtomicInteger();

   public static void main(String[] args) throws Exception {
      if (args.length > 0) {
         child(args);
         return;
      }

      Path root = Files.createTempDirectory("vc-m40-state-");
      Map<String, Part> parts = new java.util.LinkedHashMap<>();
      for (int seed = 1; seed <= 4; seed++) {
         int number = seed;
         parts.put("the same answers as the JSON file, series " + seed, dir -> sameAnswers(dir, number));
      }

      parts.put("many threads at once", M40StateCheck::threads);
      parts.put("taking state.json over, and the copy for older versions", M40StateCheck::takeOver);
      parts.put("an older version in between", M40StateCheck::olderVersion);
      parts.put("when the copy is written", M40StateCheck::copyTimes);
      parts.put("damaged files", M40StateCheck::damaged);
      parts.put("where the database cannot be used", M40StateCheck::notUsable);
      parts.put("in use by another process", M40StateCheck::busy);
      parts.put("a file that cannot be read right now", M40StateCheck::unreadable);
      parts.put("a full disk", M40StateCheck::fullDisk);
      parts.put("few players in memory", M40StateCheck::memory);
      parts.put("killed while saving", M40StateCheck::killed);
      parts.put("other systems, folders and small memory", M40StateCheck::systems);
      parts.put("the jar", dir -> jar());

      // side by side: every part has a folder of its own
      ExecutorService pool = Executors.newFixedThreadPool(Math.min(4, Runtime.getRuntime().availableProcessors()));
      Map<String, Future<List<String>>> running = new java.util.LinkedHashMap<>();
      int index = 0;
      for (Map.Entry<String, Part> part : parts.entrySet()) {
         Path dir = Files.createDirectories(root.resolve("part" + index++));
         running.put(part.getKey(), pool.submit(() -> {
            LINES.set(new ArrayList<>());
            try {
               part.getValue().run(dir);
            } catch (Throwable t) {
               java.io.StringWriter trace = new java.io.StringWriter();
               t.printStackTrace(new java.io.PrintWriter(trace));
               check(false, "stopped by " + trace);
            }

            return LINES.get();
         }));
      }

      for (Map.Entry<String, Future<List<String>>> part : running.entrySet()) {
         System.out.println("-- " + part.getKey());
         part.getValue().get().forEach(System.out::println);
      }

      pool.shutdown();
      delete(root);
      System.out.println();
      System.out.println("M40StateCheck: " + passed.get() + " passed, " + failed.get() + " failed");
      System.exit(failed.get() == 0 ? 0 : 1);
   }

   private interface Part {
      void run(Path dir) throws Exception;
   }

   private static final ThreadLocal<List<String>> LINES = new ThreadLocal<>();

   private static void check(boolean ok, String name) {
      (ok ? passed : failed).incrementAndGet();
      LINES.get().add((ok ? "  ok   " : "  FAIL ") + name);
   }

   /** Hears what a store says. */
   private static final class Heard implements StateFiles.Report {
      final List<String> info = Collections.synchronizedList(new ArrayList<>());
      final List<String> warnings = Collections.synchronizedList(new ArrayList<>());
      final List<String> errors = Collections.synchronizedList(new ArrayList<>());

      @Override
      public void info(String message) {
         this.info.add(message);
      }

      @Override
      public void warning(String message) {
         this.warnings.add(message);
      }

      @Override
      public void error(String message, Throwable cause) {
         this.errors.add(message);
      }

      boolean silent() {
         return this.info.isEmpty() && this.warnings.isEmpty() && this.errors.isEmpty();
      }

      @Override
      public String toString() {
         return "info " + this.info + ", warnings " + this.warnings + ", errors " + this.errors;
      }
   }

   private static SqliteStateStore database(Path dir, ActionSequence.Scheduler scheduler, StateFiles.Report heard, AtomicLong clock) throws Exception {
      return SqliteStateStore.open(dir.resolve("state.db"), dir.resolve("state.json"), scheduler, heard, clock::get, 1000);
   }

   private static UUID id(int number) {
      return new UUID(number * 0x9E3779B97F4A7C15L, number * 0xC2B2AE3D27D4EB4FL);
   }

   private static JsonObject players(Path json) throws IOException {
      return JsonParser.parseString(Files.readString(json, StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonObject("players");
   }

   private static List<String> names(Path dir) throws IOException {
      try (Stream<Path> files = Files.list(dir)) {
         return files.map(file -> file.getFileName().toString()).sorted().toList();
      }
   }

   private static Object field(Object object, String name) throws ReflectiveOperationException {
      Field field = object.getClass().getDeclaredField(name);
      field.setAccessible(true);
      return field.get(object);
   }

   private static void sql(Object store, String... statements) throws Exception {
      Connection db = (Connection)field(store, "db");
      synchronized (db) {
         try (Statement statement = db.createStatement()) {
            for (String sql : statements) {
               statement.execute(sql);
            }
         }
      }
   }

   // ---------------------------------------------------------------- the same answers

   /** Thousands of random steps on both stores, with saves and restarts at random moments; every answer must be equal. */
   private static void sameAnswers(Path dir, int seed) throws Exception {
      Random random = new Random(seed * 7919L);
      AtomicLong clock = new AtomicLong(START);
      Heard heard = new Heard();
      Path jsonDir = Files.createDirectories(dir.resolve("json"));
      Path dbDir = Files.createDirectories(dir.resolve("db"));
      Deque<Runnable> later = new ArrayDeque<>();
      ActionSequence.Scheduler scheduler = (delay, task) -> later.add(task);
      int inMemory = 1 + random.nextInt(15); // far fewer than the 60 players: they come and go all the time
      StateStore json = JsonStateStore.open(jsonDir.resolve("state.json"), scheduler, heard::error, clock::get);
      StateStore db = SqliteStateStore.open(dbDir.resolve("state.db"), dbDir.resolve("state.json"), scheduler, heard, clock::get, inMemory);

      List<UUID> ids = new ArrayList<>(List.of(new UUID(0, 0), new UUID(-1, -1), new UUID(Long.MIN_VALUE, 0), new UUID(Long.MAX_VALUE, -1)));
      while (ids.size() < 60) {
         ids.add(new UUID(random.nextLong(), random.nextLong()));
      }

      String[] names = {"Steve", "steve", "STEVE", "Alex", "alex", ".Bedrock_1", "Notch", "x", "Long_Name_16chr", "a\"b"};
      String[] triggers = {"welcome", "daily-reward", "vote_reminder", "a.b", "tên"};
      String[] vars = {"visits", "rank", "note", "x1"};
      String[] values = {"1", "-2.5", "text", "", "nhiều \"dấu\" \\ và\nxuống dòng", "😀", "0"};
      int steps = 6000;
      int restarts = 0;
      String wrong = null;
      int[] kinds = new int[18];
      for (int step = 0; step < steps && wrong == null; step++) {
         clock.addAndGet(random.nextInt(20) == 0 ? random.nextInt(40_000_000) : random.nextInt(4000));
         UUID id = ids.get(random.nextInt(ids.size()));
         String trigger = triggers[random.nextInt(triggers.length)];
         int kind = random.nextInt(kinds.length);
         kinds[kind]++;
         Object a;
         Object b;
         switch (kind) {
            case 0 -> { a = json.markSeen(id); b = db.markSeen(id); }
            case 1 -> { a = json.hasSeen(id); b = db.hasSeen(id); }
            case 2 -> { json.touch(id); db.touch(id); a = json.lastSeen(id); b = db.lastSeen(id); }
            case 3 -> { String name = names[random.nextInt(names.length)]; json.rememberName(id, name); db.rememberName(id, name); a = ""; b = ""; }
            case 4 -> { String name = names[random.nextInt(names.length)]; a = found(json, name); b = found(db, name); }
            case 5 -> { a = json.lastSeen(id); b = db.lastSeen(id); }
            case 6, 7, 8 -> {
               long cooldown = new long[] {0, 1000, 60_000, 86_400_000}[random.nextInt(4)];
               int max = new int[] {0, 1, 3}[random.nextInt(3)];
               a = json.tryClaim(id, trigger, cooldown, max);
               b = db.tryClaim(id, trigger, cooldown, max);
            }
            case 9 -> { a = json.runCount(id, trigger); b = db.runCount(id, trigger); }
            case 10 -> { String which = random.nextInt(3) == 0 ? null : trigger; a = json.resetTriggers(id, which); b = db.resetTriggers(id, which); }
            case 11 -> { a = json.forget(id); b = db.forget(id); }
            case 12, 13 -> {
               String var = vars[random.nextInt(vars.length)];
               PlayerVars.Op op = PlayerVars.Op.values()[random.nextInt(3)];
               String value = values[random.nextInt(values.length)];
               PlayerVars.Change one = json.changeVar(id, var, op, value);
               PlayerVars.Change two = db.changeVar(id, var, op, value);
               a = List.of(one.ok(), String.valueOf(one.value()), one.vars());
               b = List.of(two.ok(), String.valueOf(two.value()), two.vars());
            }
            case 14 -> { a = List.of(json.vars(id), String.valueOf(json.var(id, "rank"))); b = List.of(db.vars(id), String.valueOf(db.var(id, "rank"))); }
            case 15 -> {
               if (random.nextInt(12) != 0) {
                  continue;
               }

               long cutoff = clock.get() - random.nextInt(200_000_000);
               Set<UUID> online = new HashSet<>(ids.subList(0, random.nextInt(20)));
               a = json.prune(cutoff, online::contains);
               b = db.prune(cutoff, online::contains);
            }
            case 16 -> {
               // whatever was due is done now, in any order
               while (!later.isEmpty() && random.nextInt(4) != 0) {
                  later.poll().run();
               }

               a = "";
               b = "";
            }
            default -> {
               if (random.nextInt(8) == 0) {
                  // a restart; every other time the old state.json is lost from the database's side, to see it is not needed
                  json.close();
                  db.close();
                  later.clear();
                  if (random.nextBoolean()) {
                     Files.deleteIfExists(dbDir.resolve("state.json"));
                  }

                  json = JsonStateStore.open(jsonDir.resolve("state.json"), scheduler, heard::error, clock::get);
                  db = SqliteStateStore.open(dbDir.resolve("state.db"), dbDir.resolve("state.json"), scheduler, heard, clock::get, inMemory);
                  restarts++;
               }

               a = "";
               b = "";
            }
         }

         if (!Objects.equals(a, b) || json.seenCount() != db.seenCount()) {
            wrong = "step " + step + ", kind " + kind + ": JSON says " + a + " (" + json.seenCount() + " players), the database " + b + " (" + db.seenCount() + ")";
         }
      }

      check(wrong == null, steps + " random steps with " + inMemory + " players in memory and " + restarts + " restarts give the same answers" + (wrong == null ? "" : ": " + wrong));
      check(restarts > 5 && java.util.Arrays.stream(kinds).allMatch(count -> count > 100), "every kind of step was tried often");
      json.touch(ids.get(0));
      db.touch(ids.get(0));
      json.close();
      db.close();
      check(players(jsonDir.resolve("state.json")).equals(players(dbDir.resolve("state.json"))), "at the end the copy holds the very same players as the JSON file");
      check(heard.silent(), "nothing was reported " + (heard.silent() ? "" : heard));
   }

   /** Who has the name, the latest first; players last seen in the same moment have no order. */
   private static String found(StateStore store, String name) {
      List<UUID> found = store.findByName(name);
      return found.stream().map(store::lastSeen).toList() + " " + new java.util.TreeSet<>(found);
   }

   // ---------------------------------------------------------------- threads

   private static void threads(Path dir) throws Exception {
      Heard heard = new Heard();
      AtomicLong clock = new AtomicLong(START);
      SqliteStateStore store = SqliteStateStore.open(dir.resolve("state.db"), dir.resolve("state.json"), NEVER, heard, clock::get, 40);
      int players = 2000;
      int threads = 12;
      AtomicInteger firsts = new AtomicInteger();
      AtomicInteger onces = new AtomicInteger();
      AtomicInteger thrice = new AtomicInteger();
      AtomicInteger saves = new AtomicInteger();
      CountDownLatch done = new CountDownLatch(threads);
      for (int t = 0; t < threads; t++) {
         Random random = new Random(t);
         new Thread(() -> {
            try {
               List<Integer> order = new ArrayList<>();
               for (int i = 0; i < players; i++) {
                  order.add(i);
               }

               Collections.shuffle(order, random);
               for (int n = 0; n < players; n++) {
                  int i = order.get(n);
                  // ten times on its way each thread waits for the next save, so that on any machine they come in between
                  for (int before = saves.get(); n % 200 == 100 && saves.get() == before; ) {
                     Thread.yield();
                  }

                  if (store.markSeen(id(i))) {
                     firsts.incrementAndGet();
                  }

                  store.rememberName(id(i), "P" + i);
                  if (store.tryClaim(id(i), "once", 0, 1)) {
                     onces.incrementAndGet();
                  }

                  if (store.tryClaim(id(i), "thrice", 0, 3)) {
                     thrice.incrementAndGet();
                  }

                  store.changeVar(id(i), "visits", PlayerVars.Op.ADD, "1");
               }
            } finally {
               done.countDown();
            }
         }).start();
      }

      while (!done.await(1, TimeUnit.MILLISECONDS)) {
         store.flush();
         saves.incrementAndGet();
      }

      check(saves.get() >= 10 && firsts.get() == players && onces.get() == players && thrice.get() == 3 * players,
         threads + " threads, " + players + " players, " + saves + " saves meanwhile: each is new once, a once-trigger runs once, max_times 3 three times ("
            + firsts + ", " + onces + ", " + thrice + ")");
      store.close();
      SqliteStateStore again = SqliteStateStore.open(dir.resolve("state.db"), dir.resolve("state.json"), NEVER, heard, clock::get, 40);
      boolean all = again.seenCount() == players;
      for (int i = 0; i < players; i++) {
         all &= again.runCount(id(i), "once") == 1 && again.runCount(id(i), "thrice") == 3 && String.valueOf(threads).equals(again.var(id(i), "visits"))
            && again.findByName("p" + i).equals(List.of(id(i)));
      }

      check(all, "and after a restart every counter, variable and name is there");
      again.close();
      check(heard.silent(), "nothing was reported " + (heard.silent() ? "" : heard));
   }

   // ---------------------------------------------------------------- state.json: taken over, and a copy

   private static void takeOver(Path root) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Path dir = Files.createDirectories(root.resolve("v2"));
      Path json = dir.resolve("state.json");
      StateStore old = JsonStateStore.open(json, NEVER, (message, error) -> check(false, message), clock::get);
      for (int i = 0; i < 1200; i++) {
         old.markSeen(id(i));
         old.rememberName(id(i), "Player_" + i);
         old.tryClaim(id(i), "welcome", 0, 1);
      }

      // more than the 32 shared variables: a plugin's own come on top (M32b)
      PlayerVars.claimNamespace("quests");
      for (int i = 0; i < 32; i++) {
         old.changeVar(id(5), "shared" + i, PlayerVars.Op.SET, "s" + i);
      }

      for (int i = 0; i < 16; i++) {
         old.changeVar(id(5), "quests_" + i, PlayerVars.Op.SET, "q" + i);
      }

      old.close();
      StateStore reopened = JsonStateStore.open(json, NEVER, (message, error) -> check(false, message), clock::get);
      check(reopened.vars(id(5)).size() == 48, "JSON: 32 shared variables and 16 of a plugin all come back after a restart (" + reopened.vars(id(5)).size() + ")");

      Heard heard = new Heard();
      List<Runnable> later = new ArrayList<>();
      List<Long> delays = new ArrayList<>();
      clock.addAndGet(1000);
      SqliteStateStore store = database(dir, (delay, task) -> { delays.add(delay); later.add(task); }, heard, clock);
      check(store.seenCount() == 1200 && !store.markSeen(id(0)) && !store.tryClaim(id(1199), "welcome", 0, 1) && store.runCount(id(7), "welcome") == 1
            && store.findByName("PLAYER_88").equals(List.of(id(88))) && store.vars(id(5)).size() == 48, "the first start takes every player over, with counters, names and variables");
      check(heard.info.size() == 1 && heard.info.get(0).contains("1200 players moved from state.json into state.db") && heard.warnings.isEmpty() && heard.errors.isEmpty(), "and says so once: " + heard);
      check(later.size() == 1 && delays.get(0) == 2000L, "the copy is written a moment later, not during the start " + delays);
      JsonObject before = players(json);
      later.get(0).run();
      String text = Files.readString(json);
      check(text.contains("\"copy_of\": \"state.db\"") && text.contains("copy of state.db") && players(json).equals(before), "state.json is then marked as a copy, with the very same players");
      check(text.lines().filter(line -> line.contains("\"Player_88\"")).count() == 1 && text.lines().count() > 1200, "one player to a line, so a name can be found in it");
      store.close();

      Heard second = new Heard();
      later.clear();
      long modified = Files.getLastModifiedTime(json).toMillis();
      SqliteStateStore restarted = database(dir, (delay, task) -> later.add(task), second, clock);
      check(second.silent() && later.isEmpty() && restarted.seenCount() == 1200, "the next start takes nothing over and says nothing");
      restarted.close();
      check(Files.getLastModifiedTime(json).toMillis() == modified, "with no change the copy is not written again");
      check(names(dir).equals(List.of("native", "state.db", "state.json")) || names(dir).equals(List.of("state.db", "state.json")), "a stopped proxy leaves state.db, state.json and SQLite's library " + names(dir));

      // version 1, as written before 1.1
      Path v1 = Files.createDirectories(root.resolve("v1"));
      String original = "{\"version\":1,\"seen\":{\"" + id(1) + "\":12345,\"nobody\":1,\"" + id(2) + "\":67890}}";
      Files.writeString(v1.resolve("state.json"), original);
      Heard first = new Heard();
      SqliteStateStore from1 = database(v1, NEVER, first, clock);
      check(from1.lastSeen(id(1)) == 12345 && from1.lastSeen(id(2)) == 67890 && from1.seenCount() == 2, "a version 1 file is taken over");
      check(first.errors.size() == 1 && first.errors.get(0).contains("'nobody'"), "an entry that makes no sense is skipped and named " + first.errors);
      from1.close();
      check(Files.readString(v1.resolve("state.json.v1-backup")).equals(original), "and kept as it was, for versions that know no other");

      // nothing there at all
      Path empty = Files.createDirectories(root.resolve("empty"));
      Heard nothing = new Heard();
      SqliteStateStore fresh = database(empty, NEVER, nothing, clock);
      check(fresh.seenCount() == 0 && nothing.silent() && !Files.exists(empty.resolve("state.json")), "a new server starts silently, with an empty database");
      fresh.close();
   }

   private static void olderVersion(Path dir) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Heard heard = new Heard();
      SqliteStateStore store = database(dir, NEVER, heard, clock);
      for (int i = 0; i < 6; i++) {
         store.markSeen(id(i));
         store.rememberName(id(i), "Player_" + i);
         store.tryClaim(id(i), "welcome", 0, 1);
         store.changeVar(id(i), "visits", PlayerVars.Op.SET, "1");
      }

      store.close();

      // 1.10.1 is JsonStateStore on the copy: it knows everybody and goes on
      clock.addAndGet(60_000);
      List<String> errors = new ArrayList<>();
      StateStore old = JsonStateStore.open(dir.resolve("state.json"), NEVER, (message, error) -> errors.add(message), clock::get);
      check(errors.isEmpty() && old.seenCount() == 6 && !old.markSeen(id(1)) && !old.tryClaim(id(1), "welcome", 0, 1), "an older version goes on from the copy: nobody is new, nothing runs twice");
      old.touch(id(1));
      old.tryClaim(id(1), "daily", 0, 0);
      old.changeVar(id(1), "visits", PlayerVars.Op.ADD, "1");
      old.resetTriggers(id(1), "welcome");
      old.markSeen(id(100));
      old.close();
      check(!Files.readString(dir.resolve("state.json")).contains("copy_of"), "what it writes carries no mark");

      clock.addAndGet(60_000);
      SqliteStateStore back = database(dir, NEVER, heard, clock);
      check(back.seenCount() == 7 && !back.markSeen(id(100)) && back.runCount(id(1), "daily") == 1 && "2".equals(back.var(id(1), "visits")) && back.runCount(id(1), "welcome") == 0,
         "back on this version, what happened in between is taken over, a reset too");
      check(back.runCount(id(2), "welcome") == 1 && heard.info.size() == 1 && heard.info.get(0).contains("2 players taken over") && heard.errors.isEmpty(), "and said: only the 2 players who changed " + heard);
      back.close();

      // killed a while after the copy: the database knows more than the copy the older version goes on from
      clock.addAndGet(60_000);
      SqliteStateStore running = database(dir, NEVER, heard, clock);
      clock.addAndGet(1000);
      running.touch(id(3));
      running.tryClaim(id(3), "after-the-copy", 0, 1);
      running.markSeen(id(200));
      running.touch(id(4));
      running.tryClaim(id(4), "after-the-copy", 0, 1);
      running.flush();
      Path other = Files.createDirectories(dir.resolve("killed"));
      for (String name : List.of("state.db", "state.db-wal", "state.json")) {
         Files.copy(dir.resolve(name), other.resolve(name));
      }

      running.close();
      clock.addAndGet(60_000);
      StateStore onceMore = JsonStateStore.open(other.resolve("state.json"), NEVER, (message, error) -> errors.add(message), clock::get);
      onceMore.touch(id(3));
      onceMore.tryClaim(id(3), "in-the-old-version", 0, 1);
      onceMore.changeVar(id(3), "visits", PlayerVars.Op.SET, "9");
      onceMore.close();
      SqliteStateStore merged = database(other, NEVER, heard, clock);
      check(merged.runCount(id(3), "after-the-copy") == 1 && merged.runCount(id(3), "in-the-old-version") == 1 && merged.runCount(id(3), "welcome") == 1 && "9".equals(merged.var(id(3), "visits")),
         "a player who went on in both keeps the runs of both");
      check(merged.hasSeen(id(200)) && merged.runCount(id(4), "after-the-copy") == 1 && merged.seenCount() == 8, "and those only the database knew about are still there");
      merged.close();
      check(errors.isEmpty() && heard.errors.isEmpty(), "no errors " + errors + heard.errors);
   }

   private static void copyTimes(Path dir) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Heard heard = new Heard();
      List<Long> delays = new ArrayList<>();
      Deque<Runnable> later = new ArrayDeque<>();
      Path json = dir.resolve("state.json");
      SqliteStateStore store = database(dir, (delay, task) -> { delays.add(delay); later.add(task); }, heard, clock);
      store.markSeen(id(1));
      later.poll().run();
      check(players(json).size() == 1, "a new server has its first copy after the first save");
      store.markSeen(id(2));
      clock.addAndGet(TimeUnit.HOURS.toMillis(23));
      later.poll().run();
      check(players(json).size() == 1, "then none for a day");
      clock.addAndGet(TimeUnit.HOURS.toMillis(2));
      store.markSeen(id(3));
      later.poll().run();
      check(players(json).size() == 3, "and the next one a day later");

      delays.clear();
      store.forget(id(2));
      later.poll().run();
      check(delays.equals(List.of(2000L, 60_000L)) && players(json).has(id(2).toString()), "a forgotten player leaves the copy within a minute: planned " + delays);
      clock.addAndGet(60_000);
      later.poll().run();
      check(players(json).size() == 2 && !players(json).has(id(2).toString()) && later.isEmpty(), "and is gone from it then");

      Files.delete(json);
      Files.createDirectories(json.resolve("in-the-way"));
      store.forget(id(3));
      later.poll().run();
      clock.addAndGet(60_000);
      later.poll().run();
      check(heard.errors.size() == 1 && heard.errors.get(0).contains("copy of state.db"), "a copy that cannot be written is reported " + heard.errors);
      check(store.markSeen(id(4)) && store.seenCount() == 2, "and nothing else is touched by that");
      later.poll().run();
      check(heard.errors.size() == 1, "nor reported again at every save");
      Files.delete(json.resolve("in-the-way"));
      Files.delete(json);
      store.close();
      check(players(json).size() == 2, "a stop writes it again");
      byte[] database = Files.readAllBytes(dir.resolve("state.db"));
      check(!contains(database, id(2)) && !contains(database, id(3)), "forgotten players are overwritten in the database file as well");
   }

   private static boolean contains(byte[] bytes, UUID id) {
      byte[] wanted = java.nio.ByteBuffer.allocate(16).putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
      for (int at = 0; at + wanted.length <= bytes.length; at++) {
         if (java.util.Arrays.equals(bytes, at, at + wanted.length, wanted, 0, wanted.length)) {
            return true;
         }
      }

      return false;
   }

   // ---------------------------------------------------------------- damage

   private static void damaged(Path root) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Path good = Files.createDirectories(root.resolve("good"));
      SqliteStateStore store = database(good, NEVER, new Heard(), clock);
      for (int i = 0; i < 3000; i++) {
         store.markSeen(id(i));
         store.rememberName(id(i), "Player_" + i);
         store.tryClaim(id(i), "welcome", 0, 1);
      }

      store.close();
      byte[] intact = Files.readAllBytes(good.resolve("state.db"));

      byte[] flipped = intact.clone();
      for (int i = 0; i < 4096; i++) {
         flipped[intact.length / 2 / 4096 * 4096 + i] ^= 0x5A;
      }

      Map<String, byte[]> kinds = new java.util.LinkedHashMap<>();
      kinds.put("a page in the middle is damaged", flipped);
      kinds.put("the second half is missing", java.util.Arrays.copyOf(intact, intact.length / 2));
      kinds.put("it is something else", "this is no database at all, but long enough to be read as one".repeat(40).getBytes(StandardCharsets.UTF_8));
      for (Map.Entry<String, byte[]> kind : kinds.entrySet()) {
         Path dir = Files.createDirectories(root.resolve("kind" + kind.getKey().hashCode()));
         Files.write(dir.resolve("state.db"), kind.getValue());
         Files.copy(good.resolve("state.json"), dir.resolve("state.json"));
         Heard heard = new Heard();
         SqliteStateStore repaired = database(dir, NEVER, heard, clock);
         check(repaired.seenCount() == 3000 && !repaired.markSeen(id(1500)) && !repaired.tryClaim(id(1500), "welcome", 0, 1), kind.getKey() + ": the copy takes over, nobody is new");
         check(heard.errors.size() == 1 && heard.errors.get(0).contains("damaged") && heard.warnings.size() == 1 && heard.warnings.get(0).contains("No usable state.db: 3000 players taken from its copy state.json"), "  both are said " + heard);
         check(names(dir).stream().filter(name -> name.startsWith("state.db.corrupt-")).count() == 1, "  the damaged file is kept aside");
         repaired.close();
      }

      Path emptyFile = Files.createDirectories(root.resolve("empty"));
      Files.createFile(emptyFile.resolve("state.db"));
      Files.copy(good.resolve("state.json"), emptyFile.resolve("state.json"));
      Heard heard = new Heard();
      SqliteStateStore begunAgain = database(emptyFile, NEVER, heard, clock);
      check(begunAgain.seenCount() == 3000 && heard.errors.isEmpty(), "an empty file (a first start that was cut short) is filled again");
      begunAgain.close();

      // state.json cut off in the middle, on the first start with the database and in the JSON store itself
      String text = Files.readString(good.resolve("state.json")).replace("  \"copy_of\": \"state.db\",\n", "");
      String half = text.substring(0, text.length() / 2);
      for (boolean database : new boolean[] {true, false}) {
         Path dir = Files.createDirectories(root.resolve("half" + database));
         Files.writeString(dir.resolve("state.json"), half);
         Heard said = new Heard();
         StateStore rest = database ? database(dir, NEVER, said, clock) : JsonStateStore.open(dir.resolve("state.json"), NEVER, said::error, clock::get);
         check(rest.seenCount() > 1400 && rest.seenCount() < 1600 && said.errors.size() == 1 && said.errors.get(0).contains("could still be read"),
            (database ? "database" : "JSON") + ": of a state.json cut off in the middle the first half is kept (" + rest.seenCount() + " of 3000)");
         rest.close();
         check(names(dir).stream().anyMatch(name -> name.startsWith("state.json.corrupt-")) && players(dir.resolve("state.json")).size() == rest.seenCount(), "  the damaged file is kept aside, a whole one written");
      }

      Path newer = Files.createDirectories(root.resolve("newer"));
      Files.write(newer.resolve("state.db"), intact);
      Files.copy(good.resolve("state.json"), newer.resolve("state.json"));
      SqliteStateStore open = database(newer, NEVER, new Heard(), clock);
      sql(open, "PRAGMA user_version = 99");
      open.close();
      byte[] before = Files.readAllBytes(newer.resolve("state.db"));
      Heard future = new Heard();
      StateStore instead = StateFiles.open(newer.resolve("state.json"), NEVER, future, clock::get);
      check(instead instanceof JsonStateStore && instead.seenCount() == 3000 && future.warnings.size() == 1 && future.warnings.get(0).contains("newer version"), "a database of a newer version is left alone, its copy is used " + future);
      instead.close();
      check(java.util.Arrays.equals(before, Files.readAllBytes(newer.resolve("state.db"))), "  not a byte of it changed");
   }

   // ---------------------------------------------------------------- where the database cannot be used

   private static void notUsable(Path dir) throws Exception {
      // the setting, in a process of its own: it holds for all of this one
      List<String> out = run(dir, "-Dvelocityconduit.state=json", "open", dir.resolve("a").toString());
      check(out.contains("store JsonStateStore") && out.contains("new true") && out.stream().anyMatch(line -> line.startsWith("warning") && line.contains("-Dvelocityconduit.state=json")), "-Dvelocityconduit.state=json keeps the players in state.json " + out);
      out = run(dir, null, "open", dir.resolve("a").toString());
      check(out.contains("store SqliteStateStore") && out.contains("new false") && out.stream().anyMatch(line -> line.startsWith("info") && line.contains("1 player moved")), "without it the next start takes them over " + out);
      out = run(dir, "-Dvelocityconduit.state=json", "open", dir.resolve("a").toString());
      check(out.contains("store JsonStateStore") && out.contains("new false") && out.stream().anyMatch(line -> line.startsWith("warning") && line.contains("goes on from the copy")), "and back again it goes on from the copy " + out);
   }

   private static void busy(Path dir) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      SqliteStateStore first = database(dir, NEVER, new Heard(), clock);
      first.markSeen(id(1));
      first.flush();
      first.markSeen(id(2));
      first.flush();
      Heard heard = new Heard();
      StateStore second = StateFiles.open(dir.resolve("state.json"), NEVER, heard, clock::get);
      check(second instanceof JsonStateStore && !second.markSeen(id(1)) && heard.warnings.size() == 1 && heard.warnings.get(0).contains("another process"), "a second one goes on from the copy and says why " + heard);
      clock.addAndGet(1000);
      second.markSeen(id(3));
      second.close();
      check(!first.markSeen(id(2)) && first.seenCount() == 2, "the first one is not disturbed");
      sql(first, "PRAGMA locking_mode"); // still there
      ((Connection)field(first, "db")).close(); // it goes without another word
      SqliteStateStore third = database(dir, NEVER, heard, clock);
      check(third.seenCount() == 3 && !third.markSeen(id(3)), "the next start has the players of both");
      third.close();
   }

   private static void unreadable(Path root) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      // a folder instead of the file: opening it fails on every system, as a file does that another program holds
      Path dir = Files.createDirectories(root.resolve("held"));
      Path json = dir.resolve("state.json");
      Files.createDirectories(json.resolve("in-the-way"));
      Heard heard = new Heard();
      StateStore store = StateFiles.open(json, NEVER, heard, clock::get);
      check(store instanceof JsonStateStore && !store.available() && heard.errors.size() == 1 && heard.errors.get(0).contains("left as it is") && heard.warnings.isEmpty(), "a state.json that cannot be opened is said to be left as it is " + heard);
      boolean nobodyIsNew = !store.markSeen(id(1)) && store.hasSeen(id(1)) && store.lastSeen(id(1)) == -1;
      check(nobodyIsNew && !store.tryClaim(id(1), "welcome", 0, 1) && !store.changeVar(id(1), "x", PlayerVars.Op.SET, "1").ok() && store.vars(id(1)).isEmpty() && !store.forget(id(1)),
         "nobody is new, no limited trigger runs, no variable changes");
      List<String> answers = List.of(command(store, "forget " + id(1)), command(store, "reset " + id(1)), command(store, "forget Steve"));
      check(answers.stream().allMatch(answer -> answer.contains("cannot be read right now")), "/velocityconduit state says so instead of \"unknown\" or \"nothing to reset\" " + answers);
      store.touch(id(1));
      store.close();
      check(Files.isDirectory(json) && names(dir).stream().noneMatch(name -> name.contains("corrupt") || name.endsWith(".tmp")), "nothing is moved or written " + names(dir));
      Files.delete(json.resolve("in-the-way"));
      Files.delete(json);
      Files.writeString(json, "{\"version\":2,\"players\":{\"" + id(1) + "\":{\"first\":5}}}");
      Heard then = new Heard();
      StateStore next = StateFiles.open(json, NEVER, then, clock::get);
      check(next instanceof SqliteStateStore && next.available() && !next.markSeen(id(1)) && then.errors.isEmpty(), "on the next start it is read and taken over");
      check(command(next, "forget Steve").contains("Steve") && command(next, "forget " + id(1)).contains("Forgot"), "  and the command works as ever");
      next.close();

      // the database is lost under a running proxy
      Path lost = Files.createDirectories(root.resolve("lost"));
      Heard said = new Heard();
      SqliteStateStore running = database(lost, NEVER, said, clock);
      running.markSeen(id(1));
      running.tryClaim(id(1), "welcome", 0, 1);
      running.flush();
      ((Connection)field(running, "db")).close();
      check(!running.markSeen(id(1)) && running.runCount(id(1), "welcome") == 1, "a player in memory is still known");
      check(!running.markSeen(id(2)) && !running.tryClaim(id(2), "welcome", 0, 1) && !running.available() && !running.changeVar(id(2), "x", PlayerVars.Op.SET, "1").ok(), "one who would have to be read is not new, and nothing limited runs for them");
      check(running.findByName("Steve").isEmpty() && running.prune(Long.MAX_VALUE, player -> false) == 0, "searching and pruning end without an exception");
      check(said.errors.stream().filter(message -> message.contains("could not be read")).count() == 1, "said once, not for every player " + said.errors);
      check(command(running, "forget Steve").contains("cannot be read right now"), "and the command knows");
      running.close();
   }

   /** What the console is told after /velocityconduit state ... */
   private static String command(StateStore store, String line) throws Exception {
      StringBuilder told = new StringBuilder();
      ClassLoader loader = M40StateCheck.class.getClassLoader();
      ProxyServer proxy = (ProxyServer)Proxy.newProxyInstance(loader, new Class<?>[] {ProxyServer.class}, (self, method, args) -> method.getReturnType() == java.util.Optional.class ? java.util.Optional.empty() : List.of());
      CommandSource console = (CommandSource)Proxy.newProxyInstance(loader, new Class<?>[] {CommandSource.class}, (self, method, args) -> {
         if (method.getName().equals("sendMessage") && args[0] instanceof ComponentLike message) {
            told.append(PlainTextComponentSerializer.plainText().serialize(message.asComponent()));
         }

         return method.getReturnType() == boolean.class ? Boolean.TRUE : null;
      });
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(new StateCommand(proxy, store, List::of).build());
      dispatcher.execute("state " + line, console);
      return told.toString();
   }

   private static void fullDisk(Path dir) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Heard heard = new Heard();
      List<Long> delays = new ArrayList<>();
      Deque<Runnable> later = new ArrayDeque<>();
      SqliteStateStore store = database(dir, (delay, task) -> { delays.add(delay); later.add(task); }, heard, clock);
      store.markSeen(id(0));
      later.poll().run();
      sql(store, "PRAGMA max_page_count = 12"); // no room for more
      for (int i = 1; i <= 2000; i++) {
         store.markSeen(id(i));
         store.rememberName(id(i), "Player_" + i);
      }

      delays.clear();
      for (int i = 0; i < 12; i++) {
         later.poll().run();
      }

      check(heard.errors.size() == 2 && heard.errors.get(0).contains("Could not save state.db"), "twelve failed saves are said twice, not twelve times " + heard.errors);
      check(delays.equals(List.of(4000L, 8000L, 16000L, 32000L, 60000L, 60000L, 60000L, 60000L, 60000L, 60000L, 60000L, 60000L)), "and tried less and less often " + delays);
      check(store.seenCount() == 2001 && !store.markSeen(id(1234)) && store.findByName("Player_77").equals(List.of(id(77))), "meanwhile everything goes on from memory");
      sql(store, "PRAGMA max_page_count = 100000");
      later.poll().run();
      check(heard.errors.size() == 2, "with room again the next save works");
      store.markSeen(id(5000));
      check(delays.get(delays.size() - 1) == 2000L, "and the ones after it are quick again");
      store.close();
      Heard after = new Heard();
      SqliteStateStore again = database(dir, NEVER, after, clock);
      check(again.seenCount() == 2002 && after.silent() && again.findByName("Player_1999").equals(List.of(id(1999))), "nothing was lost (" + again.seenCount() + " players)");
      sql(again, "PRAGMA max_page_count = 12");
      for (int i = 6000; i < 9000; i++) {
         again.markSeen(id(i));
      }

      again.close();
      check(after.errors.size() == 1 && after.errors.get(0).contains("while stopping"), "a last save that fails is always said " + after.errors);
      SqliteStateStore intact = database(dir, NEVER, new Heard(), clock);
      check(intact.seenCount() == 2002, "and what was saved before is untouched (" + intact.seenCount() + ")");
      intact.close();
   }

   private static void memory(Path dir) throws Exception {
      AtomicLong clock = new AtomicLong(START);
      Heard heard = new Heard();
      SqliteStateStore store = database(dir, NEVER, heard, clock); // 1000 in memory
      Map<?, ?> kept = (Map<?, ?>)field(store, "players");
      int most = 0;
      for (int i = 0; i < 20_000; i++) {
         clock.incrementAndGet();
         store.markSeen(id(i));
         store.rememberName(id(i), "Player_" + i);
         if (i % 500 == 499) {
            store.flush();
            most = Math.max(most, kept.size());
         }
      }

      check(most <= 1500, "20,000 players come, never more than 1,500 are in memory (" + most + ")");
      for (int i = 0; i < 20_000; i++) {
         if (store.lastSeen(id(i)) != START + i + 1) {
            throw new IllegalStateException("player " + i);
         }

         // these are online: asked about all the time
         store.hasSeen(id(1));
         store.hasSeen(id(2));
         most = Math.max(most, kept.size());
      }

      check(most <= 1500 && kept.containsKey(id(1)) && kept.containsKey(id(2)), "asking about each of them neither, and whoever is asked about often stays (" + kept.size() + ")");
      long cutoff = START + 15_001;
      check(store.prune(cutoff, player -> player.equals(id(3))) == 14_999 && store.seenCount() == 5001 && store.hasSeen(id(3)) && !store.hasSeen(id(4)) && kept.size() <= 1500,
         "pruning 14,999 old players leaves the online one and the 5,000 newer (" + store.seenCount() + ")");
      check(store.prune(cutoff, player -> player.equals(id(3))) == 0, "a second time there is nothing to do");
      store.close();
      check(heard.silent(), "nothing was reported " + (heard.silent() ? "" : heard));
   }

   // ---------------------------------------------------------------- other processes

   /** Three proxies at once, each killed twice in the middle of saving; every run it was told is saved must be there. */
   private static void killed(Path dir) throws Exception {
      Random random = new Random();
      List<Path> folders = List.of(dir.resolve("a"), dir.resolve("b"), dir.resolve("c"));
      for (int life = 1; life <= 2; life++) {
         List<Process> processes = new ArrayList<>();
         for (Path folder : folders) {
            processes.add(start(dir, List.of(), "save", folder.toString()));
         }

         for (int i = 0; i < folders.size(); i++) {
            Path folder = folders.get(i);
            Process process = processes.get(i);
            long confirmed = 0;
            try (BufferedReader out = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
               long until = 0;
               for (String line; (line = out.readLine()) != null; ) {
                  if (line.startsWith("saved ")) {
                     confirmed = Long.parseLong(line.substring(6));
                     if (until == 0 && confirmed >= 10) { // counted, not timed: a busy machine saves more slowly
                        until = System.currentTimeMillis() + random.nextInt(300);
                     }

                     if (until != 0 && process.isAlive() && System.currentTimeMillis() > until) {
                        // not process.destroyForcibly(): on Linux that also closes the output, with its last lines still unread
                        process.toHandle().destroyForcibly();
                     }
                  }
               }
            }

            process.waitFor();
            Path copy = Files.createDirectories(folder.resolve("look" + life));
            for (String name : List.of("state.db", "state.db-wal", "state.json")) {
               if (Files.exists(folder.resolve(name))) {
                  Files.copy(folder.resolve(name), copy.resolve(name));
               }
            }

            Heard heard = new Heard();
            SqliteStateStore store = database(copy, NEVER, heard, new AtomicLong(START));
            int least = Integer.MAX_VALUE;
            int most = 0;
            for (int player = 0; player < 50; player++) {
               int runs = store.runCount(id(player), "counted");
               least = Math.min(least, runs);
               most = Math.max(most, runs);
            }

            check(confirmed >= 10 && least >= confirmed && most == least && heard.silent(),
               "life " + life + ": " + confirmed + " saves confirmed before the kill, " + least + " found, the same for all 50 players" + (heard.silent() ? "" : " " + heard));
            store.close();
         }
      }
   }

   private static void systems(Path dir) throws Exception {
      List<String> out = run(dir, "-Dorg.sqlite.osinfo.architecture=sparc", "open", dir.resolve("sparc").toString());
      check(out.contains("store JsonStateStore") && out.contains("new true") && out.stream().anyMatch(line -> line.startsWith("warning") && line.contains("/sparc)")), "a system without SQLite in the jar uses state.json and says which system it is " + out);
      check(out.stream().noneMatch(line -> line.contains("Exception")), "  without a stack trace of the driver");

      Path blocked = Files.createDirectories(dir.resolve("blocked"));
      Files.writeString(blocked.resolve("native"), "a file where the library's folder should be");
      out = run(dir, null, "open", blocked.toString());
      check(out.contains("store SqliteStateStore") && out.contains("new true"), "a folder that cannot hold the library: it is loaded from the temporary folder instead " + out);

      try {
         // as a proxy sees it: started in that folder. Not every system can name one like this (a Linux without UTF-8)
         Path unicode = Files.createDirectories(dir.resolve("Máy chủ của tôi ạ 服务器"));
         out = run(unicode, null, "open", ".");
         check(out.contains("store SqliteStateStore") && out.contains("new true") && Files.size(unicode.resolve("state.db")) > 0, "a folder with letters of any language works " + out);
      } catch (java.nio.file.InvalidPathException e) {
         check(true, "(this system cannot name a folder in every language)");
      }

      // 60,000 players and room for a fraction of them
      Path large = Files.createDirectories(dir.resolve("large"));
      AtomicLong clock = new AtomicLong(START);
      StateStore old = JsonStateStore.open(large.resolve("state.json"), NEVER, (message, error) -> check(false, message), clock::get);
      for (int i = 0; i < 60_000; i++) {
         old.markSeen(id(i));
         old.rememberName(id(i), "Player_" + i);
         old.tryClaim(id(i), "welcome", 0, 1);
      }

      old.close();
      byte[] bytes = Files.readAllBytes(large.resolve("state.json"));
      List<String> json = run(dir, "-Dvelocityconduit.state=json", "-Xmx16m", "known", large.toString());
      check(json.contains("available false") && json.contains("new false") && json.contains("runs false") && java.util.Arrays.equals(bytes, Files.readAllBytes(large.resolve("state.json"))) && names(large).equals(List.of("state.json")),
         "state.json is too large for the memory: it is not taken for damaged, nobody is new, and not a byte changes " + json);
      List<String> sqlite = run(dir, null, "-Xmx16m", "known", large.toString());
      check(sqlite.contains("store SqliteStateStore") && sqlite.contains("available true") && sqlite.contains("new false") && sqlite.contains("runs false") && sqlite.contains("players 60000") && players(large.resolve("state.json")).size() == 60_000,
         "the database takes all 60,000 over with the same 16 MB " + sqlite);
   }

   private static Process start(Path folder, List<String> options, String... arguments) throws IOException {
      List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Dstdout.encoding=UTF-8", "-Dsun.stdout.encoding=UTF-8"));
      command.addAll(options);
      String classPath = Stream.of(System.getProperty("java.class.path").split(java.io.File.pathSeparator)).map(entry -> Path.of(entry).toAbsolutePath().toString())
         .collect(java.util.stream.Collectors.joining(java.io.File.pathSeparator));
      command.addAll(List.of("-cp", classPath, "M40StateCheck"));
      command.addAll(List.of(arguments));
      return new ProcessBuilder(command).directory(folder.toFile()).redirectErrorStream(true).start();
   }

   private static List<String> run(Path dir, String... arguments) throws Exception {
      List<String> options = Stream.of(arguments).filter(argument -> argument != null && argument.startsWith("-")).toList();
      String[] rest = Stream.of(arguments).filter(argument -> argument != null && !argument.startsWith("-")).toArray(String[]::new);
      Process process = start(dir, options, rest);
      String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
      process.waitFor();
      return out.lines().filter(line -> !line.isBlank()).toList();
   }

   /** What the processes started above do. */
   private static void child(String[] args) throws Exception {
      Path folder = Files.createDirectories(Path.of(args[1]));
      StateFiles.Report report = new StateFiles.Report() {
         @Override
         public void info(String message) {
            System.out.println("info " + message);
         }

         @Override
         public void warning(String message) {
            System.out.println("warning " + message);
         }

         @Override
         public void error(String message, Throwable cause) {
            System.out.println("error " + message);
         }
      };
      StateStore store = StateFiles.open(folder.resolve("state.json"), NEVER, report);
      System.out.println("store " + store.getClass().getSimpleName());
      switch (args[0]) {
         case "open" -> {
            System.out.println("new " + store.markSeen(id(1)));
            store.close();
         }
         case "known" -> {
            System.out.println("available " + store.available());
            System.out.println("new " + store.markSeen(id(59_999)));
            System.out.println("runs " + store.tryClaim(id(30_000), "welcome", 0, 1));
            System.out.println("players " + store.seenCount());
            store.close();
         }
         default -> {
            for (int run = store.runCount(id(0), "counted") + 1; ; run++) {
               for (int player = 0; player < 50; player++) {
                  store.tryClaim(id(player), "counted", 0, 0);
               }

               store.flush();
               System.out.println("saved " + run);
            }
         }
      }
   }

   // ---------------------------------------------------------------- the jar

   private static void jar() throws Exception {
      List<Path> jars;
      if (!Files.isDirectory(Path.of("target"))) {
         check(true, "(no jar was built here)");
         return;
      }

      try (Stream<Path> files = Files.list(Path.of("target"))) {
         jars = files.filter(file -> file.getFileName().toString().matches("velocity-conduit-[0-9.]+\\.jar")).toList();
      }

      if (jars.size() != 1) {
         check(true, "(no jar was built here)");
         return;
      }

      try (ZipFile zip = new ZipFile(jars.get(0).toFile())) {
         List<String> entries = zip.stream().map(entry -> entry.getName()).toList();
         List<String> systems = entries.stream().filter(name -> name.matches("org/sqlite/native/.+/.+\\..+")).map(name -> name.substring("org/sqlite/native/".length(), name.lastIndexOf('/'))).sorted().toList();
         check(systems.equals(List.of("Linux-Musl/aarch64", "Linux-Musl/x86_64", "Linux/aarch64", "Linux/x86_64", "Mac/aarch64", "Mac/x86_64", "Windows/x86_64")), "SQLite's library is in it for the usual systems and no others " + systems);
         check(entries.contains("META-INF/licenses/sqlite-jdbc-LICENSE.txt") && entries.contains("META-INF/licenses/sqlite-jdbc-LICENSE-zentus.txt"), "with both licences of the driver");
         check(entries.stream().noneMatch(name -> name.startsWith("org/slf4j") || name.equals("META-INF/services/java.sql.Driver")), "and nothing that other plugins would notice");
         long size = Files.size(jars.get(0));
         // M43: the plugin's own code grew; this only tells of a library that slipped in
         check(size < 10_000_000, "the jar is " + size / 1000 + " kB");
      }
   }

   private static void delete(Path root) throws Exception {
      for (int attempt = 0; attempt < 5; attempt++) {
         try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
               try {
                  Files.deleteIfExists(file);
               } catch (IOException inUse) {
                  // SQLite's library stays loaded until this process ends
               }
            }
         }

         if (!Files.exists(root)) {
            return;
         }

         Thread.sleep(50);
      }

      root.toFile().deleteOnExit();
   }
}
