import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.state.StateFiles;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.RunCounts;
import com.bachcter.velocityconduit.triggers.RunCounts.Span;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * M44d: how often the triggers ran in the last 24 hours, 7 days and 30 days: what is counted and when it gets too old, compared
 * with a list of every single run; that the numbers are still there after a restart, in the database and in the file that
 * stands in for it; what state.keep-runs does, also when it is changed; a disk that fails; and that a thousand triggers which
 * never rest take neither much room nor much time.
 */
public final class M44CountsCheck {
   private static final long START = 1_800_000_000_000L; // 2027-01-15 08:00 UTC
   private static final long SECOND = 1_000L, MINUTE = 60 * SECOND, HOUR = 60 * MINUTE, DAY = 24 * HOUR;
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   /** Notes in memory, whose disk can fail. */
   private static final class Memory extends Notes {
      final Map<String, String> all = new TreeMap<>();
      int writes;
      long letters;
      boolean broken;

      @Override
      public String read(String name) {
         return this.all.get(name);
      }

      @Override
      public void write(String name, String text) throws IOException {
         if (this.broken) throw new IOException("the disk is full");
         this.writes++;
         this.letters += text == null ? 0 : text.length();
         if (text == null) this.all.remove(name);
         else this.all.put(name, text);
      }

      @Override
      public List<String> names(String beginning) {
         return this.all.keySet().stream().filter(name -> name.startsWith(beginning)).toList();
      }
   }

   public static void main(String[] args) throws Exception {
      directory = Files.createTempDirectory("m44counts");
      section("what is counted", M44CountsCheck::counted);
      section("what gets too old, against a list of every run", M44CountsCheck::tooOld);
      section("after a restart", M44CountsCheck::restart);
      section("how long they are kept", M44CountsCheck::kept);
      section("when it cannot be written or read", M44CountsCheck::faults);
      section("a thousand triggers that never rest", M44CountsCheck::many);
      try (Stream<Path> files = Files.walk(directory)) {
         for (Path file : files.sorted(Comparator.reverseOrder()).toList()) {
            try {
               Files.deleteIfExists(file);
            } catch (IOException inUse) {
               // Windows keeps the library of the database until this program ends
            }
         }
      }

      System.out.println("\nM44CountsCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void counted() {
      AtomicLong now = new AtomicLong(START + 5 * MINUTE);
      RunHistory history = new RunHistory(now::get);
      ran(history, "Hello");
      now.addAndGet(MINUTE);
      ran(history, "hello");
      history.record("hello", null, null, "join", RunHistory.Outcome.FAILED, Text.raw("one"));
      history.record("hello", null, null, "join", RunHistory.Outcome.FAILED, Text.raw("two"), true);
      for (int i = 0; i < 3; i++) history.record("hello", null, null, "join", RunHistory.Outcome.SKIPPED, Text.raw("no"));
      history.record("hello", null, null, "join", RunHistory.Outcome.STOPPED, Text.raw("stop"));
      check(said(history, "HELLO", Span.DAY).equals("2 ran, 1 failed, 3 skipped, 1 stopped") && said(history, "hello", Span.WEEK).equals(said(history, "hello", Span.MONTH)),
         "each outcome, a run that fails twice is one failed run, whatever the letters: " + said(history, "HELLO", Span.DAY));
      check(history.counts().sum("hello", Span.DAY).last() == START + 6 * MINUTE, "and when it ran last");
      history.record("early", null, null, "join", RunHistory.Outcome.FAILED, Text.raw("before any action"));
      check(said(history, "early", Span.DAY).equals("1 ran, 1 failed, 0 skipped, 0 stopped"), "what broke before its actions ran too: " + said(history, "early", Span.DAY));
      check(history.counts().sums(Span.DAY).keySet().equals(java.util.Set.of("hello", "early")) && said(history, "nobody", Span.DAY).startsWith("0 ran"), "those that did something, and none for the others");
      check(Span.of("7d") == Span.WEEK && Span.of("30d") == Span.MONTH && Span.of("24h") == Span.DAY && Span.of("a year") == Span.DAY && Span.of(null) == Span.DAY, "the times by their names");
      now.set(START - 5 * DAY); // the clock of the machine was set back
      ran(history, "hello");
      check(said(history, "hello", Span.DAY).startsWith("3 ran"), "a clock that is set back loses nothing");
      history.clear();
      check(history.counts().sums(Span.MONTH).isEmpty(), "emptying the history empties them");
   }

   private static void tooOld() {
      AtomicLong now = new AtomicLong(START);
      RunHistory history = new RunHistory(now::get);
      java.util.Random random = new java.util.Random(44);
      List<Long> runs = new java.util.ArrayList<>();
      int wrong = 0, looked = 0;
      for (int step = 0; step < 4_000; step++) {
         now.addAndGet((long) (random.nextDouble() < 0.02 ? random.nextDouble() * 3 * DAY : random.nextDouble() * 40 * MINUTE));
         ran(history, "one");
         runs.add(now.get());
         if (step % 7 == 0) {
            for (Span span : Span.values()) {
               looked++;
               long part = span == Span.DAY ? HOUR : 6 * HOUR;
               long from = (Math.floorDiv(now.get(), part) + 1L) * part - span.millis();
               long right = runs.stream().filter(run -> run >= from).count();
               if (history.counts().sum("one", span).ran() != right) wrong++;
            }
         }
      }

      check(wrong == 0, "4,000 runs over " + (now.get() - START) / DAY + " days: all " + looked + " sums were right (" + wrong + " were not)");
      now.addAndGet(23 * HOUR);
      long day = history.counts().sum("one", Span.DAY).ran(), week = history.counts().sum("one", Span.WEEK).ran(), month = history.counts().sum("one", Span.MONTH).ran();
      check(day <= week && week <= month && month > 0, "a longer time never has fewer: " + day + ", " + week + ", " + month);
      now.addAndGet(400 * DAY);
      check(history.counts().sums(Span.MONTH).isEmpty(), "after a year of silence nothing is left");
   }

   private static void restart() throws Exception {
      for (boolean database : new boolean[] {true, false}) {
         String where = database ? "state.db" : "notes.json";
         Path folder = Files.createTempDirectory(directory, "restart");
         AtomicLong now = new AtomicLong(START + 10 * MINUTE);
         AtomicReference<Duration> keep = new AtomicReference<>(Duration.ofDays(30));
         StateStore store = database ? store(folder) : null;
         RunHistory first = new RunHistory(now::get);
         first.counts().open(database ? StateFiles.notes(store, folder) : Notes.of(folder), keep::get);
         ran(first, "hello");
         first.record("hello", null, null, "join", RunHistory.Outcome.SKIPPED, Text.raw("no"));
         now.addAndGet(3 * DAY);
         ran(first, "hello");
         ran(first, "a \"name\", with\tmore");
         first.counts().flush(true);
         if (store != null) store.close();

         now.addAndGet(5 * MINUTE);
         store = database ? store(folder) : null;
         Notes notes = database ? StateFiles.notes(store, folder) : Notes.of(folder);
         RunHistory second = new RunHistory(now::get);
         ran(second, "hello"); // before the notes are read
         second.counts().open(notes, keep::get);
         check(said(second, "hello", Span.DAY).startsWith("2 ran") && said(second, "hello", Span.WEEK).equals("3 ran, 0 failed, 1 skipped, 0 stopped") && said(second, "a \"name\", with\tmore", Span.DAY).startsWith("1 ran"),
            where + ": what was counted is there, and goes on: " + said(second, "hello", Span.WEEK));
         check(second.counts().since() == START + 10 * MINUTE && second.since() == now.get(), where + ": it says since when it counts, which is not when the proxy started");
         second.counts().flush(true);
         second.counts().flush(true);
         RunHistory third = new RunHistory(now::get);
         third.counts().open(notes, keep::get);
         check(said(third, "hello", Span.WEEK).startsWith("3 ran"), where + ": written twice is not counted twice");
         third.clear();
         third.counts().flush(true);
         check(notes.names("runs/").equals(List.of("runs/since")), where + ": an emptied history leaves nothing behind " + notes.names("runs/"));
         if (store != null) store.close();
      }
   }

   private static void kept() throws Exception {
      AtomicLong now = new AtomicLong(START);
      AtomicReference<Duration> keep = new AtomicReference<>(Duration.ofDays(30));
      Memory notes = new Memory();
      RunHistory history = new RunHistory(now::get);
      history.counts().open(notes, keep::get);
      for (int hour = 0; hour < 60 * 24; hour++) {
         now.set(START + hour * HOUR);
         ran(history, "hourly");
         history.counts().flush();
      }

      check(history.counts().sum("hourly", Span.DAY).ran() == 24 && history.counts().sum("hourly", Span.WEEK).ran() <= 7 * 24 && history.counts().sum("hourly", Span.WEEK).ran() > 7 * 24 - 6
         && history.counts().sum("hourly", Span.MONTH).ran() <= 30 * 24 && history.counts().sum("hourly", Span.MONTH).ran() > 30 * 24 - 6, "60 days, one run every hour: " + history.counts().sum("hourly", Span.MONTH).ran() + " in 30 days");
      check(notes.names("runs/h/").size() == 24 && notes.names("runs/q/").size() == 120, "and never more notes than 24 hours and 30 days need: " + notes.names("runs/").size());
      check(now.get() - history.counts().since() == 30 * DAY, "it says that it knows 30 days");

      int writes = notes.writes;
      for (int second = 0; second < 29; second++) {
         now.addAndGet(SECOND);
         ran(history, "hourly");
         history.counts().flush();
      }
      check(notes.writes == writes, "a flush every second writes nothing for half a minute");
      now.addAndGet(SECOND);
      history.counts().flush();
      check(notes.writes == writes + 2, "then the two notes of now: " + (notes.writes - writes));
      now.addAndGet(HOUR);
      history.counts().flush();
      int quiet = notes.writes;
      now.addAndGet(MINUTE);
      history.counts().flush();
      check(notes.writes == quiet, "and nothing when nothing ran");

      keep.set(Duration.ofDays(2));
      now.addAndGet(MINUTE);
      history.counts().flush();
      check(notes.names("runs/q/").size() <= 8 && history.counts().sum("hourly", Span.MONTH).ran() < 80 && now.get() - history.counts().since() == 2 * DAY, "set to 2d: older ones go, from the numbers too: " + notes.names("runs/q/").size() + " notes, " + history.counts().sum("hourly", Span.MONTH).ran() + " runs");
      keep.set(null);
      now.addAndGet(MINUTE);
      ran(history, "hourly");
      history.counts().flush();
      check(notes.names("runs/").isEmpty() && history.counts().sum("hourly", Span.DAY).ran() > 20, "off: nothing is on the disk, and the numbers last as long as the proxy");
      now.addAndGet(HOUR);
      ran(history, "hourly");
      history.counts().flush(true);
      check(notes.names("runs/").isEmpty(), "also later and when it stops");
      keep.set(Duration.ofDays(30));
      now.addAndGet(MINUTE);
      history.counts().flush();
      RunHistory next = new RunHistory(now::get);
      next.counts().open(notes, keep::get);
      check(said(next, "hourly", Span.DAY).equals(said(history, "hourly", Span.DAY)) && next.counts().since() == history.counts().since(), "on again: everything that is known is written down: " + said(next, "hourly", Span.DAY));
   }

   private static void faults() throws Exception {
      AtomicLong now = new AtomicLong(START);
      Memory notes = new Memory();
      RunHistory history = new RunHistory(now::get);
      history.counts().open(notes, () -> Duration.ofDays(30));
      ran(history, "hello");
      notes.broken = true;
      boolean told = false;
      try {
         history.counts().flush(true);
      } catch (IOException e) {
         told = true;
      }

      notes.broken = false;
      now.addAndGet(HOUR);
      history.counts().flush(true);
      RunHistory next = new RunHistory(now::get);
      next.counts().open(notes, () -> Duration.ofDays(30));
      check(told && said(next, "hello", Span.DAY).startsWith("1 ran") && next.counts().since() == START, "what could not be written is written the next time");

      notes.all.replaceAll((name, text) -> name.startsWith("runs/h/") ? "{broken" : name.startsWith("runs/q/") ? "{\"hello\":[1,2],\"other\":[\"x\"]}" : "yesterday");
      notes.all.put("runs/h/first", "{}");
      notes.all.put("runs/q/" + Long.MAX_VALUE, "{\"hello\":[1,1,1,1,1]}");
      RunHistory damaged = new RunHistory(now::get);
      damaged.counts().open(notes, () -> Duration.ofDays(30));
      ran(damaged, "hello");
      damaged.counts().flush(true);
      check(said(damaged, "hello", Span.DAY).startsWith("1 ran") && !notes.all.containsKey("runs/h/first") && !notes.all.containsKey("runs/q/" + Long.MAX_VALUE), "damaged notes count as nothing and go away");
      check(JsonParser.parseString(notes.all.get("runs/h/" + Math.floorDiv(now.get(), HOUR))).isJsonObject(), "and are whole again");
   }

   private static void many() throws Exception {
      AtomicLong now = new AtomicLong(START);
      Memory notes = new Memory();
      RunHistory history = new RunHistory(now::get);
      history.counts().open(notes, () -> Duration.ofDays(30));
      for (int part = 0; part < 30 * 4; part++) {
         now.set(START + part * 6 * HOUR);
         for (int trigger = 0; trigger < 1_000; trigger++) ran(history, "network-trigger-" + trigger);
         history.counts().flush(true);
      }

      long size = notes.all.values().stream().mapToLong(String::length).sum();
      check(history.counts().sums(Span.MONTH).size() == 1_000 && size < 8_000_000, "1,000 triggers over 30 days: " + size / 1000 + " kB in the notes");
      long before = System.nanoTime();
      for (int i = 0; i < 20; i++) history.counts().sums(Span.MONTH);
      double sums = (System.nanoTime() - before) / 20e6;
      before = System.nanoTime();
      for (int run = 0; run < 200_000; run++) ran(history, "network-trigger-" + run % 1_000);
      double each = (System.nanoTime() - before) / 200_000e3;
      // about 2 ms and 1 µs here; the limits only catch something that grows with the runs
      check(sums < 100 && each < 50, String.format(java.util.Locale.ROOT, "all sums in %.1f ms, one run more in %.2f µs", sums, each));
      long letters = notes.letters;
      now.addAndGet(MINUTE);
      history.counts().flush();
      check(notes.letters - letters < 200_000, "half a minute writes " + (notes.letters - letters) / 1000 + " kB");
   }

   private static StateStore store(Path folder) {
      return StateFiles.open(folder.resolve("state.json"), (delay, task) -> { }, new StateFiles.Report() {
         @Override
         public void info(String message) {
         }

         @Override
         public void warning(String message) {
            throw new IllegalStateException(message);
         }

         @Override
         public void error(String message, Throwable cause) {
            throw new IllegalStateException(message, cause);
         }
      });
   }

   private static void ran(RunHistory history, String trigger) {
      history.record(trigger, null, null, "join", RunHistory.Outcome.RAN, null);
   }

   private static String said(RunHistory history, String trigger, Span span) {
      RunCounts.Sum sum = history.counts().sum(trigger, span);
      return sum.ran() + " ran, " + sum.failed() + " failed, " + sum.skipped() + " skipped, " + sum.stopped() + " stopped";
   }

   private static void section(String name, Body body) {
      System.out.println("\n== " + name);
      try {
         body.run();
      } catch (Throwable e) {
         failed++;
         System.out.println("  FAIL " + name + " threw " + e);
         e.printStackTrace(System.out);
      }
   }

   private static void check(boolean ok, String name) {
      if (ok) passed++;
      else failed++;
      System.out.println("  " + (ok ? "ok   " : "FAIL ") + name);
   }
}
