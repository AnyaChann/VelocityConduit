import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * M12a: shared backup inventory and safe restore (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5 and 8). Pure logic,
 * no proxy. The first section is the small end-to-end slice: list -> preview -> restore -> rollback on a forced
 * reload failure.
 */
public class M12aCheck {
   private static int passed;
   private static int failed;

   private static final String V1 = "greet:\n  type: broadcast\n  command: greet\n  message: one # keep me\n  enabled: true\n  future-field: 7\n";
   private static final String V2 = "greet:\n  type: broadcast\n  command: greet\n  message: two\n  enabled: true\n";
   private static final String V3 = "greet:\n  type: broadcast\n  command: greet\n  message: three\n  enabled: true\n";

   public static void main(String[] args) throws Exception {
      section("e2e slice: list -> preview -> restore -> rollback on forced reload failure", M12aCheck::slice);
      section("empty history", M12aCheck::emptyHistory);
      section("inventory ignores malformed, symlinked and out-of-root entries", M12aCheck::strictInventory);
      section("pagination across many backups and groups", M12aCheck::pagination);
      section("restore is byte-exact, keeps a recovery backup, and selecting mutates nothing", M12aCheck::byteExact);
      section("max-per-file: 1 keeps the selected snapshot during restore", M12aCheck::maxPerFileOne);
      section("corrupt, invalid and oversized snapshots", M12aCheck::corrupt);
      section("deleted target is recreated; duplicates are refused", M12aCheck::recreate);
      section("tokens: replay, cross-user, wrong stage, expiry, stale target and snapshot", M12aCheck::tokens);
      section("permissions", M12aCheck::permissions);
      section("write exception rolls back", M12aCheck::writeException);
      section("reload rejection and reload exception roll back", M12aCheck::reloadFailures);
      section("simultaneous restores", M12aCheck::concurrent);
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

   // ---- environment -----------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor admin() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
   }

   private static Actor privileged() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   }

   private static final class TestClock extends Clock {
      Instant now = Instant.parse("2026-10-26T10:00:00Z");

      @Override
      public ZoneId getZone() {
         return ZoneOffset.UTC;
      }

      @Override
      public Clock withZone(ZoneId zone) {
         return this;
      }

      @Override
      public Instant instant() {
         return this.now;
      }

      void advanceMillis(long ms) {
         this.now = this.now.plusMillis(ms);
      }
   }

   private static final class Reloader implements ManagedFileWriter.Reloader {
      final AtomicBoolean reject = new AtomicBoolean();
      final AtomicBoolean explode = new AtomicBoolean();
      final AtomicInteger calls = new AtomicInteger();
      volatile Runnable hook;

      @Override
      public LoadReport reload() {
         this.calls.incrementAndGet();
         Runnable h = this.hook;
         if (h != null) {
            h.run();
         }
         if (this.explode.get()) {
            throw new IllegalStateException("reload exploded");
         }
         return new LoadReport(!this.reject.get(), 0, 0, 0, 0, 0, new Problems());
      }
   }

   private record Env(Path dir, TestClock clock, Reloader reloader, BackupService backups, ManagedFileWriter writer) {
      Path commands() {
         return this.dir.resolve("commands");
      }

      Path backupDir() {
         return this.commands().resolve(".editor-backups");
      }
   }

   private static Env env() throws Exception {
      return env(20, null);
   }

   private static Env env(int keep, ManagedFileWriter.FileWrite fileWrite) throws Exception {
      Path dir = Files.createTempDirectory("m12a-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      TestClock clock = new TestClock();
      Reloader reloader = new Reloader();
      ManagedFileWriter writer = fileWrite == null
         ? new ManagedFileWriter(reloader, () -> keep, clock)
         : new ManagedFileWriter(reloader, () -> keep, clock, fileWrite);
      BackupService backups = new BackupService(dir, writer, () -> {
         try {
            return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, clock, java.time.Duration.ofMinutes(2));
      return new Env(dir, clock, reloader, backups, writer);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile)
            .filter(p -> p.getFileName().toString().endsWith(".yml") || p.getFileName().toString().endsWith(".yaml"))
            .sorted(Comparator.comparing(p -> p.getFileName().toString())).toList()) {
            YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
            Section definitions = document.contains(kind) ? document.getSection(kind) : document;
            result.add(new ConfigManager.Source(kind + "/" + file.getFileName(), definitions));
         }
      }
      return result;
   }

   private static void put(Path file, String text) throws Exception {
      Files.createDirectories(file.getParent());
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static String read(Path file) throws Exception {
      return Files.readString(file, StandardCharsets.UTF_8);
   }

   /** Saves versions through the real writer so snapshots are created exactly as in production. */
   private static void history(Env env, String file, String... versions) throws Exception {
      Path target = env.commands().resolve(file);
      for (String version : versions) {
         env.clock.advanceMillis(1000);
         String fp = Files.exists(target) ? ManagedFileWriter.fingerprint(target) : null;
         ManagedFileWriter.Outcome o = env.writer.save(target, version.getBytes(StandardCharsets.UTF_8), fp, bytes -> new Problems());
         if (!o.saved()) {
            throw new IllegalStateException("history setup failed: " + o.error());
         }
      }
      env.clock.advanceMillis(1000);
   }

   private static BackupService.Backup find(Env env, Actor a, String file, String contains) throws Exception {
      for (BackupService.Backup b : env.backups.backups(a, DraftTarget.Kind.COMMAND, file, 1, 100).items()) {
         if (read(env.backupDir().resolve(b.snapshotName())).contains(contains)) {
            return b;
         }
      }
      throw new IllegalStateException("no backup containing " + contains);
   }

   private static BackupService.Ticket ticket(BackupService.TicketResult r) {
      return ((BackupService.Issued)r).ticket();
   }

   /** begin + advance, returning the CONFIRM ticket. */
   private static BackupService.Ticket toConfirm(Env env, Actor a, String id) {
      BackupService.Ticket review = ticket(env.backups.beginRestore(a, id));
      return ticket(env.backups.advance(a, review.token()));
   }

   // ---- sections --------------------------------------------------------------------------------------

   private static void slice() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2, V3); // snapshots hold V1 and V2; current is V3
      Path target = env.commands().resolve("demo.yml");

      Page<BackupService.Group> groups = env.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 10);
      check(groups.total() == 1 && groups.items().get(0).targetName().equals("demo.yml") && groups.items().get(0).count() == 2,
         "list: one group with two snapshots");
      BackupService.Backup v1 = find(env, a, "demo.yml", "one # keep me");
      check(v1.targetExists() && v1.restorable() && v1.targetPath().equals("commands/demo.yml"), "list: snapshot tied to its target");

      BackupService.Preview preview = env.backups.preview(a, v1.id()).orElseThrow();
      check(preview.operation() == BackupService.Operation.OVERWRITE && preview.wouldBeAccepted() && !preview.diff().isEmpty(),
         "preview: overwrite with a diff");
      check(read(target).equals(V3), "preview did not touch the target");

      // forced reload failure: restore must roll back to V3 and keep the selected snapshot
      env.reloader.reject.set(true);
      BackupService.Ticket confirm = toConfirm(env, a, v1.id());
      BackupService.RestoreResult failure = env.backups.restore(a, confirm.token());
      check(!failure.restored() && failure.status() == 500, "forced reload rejection fails the restore");
      check(read(target).equals(V3), "rollback: the pre-restore file is back byte-for-byte");
      check(env.backups.find(a, v1.id()).isPresent(), "rollback: the selected snapshot is still retained");

      // and with the loader healthy, the same restore succeeds
      env.reloader.reject.set(false);
      BackupService.Ticket again = toConfirm(env, a, v1.id());
      BackupService.RestoreResult ok = env.backups.restore(a, again.token());
      check(ok.restored() && read(target).equals(V1), "restore succeeds once the loader accepts it");
   }

   private static void emptyHistory() throws Exception {
      Env env = env();
      Actor a = admin();
      Page<BackupService.Group> groups = env.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 8);
      check(groups.isEmpty() && groups.total() == 0 && groups.pages() == 1, "no .editor-backups directory yields an empty page");
      Files.createDirectories(env.backupDir());
      check(env.backups.groups(a, DraftTarget.Kind.TRIGGER, 5, 8).isEmpty(), "an empty or missing triggers history is empty");
      check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "nope.yml", 1, 8).isEmpty(), "an unknown source has no backups");
      check(env.backups.find(a, "deadbeef").isEmpty() && env.backups.find(a, null).isEmpty(), "unknown and null IDs resolve to nothing");
      check(env.backups.beginRestore(a, "deadbeef") instanceof BackupService.Refused r && r.status() == 404, "restoring an unknown ID is refused");
   }

   private static void strictInventory() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path bd = env.backupDir();
      put(bd.resolve("demo.yml.notatimestamp.bak"), V1);
      put(bd.resolve("demo.yml.20261026T10000000.bak"), V1); // 8 digits of time instead of 9
      put(bd.resolve("demo.yml.20261301T100000000.bak"), V1); // month 13
      put(bd.resolve("demo.txt.20261026T100000000.bak"), V1); // unsupported extension
      put(bd.resolve("..evil.yml.20261026T100000000.bak"), V1); // hidden / odd target name
      put(bd.resolve("has space.yml.20261026T100000000.bak"), V1); // not an allowed filename
      put(bd.resolve("random.bak"), V1);
      put(bd.resolve("demo.yml.20261026T100000000.bak.tmp"), V1);
      Files.createDirectories(bd.resolve("demo.yml.20261026T100000001.bak")); // directory with a valid-looking name
      Path outside = Files.createTempFile("outside", ".yml");
      Files.writeString(outside, V1);
      boolean links = true;
      try {
         Files.createSymbolicLink(bd.resolve("demo.yml.20261026T100000002.bak"), outside);
      } catch (Exception e) {
         links = false;
      }
      List<BackupService.Backup> all = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items();
      check(all.size() == 1, "only the one generated snapshot is listed (" + all.size() + ")");
      check(all.stream().allMatch(b -> b.targetPath().equals("commands/demo.yml")), "every entry maps to commands/demo.yml");
      check(env.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 100).total() == 1, "malformed names create no extra groups");
      if (links) {
         check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).total() == 1, "a symlinked snapshot is not selectable");
         // whole backups directory replaced by a symlink to an outside directory
         Env env2 = env();
         Path elsewhere = Files.createTempDirectory("m12a-outside");
         put(elsewhere.resolve("demo.yml.20261026T100000000.bak"), V1);
         Files.createSymbolicLink(env2.backupDir(), elsewhere);
         check(env2.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 10).isEmpty(), "a symlinked .editor-backups directory is ignored");
      } else {
         System.out.println("  skip  symlink checks (filesystem refuses symlinks)");
      }
      // the opaque ID is a hash: a client-supplied path never resolves
      check(env.backups.find(a, "../../config.yaml").isEmpty() && env.backups.find(a, bd.resolve("x.bak").toString()).isEmpty(),
         "path-like IDs resolve to nothing");
      check(env.backups.beginRestore(a, "commands/.editor-backups/demo.yml.20261026T100000000.bak") instanceof BackupService.Refused,
         "a raw backup path is not an ID");
      check(all.stream().noneMatch(b -> b.id().contains("/") || b.id().contains(".")), "IDs are opaque");
   }

   private static void pagination() throws Exception {
      Env env = env(100, null);
      Actor a = admin();
      String[] versions = new String[26];
      for (int i = 0; i < versions.length; i++) {
         versions[i] = "greet:\n  type: broadcast\n  command: greet\n  message: v" + i + "\n  enabled: true\n";
      }
      history(env, "many.yml", versions); // 25 snapshots
      for (int i = 0; i < 11; i++) {
         history(env, "f" + i + ".yml", V1, V2);
      }
      Page<BackupService.Backup> p1 = env.backups.backups(a, DraftTarget.Kind.COMMAND, "many.yml", 1, 10);
      Page<BackupService.Backup> p3 = env.backups.backups(a, DraftTarget.Kind.COMMAND, "many.yml", 3, 10);
      Page<BackupService.Backup> beyond = env.backups.backups(a, DraftTarget.Kind.COMMAND, "many.yml", 99, 10);
      check(p1.total() == 25 && p1.pages() == 3 && p1.items().size() == 10, "25 snapshots paginate into 3 pages of 10");
      check(p3.items().size() == 5 && p3.page() == 3 && !p3.hasNext(), "last page holds the remainder");
      check(beyond.page() == 3, "an out-of-range page clamps to the last page");
      List<Instant> times = p1.items().stream().map(BackupService.Backup::timestamp).toList();
      check(times.equals(times.stream().sorted(Comparator.reverseOrder()).toList()), "snapshots are newest first");
      List<String> ids = new ArrayList<>();
      for (int i = 1; i <= 3; i++) {
         env.backups.backups(a, DraftTarget.Kind.COMMAND, "many.yml", i, 10).items().forEach(b -> ids.add(b.id()));
      }
      check(ids.size() == 25 && ids.stream().distinct().count() == 25, "IDs are unique across pages");
      Page<BackupService.Group> groups = env.backups.groups(a, DraftTarget.Kind.COMMAND, 2, 5);
      check(groups.total() == 12 && groups.items().size() == 5 && groups.pages() == 3, "12 groups paginate by 5");
   }

   private static void byteExact() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, "demo.yml", "keep me");
      long reloads = env.reloader.calls.get();
      String before = read(target);
      env.backups.preview(a, v1.id());
      env.backups.beginRestore(a, v1.id());
      check(read(target).equals(before) && env.reloader.calls.get() == reloads, "preview and begin mutate neither disk nor config");

      BackupService.Ticket confirm = toConfirm(env, a, v1.id());
      BackupService.RestoreResult result = env.backups.restore(a, confirm.token());
      check(result.restored() && result.status() == 200 && !result.recreated(), "restore succeeds as an overwrite");
      check(Files.readAllBytes(target).length == V1.getBytes(StandardCharsets.UTF_8).length && read(target).equals(V1),
         "bytes (comments, unknown fields) match the snapshot exactly");
      check(result.recoveryBackup() != null && read(env.backupDir().resolve(result.recoveryBackup())).equals(V2),
         "the pre-restore bytes are saved as a recovery backup");
      check(env.reloader.calls.get() == reloads + 1, "exactly one reload ran");
      check(result.snapshotTimestamp().equals(v1.timestamp()) && result.targetPath().equals("commands/demo.yml"), "result names target and snapshot time");
      check(env.backups.find(a, v1.id()).isPresent(), "the selected snapshot is still retained");
   }

   private static void maxPerFileOne() throws Exception {
      Env env = env(1, null);
      Actor a = admin();
      history(env, "demo.yml", V1, V2, V3);
      List<BackupService.Backup> kept = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 10).items();
      check(kept.size() == 1, "retention leaves exactly one snapshot with max-per-file: 1");
      BackupService.Backup only = kept.get(0);
      Path target = env.commands().resolve("demo.yml");
      String snapshotText = read(env.backupDir().resolve(only.snapshotName()));
      env.clock.advanceMillis(5);
      BackupService.RestoreResult result = env.backups.restore(a, toConfirm(env, a, only.id()).token());
      check(result.restored() && read(target).equals(snapshotText), "restore works and writes the selected snapshot");
      check(result.recoveryBackup() != null && Files.exists(env.backupDir().resolve(result.recoveryBackup())), "the recovery backup exists");
      check(Files.exists(env.backupDir().resolve(only.snapshotName())), "the selected snapshot was not pruned during the restore");
      // the next ordinary save prunes back down to the limit
      env.clock.advanceMillis(1000);
      history(env, "demo.yml", V2);
      check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 10).total() == 1, "normal pruning resumes afterwards");
   }

   private static void corrupt() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      long stamp = 1_000_000L;
      // invalid YAML snapshot
      Path bad = env.backupDir().resolve("demo.yml.20260101T000000000.bak");
      put(bad, "greet: {a: b\n");
      // invalid configuration (parses as YAML, rejected by the real parser)
      Path invalid = env.backupDir().resolve("demo.yml.20260102T000000000.bak");
      put(invalid, "greet:\n  type: no_such_type\n");
      // non UTF-8 garbage
      Path binary = env.backupDir().resolve("demo.yml.20260103T000000000.bak");
      Files.write(binary, new byte[] {(byte)0xff, (byte)0xfe, 0, 1, 2, (byte)0x80});
      // oversized
      Path huge = env.backupDir().resolve("demo.yml.20260104T000000000.bak");
      Files.write(huge, new byte[(int)BackupService.MAX_SNAPSHOT_BYTES + 1]);
      // zero bytes
      Path empty = env.backupDir().resolve("demo.yml.20260105T000000000.bak");
      Files.write(empty, new byte[0]);

      String current = read(target);
      for (String ts : new String[] {"20260101", "20260102", "20260103"}) {
         BackupService.Backup b = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items().stream()
            .filter(x -> x.snapshotName().contains(ts)).findFirst().orElseThrow();
         BackupService.TicketResult begin = env.backups.beginRestore(a, b.id());
         BackupService.Preview preview = env.backups.preview(a, b.id()).orElseThrow();
         check(!preview.wouldBeAccepted() && preview.validation().hasErrors(), ts + ": preview reports it would be refused");
         BackupService.RestoreResult r = env.backups.restore(a, ticket(env.backups.advance(a, ticket(begin).token())).token());
         check(!r.restored() && r.status() == 422 && r.problems().hasErrors(), ts + ": restore refused with validation problems");
         check(read(target).equals(current), ts + ": target unchanged");
      }
      BackupService.Backup big = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items().stream()
         .filter(x -> x.snapshotName().contains("20260104")).findFirst().orElseThrow();
      check(!big.restorable() && big.unavailableReason() != null, "an oversized snapshot is listed as unavailable");
      check(env.backups.beginRestore(a, big.id()) instanceof BackupService.Refused r && r.status() == 409, "an unavailable snapshot cannot be restored");
      check(env.backups.preview(a, big.id()).orElseThrow().diffUnavailable(), "an unavailable snapshot gets no diff");
      BackupService.Backup zero = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items().stream()
         .filter(x -> x.snapshotName().contains("20260105")).findFirst().orElseThrow();
      env.backups.restore(a, toConfirm(env, a, zero.id()).token()); // empty YAML: whatever the loader says, never crashes
      check(true, "an empty snapshot does not crash the service");
   }

   private static void recreate() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      Files.delete(target);
      BackupService.Backup b = find(env, a, "demo.yml", "keep me");
      check(!b.targetExists(), "a deleted target is flagged");
      BackupService.Preview preview = env.backups.preview(a, b.id()).orElseThrow();
      check(preview.operation() == BackupService.Operation.RECREATE && preview.targetFingerprint() == null && preview.diff().isEmpty(),
         "preview distinguishes recreating from overwriting");
      BackupService.RestoreResult r = env.backups.restore(a, toConfirm(env, a, b.id()).token());
      check(r.restored() && r.recreated() && read(target).equals(V1) && r.recoveryBackup() == null, "restore recreates the file at its original name");

      // rejected reload on recreate removes the new file again
      Files.delete(target);
      env.reloader.reject.set(true);
      BackupService.RestoreResult rejected = env.backups.restore(a, toConfirm(env, a, b.id()).token());
      check(!rejected.restored() && !Files.exists(target), "a rejected reload removes the recreated file");
      env.reloader.reject.set(false);

      // duplicate definition: another file already defines "greet"
      put(env.commands().resolve("other.yml"), V3);
      BackupService.Preview dup = env.backups.preview(a, b.id()).orElseThrow();
      check(!dup.wouldBeAccepted(), "preview flags the duplicate definition");
      BackupService.RestoreResult dupResult = env.backups.restore(a, toConfirm(env, a, b.id()).token());
      check(!dupResult.restored() && dupResult.status() == 422 && !Files.exists(target), "a duplicate-defining snapshot is not recreated");

      // target recreated by someone else between review and confirm: stale, not overwritten
      Files.delete(env.commands().resolve("other.yml"));
      BackupService.Ticket confirm = toConfirm(env, a, b.id());
      put(target, V3);
      BackupService.RestoreResult stale = env.backups.restore(a, confirm.token());
      check(!stale.restored() && stale.status() == 409 && read(target).equals(V3), "a target created after review is not overwritten");
   }

   private static void tokens() throws Exception {
      Env env = env();
      Actor a = admin();
      Actor other = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, "demo.yml", "keep me");

      BackupService.Ticket review = ticket(env.backups.beginRestore(a, v1.id()));
      check(env.backups.restore(a, review.token()).status() == 409 && read(target).equals(V2), "a REVIEW token cannot restore (wrong stage)");
      review = ticket(env.backups.beginRestore(a, v1.id()));
      BackupService.Ticket confirm = ticket(env.backups.advance(a, review.token()));
      check(env.backups.advance(a, review.token()) instanceof BackupService.Refused, "the spent REVIEW token cannot be replayed");
      check(env.backups.restore(a, review.token()).status() == 409, "the spent REVIEW token cannot restore");

      // cross-user
      check(env.backups.restore(other, confirm.token()).status() == 409 && read(target).equals(V2), "another admin cannot use my token");
      check(env.backups.restore(a, confirm.token()).restored(), "the owner's token still works afterwards");
      check(env.backups.restore(a, confirm.token()).status() == 409, "replaying a used token is refused");
      check(env.backups.restore(a, null).status() == 409 && env.backups.restore(a, "garbage").status() == 409, "null and forged tokens are refused");

      // a newer begin supersedes the earlier token
      BackupService.Backup v2 = find(env, a, "demo.yml", "two");
      BackupService.Ticket first = toConfirm(env, a, v1.id());
      BackupService.Ticket second = toConfirm(env, a, v2.id());
      check(env.backups.restore(a, first.token()).status() == 409, "a token from a superseded selection is refused");
      env.backups.cancel(a, second.token());
      check(env.backups.restore(a, second.token()).status() == 409, "a cancelled token is refused");

      // expiry
      BackupService.Ticket expiring = toConfirm(env, a, v1.id());
      env.clock.advanceMillis(2 * 60 * 1000 + 1);
      BackupService.RestoreResult expired = env.backups.restore(a, expiring.token());
      check(expired.status() == 409 && expired.message().contains("expired"), "an expired token is refused");

      // target changed after preview
      String now = read(target);
      BackupService.Ticket stale = toConfirm(env, a, v1.id());
      put(target, now + "# edited meanwhile\n");
      BackupService.RestoreResult staleResult = env.backups.restore(a, stale.token());
      check(!staleResult.restored() && staleResult.status() == 409 && read(target).equals(now + "# edited meanwhile\n"),
         "a target edited after review fails stale and is not overwritten");

      // snapshot replaced after preview
      BackupService.Backup swap = find(env, a, "demo.yml", "keep me");
      BackupService.Ticket snap = toConfirm(env, a, swap.id());
      put(env.backupDir().resolve(swap.snapshotName()), V3);
      BackupService.RestoreResult swapResult = env.backups.restore(a, snap.token());
      check(!swapResult.restored() && swapResult.status() == 409 && swapResult.message().contains("saved version changed"),
         "a snapshot replaced after review fails stale");

      // snapshot deleted after preview
      BackupService.Backup gone = env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items().get(0);
      BackupService.Ticket ghost = toConfirm(env, a, gone.id());
      Files.delete(env.backupDir().resolve(gone.snapshotName()));
      check(env.backups.restore(a, ghost.token()).status() == 409, "a snapshot deleted after review fails stale");
   }

   private static void permissions() throws Exception {
      Env env = env();
      Actor browser = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
      Actor nobody = new Actor(UUID.randomUUID(), Set.of());
      Actor edit = admin();
      history(env, "demo.yml", V1, V2);
      BackupService.Backup v1 = find(env, edit, "demo.yml", "keep me");
      check(env.backups.groups(browser, DraftTarget.Kind.COMMAND, 1, 8).total() == 1, "browse permission lists backups");
      boolean denied = false;
      try {
         env.backups.groups(nobody, DraftTarget.Kind.COMMAND, 1, 8);
      } catch (com.bachcter.velocityconduit.editor.EditorService.EditorPermissionException e) {
         denied = true;
      }
      check(denied, "no permission cannot list");
      boolean restoreDenied = false;
      try {
         env.backups.beginRestore(browser, v1.id());
      } catch (com.bachcter.velocityconduit.editor.EditorService.EditorPermissionException e) {
         restoreDenied = true;
      }
      check(restoreDenied, "browse-only cannot start a restore");

      // permission revoked between confirm-step and restore
      Actor revoked = new Actor(UUID.randomUUID(), new java.util.HashSet<>(Set.of(EditorPermission.BROWSE, EditorPermission.EDIT)));
      BackupService.Ticket t = toConfirm(env, revoked, v1.id());
      revoked.permissions().remove(EditorPermission.EDIT);
      boolean recheck = false;
      try {
         env.backups.restore(revoked, t.token());
      } catch (com.bachcter.velocityconduit.editor.EditorService.EditorPermissionException e) {
         recheck = true;
      }
      check(recheck && read(env.commands().resolve("demo.yml")).equals(V2), "permission is re-checked on confirmation");

      // privileged snapshot needs the privileged permission
      String priv = "danger:\n  type: console_command\n  command: danger\n  console-command: say hi\n  enabled: true\n";
      put(env.backupDir().resolve("demo.yml.20260101T000000000.bak"), priv);
      BackupService.Backup pb = env.backups.backups(edit, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).items().stream()
         .filter(x -> x.snapshotName().contains("20260101")).findFirst().orElseThrow();
      check(env.backups.preview(edit, pb.id()).orElseThrow().privileged(), "preview flags privileged content");
      check(env.backups.beginRestore(edit, pb.id()) instanceof BackupService.Refused r && r.status() == 403,
         "a privileged snapshot is refused without the privileged permission");
      check(env.backups.beginRestore(privileged(), pb.id()) instanceof BackupService.Issued, "the privileged permission may start it");
   }

   private static void writeException() throws Exception {
      AtomicBoolean fail = new AtomicBoolean();
      ManagedFileWriter.FileWrite write = (target, bytes) -> {
         if (fail.get()) {
            Files.write(target, "half written garbage: [".getBytes(StandardCharsets.UTF_8));
            throw new java.io.IOException("disk full");
         }
         ManagedFileWriter.writeAtomically(target, bytes);
      };
      Env env = env(20, write);
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, "demo.yml", "keep me");
      long reloads = env.reloader.calls.get();
      fail.set(true);
      BackupService.Ticket t = toConfirm(env, a, v1.id());
      fail.set(true);
      BackupService.RestoreResult r = env.backups.restore(a, t.token());
      fail.set(false);
      check(!r.restored() && r.status() == 500 && r.message().contains("disk full"), "a write exception is reported");
      check(read(target).equals(V2), "the pre-restore file is back after a partial write");
      check(env.reloader.calls.get() == reloads, "no reload ran for a failed write");
      check(env.backups.find(a, v1.id()).isPresent(), "the selected snapshot survives");
      BackupService.RestoreResult retry = env.backups.restore(a, toConfirm(env, a, v1.id()).token());
      check(retry.restored() && read(target).equals(V1), "recovery after failure: a fresh restore succeeds");
   }

   private static void reloadFailures() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, "demo.yml", "keep me");

      env.reloader.reject.set(true);
      int before = env.reloader.calls.get();
      BackupService.RestoreResult rejected = env.backups.restore(a, toConfirm(env, a, v1.id()).token());
      check(!rejected.restored() && read(target).equals(V2), "reload rejection restores the pre-restore file");
      check(env.reloader.calls.get() >= before + 2, "the previous state is reloaded after the rollback");
      check(rejected.message().contains("rejected"), "the operator gets an actionable message");

      env.reloader.reject.set(false);
      env.reloader.explode.set(true);
      BackupService.RestoreResult thrown = env.backups.restore(a, toConfirm(env, a, v1.id()).token());
      check(!thrown.restored() && read(target).equals(V2) && thrown.message().contains("exploded"), "a throwing reload rolls back without an escaping exception");
      env.reloader.explode.set(false);
      check(env.backups.restore(a, toConfirm(env, a, v1.id()).token()).restored() && read(target).equals(V1), "recovery after failure succeeds");
   }

   private static void concurrent() throws Exception {
      Env env = env();
      Actor a = admin();
      Actor b = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, "demo.yml", "keep me");
      BackupService.Ticket ta = toConfirm(env, a, v1.id());
      BackupService.Ticket tb = toConfirm(env, b, v1.id());

      CountDownLatch inReload = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      env.reloader.hook = () -> {
         inReload.countDown();
         try {
            release.await(5, TimeUnit.SECONDS);
         } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
         }
      };
      AtomicReference<BackupService.RestoreResult> first = new AtomicReference<>();
      Thread worker = new Thread(() -> first.set(env.backups.restore(a, ta.token())));
      worker.start();
      check(inReload.await(5, TimeUnit.SECONDS), "the first restore is mid-reload");
      BackupService.RestoreResult second = env.backups.restore(b, tb.token());
      check(!second.restored() && second.status() == 409 && second.message().contains("in progress"), "the simultaneous restore is refused");
      release.countDown();
      worker.join(10_000);
      env.reloader.hook = null;
      check(first.get() != null && first.get().restored() && read(target).equals(V1), "the first restore completes");
      check(env.backups.restore(b, tb.token()).status() == 409, "the refused restore's token was spent and needs a fresh review");

      // two threads racing with the same token: exactly one wins
      Env env2 = env();
      history(env2, "demo.yml", V1, V2);
      BackupService.Backup r1 = find(env2, a, "demo.yml", "keep me");
      BackupService.Ticket shared = toConfirm(env2, a, r1.id());
      AtomicInteger wins = new AtomicInteger();
      List<Thread> threads = new ArrayList<>();
      for (int i = 0; i < 8; i++) {
         Thread t = new Thread(() -> {
            if (env2.backups.restore(a, shared.token()).restored()) {
               wins.incrementAndGet();
            }
         });
         threads.add(t);
      }
      threads.forEach(Thread::start);
      for (Thread t : threads) {
         t.join(10_000);
      }
      check(wins.get() == 1, "a single-use token restores exactly once under contention (" + wins.get() + ")");
   }
}
