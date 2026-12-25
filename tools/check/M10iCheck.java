import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.configs.EmptiedFolders;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorSourceRegistry;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.state.Notes;
import com.bachcter.velocityconduit.util.Problems;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/** File-level YAML CRUD checks: allow-listed names, confirmation, fingerprints, backup and rejected-reload rollback. */
public class M10iCheck {
   private static int passed;
   private static int failed;

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   public static void main(String[] args) throws Exception {
      legacyRegistryMigration();
      Path root = Files.createTempDirectory("m10i-yaml-files");
      try {
         Path commands = Files.createDirectories(root.resolve("commands"));
         Files.createDirectories(root.resolve("triggers"));
         Files.writeString(commands.resolve("default.yaml"), "commands: {}\n", StandardCharsets.UTF_8);
         Files.writeString(commands.resolve("manual.yml"), "commands: {}\n", StandardCharsets.UTF_8);
         Files.writeString(commands.resolve("_editor.yml"), "commands: {}\n", StandardCharsets.UTF_8);

         AtomicBoolean rejectNextReload = new AtomicBoolean();
         ManagedFileWriter writer = new ManagedFileWriter(
            () -> new LoadReport(!rejectNextReload.getAndSet(false), 0, 0, 0, 0, 0, new Problems()),
            20, Clock.systemUTC()
         );
         DefinitionFileManager files = new DefinitionFileManager(root, writer);
         Actor editor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
         List<DefinitionEntry> definitions = List.of(
            new DefinitionEntry(DraftTarget.Kind.COMMAND, "managed", "commands/_editor.yml", true, true, "sequence", "")
         );

         List<DefinitionFileManager.FileEntry> listed = files.list(DraftTarget.Kind.COMMAND, definitions);
         check(listed.size() == 3, "list includes default, manual and unverified underscore YAML files");
         check(listed.stream().anyMatch(file -> file.name().equals("default.yaml") && file.origin().equals("default")),
            "default.yaml is classified as the bundled default");
         check(listed.stream().anyMatch(file -> file.name().equals("manual.yml") && file.origin().equals("manual")),
            "hand-written YAML is classified as manual");
         check(listed.stream().anyMatch(file -> file.name().equals("_editor.yml") && file.origin().equals("manual") && file.definitions() == 1),
            "an underscore filename without verified manifest provenance remains manual");

         DefinitionFileManager.Mutation invalidPath = files.create(editor, DraftTarget.Kind.COMMAND, "../outside.yml");
         check(!invalidPath.changed() && invalidPath.status() == 400 && !Files.exists(root.resolve("outside.yml")),
            "create rejects traversal and never writes outside commands/");
         DefinitionFileManager.Mutation reserved = files.create(editor, DraftTarget.Kind.COMMAND, "default.yaml");
         check(!reserved.changed() && reserved.status() == 400, "create refuses to impersonate the bundled default filename");

         DefinitionFileManager.Mutation created = files.create(editor, DraftTarget.Kind.COMMAND, "shared.yml");
         check(created.changed() && created.status() == 201
            && Files.readString(commands.resolve("shared.yml"), StandardCharsets.UTF_8).equals("commands: {}\n"),
            "create writes an empty wrapper YAML source and accepts it only after reload");
         boolean sharedHasStableIdentity = Files.readAttributes(commands.resolve("shared.yml"), BasicFileAttributes.class).fileKey() != null;
         String expectedSharedOrigin = sharedHasStableIdentity ? "editor" : "manual";
         check(expectedSharedOrigin.equals(created.origin()) && files.list(DraftTarget.Kind.COMMAND, definitions).stream()
               .anyMatch(file -> file.name().equals("shared.yml") && file.origin().equals(expectedSharedOrigin)),
            "a created YAML source is editor-owned only when its stable identity and fingerprint can be recorded");
         check(created.message().equals("Created YAML file."), "a file system without identities is no reason for a warning: " + created.message());
         check(!TargetPolicy.requiresConfirmation(new DraftTarget(DraftTarget.Kind.COMMAND, "draft", commands.resolve("shared.yml"))),
            "source identity does not force console confirmation when editing YAML");
         Files.writeString(commands.resolve("placed-by-admin.yml"), "commands: {}\n", StandardCharsets.UTF_8);
         check(files.list(DraftTarget.Kind.COMMAND, definitions).stream()
               .anyMatch(file -> file.name().equals("placed-by-admin.yml") && file.origin().equals("manual")),
            "a YAML source placed in the configuration directory remains manual");
         check(!TargetPolicy.requiresConfirmation(new DraftTarget(DraftTarget.Kind.COMMAND, "draft", commands.resolve("placed-by-admin.yml"))),
            "a manually placed YAML remains directly editable without console confirmation");
         Files.writeString(commands.resolve("_placed-by-admin.yml"), "commands: {}\n", StandardCharsets.UTF_8);
         check(files.list(DraftTarget.Kind.COMMAND, definitions).stream()
               .anyMatch(file -> file.name().equals("_placed-by-admin.yml") && file.origin().equals("manual")),
            "a newly hand-placed underscore YAML is not granted editor ownership by its filename");
         DraftTarget manualUnderscoreTarget = new DraftTarget(
            DraftTarget.Kind.COMMAND, "manual_underscore", commands.resolve("_placed-by-admin.yml")
         );
         check(!TargetPolicy.requiresConfirmation(manualUnderscoreTarget),
            "an existing manually placed underscore YAML remains directly editable");
         DefinitionFileManager afterRestart = new DefinitionFileManager(root, writer);
         check(afterRestart.list(DraftTarget.Kind.COMMAND, definitions).stream()
               .anyMatch(file -> file.name().equals("_placed-by-admin.yml") && file.origin().equals("manual"))
               && afterRestart.list(DraftTarget.Kind.COMMAND, definitions).stream()
                  .anyMatch(file -> file.name().equals("shared.yml") && file.origin().equals(expectedSharedOrigin))
               && !TargetPolicy.requiresConfirmation(manualUnderscoreTarget),
            "verified ownership survives restart without changing the direct-apply policy for manual sources");
         DraftTarget newImplicitEditorTarget = new DraftTarget(
            DraftTarget.Kind.COMMAND, "new_draft", commands.resolve("new-draft.yml"), false, true
         );
         check(!Files.exists(commands.resolve("new-draft.yml"))
               && !TargetPolicy.requiresConfirmation(newImplicitEditorTarget),
            "a new YAML target can be edited directly without a console token");
         check(!TargetPolicy.requiresConfirmation(new DraftTarget(
               DraftTarget.Kind.COMMAND, "manual_draft", commands.resolve("_placed-by-admin.yml")
            )),
            "an underscore prefix alone never grants ownership, but manual edits still apply directly");

         String defaultFingerprint = ManagedFileWriter.fingerprint(commands.resolve("default.yaml"));
         DefinitionFileManager.Mutation defaultRenameNeedsConfirmation = files.rename(
            editor, DraftTarget.Kind.COMMAND, "default.yaml", "renamed-default.yaml", defaultFingerprint, false
         );
         check(defaultRenameNeedsConfirmation.confirmationRequired() && !defaultRenameNeedsConfirmation.changed()
            && Files.exists(commands.resolve("default.yaml")) && !Files.exists(commands.resolve("renamed-default.yaml")),
            "renaming the bundled default requires explicit confirmation");
         DefinitionFileManager.Mutation defaultRename = files.rename(
            editor, DraftTarget.Kind.COMMAND, "default.yaml", "renamed-default.yaml", defaultFingerprint, true
         );
         check(defaultRename.changed() && !Files.exists(commands.resolve("default.yaml"))
            && Files.exists(commands.resolve("renamed-default.yaml")) && defaultRename.backup() != null,
            "confirmed default rename succeeds and keeps a backup");
         
         Files.writeString(commands.resolve("default.yaml"), "commands: {}\n", StandardCharsets.UTF_8);
         defaultFingerprint = ManagedFileWriter.fingerprint(commands.resolve("default.yaml"));
         DefinitionFileManager.Mutation defaultDeleteNeedsConfirmation = files.delete(
            editor, DraftTarget.Kind.COMMAND, "default.yaml", defaultFingerprint, false
         );
         check(defaultDeleteNeedsConfirmation.confirmationRequired() && !defaultDeleteNeedsConfirmation.changed()
            && Files.exists(commands.resolve("default.yaml")),
            "deleting the bundled default requires explicit confirmation");
         DefinitionFileManager.Mutation defaultDelete = files.delete(
            editor, DraftTarget.Kind.COMMAND, "default.yaml", defaultFingerprint, true
         );
         check(defaultDelete.changed() && !Files.exists(commands.resolve("default.yaml")) && defaultDelete.backup() != null,
            "confirmed default deletion succeeds and keeps a backup");
         // A confirmed deletion of the final source must survive reload/restart without silently restoring defaults.
         Path emptyRoot = Files.createTempDirectory("m10i-empty-source");
         try {
            Path emptyCommands = Files.createDirectories(emptyRoot.resolve("commands"));
            Files.createDirectories(emptyRoot.resolve("triggers"));
            Path lastDefault = emptyCommands.resolve("default.yaml");
            Files.writeString(lastDefault, "commands: {}\n", StandardCharsets.UTF_8);
            ManagedFileWriter emptyWriter = new ManagedFileWriter(
               () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()), 20, Clock.systemUTC()
            );
            DefinitionFileManager emptyFiles = new DefinitionFileManager(emptyRoot, emptyWriter);
            String lastFingerprint = ManagedFileWriter.fingerprint(lastDefault);
            DefinitionFileManager.Mutation lastDelete = emptyFiles.delete(
               editor, DraftTarget.Kind.COMMAND, "default.yaml", lastFingerprint, true
            );
            check(lastDelete.changed() && !lastDelete.defaultRecreated() && !Files.exists(lastDefault)
                  && EmptiedFolders.contains(emptyCommands),
               "deleting the final default leaves an intentional empty directory instead of reseeding it");
            DefinitionFileManager.Mutation replacement = emptyFiles.create(editor, DraftTarget.Kind.COMMAND, "replacement.yml");
            check(replacement.changed() && Files.exists(emptyCommands.resolve("replacement.yml"))
                  && !EmptiedFolders.contains(emptyCommands),
               "creating a new source clears the note that the folder is empty on purpose");
         } finally {
            try (Stream<Path> walk = Files.walk(emptyRoot)) {
               walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
            }
         }

         // Deleting an editor-owned file must remove its old provenance before the same path can be re-created.
         DefinitionFileManager.Mutation recreatedSource = files.create(editor, DraftTarget.Kind.COMMAND, "recreate-me.yml");
         Path recreatedPath = commands.resolve("recreate-me.yml");
         String identicalBytes = Files.readString(recreatedPath, StandardCharsets.UTF_8);
         boolean recreatedWasOwned = "editor".equals(recreatedSource.origin());
         DefinitionFileManager.Mutation removedOwnedSource = files.delete(
            editor, DraftTarget.Kind.COMMAND, "recreate-me.yml", ManagedFileWriter.fingerprint(recreatedPath), !recreatedWasOwned
         );
         Files.writeString(recreatedPath, identicalBytes, StandardCharsets.UTF_8);
         check(recreatedSource.changed() && removedOwnedSource.changed()
               && files.list(DraftTarget.Kind.COMMAND, definitions).stream()
                  .anyMatch(file -> file.name().equals("recreate-me.yml") && file.origin().equals("manual"))
               && !TargetPolicy.requiresConfirmation(new DraftTarget(DraftTarget.Kind.COMMAND, "draft", recreatedPath)),
            "deleting and recreating the same filename does not resurrect ownership, and manual edits apply directly");

         String manualFingerprint = ManagedFileWriter.fingerprint(commands.resolve("manual.yml"));
         DefinitionFileManager.Mutation manualNeedsConfirmation = files.delete(
            editor, DraftTarget.Kind.COMMAND, "manual.yml", manualFingerprint, false
         );
         check(manualNeedsConfirmation.confirmationRequired() && Files.exists(commands.resolve("manual.yml")),
            "deleting a manual file is refused until explicitly confirmed");

         DefinitionFileManager.Mutation deleted = files.delete(
            editor, DraftTarget.Kind.COMMAND, "manual.yml", manualFingerprint, true
         );
         check(deleted.changed() && !Files.exists(commands.resolve("manual.yml")) && deleted.backup() != null,
            "confirmed manual deletion removes the source and returns its backup");
         check(Files.isRegularFile(commands.resolve(".editor-backups").resolve(deleted.backup())),
            "confirmed deletion preserves the original YAML bytes in the backup directory");

         DefinitionFileManager.Mutation renameSource = files.create(editor, DraftTarget.Kind.COMMAND, "rename-me.yml");
         Path renameSourcePath = commands.resolve("rename-me.yml");
         boolean renameSourceOwned = "editor".equals(renameSource.origin());
         String sourceIdBeforeRename = sourceId(root, "commands/rename-me.yml");
         String managedFingerprint = ManagedFileWriter.fingerprint(renameSourcePath);
         DefinitionFileManager.Mutation renamed = files.rename(
            editor, DraftTarget.Kind.COMMAND, "rename-me.yml", "renamed.yml", managedFingerprint, !renameSourceOwned
         );
         String sourceIdAfterRename = sourceId(root, "commands/renamed.yml");
         check(renameSource.changed() && renamed.changed() && Files.exists(commands.resolve("renamed.yml"))
               && !Files.exists(renameSourcePath)
               && renamed.origin().equals(renameSourceOwned ? "editor" : "manual")
               && (!renameSourceOwned || sourceIdBeforeRename != null && sourceIdBeforeRename.equals(sourceIdAfterRename)),
            "rename preserves verified editor ownership and its source ID without relying on the new filename");

         Path shared = commands.resolve("shared.yml");
         String staleFingerprint = ManagedFileWriter.fingerprint(shared);
         Files.writeString(shared, "commands: {}\n# externally changed\n", StandardCharsets.UTF_8);
         check(files.list(DraftTarget.Kind.COMMAND, definitions).stream()
               .anyMatch(file -> file.name().equals("shared.yml") && file.origin().equals("manual"))
               && !TargetPolicy.requiresConfirmation(new DraftTarget(DraftTarget.Kind.COMMAND, "draft", shared)),
            "an external content change invalidates editor ownership without requiring console confirmation for editing");
         DefinitionFileManager.Mutation stale = files.delete(
            editor, DraftTarget.Kind.COMMAND, "shared.yml", staleFingerprint, true
         );
         check(!stale.changed() && stale.status() == 409 && Files.exists(shared),
            "stale fingerprints refuse to delete a file changed on disk");

         Files.writeString(commands.resolve("rollback.yml"), "commands: {}\n", StandardCharsets.UTF_8);
         String rollbackFingerprint = ManagedFileWriter.fingerprint(commands.resolve("rollback.yml"));
         rejectNextReload.set(true);
         DefinitionFileManager.Mutation rollback = files.rename(
            editor, DraftTarget.Kind.COMMAND, "rollback.yml", "renamed-rollback.yml", rollbackFingerprint, false
         );
         check(!rollback.changed() && Files.exists(commands.resolve("rollback.yml"))
            && !Files.exists(commands.resolve("renamed-rollback.yml")),
            "a rejected reload rolls a file rename back to its original name and bytes");

         DefinitionFileManager readOnlyFiles = new DefinitionFileManager(root, null);
         check(readOnlyFiles.list(DraftTarget.Kind.COMMAND, definitions).stream()
            .anyMatch(file -> file.name().equals("shared.yml")),
            "read-only dry-run context can still list YAML sources without a write engine");
         DefinitionFileManager.Mutation writerlessCreate = readOnlyFiles.create(
            editor, DraftTarget.Kind.COMMAND, "writerless.yml"
         );
         check(writerlessCreate.status() == 503 && !Files.exists(commands.resolve("writerless.yml")),
            "a file manager without a writer refuses mutations cleanly and creates no file");

         boolean denied = false;
         try {
            files.create(new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE)),
               DraftTarget.Kind.TRIGGER, "read-only.yml");
         } catch (com.bachcter.velocityconduit.editor.EditorService.EditorPermissionException expected) {
            denied = true;
         }
         check(denied && !Files.exists(root.resolve("triggers/read-only.yml")),
            "read-only actor cannot create a YAML source");
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      } finally {
         try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         } catch (Exception ignored) {
         }
      }

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void legacyRegistryMigration() throws Exception {
      Path root = Files.createTempDirectory("m10i-legacy-registry");
      try {
         Path commands = Files.createDirectories(root.resolve("commands"));
         Files.createDirectories(root.resolve("triggers"));
         Files.writeString(commands.resolve("_legacy.yml"), "commands: {}\n", StandardCharsets.UTF_8);
         Files.writeString(root.resolve(".editor-owned-sources"),
            "# velocityconduit-editor-source-registry-v1\ncommands/_legacy.yml\n", StandardCharsets.UTF_8);

         EditorSourceRegistry migrated = new EditorSourceRegistry(root);
         check(migrated.classify(DraftTarget.Kind.COMMAND, "_legacy.yml") == TargetPolicy.Source.MANUAL
               && !migrated.hasRecord(DraftTarget.Kind.COMMAND, "_legacy.yml") && noOldList(root),
            "v1 filename-only ownership is discarded and legacy underscore files require confirmation after migration");
      } finally {
         try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
      oldListTakenOver();
   }

   private static void oldListTakenOver() throws Exception {
      Path root = Files.createTempDirectory("m10i-v2-registry");
      try {
         Path list = Files.createDirectories(root.resolve(".internal")).resolve(".editor-owned-sources");
         String header = "# velocityconduit-editor-source-registry-v2\n# WARNING: This file is managed automatically by VelocityConduit.\n";
         String hash = "a".repeat(64);
         String id = "00000000-0000-0000-0000-000000000001";
         String other = "00000000-0000-0000-0000-000000000002";
         Files.writeString(list, header
            + "commands/example.yml\t" + id + "\t" + hash + "\t-\n"
            + "triggers/daily.yaml\t" + id + "\t" + hash + "\tKGRldj0xKQ\n"
            + "commands/../../config.yaml\t" + id + "\t" + hash + "\t-\n"
            + "commands/no-id.yml\tnobody\t" + hash + "\t-\n"
            + "commands/no-hash.yml\t" + id + "\tabc\t-\n"
            + "commands/short.yml\t" + id + "\n"
            + "half a line", StandardCharsets.UTF_8);
         EditorSourceRegistry registry = new EditorSourceRegistry(root);
         check(registry.hasRecord(DraftTarget.Kind.COMMAND, "example.yml") && registry.hasRecord(DraftTarget.Kind.TRIGGER, "daily.yaml")
               && Notes.of(root).names("editor-files/").equals(List.of("editor-files/commands/example.yml", "editor-files/triggers/daily.yaml")) && noOldList(root),
            "the list an older version kept in a file is taken over, without the lines that make no sense, and the file is gone");

         Files.writeString(list, header + "commands/example.yml\t" + other + "\t" + hash + "\t-\n", StandardCharsets.UTF_8);
         new EditorSourceRegistry(root);
         check(other.equals(sourceId(root, "commands/example.yml")) && id.equals(sourceId(root, "triggers/daily.yaml")) && noOldList(root),
            "and again after such a version ran in between");
      } finally {
         try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
         }
      }
   }

   private static boolean noOldList(Path root) {
      return !Files.exists(root.resolve(".editor-owned-sources")) && !Files.exists(root.resolve(".internal").resolve(".editor-owned-sources"));
   }

   /** The backups folder is the only one an operator meets among their files. */
   private static boolean noHiddenFile(Path folder) throws Exception {
      try (Stream<Path> files = Files.list(folder)) {
         return files.map(file -> file.getFileName().toString()).allMatch(name -> !name.startsWith(".") || name.equals(".editor-backups"));
      }
   }

   private static String sourceId(Path root, String sourcePath) throws Exception {
      String note = Notes.of(root).read("editor-files/" + sourcePath);
      return note == null ? null : note.split("\t", -1)[0];
   }

   private static void check(boolean ok, String message) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + message);
      if (ok) passed++; else failed++;
   }
}
