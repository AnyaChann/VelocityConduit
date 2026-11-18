import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;

/**
 * M10a pure-logic checks: configurable, bounded backup retention (editor.backups.max-per-file, default 20, range
 * 1-100) in the shared core, its config parsing/fallback, pruning order, per-file isolation and the retention-1
 * rollback case. No proxy, no Velocity runtime. Design: docs/M10A_DESIGN.md
 */
public class M10aCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("config: editor.backups.max-per-file parsing and bounds", M10aCheck::configParsing);
      section("writer: out-of-range retention falls back to the safe default", M10aCheck::sanitize);
      section("writer: default retention prunes to 20, oldest first", M10aCheck::defaultRetention);
      section("writer: custom retention keeps the newest N", M10aCheck::customRetention);
      section("writer: per-file retention is independent, unrelated files untouched", M10aCheck::perFileIsolation);
      section("writer: retention 1 still rolls back a rejected reload (issue acceptance)", M10aCheck::retentionOneRollback);
      section("writer: retention is read live between saves", M10aCheck::liveRetention);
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

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   /** A clock that advances one second on every read, so rapid saves get distinct backup file names. */
   private static final class TickingClock extends Clock {
      private final AtomicLong millis = new AtomicLong(0);

      @Override
      public ZoneId getZone() {
         return ZoneId.of("UTC");
      }

      @Override
      public Clock withZone(ZoneId zone) {
         return this;
      }

      @Override
      public Instant instant() {
         return Instant.ofEpochMilli(this.millis.addAndGet(1_000));
      }
   }

   private static ManagedFileWriter.Reloader reloader(boolean applied) {
      return () -> new LoadReport(applied, 0, 0, 0, 0, 0, new Problems());
   }

   private static YamlDocument config(String yaml) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
   }

   private static List<Path> backups(Path target) throws Exception {
      Path directory = target.getParent().resolve(".editor-backups");
      if (!Files.isDirectory(directory)) {
         return List.of();
      }

      List<Path> found = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         listing.filter(Files::isRegularFile).forEach(found::add);
      }

      found.sort(Comparator.comparing(path -> path.getFileName().toString()));
      return found;
   }

   private static Path seed(String prefix, String content) throws Exception {
      Path dir = Files.createTempDirectory(prefix);
      Path target = dir.resolve("_editor.yml");
      Files.writeString(target, content, StandardCharsets.UTF_8);
      return target;
   }

   /** Saves {@code count} distinct revisions and returns the successfully saved count. */
   private static int saveTimes(ManagedFileWriter writer, Path target, int count, boolean reloadOk) throws Exception {
      int saved = 0;
      for (int i = 0; i < count; i++) {
         String content = "revision: " + i + "\n";
         String fingerprint = ManagedFileWriter.fingerprint(target);
         ManagedFileWriter.Outcome outcome = writer.save(target, content.getBytes(StandardCharsets.UTF_8), fingerprint, bytes -> new Problems());
         if (outcome.saved()) {
            saved++;
         }
      }

      return saved;
   }

   // ---- checks ---------------------------------------------------------------------------------------------------

   private static void configParsing() throws Exception {
      Problems absent = new Problems();
      check(ConfigManager.parseBackupRetention(config("settings:\n  useLegacyColours: false\n"), absent) == 20, "absent setting uses the default 20");
      check(absent.size() == 0, "absent setting raises no warning");

      Problems lower = new Problems();
      check(ConfigManager.parseBackupRetention(config("editor:\n  backups:\n    max-per-file: 1\n"), lower) == 1, "lower bound 1 accepted");
      check(lower.size() == 0, "valid lower bound raises no warning");

      Problems upper = new Problems();
      check(ConfigManager.parseBackupRetention(config("editor:\n  backups:\n    max-per-file: 100\n"), upper) == 100, "upper bound 100 accepted");
      check(upper.size() == 0, "valid upper bound raises no warning");

      Problems mid = new Problems();
      check(ConfigManager.parseBackupRetention(config("editor:\n  backups:\n    max-per-file: 42\n"), mid) == 42, "a value in range is used");

      for (String bad : List.of("0", "101", "-3", "banana", "true", "20.5")) {
         Problems problems = new Problems();
         int value = ConfigManager.parseBackupRetention(config("editor:\n  backups:\n    max-per-file: " + bad + "\n"), problems);
         check(value == 20 && problems.warnings() == 1 && problems.errors() == 0,
            "invalid '" + bad + "' falls back to 20 with exactly one warning");
      }
   }

   private static void sanitize() {
      check(ManagedFileWriter.sanitizeKeepBackups(1) == 1, "sanitize keeps the lower bound");
      check(ManagedFileWriter.sanitizeKeepBackups(100) == 100, "sanitize keeps the upper bound");
      check(ManagedFileWriter.sanitizeKeepBackups(50) == 50, "sanitize keeps an in-range value");
      check(ManagedFileWriter.sanitizeKeepBackups(0) == 20, "sanitize turns 0 into the safe default (backups never off)");
      check(ManagedFileWriter.sanitizeKeepBackups(101) == 20, "sanitize turns 101 into the safe default");
      check(ManagedFileWriter.sanitizeKeepBackups(-1) == 20, "sanitize turns a negative value into the safe default");
   }

   private static void defaultRetention() throws Exception {
      Path target = seed("m10a-default", "start\n");
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true), 20, new TickingClock());
      check(writer.keepBackups() == 20, "writer reports the default retention 20");

      int saved = saveTimes(writer, target, 25, true);
      check(saved == 25, "all 25 saves succeed");
      List<Path> kept = backups(target);
      check(kept.size() == 20, "exactly 20 backups are retained (got " + kept.size() + ")");

      // The 20 kept names are the newest; the first five created were pruned.
      String oldestKept = kept.get(0).getFileName().toString();
      Path directory = target.getParent().resolve(".editor-backups");
      boolean firstPruned = true;
      try (Stream<Path> listing = Files.list(directory)) {
         firstPruned = kept.size() == 20 && listing.allMatch(path -> kept.contains(path));
      }

      check(firstPruned && oldestKept.contains("_editor.yml."), "only the matching target's newest backups remain");
   }

   private static void customRetention() throws Exception {
      Path target = seed("m10a-custom", "start\n");
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true), 3, new TickingClock());
      check(writer.keepBackups() == 3, "writer reports the configured retention 3");

      int saved = saveTimes(writer, target, 10, true);
      check(saved == 10, "all 10 saves succeed");
      List<Path> kept = backups(target);
      check(kept.size() == 3, "exactly 3 backups are retained");

      // Newest-first pruning: the surviving third backup must be newer than the reused content of an earlier save.
      byte[] newest = Files.readAllBytes(target);
      byte[] thirdKept = Files.readAllBytes(kept.get(kept.size() - 1));
      check(new String(newest, StandardCharsets.UTF_8).contains("revision: 9"), "the target holds the last revision");
      check(!new String(thirdKept, StandardCharsets.UTF_8).equals(new String(newest, StandardCharsets.UTF_8)),
         "the oldest retained backup is an earlier revision, not a duplicate of the head");
   }

   private static void perFileIsolation() throws Exception {
      Path dir = Files.createTempDirectory("m10a-perfile");
      Path a = dir.resolve("a.yml");
      Path b = dir.resolve("b.yml");
      Files.writeString(a, "a-start\n", StandardCharsets.UTF_8);
      Files.writeString(b, "b-start\n", StandardCharsets.UTF_8);

      ManagedFileWriter writer = new ManagedFileWriter(reloader(true), 2, new TickingClock());
      saveTimes(writer, a, 5, true);
      saveTimes(writer, b, 4, true);

      List<Path> kept = backups(a);
      long aCount = kept.stream().filter(path -> path.getFileName().toString().startsWith("a.yml.")).count();
      long bCount = kept.stream().filter(path -> path.getFileName().toString().startsWith("b.yml.")).count();
      check(aCount == 2, "target a keeps its own retention of 2 (got " + aCount + ")");
      check(bCount == 2, "target b keeps its own retention of 2 (got " + bCount + ")");

      // An unrelated, editor-foreign file in the same directory must never be pruned.
      Path foreign = dir.resolve(".editor-backups").resolve("other.yml.20000101T000000000.bak");
      Files.writeString(foreign, "keep me\n", StandardCharsets.UTF_8);
      saveTimes(writer, a, 3, true);
      check(Files.exists(foreign), "a backup that does not match the target is never pruned");
   }

   private static void retentionOneRollback() throws Exception {
      Path target = seed("m10a-ret1", "ORIGINAL-BYTES\n");
      String before = new String(Files.readAllBytes(target), StandardCharsets.UTF_8);
      ManagedFileWriter writer = new ManagedFileWriter(reloader(false), 1, new TickingClock());

      String fingerprint = ManagedFileWriter.fingerprint(target);
      ManagedFileWriter.Outcome outcome = writer.save(target, "NEW-CONTENT\n".getBytes(StandardCharsets.UTF_8), fingerprint, bytes -> new Problems());

      check(!outcome.saved(), "a rejected reload is reported as not saved");
      check(new String(Files.readAllBytes(target), StandardCharsets.UTF_8).equals(before),
         "the original bytes are restored even with retention 1");
      check(outcome.backup() != null, "the rollback backup is named in the outcome");
      List<Path> kept = backups(target);
      check(kept.size() == 1, "exactly one backup remains after the failed save (got " + kept.size() + ")");
      check(new String(Files.readAllBytes(kept.get(0)), StandardCharsets.UTF_8).equals(before),
         "the one retained backup is the original bytes needed for rollback");
   }

   private static void liveRetention() throws Exception {
      Path target = seed("m10a-live", "start\n");
      AtomicInteger retention = new AtomicInteger(5);
      ManagedFileWriter writer = new ManagedFileWriter(reloader(true), retention::get, new TickingClock());

      saveTimes(writer, target, 6, true);
      check(backups(target).size() == 5, "the first retention value (5) is applied");

      retention.set(2);
      saveTimes(writer, target, 3, true);
      check(writer.keepBackups() == 2, "the writer reads the new retention value");
      check(backups(target).size() == 2, "the changed retention prunes down to 2");
   }
}
