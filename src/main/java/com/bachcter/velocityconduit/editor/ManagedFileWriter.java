package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.util.Problems;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;
import java.util.stream.Stream;

/**
 * The safe write protocol of M8a design §5.4. Every save performs the same steps, in this order:
 *
 * <ol>
 *   <li>stale check: the file on disk must still match the fingerprint the draft was opened against;
 *   <li>dry validation of the exact bytes through the real parsers (provided by {@link Validator});
 *   <li>backup of the current file into {@code .editor-backups/};
 *   <li>write to a temp file, fsync, atomic replace;
 *   <li>the existing {@code reload()};
 *   <li>if the reload was rejected, restore the backup (or delete a new file) and reload again.
 * </ol>
 *
 * <p>Because validation runs before the disk is touched, a failed validation leaves both the saved file and the
 * active configuration unchanged. Because the reload is the final authority, a race between validation and the
 * write is still caught and rolled back.
 */
public final class ManagedFileWriter {
   /** Re-runs the real loader. In production this is {@code CommandsManager::reload}. */
   @FunctionalInterface
   public interface Reloader {
      LoadReport reload();
   }

   /** Validates the exact bytes about to be written. Errors block the save. */
   @FunctionalInterface
   public interface Validator {
      Problems validate(byte[] bytes);
   }

   private record BackupHistoryMigration(String backupName, com.bachcter.velocityconduit.i18n.Text warning) {
   }

   /**
    * @param saved   true when the file was written and the reload accepted it
    * @param backup  the backup file name (inside {@code .editor-backups/}) or null when there was nothing to back up
    * @param problems the validation problems, empty when validation was not reached
    * @param report   the reload report, null when the save stopped before reloading
    * @param error    a human-readable reason when {@code saved} is false
    */
   public record Outcome(
      boolean saved, String backup, Problems problems, LoadReport report, String error, String warning,
      com.bachcter.velocityconduit.i18n.Text errorText, com.bachcter.velocityconduit.i18n.Text warningText
   ) {
      /**
       * {@code error} and {@code warning} stay the English text (callers compare them); {@code errorText} and
       * {@code warningText} let an interface translate them.
       */
      public Outcome(boolean saved, String backup, Problems problems, LoadReport report, String error, String warning) {
         this(saved, backup, problems, report, error, warning, error == null ? null : com.bachcter.velocityconduit.i18n.Text.raw(error),
            warning == null ? null : com.bachcter.velocityconduit.i18n.Text.raw(warning));
      }

      public Outcome(boolean saved, String backup, Problems problems, LoadReport report, String error, String warning, com.bachcter.velocityconduit.i18n.Text errorText) {
         this(saved, backup, problems, report, error, warning, errorText, warning == null ? null : com.bachcter.velocityconduit.i18n.Text.raw(warning));
      }

      /** A saved outcome with a translatable post-save warning (null for none). */
      public static Outcome savedWithWarning(String backup, LoadReport report, com.bachcter.velocityconduit.i18n.Text warning) {
         return new Outcome(true, backup, new Problems(), report, null, warning == null ? null : warning.english(), null, warning);
      }

      /** Backwards-compatible constructor for ordinary success/failure outcomes without a post-save warning. */
      public Outcome(boolean saved, String backup, Problems problems, LoadReport report, String error) {
         this(saved, backup, problems, report, error, null);
      }

      public Outcome(boolean saved, String backup, Problems problems, LoadReport report, com.bachcter.velocityconduit.i18n.Text error) {
         this(saved, backup, problems, report, error.english(), null, error);
      }

      public static Outcome failure(com.bachcter.velocityconduit.i18n.Text error) {
         return new Outcome(false, null, new Problems(), null, error);
      }

      public static Outcome failure(String error) {
         return new Outcome(false, null, new Problems(), null, error, null);
      }
   }

   private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS");
   private static final String BACKUP_DIRECTORY = ".editor-backups";
   /** Retained backups per target file when nothing is configured; M10a bounded retention default. */
   public static final int DEFAULT_KEEP_BACKUPS = 20;
   /** Lowest accepted retention. Zero is never allowed: the just-created backup may be needed to roll back. */
   public static final int MIN_KEEP_BACKUPS = 1;
   /** Highest accepted retention; a bound keeps a single target from filling the disk. */
   public static final int MAX_KEEP_BACKUPS = 100;

   /** The atomic file write; a seam so tests can force write failures. Production uses {@link #writeAtomically}. */
   @FunctionalInterface
   public interface FileWrite {
      void write(Path target, byte[] bytes) throws IOException;
   }

   private final Reloader reloader;
   private final FileWrite fileWrite;
   private final Clock clock;
   private final IntSupplier keepBackups;
   private final AtomicBoolean lock = new AtomicBoolean();

   public ManagedFileWriter(Reloader reloader) {
      this(reloader, () -> DEFAULT_KEEP_BACKUPS, Clock.systemDefaultZone());
   }

   public ManagedFileWriter(Reloader reloader, int keepBackups, Clock clock) {
      this(reloader, () -> keepBackups, clock);
   }

   /** The live retention source; production reads {@code editor.backups.max-per-file} on each prune. */
   public ManagedFileWriter(Reloader reloader, IntSupplier keepBackups, Clock clock) {
      this(reloader, keepBackups, clock, ManagedFileWriter::writeAtomically);
   }

   public ManagedFileWriter(Reloader reloader, IntSupplier keepBackups, Clock clock, FileWrite fileWrite) {
      this.fileWrite = fileWrite;
      this.reloader = reloader;
      this.keepBackups = keepBackups;
      this.clock = clock;
   }

   /**
    * The retention value an out-of-range request falls back to. Config parsing reports the warning; this keeps a
    * bad programmatic value from ever disabling backups or removing the backup an in-progress rollback needs.
    */
   public static int sanitizeKeepBackups(int requested) {
      return requested < MIN_KEEP_BACKUPS || requested > MAX_KEEP_BACKUPS ? DEFAULT_KEEP_BACKUPS : requested;
   }

   /** The effective per-file backup retention this writer prunes to. */
   public int keepBackups() {
      return sanitizeKeepBackups(this.keepBackups.getAsInt());
   }

   /**
    * Opaque optimistic-lock fingerprint: SHA-256 of the bytes plus the filesystem file key when available.
    * Including identity makes a same-content delete/recreate detectable between draft open and apply.
    * Returns null when the path does not exist. Editor provenance separately fails closed if no stable key exists.
    */
   public static String fingerprint(Path file) throws IOException {
      if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
         return null;
      }
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.targetRegularFile"));
      }

      String contentHash = sha256(Files.readAllBytes(file));
      Object fileKey = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
      String identity = fileKey == null ? "-" : Base64.getUrlEncoder().withoutPadding()
         .encodeToString(fileKey.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
      return contentHash + ":" + identity;
   }

   public static String sha256(byte[] bytes) {
      try {
         MessageDigest digest = MessageDigest.getInstance("SHA-256");
         byte[] hash = digest.digest(bytes);
         StringBuilder hex = new StringBuilder(hash.length * 2);
         for (byte value : hash) {
            hex.append(Character.forDigit((value >> 4) & 0xF, 16)).append(Character.forDigit(value & 0xF, 16));
         }

         return hex.toString();
      } catch (Exception e) {
         throw new IllegalStateException("SHA-256 is unavailable", e);
      }
   }

   public Outcome save(Path target, byte[] bytes, String expectedFingerprint, Validator validator) {
      return this.save(target, bytes, expectedFingerprint, validator, null);
   }

   /**
    * Same protocol as {@link #save(Path, byte[], String, Validator)}, but retention pruning never removes
    * {@code protectedBackup} (a backup name inside {@code .editor-backups/}). Restore uses this so the snapshot being
    * restored survives even with {@code max-per-file: 1}; the directory may briefly hold one extra snapshot.
    */
   public Outcome save(Path target, byte[] bytes, String expectedFingerprint, Validator validator, String protectedBackup) {
      return this.save(target, bytes, expectedFingerprint, validator, protectedBackup, null);
   }

   /**
    * The Enabled switch: when every difference between the file and its newest backup is an {@code enabled:} line, that
    * backup already holds the state before this run of switches, so no new snapshot is taken (switching back and forth
    * used to push the backups of real edits out of retention). The file's current bytes are still kept in memory, so a
    * rejected reload restores them exactly as with a backup. Otherwise this is the ordinary save.
    */
   public Outcome saveToggle(Path target, byte[] bytes, String expectedFingerprint, Validator validator) {
      byte[] current;
      try {
         current = Files.exists(target, LinkOption.NOFOLLOW_LINKS) ? Files.readAllBytes(target) : null;
      } catch (IOException e) {
         current = null;
      }
      byte[] covered = current != null && onlyEnabledLinesDiffer(current, this.newestBackupBytes(target)) ? current : null;
      return this.save(target, bytes, expectedFingerprint, validator, null, covered);
   }

   /** The newest snapshot of {@code target} (by its generated, sortable name), or null when there is none. */
   byte[] newestBackupBytes(Path target) {
      try {
         Path directory = backupDirectory(target);
         if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return null;
         }
         String baseName = target.getFileName().toString();
         Path newest;
         try (Stream<Path> listing = Files.list(directory)) {
            newest = listing.filter(path -> isBackupSnapshotName(path.getFileName().toString(), baseName))
               .max(Comparator.comparing(path -> path.getFileName().toString())).orElse(null);
         }
         return newest == null ? null : Files.readAllBytes(newest);
      } catch (IOException e) {
         return null;
      }
   }

   private static final java.util.regex.Pattern ENABLED_LINE =
      java.util.regex.Pattern.compile("^\\s*enabled\\s*:\\s*(?:true|false)\\s*(?:#.*)?$", java.util.regex.Pattern.CASE_INSENSITIVE);

   /** Whether two versions of a file differ in nothing but {@code enabled: true|false} lines (line endings aside). */
   static boolean onlyEnabledLinesDiffer(byte[] current, byte[] snapshot) {
      if (current == null || snapshot == null) {
         return false;
      }
      return withoutEnabledLines(current).equals(withoutEnabledLines(snapshot));
   }

   private static List<String> withoutEnabledLines(byte[] bytes) {
      List<String> kept = new ArrayList<>();
      for (String line : new String(bytes, java.nio.charset.StandardCharsets.UTF_8).split("\\r?\\n", -1)) {
         if (!ENABLED_LINE.matcher(line).matches()) {
            kept.add(line);
         }
      }
      return kept;
   }

   /** {@code inMemoryPrevious}: when not null, no backup is taken and a failed write or reload restores these bytes. */
   private Outcome save(Path target, byte[] bytes, String expectedFingerprint, Validator validator, String protectedBackup, byte[] inMemoryPrevious) {
      if (!this.lock.compareAndSet(false, true)) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorSaveAlreadyProgress"));
      }

      try {
         if (!this.fingerprintMatches(target, expectedFingerprint)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.fileChangedDiskSinceDraft"));
         }

         Problems validation = validator.validate(bytes);
         if (validation.hasErrors()) {
            return new Outcome(false, null, validation, null, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.validationFailedNothingWasWritten"));
         }

         String backup = inMemoryPrevious != null ? null : this.backup(target, protectedBackup);
         try {
            this.fileWrite.write(target, bytes);
         } catch (Exception e) {
            this.restoreQuietly(target, backup, inMemoryPrevious);
            return new Outcome(false, backup, validation, null, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.couldWriteFile", "error", message(e)));
         }

         LoadReport report;
         try {
            report = this.reloader.reload();
         } catch (Exception e) {
            this.restoreQuietly(target, backup, inMemoryPrevious);
            this.reloadQuietly();
            return new Outcome(false, backup, validation, null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadThrewAfterFileWas", "error", message(e)));
         }

         if (report != null && !report.applied()) {
            if (inMemoryPrevious != null) writeAtomically(target, inMemoryPrevious);
            else this.restore(target, backup);
            this.reloadQuietly();
            return new Outcome(false, backup, validation, report, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadRejectedDraftPreviousFile"));
         }

         return new Outcome(true, backup, validation, report, (String) null);
      } catch (Exception e) {
         return new Outcome(false, null, new Problems(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.saveFailed", "error", message(e)));
      } finally {
         this.lock.set(false);
      }
   }

   /**
    * Creates a new YAML source without overwriting anything, then asks the real loader to accept it.
    * A rejected reload removes the new file and reloads the previous configuration again.
    */
   public Outcome createFile(Path target, byte[] bytes) {
      if (!this.lock.compareAndSet(false, true)) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorFileOperationAlready"));
      }

      try {
         if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFileNameAlreadyExists"));
         }

         Path parent = target.getParent();
         if (parent == null) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFileHasNoParent"));
         }
         Files.createDirectories(parent);
         try {
            this.fileWrite.write(target, bytes);
         } catch (Exception e) {
            Files.deleteIfExists(target);
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.couldCreateYamlFile", "error", message(e)));
         }

         LoadReport report;
         try {
            report = this.reloader.reload();
         } catch (Exception e) {
            Files.deleteIfExists(target);
            this.reloadQuietly();
            return new Outcome(false, null, new Problems(), null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadThrewAfterFileCreation", "error", message(e)));
         }

         if (report != null && !report.applied()) {
            Files.deleteIfExists(target);
            this.reloadQuietly();
            return new Outcome(false, null, new Problems(), report, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadRejectedNewFileWas"));
         }

         return new Outcome(true, null, new Problems(), report, (String) null);
      } catch (Exception e) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.fileCreationFailed", "error", message(e)));
      } finally {
         this.lock.set(false);
      }
   }

   // ---- M15b: all-or-nothing multi-file write ----------------------------------------------------------

   /**
    * One file of a batch. {@code expectedFingerprint} is the fingerprint the caller reviewed, or {@code null} when the
    * file must not exist yet (it is created).
    */
   public record Change(Path path, byte[] bytes, String expectedFingerprint) {
   }

   /** Validates the exact files a batch would leave on disk, together. Errors block the batch. */
   @FunctionalInterface
   public interface BatchValidator {
      Problems validate(List<Change> changes);
   }

   /**
    * @param applied whether every file was written and the reload accepted the result
    * @param backups the snapshot name (inside that file's {@code .editor-backups/}) of each file that existed before
    * @param created the files this batch created
    */
   public record BatchOutcome(
      boolean applied, java.util.Map<Path, String> backups, List<Path> created, Problems problems, LoadReport report,
      com.bachcter.velocityconduit.i18n.Text errorText
   ) {
      static BatchOutcome failure(com.bachcter.velocityconduit.i18n.Text text, Problems problems, LoadReport report) {
         return new BatchOutcome(false, java.util.Map.of(), List.of(), problems == null ? new Problems() : problems, report, text);
      }

      public String error() {
         return this.errorText == null ? null : this.errorText.english();
      }
   }

   /**
    * Writes several files as one unit under the writer lock: every fingerprint is checked, the whole result is validated
    * once, each existing file is backed up, every file is written, and the configuration is reloaded <em>once</em>. If a
    * write throws, the reload throws or the reload does not apply the configuration, every touched file is returned to
    * its previous bytes (created files are removed) and the configuration is reloaded again.
    *
    * <p>This is all-or-nothing against validation, write and reload failures. It is not crash-atomic: if the process dies
    * between two writes, the snapshots in {@code .editor-backups/} are what remains.
    */
   public BatchOutcome applyBatch(List<Change> changes, BatchValidator validator) {
      if (changes == null || changes.isEmpty()) {
         return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.batchEmpty"), null, null);
      }

      if (!this.lock.compareAndSet(false, true)) {
         return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorSaveAlreadyProgress"), null, null);
      }

      java.util.Map<Path, String> backups = new java.util.LinkedHashMap<>();
      List<Path> created = new ArrayList<>();
      List<Path> touched = new ArrayList<>();
      boolean reloaded = false;
      try {
         java.util.Set<Path> seen = new java.util.HashSet<>();
         for (Change change : changes) {
            if (!seen.add(change.path().toAbsolutePath().normalize())) {
               return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.batchDuplicateFile"), null, null);
            }
            if (!this.fingerprintMatches(change.path(), change.expectedFingerprint())) {
               return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.batchFileChanged", "file", change.path().getFileName()), null, null);
            }
         }

         Problems validation = validator.validate(changes);
         if (validation.hasErrors()) {
            return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.validationFailedNothingWasWritten"), validation, null);
         }

         // Snapshots first, so a failure part-way can always return every existing file to its exact bytes.
         for (Change change : changes) {
            if (change.expectedFingerprint() != null) {
               backups.put(change.path(), this.backup(change.path()));
            }
         }

         try {
            for (Change change : changes) {
               touched.add(change.path());
               if (change.expectedFingerprint() == null) {
                  Path parent = change.path().getParent();
                  if (parent != null) Files.createDirectories(parent);
                  created.add(change.path());
               }
               this.fileWrite.write(change.path(), change.bytes());
            }
         } catch (Exception e) {
            this.rollback(touched, backups, created);
            return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.couldWriteFile", "error", message(e)), validation, null);
         }

         LoadReport report;
         try {
            reloaded = true;
            report = this.reloader.reload();
         } catch (Exception e) {
            this.rollback(touched, backups, created);
            this.reloadQuietly();
            return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadThrewAfterFileWas", "error", message(e)), validation, null);
         }

         if (report != null && !report.applied()) {
            this.rollback(touched, backups, created);
            this.reloadQuietly();
            return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadRejectedDraftPreviousFile"), validation, report);
         }

         return new BatchOutcome(true, java.util.Map.copyOf(backups), List.copyOf(created), validation, report, null);
      } catch (Exception e) {
         this.rollback(touched, backups, created);
         if (reloaded) this.reloadQuietly();
         return BatchOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.saveFailed", "error", message(e)), null, null);
      } finally {
         this.lock.set(false);
      }
   }

   /** Best effort, every file independently: a failure on one must not stop the others from being restored. */
   private void rollback(List<Path> touched, java.util.Map<Path, String> backups, List<Path> created) {
      for (Path path : touched) {
         try {
            if (created.contains(path)) {
               Files.deleteIfExists(path);
            } else {
               String backup = backups.get(path);
               if (backup != null) this.restore(path, backup);
            }
         } catch (Exception ignored) {
            // The caller reports the original failure; the snapshot is still in .editor-backups/ for a manual restore.
         }
      }
   }

   /**
    * Deletes a source after a caller-supplied fingerprint check. The source is backed up before removal; a rejected
    * reload restores the exact bytes and reloads the previous configuration.
    */
   public Outcome deleteFile(Path target, String expectedFingerprint) {
      if (!this.lock.compareAndSet(false, true)) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorFileOperationAlready"));
      }

      try {
         if (!Files.isRegularFile(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFileNoLongerExists"));
         }
         if (!this.fingerprintMatches(target, expectedFingerprint)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFileChangedDiskRefresh"));
         }

         String backup = this.backup(target);
         try {
            Files.delete(target);
         } catch (Exception e) {
            return new Outcome(false, backup, new Problems(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.couldDeleteYamlFile", "error", message(e)));
         }

         LoadReport report;
         try {
            report = this.reloader.reload();
         } catch (Exception e) {
            this.restore(target, backup);
            this.reloadQuietly();
            return new Outcome(false, backup, new Problems(), null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadThrewAfterDeletionOriginal", "error", message(e)));
         }

         if (report != null && !report.applied()) {
            this.restore(target, backup);
            this.reloadQuietly();
            return new Outcome(false, backup, new Problems(), report, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadRejectedDeletionOriginalFile"));
         }

         return new Outcome(true, backup, new Problems(), report, (String) null);
      } catch (Exception e) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.fileDeletionFailed", "error", message(e)));
      } finally {
         this.lock.set(false);
      }
   }

   /**
    * Renames a source in its own directory. A backup is kept before moving it; if the reload rejects the move, the
    * old path is restored and the destination is removed.
    */
   public Outcome renameFile(Path source, Path target, String expectedFingerprint) {
      if (!this.lock.compareAndSet(false, true)) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorFileOperationAlready"));
      }

      try {
         if (!Files.isRegularFile(source, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.sourceYamlFileNoLonger"));
         }
         if (!this.fingerprintMatches(source, expectedFingerprint)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.sourceYamlFileChangedDisk"));
         }
         if (Files.exists(target, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFileDestinationNameAlready"));
         }
         if (!java.util.Objects.equals(source.getParent(), target.getParent())) {
            return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.yamlFilesCanOnlyRenamed"));
         }

         String backup = this.backup(source);
         try {
            try {
               Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException e) {
               Files.move(source, target);
            }
         } catch (Exception e) {
            return new Outcome(false, backup, new Problems(), null, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.couldRenameYamlFile", "error", message(e)));
         }

         LoadReport report;
         try {
            report = this.reloader.reload();
         } catch (Exception e) {
            Files.deleteIfExists(target);
            this.restore(source, backup);
            this.reloadQuietly();
            return new Outcome(false, backup, new Problems(), null,
               com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadThrewAfterRenameOriginal", "error", message(e)));
         }

         if (report != null && !report.applied()) {
            Files.deleteIfExists(target);
            this.restore(source, backup);
            this.reloadQuietly();
            return new Outcome(false, backup, new Problems(), report, com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.reloadRejectedRenameOriginalFile"));
         }

         BackupHistoryMigration history = this.migrateBackupHistory(source, target, backup);
         return Outcome.savedWithWarning(history.backupName(), report, history.warning());
      } catch (Exception e) {
         return Outcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.fileRenameFailed", "error", message(e)));
      } finally {
         this.lock.set(false);
      }
   }

   private boolean fingerprintMatches(Path target, String expectedFingerprint) throws IOException {
      boolean exists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
      if (expectedFingerprint == null) {
         return !exists;
      }

      return exists && expectedFingerprint.equals(fingerprint(target));
   }

   private String backup(Path target) throws IOException {
      return this.backup(target, null);
   }

   /**
    * M27a: a snapshot of {@code target} in its {@code .editor-backups/}, named and pruned like an editor save's, for a
    * change made outside the editor (the plugin bringing config.yaml up to date). Null when the file does not exist.
    */
   public String snapshot(Path target) throws IOException {
      return this.backup(target);
   }

   private String backup(Path target, String protectedBackup) throws IOException {
      if (!Files.exists(target)) {
         return null;
      }

      Path directory = backupDirectory(target);
      Files.createDirectories(directory);
      Instant now = Instant.now(this.clock);
      String name = backupName(target, now);
      // Never overwrite a retained snapshot (or the snapshot a restore is reading), even when two saves share a millisecond.
      while (name.equals(protectedBackup) || Files.exists(directory.resolve(name), LinkOption.NOFOLLOW_LINKS)) {
         now = now.plusMillis(1);
         name = backupName(target, now);
      }
      Files.copy(target, directory.resolve(name));
      this.pruneBackups(directory, target.getFileName().toString(), protectedBackup, name);
      return name;
   }

   private static String backupName(Path target, Instant at) {
      return target.getFileName() + "." + STAMP.withZone(ZoneId.systemDefault()).format(at) + ".bak";
   }

   /** The generated-name timestamp format, shared with the backup inventory. */
   static DateTimeFormatter stampFormat() {
      return STAMP.withZone(ZoneId.systemDefault());
   }

   static String backupDirectoryName() {
      return BACKUP_DIRECTORY;
   }

   private void pruneBackups(Path directory, String baseName, String protectedBackup, String justCreated) throws IOException {
      List<Path> backups = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         listing.filter(path -> isBackupSnapshotName(path.getFileName().toString(), baseName)).forEach(backups::add);
      }

      backups.sort(Comparator.comparing(path -> path.getFileName().toString()));
      int limit = this.keepBackups();
      // Oldest first; the protected snapshot is skipped, so the directory may exceed the limit by that one entry.
      Iterator<Path> oldest = backups.iterator();
      int remaining = backups.size();
      while (remaining > limit && oldest.hasNext()) {
         Path candidate = oldest.next();
         if (candidate.getFileName().toString().equals(protectedBackup)
            || candidate.getFileName().toString().equals(justCreated)
            || isProtectedBackup(candidate)) {
            continue;
         }
         Files.deleteIfExists(candidate);
         remaining--;
      }
   }

   /** A protection marker is stored beside a snapshot so ordinary retention can never remove a deliberately kept version. */
   static Path protectionMarker(Path snapshot) {
      return snapshot.resolveSibling(snapshot.getFileName().toString() + ".keep");
   }

   static boolean isProtectedBackup(Path snapshot) {
      return Files.exists(protectionMarker(snapshot), LinkOption.NOFOLLOW_LINKS);
   }

   /** Deletes one snapshot under the writer lock, refusing protected backups and closing the pin/delete race. */
   void deleteBackupSnapshot(Path snapshot) throws IOException {
      if (!this.lock.compareAndSet(false, true)) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorFileOperationProgress"));
      }
      try {
         if (Files.isSymbolicLink(snapshot.getParent())
            || !Files.isDirectory(snapshot.getParent(), LinkOption.NOFOLLOW_LINKS)
            || !Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)) {
            throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.backupSnapshotNoLongerExists"));
         }
         if (isProtectedBackup(snapshot)) {
            throw new IllegalStateException("this backup is protected; remove protection before deleting it");
         }
         Files.delete(snapshot);
         Files.deleteIfExists(protectionMarker(snapshot));
      } finally {
         this.lock.set(false);
      }
   }

   /**
    * Changes a snapshot's protection marker under the same writer lock used for backup creation and retention pruning.
    * If a write/prune is already underway, the caller can retry rather than racing a pin against deletion.
    */
   void setBackupProtected(Path snapshot, boolean protect) throws IOException {
      if (!this.lock.compareAndSet(false, true)) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.anotherEditorFileOperationProgress2"));
      }
      try {
         if (Files.isSymbolicLink(snapshot.getParent())
            || !Files.isDirectory(snapshot.getParent(), LinkOption.NOFOLLOW_LINKS)
            || !Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)) {
            throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.backupSnapshotNoLongerExists"));
         }
         Path marker = protectionMarker(snapshot);
         if (protect) {
            if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
               if (Files.isSymbolicLink(marker) || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
                  throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.protectionMarkerRegularFile"));
               }
            } else {
               Files.write(marker, new byte[0], java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
            }
         } else if (Files.exists(marker, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(marker) || !Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
               throw new com.bachcter.velocityconduit.i18n.Text.LocalizedIO(com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.protectionMarkerRegularFile"));
            }
            Files.delete(marker);
         }
      } finally {
         this.lock.set(false);
      }
   }

   /** Recognizes only snapshots for the exact source name, never prefix-colliding neighbours or sidecar markers. */
   private static boolean isBackupSnapshotName(String fileName, String baseName) {
      String prefix = baseName + ".";
      if (!fileName.startsWith(prefix) || !fileName.endsWith(".bak")) return false;
      String stamp = fileName.substring(prefix.length(), fileName.length() - ".bak".length());
      return stamp.matches("\\d{8}T\\d{9}");
   }

   /**
    * Moves a renamed source's retained snapshots to the new basename. This keeps File-oriented history continuous
    * after a rename. Existing destination history is preserved; colliding timestamps are shifted forward by 1 ms.
    * A metadata failure must not roll back an already accepted YAML rename, so it is returned as a user-visible warning.
    */
   private BackupHistoryMigration migrateBackupHistory(Path source, Path target, String currentBackupName) {
      Path directory = backupDirectory(source);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) return new BackupHistoryMigration(currentBackupName, null);
      String oldName = source.getFileName().toString();
      String newName = target.getFileName().toString();
      String migratedBackupName = currentBackupName;
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> snapshots = listing
            .filter(path -> isBackupSnapshotName(path.getFileName().toString(), oldName))
            .sorted(Comparator.comparing(path -> path.getFileName().toString()))
            .toList();
         for (Path snapshot : snapshots) {
            String oldSnapshotName = snapshot.getFileName().toString();
            String stamp = oldSnapshotName.substring(oldName.length() + 1, oldSnapshotName.length() - ".bak".length());
            Instant at = Instant.from(STAMP.withZone(ZoneId.systemDefault()).parse(stamp));
            String nextName = newName + "." + STAMP.withZone(ZoneId.systemDefault()).format(at) + ".bak";
            Path destination = directory.resolve(nextName);
            while (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)) {
               at = at.plusMillis(1);
               nextName = newName + "." + STAMP.withZone(ZoneId.systemDefault()).format(at) + ".bak";
               destination = directory.resolve(nextName);
            }
            Path oldMarker = protectionMarker(snapshot);
            Path newMarker = protectionMarker(destination);
            boolean wasProtected = Files.exists(oldMarker, LinkOption.NOFOLLOW_LINKS);
            if (wasProtected) Files.copy(oldMarker, newMarker, StandardCopyOption.REPLACE_EXISTING);
            Files.move(snapshot, destination);
            if (oldSnapshotName.equals(currentBackupName)) migratedBackupName = nextName;
            if (wasProtected) Files.deleteIfExists(oldMarker);
         }
         // The destination basename may already have retained snapshots from a previously deleted file.
         // Apply retention to the merged list while preserving the just-created rename recovery point and all kept snapshots.
         this.pruneBackups(directory, newName, null, migratedBackupName);
         return new BackupHistoryMigration(migratedBackupName, null);
      } catch (Exception e) {
         return new BackupHistoryMigration(migratedBackupName,
            com.bachcter.velocityconduit.i18n.Text.of("diag.managedFileWriter.renameHistoryWarning", "error", message(e)));
      }
   }

   private void restore(Path target, String backupName) throws IOException {
      if (backupName == null) {
         Files.deleteIfExists(target);
         return;
      }

      byte[] previous = Files.readAllBytes(backupDirectory(target).resolve(backupName));
      writeAtomically(target, previous);
   }

   private void restoreQuietly(Path target, String backupName, byte[] inMemoryPrevious) {
      if (inMemoryPrevious == null) {
         this.restoreQuietly(target, backupName);
         return;
      }
      try {
         writeAtomically(target, inMemoryPrevious);
      } catch (Exception ignored) {
         // As below: the caller reports the original failure.
      }
   }

   private void restoreQuietly(Path target, String backupName) {
      try {
         this.restore(target, backupName);
      } catch (Exception ignored) {
         // The caller reports the original failure; a failed best-effort restore is logged by the plugin reload path.
      }
   }

   private void reloadQuietly() {
      try {
         this.reloader.reload();
      } catch (Exception ignored) {
         // The rollback already happened; a reload that keeps throwing is reported to the caller as the save failure.
      }
   }

   private static Path backupDirectory(Path target) {
      Path parent = target.getParent();
      Path base = parent == null ? Path.of(".") : parent;
      return base.resolve(BACKUP_DIRECTORY);
   }

   /** Writes bytes to a temp file, forces them to disk, then replaces the target atomically. */
   public static void writeAtomically(Path target, byte[] bytes) throws IOException {
      Path directory = target.getParent();
      if (directory != null) {
         Files.createDirectories(directory);
      }

      // The temp name ends in .tmp, which the loader ignores, so a crash never leaves a half-written .yml behind.
      Path temp = Files.createTempFile(directory, target.getFileName().toString() + ".", ".tmp");
      try {
         try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            channel.write(ByteBuffer.wrap(bytes));
            channel.force(true);
         }

         try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
         } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(temp);
      }
   }

   private static String message(Exception e) {
      return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
   }
}
