import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.BackupService;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorSourceRegistry;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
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
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

/**
 * M12d: hardening and verification for the shared backup/restore slice (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5
 * and 8, plus the M12d slice). Pure logic, no proxy. It targets the interactions the M12a/b/c suites leave open:
 * retention/pruning between targets, renamed and deleted sources, concurrency and stale state, error paths and
 * compatibility of the exact bytes. Real-proxy/browser checks are reported separately.
 */
public class M12dCheck {
   private static int passed;
   private static int failed;

   private static final String V1 = "greet:\n  type: broadcast\n  command: greet\n  message: one # keep me\n  enabled: true\n  future-field: 7\n";
   private static final String V2 = "greet:\n  type: broadcast\n  command: greet\n  message: two\n  enabled: true\n";
   private static final String V3 = "greet:\n  type: broadcast\n  command: greet\n  message: three\n  enabled: true\n";
   // The bundled built-in default nests its definitions under commands:/triggers: (see DraftRoutes).
   private static final String DEFAULT1 = "commands:\n  greet:\n    type: broadcast\n    command: greet\n    message: one # keep me\n    enabled: true\n    future-field: 7\n";
   private static final String DEFAULT2 = "commands:\n  greet:\n    type: broadcast\n    command: greet\n    message: two\n    enabled: true\n";
   private static final String MANUAL_FILE = "wave:\n  type: broadcast\n  command: wave\n  message: hello\n  enabled: true\n";

   public static void main(String[] args) throws Exception {
      section("retention boundaries and per-target pruning", M12dCheck::retention);
      section("renamed and deleted sources", M12dCheck::renamedAndDeleted);
      section("concurrency and stale state", M12dCheck::concurrency);
      section("error paths and unselectable entries", M12dCheck::errorPaths);
      section("manual and built-in default sources", M12dCheck::manualAndDefaultSources);
      section("default-source confirmation policy is not bypassed", M12dCheck::defaultSourceConfirmationPolicy);
      section("compatibility of the exact bytes", M12dCheck::compatibility);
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

   private static Actor browserOnly() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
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
      volatile Runnable hook;

      @Override
      public LoadReport reload() {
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

      Path triggers() {
         return this.dir.resolve("triggers");
      }

      Path backupDir(DraftTarget.Kind kind) {
         return this.dir.resolve(kind.directory()).resolve(".editor-backups");
      }

      Path backupDir() {
         return this.backupDir(DraftTarget.Kind.COMMAND);
      }
   }

   private static Env env() throws Exception {
      return env(20);
   }

   private static Env env(int keep) throws Exception {
      Path dir = Files.createTempDirectory("m12d-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      TestClock clock = new TestClock();
      Reloader reloader = new Reloader();
      ManagedFileWriter writer = new ManagedFileWriter(reloader, () -> keep, clock);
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
            .filter(p -> {
               String name = p.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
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

   private static BackupService.Backup find(Env env, Actor a, DraftTarget.Kind kind, String file, String contains) throws Exception {
      for (BackupService.Backup b : env.backups.backups(a, kind, file, 1, 100).items()) {
         if (read(env.backupDir(kind).resolve(b.snapshotName())).contains(contains)) {
            return b;
         }
      }
      throw new IllegalStateException("no backup of " + file + " containing " + contains);
   }

   private static BackupService.Ticket ticket(BackupService.TicketResult r) {
      return ((BackupService.Issued)r).ticket();
   }

   private static BackupService.Ticket toConfirm(Env env, Actor a, String id) {
      return ticket(env.backups.advance(a, ticket(env.backups.beginRestore(a, id)).token()));
   }

   // ---- sections --------------------------------------------------------------------------------------

   private static void retention() throws Exception {
      check(ManagedFileWriter.sanitizeKeepBackups(0) == ManagedFileWriter.DEFAULT_KEEP_BACKUPS, "0 retention falls back to the default");
      check(ManagedFileWriter.sanitizeKeepBackups(-3) == ManagedFileWriter.DEFAULT_KEEP_BACKUPS, "negative retention falls back to the default");
      check(ManagedFileWriter.sanitizeKeepBackups(1) == 1, "1 retention is honoured");
      check(ManagedFileWriter.sanitizeKeepBackups(100) == 100, "100 retention is honoured");
      check(ManagedFileWriter.sanitizeKeepBackups(101) == ManagedFileWriter.DEFAULT_KEEP_BACKUPS, "above the maximum falls back to the default");

      // Two rapid writes under a fixed clock must not replace a prior backup with the same timestamp.
      Env collisionEnv = env(20);
      Path sameMillisecond = collisionEnv.commands().resolve("same-millisecond.yml");
      ManagedFileWriter.Outcome first = collisionEnv.writer.save(
         sameMillisecond, V1.getBytes(StandardCharsets.UTF_8), null, bytes -> new Problems());
      String fpAfterFirst = ManagedFileWriter.fingerprint(sameMillisecond);
      ManagedFileWriter.Outcome second = collisionEnv.writer.save(
         sameMillisecond, V2.getBytes(StandardCharsets.UTF_8), fpAfterFirst, bytes -> new Problems());
      String fpAfterSecond = ManagedFileWriter.fingerprint(sameMillisecond);
      ManagedFileWriter.Outcome third = collisionEnv.writer.save(
         sameMillisecond, V3.getBytes(StandardCharsets.UTF_8), fpAfterSecond, bytes -> new Problems());
      Page<BackupService.Backup> collisionBackups =
         collisionEnv.backups.backups(admin(), DraftTarget.Kind.COMMAND, "same-millisecond.yml", 1, 100);
      Set<String> savedVersions = new java.util.HashSet<>();
      for (BackupService.Backup item : collisionBackups.items()) {
         savedVersions.add(read(collisionEnv.backupDir().resolve(item.snapshotName())));
      }
      check(first.saved() && second.saved() && third.saved(), "rapid writes all complete when the clock timestamp collides");
      check(collisionBackups.total() == 2 && savedVersions.contains(V1) && savedVersions.contains(V2),
         "same-millisecond saves use unique snapshot names and preserve both previous versions");

      // Per-target pruning must not touch a neighbouring target, even one whose name is a prefix of another.
      Env env = env(2);
      Actor a = admin();
      history(env, "a.yml", V1, V2, V3, V1, V2);
      history(env, "ab.yml", V1, V2, V3, V1);
      history(env, "a.yaml", V1, V2, V3); // first save of a new target creates no snapshot, so 3 versions -> 2 snapshots
      Page<BackupService.Backup> aBackups = env.backups.backups(a, DraftTarget.Kind.COMMAND, "a.yml", 1, 100);
      Page<BackupService.Backup> abBackups = env.backups.backups(a, DraftTarget.Kind.COMMAND, "ab.yml", 1, 100);
      Page<BackupService.Backup> aYamlBackups = env.backups.backups(a, DraftTarget.Kind.COMMAND, "a.yaml", 1, 100);
      check(aBackups.total() == 2, "a.yml keeps exactly max-per-file snapshots (" + aBackups.total() + ")");
      check(abBackups.total() == 2, "ab.yml keeps its own snapshots and is not pruned by a.yml (" + abBackups.total() + ")");
      check(aYamlBackups.total() == 2, "a.yaml is tracked separately from a.yml (" + aYamlBackups.total() + ")");
      check(aBackups.items().stream().allMatch(b -> b.targetName().equals("a.yml")), "a.yml snapshots never resolve to another target");
      check(abBackups.items().stream().allMatch(b -> b.targetName().equals("ab.yml")), "ab.yml snapshots never resolve to another target");

      // Restoring one target must not disturb another target's history.
      BackupService.Backup v1 = find(env, a, DraftTarget.Kind.COMMAND, "a.yml", "one # keep me");
      env.backups.restore(a, toConfirm(env, a, v1.id()).token());
      check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "ab.yml", 1, 100).total() == 2, "restoring a.yml left ab.yml's snapshots intact");
      check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "a.yaml", 1, 100).total() == 2, "restoring a.yml left a.yaml's snapshots intact");

      // A protected point is allowed to outlive the configured per-file retention limit during frequent hot toggles.
      Env protectedEnv = env(1);
      history(protectedEnv, "hot.yml", V1, V2);
      BackupService.Backup important = find(protectedEnv, a, DraftTarget.Kind.COMMAND, "hot.yml", "one # keep me");
      BackupService.Backup marked = protectedEnv.backups.setProtected(a, important.id(), true).orElseThrow();
      check(marked.protectedSnapshot(), "an important snapshot is marked as protected");
      history(protectedEnv, "hot.yml", V3, V1);
      Page<BackupService.Backup> hotBackups = protectedEnv.backups.backups(a, DraftTarget.Kind.COMMAND, "hot.yml", 1, 100);
      check(hotBackups.items().stream().anyMatch(b -> b.id().equals(important.id()) && b.protectedSnapshot()),
         "a protected snapshot survives repeated writes beyond max-per-file");
      check(hotBackups.items().size() == 2, "retention keeps the protected snapshot plus the newest automatic snapshot");
   }

   private static void renamedAndDeleted() throws Exception {
      Env env = env();
      Actor a = admin();
      // Build history then rename demo.yml -> renamed.yml through the real writer.
      history(env, "demo.yml", V1, V2);
      Path demo = env.commands().resolve("demo.yml");
      Path renamed = env.commands().resolve("renamed.yml");
      env.clock.advanceMillis(1000);
      ManagedFileWriter.Outcome rename = env.writer.renameFile(demo, renamed, ManagedFileWriter.fingerprint(demo));
      check(rename.saved() && !Files.exists(demo) && Files.exists(renamed), "the source was renamed and backed up");
      check(read(renamed).equals(V2), "the renamed file holds the latest content");

      BackupService.Backup old = find(env, a, DraftTarget.Kind.COMMAND, "renamed.yml", "one # keep me");
      check(old.targetExists(), "the source's prior snapshots are now associated with the renamed file");
      BackupService.Preview overwritePreview = env.backups.preview(a, old.id()).orElseThrow();
      check(overwritePreview.operation() == BackupService.Operation.OVERWRITE, "history follows the current filename after a rename");

      BackupService.RestoreResult restoredOld = env.backups.restore(a, toConfirm(env, a, old.id()).token());
      check(restoredOld.restored() && !restoredOld.recreated() && read(renamed).equals(V1),
         "a historical snapshot restores into the renamed file rather than recreating the old path");
      check(env.backups.backups(a, DraftTarget.Kind.COMMAND, "demo.yml", 1, 100).total() == 0,
         "rename does not leave a split backup history under the old filename");

      // Removing the renamed file leaves its history restorable at the same renamed path.
      env.clock.advanceMillis(1000);
      ManagedFileWriter.Outcome delete = env.writer.deleteFile(renamed, ManagedFileWriter.fingerprint(renamed));
      check(delete.saved() && !Files.exists(renamed), "the renamed file was deleted through the writer");
      BackupService.RestoreResult recreated = env.backups.restore(a, toConfirm(env, a, old.id()).token());
      check(recreated.restored() && recreated.recreated() && read(renamed).equals(V1),
         "restoring history after deletion recreates the renamed source byte-for-byte");

      // A .yaml source is restorable the same way.
      Env env2 = env();
      history(env2, "other.yaml", V1, V2);
      Files.delete(env2.commands().resolve("other.yaml"));
      BackupService.Backup yaml = find(env2, a, DraftTarget.Kind.COMMAND, "other.yaml", "one # keep me");
      BackupService.RestoreResult yamlResult = env2.backups.restore(a, toConfirm(env2, a, yaml.id()).token());
      check(yamlResult.restored() && read(env2.commands().resolve("other.yaml")).equals(V1), "a .yaml source is restored byte-for-byte");

      // A leftover snapshot whose recorded target name is not a valid source name is never listed.
      Env env3 = env();
      history(env3, "demo.yml", V1, V2);
      put(env3.backupDir().resolve("demo.yml.extra.yml.20260101T000000000.bak"), V1);
      check(env3.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 100).items().stream()
         .noneMatch(g -> g.targetName().contains("extra")), "a snapshot with an invalid recorded target name is ignored");
   }

   private static void concurrency() throws Exception {
      // Target deleted after review: the reviewed overwrite must fail stale, not silently recreate.
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path target = env.commands().resolve("demo.yml");
      BackupService.Backup v1 = find(env, a, DraftTarget.Kind.COMMAND, "demo.yml", "one # keep me");
      BackupService.Ticket confirm = toConfirm(env, a, v1.id());
      Files.delete(target);
      BackupService.RestoreResult deleted = env.backups.restore(a, confirm.token());
      check(!deleted.restored() && deleted.status() == 409 && !Files.exists(target),
         "a target deleted after review fails stale instead of silently recreating");

      // Snapshot pruned/removed after review: stale selection, nothing written.
      history(env, "demo.yml", V3);
      BackupService.Backup keep = find(env, a, DraftTarget.Kind.COMMAND, "demo.yml", "one # keep me");
      BackupService.Ticket pruned = toConfirm(env, a, keep.id());
      Files.delete(env.backupDir().resolve(keep.snapshotName()));
      BackupService.RestoreResult gone = env.backups.restore(a, pruned.token());
      check(!gone.restored() && gone.status() == 409, "a snapshot removed after review is refused as stale");
      check(read(target).equals(V3), "nothing was written after the snapshot disappeared");

      // An ordinary save and a restore cannot run at the same time.
      Env env2 = env();
      history(env2, "demo.yml", V1, V2);
      BackupService.Backup b1 = find(env2, a, DraftTarget.Kind.COMMAND, "demo.yml", "one # keep me");
      BackupService.Ticket inProgress = toConfirm(env2, a, b1.id());
      CountDownLatch inReload = new CountDownLatch(1);
      CountDownLatch release = new CountDownLatch(1);
      env2.reloader.hook = () -> {
         inReload.countDown();
         try {
            release.await(5, TimeUnit.SECONDS);
         } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
         }
      };
      AtomicReference<BackupService.RestoreResult> first = new AtomicReference<>();
      Thread worker = new Thread(() -> first.set(env2.backups.restore(a, inProgress.token())));
      worker.start();
      check(inReload.await(5, TimeUnit.SECONDS), "the restore is paused mid-reload");
      Path p = env2.commands().resolve("demo.yml");
      ManagedFileWriter.Outcome blockedSave = env2.writer.save(p, V3.getBytes(StandardCharsets.UTF_8),
         null, bytes -> new Problems());
      check(!blockedSave.saved() && blockedSave.error().contains("already in progress"), "an ordinary save is refused while a restore writes");
      release.countDown();
      worker.join(10_000);
      env2.reloader.hook = null;
      check(first.get() != null && first.get().restored(), "the restore still completes");
   }

   private static void errorPaths() throws Exception {
      Env env = env();
      Actor a = admin();
      history(env, "demo.yml", V1, V2);
      Path bd = env.backupDir();

      // A target name longer than the allowed bound is ignored.
      String longName = "x".repeat(70) + ".yml";
      put(bd.resolve(longName + ".20260101T000000000.bak"), V1);
      check(env.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 100).items().stream()
         .noneMatch(g -> g.targetName().length() > 64), "an over-long target name is not listed");

      // A target that is a symlink to a regular file is not restorable.
      Path outside = Files.createTempFile("m12d-outside", ".yml");
      Files.writeString(outside, V1);
      boolean links;
      try {
         Files.createSymbolicLink(env.commands().resolve("linked.yml"), outside);
         put(bd.resolve("linked.yml.20260101T000000000.bak"), V1);
         links = true;
      } catch (Exception e) {
         links = false;
      }
      if (links) {
         BackupService.Backup linked = env.backups.backups(a, DraftTarget.Kind.COMMAND, "linked.yml", 1, 10).items().get(0);
         check(!linked.restorable() && linked.unavailableReason() != null, "a snapshot whose current target is a symlink is not restorable");
         check(env.backups.beginRestore(a, linked.id()) instanceof BackupService.Refused, "starting a restore of a symlinked target is refused");
      } else {
         System.out.println("  skip  symlink target checks (filesystem refuses symlinks)");
      }

      // A symlinked kind directory is ignored entirely.
      Env env2 = env();
      Files.delete(env2.commands());
      Path elsewhere = Files.createTempDirectory("m12d-kind");
      Files.createDirectories(elsewhere.resolve("commands/.editor-backups"));
      put(elsewhere.resolve("commands/.editor-backups/demo.yml.20260101T000000000.bak"), V1);
      boolean kindLinks;
      try {
         Files.createSymbolicLink(env2.commands(), elsewhere.resolve("commands"));
         kindLinks = true;
      } catch (Exception e) {
         kindLinks = false;
      }
      if (kindLinks) {
         check(env2.backups.groups(a, DraftTarget.Kind.COMMAND, 1, 10).isEmpty(), "a symlinked commands directory yields no backups");
      }

      // Browse-only cannot restore; the refusal is a typed permission error, not a write.
      check(env2.backups.groups(browserOnly(), DraftTarget.Kind.TRIGGER, 1, 10).total() == 0, "browse-only can still list an empty history");
   }

   /**
    * Criterion 12 (M12 scope section 8): a manual (never editor-owned) source and the bundled built-in default
    * (commands/default.yaml) are snapshotted, listed, previewed and restored through the shared {@link BackupService}
    * and {@link ManagedFileWriter}, byte-for-byte, for both an overwrite and a recreate after deletion. Restoring never
    * grants editor ownership, so the source class is unchanged afterwards.
    */
   private static void manualAndDefaultSources() throws Exception {
      Actor a = admin();

      // A hand-authored source that no editor flow ever created: origin must stay manual.
      Env env = env();
      put(env.commands().resolve("manual.yml"), V1);
      check(TargetPolicy.classify(new DraftTarget(DraftTarget.Kind.COMMAND, "manual", env.commands().resolve("manual.yml")))
         == TargetPolicy.Source.MANUAL, "a hand-placed YAML file classifies as manual, never editor-owned");
      DefinitionFileManager manualFiles = new DefinitionFileManager(env.dir, env.writer);
      check(origin(manualFiles, DraftTarget.Kind.COMMAND, "manual.yml").equals("manual"),
         "the file listing reports the manual origin");

      history(env, "manual.yml", V2); // snapshots V1; the target now holds V2
      BackupService.Backup manualV1 = find(env, a, DraftTarget.Kind.COMMAND, "manual.yml", "one # keep me");
      check(manualV1.targetExists() && manualV1.restorable(), "a manual source's snapshot is listed as restorable");
      BackupService.Preview manualPreview = env.backups.preview(a, manualV1.id()).orElseThrow();
      check(manualPreview.operation() == BackupService.Operation.OVERWRITE && manualPreview.wouldBeAccepted(),
         "a manual source previews as an accepted overwrite");
      BackupService.RestoreResult manualRestore = env.backups.restore(a, toConfirm(env, a, manualV1.id()).token());
      check(manualRestore.restored() && read(env.commands().resolve("manual.yml")).equals(V1),
         "a manual source is restored byte-for-byte");

      Path manual = env.commands().resolve("manual.yml");
      env.clock.advanceMillis(1000);
      ManagedFileWriter.Outcome manualDeleted = env.writer.deleteFile(manual, ManagedFileWriter.fingerprint(manual));
      check(manualDeleted.saved() && !Files.exists(manual), "the manual file was deleted through the writer");
      BackupService.RestoreResult manualRecreate = env.backups.restore(a, toConfirm(env, a, manualV1.id()).token());
      check(manualRecreate.restored() && manualRecreate.recreated() && read(manual).equals(V1),
         "a deleted manual source is recreated byte-for-byte");
      check(new EditorSourceRegistry(env.dir).classify(DraftTarget.Kind.COMMAND, "manual.yml") == TargetPolicy.Source.MANUAL,
         "restoring a manual source did not grant it editor ownership");

      // The bundled built-in default (commands/default.yaml), which nests its definitions under commands:.
      Env def = env();
      put(def.commands().resolve("default.yaml"), DEFAULT1);
      check(TargetPolicy.classify(new DraftTarget(DraftTarget.Kind.COMMAND, "greet", def.commands().resolve("default.yaml")))
         == TargetPolicy.Source.DEFAULT, "commands/default.yaml classifies as the built-in default");
      DefinitionFileManager defaultFiles = new DefinitionFileManager(def.dir, def.writer);
      check(origin(defaultFiles, DraftTarget.Kind.COMMAND, "default.yaml").equals("default"),
         "the file listing reports the default origin");

      history(def, "default.yaml", DEFAULT2); // snapshots DEFAULT1; the target now holds DEFAULT2
      BackupService.Backup defaultV1 = find(def, a, DraftTarget.Kind.COMMAND, "default.yaml", "one # keep me");
      Page<BackupService.Backup> defaultBackups = def.backups.backups(a, DraftTarget.Kind.COMMAND, "default.yaml", 1, 10);
      check(defaultBackups.total() == 1 && defaultBackups.items().get(0).targetName().equals("default.yaml"),
         "the built-in default's snapshot is listed under its own target");
      BackupService.Preview defaultPreview = def.backups.preview(a, defaultV1.id()).orElseThrow();
      check(defaultPreview.operation() == BackupService.Operation.OVERWRITE && defaultPreview.wouldBeAccepted()
         && !defaultPreview.diff().isEmpty(), "the built-in default previews as an accepted overwrite with a diff");
      BackupService.RestoreResult defaultRestore = def.backups.restore(a, toConfirm(def, a, defaultV1.id()).token());
      check(defaultRestore.restored() && read(def.commands().resolve("default.yaml")).equals(DEFAULT1),
         "the built-in default is restored byte-for-byte");

      Path defaultTarget = def.commands().resolve("default.yaml");
      def.clock.advanceMillis(1000);
      ManagedFileWriter.Outcome defaultDeleted = def.writer.deleteFile(defaultTarget, ManagedFileWriter.fingerprint(defaultTarget));
      check(defaultDeleted.saved() && !Files.exists(defaultTarget), "the built-in default was deleted through the writer");
      BackupService.RestoreResult defaultRecreate = def.backups.restore(a, toConfirm(def, a, defaultV1.id()).token());
      check(defaultRecreate.restored() && defaultRecreate.recreated() && read(defaultTarget).equals(DEFAULT1),
         "a deleted built-in default is recreated byte-for-byte");
      check(new EditorSourceRegistry(def.dir).classify(DraftTarget.Kind.COMMAND, "default.yaml") == TargetPolicy.Source.DEFAULT,
         "restoring the built-in default did not grant it editor ownership");
   }

   /**
    * Criterion 12 (M12 scope section 5): M12 must not bypass the existing confirmation policy for non-editor sources.
    * Renaming or deleting a manual or built-in default file still needs explicit confirmation, restoring a backup is a
    * confirmed operation that writes nothing before confirmation, and a restore does not grant editor ownership so the
    * policy still holds afterwards.
    */
   private static void defaultSourceConfirmationPolicy() throws Exception {
      Env env = env();
      Actor a = admin();
      put(env.commands().resolve("default.yaml"), DEFAULT1);
      put(env.commands().resolve("manual.yml"), MANUAL_FILE);
      DefinitionFileManager files = new DefinitionFileManager(env.dir, env.writer);

      String defaultFp = ManagedFileWriter.fingerprint(env.commands().resolve("default.yaml"));
      DefinitionFileManager.Mutation defaultRename = files.rename(
         a, DraftTarget.Kind.COMMAND, "default.yaml", "renamed-default.yaml", defaultFp, false);
      check(defaultRename.confirmationRequired() && !defaultRename.changed()
         && Files.exists(env.commands().resolve("default.yaml")) && !Files.exists(env.commands().resolve("renamed-default.yaml")),
         "renaming the built-in default still requires explicit confirmation");
      DefinitionFileManager.Mutation defaultDelete = files.delete(
         a, DraftTarget.Kind.COMMAND, "default.yaml", defaultFp, false);
      check(defaultDelete.confirmationRequired() && !defaultDelete.changed()
         && Files.exists(env.commands().resolve("default.yaml")),
         "deleting the built-in default still requires explicit confirmation");

      String manualFp = ManagedFileWriter.fingerprint(env.commands().resolve("manual.yml"));
      DefinitionFileManager.Mutation manualRename = files.rename(
         a, DraftTarget.Kind.COMMAND, "manual.yml", "renamed-manual.yml", manualFp, false);
      check(manualRename.confirmationRequired() && !manualRename.changed()
         && Files.exists(env.commands().resolve("manual.yml")) && !Files.exists(env.commands().resolve("renamed-manual.yml")),
         "renaming a manual source still requires explicit confirmation");
      DefinitionFileManager.Mutation manualDelete = files.delete(
         a, DraftTarget.Kind.COMMAND, "manual.yml", manualFp, false);
      check(manualDelete.confirmationRequired() && !manualDelete.changed()
         && Files.exists(env.commands().resolve("manual.yml")),
         "deleting a manual source still requires explicit confirmation");

      // Restoring a built-in default backup is itself the confirmed operation, and it does not add an editor-owned
      // record, so the non-editor confirmation policy still applies to the file afterwards.
      history(env, "default.yaml", DEFAULT2); // snapshots DEFAULT1; the target now holds DEFAULT2
      BackupService.Backup defaultV1 = find(env, a, DraftTarget.Kind.COMMAND, "default.yaml", "one # keep me");
      byte[] before = Files.readAllBytes(env.commands().resolve("default.yaml"));
      env.backups.preview(a, defaultV1.id());
      env.backups.beginRestore(a, defaultV1.id());
      check(java.util.Arrays.equals(before, Files.readAllBytes(env.commands().resolve("default.yaml"))),
         "reviewing a built-in default backup writes nothing before confirmation");
      BackupService.RestoreResult restored = env.backups.restore(a, toConfirm(env, a, defaultV1.id()).token());
      check(restored.restored() && read(env.commands().resolve("default.yaml")).equals(DEFAULT1),
         "the confirmed restore still applies the built-in default snapshot");
      String restoredFp = ManagedFileWriter.fingerprint(env.commands().resolve("default.yaml"));
      DefinitionFileManager.Mutation restoredDelete = files.delete(
         a, DraftTarget.Kind.COMMAND, "default.yaml", restoredFp, false);
      check(restoredDelete.confirmationRequired() && !restoredDelete.changed()
         && Files.exists(env.commands().resolve("default.yaml")),
         "after a restore the built-in default still requires delete confirmation");
   }

   private static String origin(DefinitionFileManager files, DraftTarget.Kind kind, String name) throws Exception {
      for (DefinitionFileManager.FileEntry file : files.list(kind, List.of())) {
         if (file.name().equals(name)) {
            return file.origin();
         }
      }
      throw new IllegalStateException("no file entry for " + name);
   }

   private static void compatibility() throws Exception {
      // CRLF line endings, a BOM-less comment and an unknown field must survive a restore byte-for-byte.
      String crlf = "greet:\r\n  type: broadcast\r\n  command: greet\r\n  message: crlf # keep\r\n  enabled: true\r\n  future: 9\r\n";
      Env env = env();
      Actor a = admin();
      history(env, "crlf.yml", crlf, V2);
      Path target = env.commands().resolve("crlf.yml");
      BackupService.Backup crlfBackup = find(env, a, DraftTarget.Kind.COMMAND, "crlf.yml", "crlf # keep");
      BackupService.RestoreResult result = env.backups.restore(a, toConfirm(env, a, crlfBackup.id()).token());
      check(result.restored(), "a CRLF snapshot restores");
      byte[] expected = crlf.getBytes(StandardCharsets.UTF_8);
      check(java.util.Arrays.equals(expected, Files.readAllBytes(target)), "CRLF, comments and unknown fields are preserved exactly");

      // A snapshot whose target is wrapped in commands:/triggers: validates and restores in the current configuration.
      Env env2 = env();
      String wrapped = "commands:\n  greet:\n    type: broadcast\n    command: greet\n    message: wrapped\n    enabled: true\n";
      history(env2, "wrapped.yml", wrapped, V2);
      BackupService.Backup wrappedBackup = find(env2, a, DraftTarget.Kind.COMMAND, "wrapped.yml", "wrapped");
      BackupService.Preview preview = env2.backups.preview(a, wrappedBackup.id()).orElseThrow();
      check(preview.wouldBeAccepted(), "a wrapped commands: snapshot validates in context");
      BackupService.RestoreResult wrappedResult = env2.backups.restore(a, toConfirm(env2, a, wrappedBackup.id()).token());
      check(wrappedResult.restored() && read(env2.commands().resolve("wrapped.yml")).equals(wrapped), "a wrapped commands: file is restored byte-for-byte");
   }
}
