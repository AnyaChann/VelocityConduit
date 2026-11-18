package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.util.Problems;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M12a: the shared backup inventory and safe-restore service. Chat and Weditor both call this class; neither has its
 * own path resolution, validator or writer.
 *
 * <p>Protocol (see {@code docs/M12_BACKUP_RESTORE_SCOPE.md} section 4):
 *
 * <ol>
 *   <li>{@link #groups}/{@link #backups} enumerate only regular, non-symlink files directly inside the real
 *       {@code commands/.editor-backups/} and {@code triggers/.editor-backups/} directories whose names match the
 *       generated {@code <file>.<yyyyMMddTHHmmssSSS>.bak} pattern. Everything else is ignored.
 *   <li>Clients only ever hold opaque IDs; an ID resolves by re-running the inventory, never by parsing a path.
 *   <li>{@link #preview} is read-only and returns a bounded line diff plus snapshot and target fingerprints.
 *   <li>{@link #beginRestore} / {@link #advance} mint single-use, expiring tokens bound to actor, backup, target,
 *       snapshot fingerprint and stage. {@link #restore} consumes a CONFIRM token, re-checks the fingerprints and then
 *       delegates to {@link ManagedFileWriter#save}: validation of the exact bytes in full context, pre-restore
 *       recovery backup, atomic write, reload and rollback.
 * </ol>
 */
public final class BackupService {
   /** Largest snapshot the service will read, diff or restore. */
   public static final long MAX_SNAPSHOT_BYTES = 1L << 20;
   public static final int DEFAULT_PAGE_SIZE = Page.DEFAULT_PAGE_SIZE;
   /** Lines of diff returned by a preview. */
   public static final int MAX_DIFF_LINES = 200;
   /** Above this many lines on either side no line diff is computed. */
   public static final int MAX_DIFF_INPUT_LINES = 2000;
   public static final Duration DEFAULT_TOKEN_TTL = Duration.ofMinutes(2);

   private static final Pattern BACKUP_NAME = Pattern.compile("^(.+\\.(?i:yml|yaml))\\.(\\d{8}T\\d{9})\\.bak$");
   private static final Pattern TARGET_NAME = Pattern.compile("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");

   /** A backed-up YAML source and how many snapshots it has. */
   public record Group(DraftTarget.Kind kind, String targetName, String targetPath, boolean targetExists, int count, Instant newest) {
   }

   /**
    * One retained snapshot. {@code id} is the opaque server-issued identifier. When {@code restorable} is false the
    * entry is shown but cannot be restored and {@code unavailableReason} says why.
    */
   public record Backup(
      String id, DraftTarget.Kind kind, String targetName, String targetPath, Instant timestamp, long sizeBytes,
      boolean targetExists, boolean restorable, com.bachcter.velocityconduit.i18n.Text unavailableText, String snapshotName, boolean protectedSnapshot
   ) {
      /** Why the snapshot cannot be restored, in English; null when it can. */
      public String unavailableReason() {
         return this.unavailableText == null ? null : this.unavailableText.english();
      }
   }

   public enum Operation {
      OVERWRITE,
      RECREATE
   }

   public record DiffLine(char op, String text) {
   }

   /**
    * @param snapshotFingerprint SHA-256 of the exact snapshot bytes
    * @param targetFingerprint   current target fingerprint, null when the target is missing
    * @param validation          problems found by validating the snapshot in the current full configuration
    * @param diff                current -> snapshot, at most {@link #MAX_DIFF_LINES} lines; empty when recreating
    */
   public record Preview(
      Backup backup, Operation operation, String snapshotFingerprint, String targetFingerprint, boolean privileged,
      List<DiffLine> diff, boolean diffTruncated, boolean diffUnavailable, int added, int removed,
      Problems validation, List<EditorFeedback> feedback, boolean wouldBeAccepted
   ) {
      /** Source-compatible constructor for callers that do not supply contextual display feedback. */
      public Preview(
         Backup backup, Operation operation, String snapshotFingerprint, String targetFingerprint, boolean privileged,
         List<DiffLine> diff, boolean diffTruncated, boolean diffUnavailable, int added, int removed,
         Problems validation, boolean wouldBeAccepted
      ) {
         this(backup, operation, snapshotFingerprint, targetFingerprint, privileged, diff, diffTruncated, diffUnavailable,
            added, removed, validation, validation == null ? List.of() : EditorFeedback.from(validation), wouldBeAccepted);
      }
   }

   public enum Stage {
      REVIEW,
      CONFIRM
   }

   /** A single-use token bound to actor, backup, target, snapshot fingerprint, target fingerprint and stage. */
   public record Ticket(
      String token, UUID actor, String backupId, DraftTarget.Kind kind, String targetName, String snapshotFingerprint,
      String targetFingerprint, Stage stage, Instant expiresAt
   ) {
   }

   public sealed interface TicketResult permits Issued, Refused {
   }

   public record Issued(Ticket ticket, Preview preview) implements TicketResult {
   }

   public record Refused(int status, com.bachcter.velocityconduit.i18n.Text text) implements TicketResult {
      /** The refusal in English. */
      public String message() {
         return this.text.english();
      }
   }

   /**
    * @param status HTTP-like status: 200 restored, 400/403/404/409 refused before writing, 422 validation refused,
    *               500 write/reload failure (rolled back)
    * @param recoveryBackup the pre-restore backup file name, null when nothing existed or nothing was written
    */
   public record RestoreResult(
      boolean restored, int status, com.bachcter.velocityconduit.i18n.Text text, String targetPath, Instant snapshotTimestamp,
      String recoveryBackup, boolean recreated, Problems problems
   ) {
      /** The result in English. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }

      static RestoreResult refused(int status, com.bachcter.velocityconduit.i18n.Text message) {
         return new RestoreResult(false, status, message, null, null, null, false, new Problems());
      }
   }

   private final Path dataDirectory;
   private final ManagedFileWriter writer;
   private final Supplier<DraftValidator.Context> context;
   private final Clock clock;
   private final Duration tokenTtl;
   private final Map<UUID, Ticket> pending = new HashMap<>();
   private final SecureRandom random = new SecureRandom();
   private final Object lock = new Object();

   public BackupService(Path dataDirectory, ManagedFileWriter writer, Supplier<DraftValidator.Context> context, Clock clock) {
      this(dataDirectory, writer, context, clock, DEFAULT_TOKEN_TTL);
   }

   public BackupService(
      Path dataDirectory, ManagedFileWriter writer, Supplier<DraftValidator.Context> context, Clock clock, Duration tokenTtl
   ) {
      this.dataDirectory = Objects.requireNonNull(dataDirectory).toAbsolutePath().normalize();
      this.writer = Objects.requireNonNull(writer);
      this.context = Objects.requireNonNull(context);
      this.clock = Objects.requireNonNull(clock);
      this.tokenTtl = Objects.requireNonNull(tokenTtl);
   }

   // ---- inventory -------------------------------------------------------------------------------------

   /** Backed-up sources of one kind, newest activity first, paginated. */
   public Page<Group> groups(EditorActor actor, DraftTarget.Kind kind, int page, int pageSize) {
      requireBrowse(actor);
      Map<String, List<Backup>> byTarget = new LinkedHashMap<>();
      for (Backup backup : this.inventory(kind)) {
         byTarget.computeIfAbsent(backup.targetName(), key -> new ArrayList<>()).add(backup);
      }

      List<Group> groups = new ArrayList<>();
      for (List<Backup> list : byTarget.values()) {
         Backup first = list.get(0);
         Instant newest = list.stream().map(Backup::timestamp).max(Comparator.naturalOrder()).orElse(first.timestamp());
         groups.add(new Group(kind, first.targetName(), first.targetPath(), first.targetExists(), list.size(), newest));
      }

      groups.sort(Comparator.comparing(Group::newest).reversed().thenComparing(Group::targetName));
      return Page.of(groups, page, pageSize);
   }

   /** Every retained snapshot of one kind, newest first, paginated across all backed-up sources. */
   public Page<Backup> history(EditorActor actor, DraftTarget.Kind kind, int page, int pageSize) {
      requireBrowse(actor);
      return Page.of(this.inventory(kind), page, pageSize);
   }

   /** Snapshots of one source, newest first, paginated. An unknown source yields an empty page. */
   public Page<Backup> backups(EditorActor actor, DraftTarget.Kind kind, String targetName, int page, int pageSize) {
      requireBrowse(actor);
      List<Backup> list = new ArrayList<>();
      for (Backup backup : this.inventory(kind)) {
         if (backup.targetName().equals(targetName)) {
            list.add(backup);
         }
      }

      return Page.of(list, page, pageSize);
   }

   /** Resolves an opaque ID against the current inventory, or empty when it no longer exists. */
   public Optional<Backup> find(EditorActor actor, String id) {
      requireBrowse(actor);
      return this.resolve(id);
   }

   /**
    * Deletes one retained snapshot, never the live YAML target. The opaque ID is resolved against the current
    * inventory and the expected backup directory is re-checked before deleting the regular file.
    */
   public Optional<Backup> delete(EditorActor actor, String id) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.youDoHavePermissionDelete", "edit", EditorPermission.EDIT));
      }
      Optional<Backup> found = this.resolve(id);
      if (found.isEmpty()) return Optional.empty();

      Backup backup = found.get();
      if (backup.protectedSnapshot()) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.protected"));
      }
      Path kindDirectory = this.dataDirectory.resolve(backup.kind().directory());
      Path directory = kindDirectory.resolve(ManagedFileWriter.backupDirectoryName());
      Path snapshot = directory.resolve(backup.snapshotName());
      if (Files.isSymbolicLink(kindDirectory) || Files.isSymbolicLink(directory)
         || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
         || !Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)) {
         return Optional.empty();
      }

      Path realRoot = this.dataDirectory.toRealPath();
      Path realKind = kindDirectory.toRealPath();
      Path realDirectory = directory.toRealPath();
      if (!realKind.equals(realRoot.resolve(backup.kind().directory()))
         || !realDirectory.equals(realKind.resolve(ManagedFileWriter.backupDirectoryName()))
         || !snapshot.getParent().toRealPath().equals(realDirectory)) {
         return Optional.empty();
      }

      // Resolve once more immediately before deletion so stale IDs cannot name a different file.
      Optional<Backup> current = this.resolve(id);
      if (current.isEmpty() || !current.get().snapshotName().equals(backup.snapshotName())
         || current.get().kind() != backup.kind()) {
         return Optional.empty();
      }
      if (current.get().protectedSnapshot() || ManagedFileWriter.isProtectedBackup(snapshot)) {
         throw new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.protected"));
      }
      this.writer.deleteBackupSnapshot(snapshot);
      return Optional.of(backup);
   }

   /**
    * Marks a retained snapshot as protected from automatic retention pruning. Protection is stored as a sidecar marker
    * next to the snapshot, so it remains effective across restarts and does not change the exact YAML bytes.
    */
   public Optional<Backup> setProtected(EditorActor actor, String id, boolean protect) throws IOException {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.youDoHavePermissionProtect", "edit", EditorPermission.EDIT));
      }
      Optional<Backup> found = this.resolve(id);
      if (found.isEmpty()) return Optional.empty();

      Backup backup = found.get();
      Path kindDirectory = this.dataDirectory.resolve(backup.kind().directory());
      Path directory = kindDirectory.resolve(ManagedFileWriter.backupDirectoryName());
      Path snapshot = directory.resolve(backup.snapshotName());
      if (Files.isSymbolicLink(kindDirectory) || Files.isSymbolicLink(directory)
         || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)
         || !Files.isRegularFile(snapshot, LinkOption.NOFOLLOW_LINKS)
         || !snapshot.getParent().toRealPath().equals(directory.toRealPath())) {
         return Optional.empty();
      }

      Optional<Backup> current = this.resolve(id);
      if (current.isEmpty() || !current.get().snapshotName().equals(backup.snapshotName())
         || current.get().kind() != backup.kind()) {
         return Optional.empty();
      }

      this.writer.setBackupProtected(snapshot, protect);
      return this.resolve(id);
   }

   private Optional<Backup> resolve(String id) {
      if (id == null || id.length() > 64) {
         return Optional.empty();
      }

      for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
         for (Backup backup : this.inventory(kind)) {
            if (backup.id().equals(id)) {
               return Optional.of(backup);
            }
         }
      }

      return Optional.empty();
   }

   /** Newest-first list of every acceptable snapshot of a kind. Ignores anything not strictly matching the policy. */
   List<Backup> inventory(DraftTarget.Kind kind) {
      Path kindDirectory = this.dataDirectory.resolve(kind.directory());
      Path directory = kindDirectory.resolve(ManagedFileWriter.backupDirectoryName());
      List<Backup> result = new ArrayList<>();
      try {
         if (Files.isSymbolicLink(kindDirectory) || Files.isSymbolicLink(directory)
            || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return result;
         }

         Path realRoot = this.dataDirectory.toRealPath();
         Path realKind = kindDirectory.toRealPath();
         if (!realKind.equals(realRoot.resolve(kind.directory())) || !directory.toRealPath().equals(realKind.resolve(ManagedFileWriter.backupDirectoryName()))) {
            return result;
         }

         try (Stream<Path> listing = Files.list(directory)) {
            for (Path file : (Iterable<Path>)listing::iterator) {
               Backup backup = this.describe(kind, kindDirectory, file);
               if (backup != null) {
                  result.add(backup);
               }
            }
         }
      } catch (IOException | RuntimeException e) {
         return List.of();
      }

      result.sort(Comparator.comparing(Backup::timestamp).reversed().thenComparing(Backup::id));
      return result;
   }

   private Backup describe(DraftTarget.Kind kind, Path kindDirectory, Path file) {
      try {
         String fileName = file.getFileName().toString();
         if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
            return null;
         }

         Matcher matcher = BACKUP_NAME.matcher(fileName);
         if (!matcher.matches() || !TARGET_NAME.matcher(matcher.group(1)).matches()) {
            return null;
         }

         Instant timestamp = parseStamp(matcher.group(2));
         if (timestamp == null) {
            return null;
         }

         String targetName = matcher.group(1);
         Path target = kindDirectory.resolve(targetName);
         boolean targetExists = Files.exists(target, LinkOption.NOFOLLOW_LINKS);
         long size = Files.size(file);
         com.bachcter.velocityconduit.i18n.Text reason = null;
         if (targetExists && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
            reason = com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.targetNotFile");
         } else if (size > MAX_SNAPSHOT_BYTES) {
            reason = com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.snapshotTooLargeBytes", "bytes", MAX_SNAPSHOT_BYTES);
         }

         return new Backup(
            idFor(kind, fileName), kind, targetName, kind.directory() + "/" + targetName, timestamp, size, targetExists,
            reason == null, reason, fileName, ManagedFileWriter.isProtectedBackup(file)
         );
      } catch (IOException | RuntimeException e) {
         return null;
      }
   }

   private static Instant parseStamp(String stamp) {
      try {
         LocalDateTime time = LocalDateTime.parse(stamp, java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS"));
         return time.atZone(ZoneId.systemDefault()).toInstant();
      } catch (RuntimeException e) {
         return null;
      }
   }

   /** Stable opaque identifier: a hash of kind and generated file name, so a path can never be smuggled through it. */
   private static String idFor(DraftTarget.Kind kind, String fileName) {
      return ManagedFileWriter.sha256((kind.directory() + "/" + fileName).getBytes(StandardCharsets.UTF_8)).substring(0, 32);
   }

   // ---- preview ---------------------------------------------------------------------------------------

   /** Read-only: never mutates disk or the active configuration. */
   public Optional<Preview> preview(EditorActor actor, String id) throws IOException {
      requireBrowse(actor);
      Optional<Backup> found = this.resolve(id);
      if (found.isEmpty()) {
         return Optional.empty();
      }

      return Optional.of(this.previewOf(found.get()));
   }

   private Preview previewOf(Backup backup) throws IOException {
      Path target = this.targetFile(backup);
      if (!backup.restorable()) {
         return new Preview(backup, operationOf(backup), null, null, false, List.of(), false, true, 0, 0, new Problems(), List.of(), false);
      }

      byte[] snapshot = Files.readAllBytes(this.snapshotFile(backup));
      String snapshotFp = ManagedFileWriter.sha256(snapshot);
      String targetFp = ManagedFileWriter.fingerprint(target);
      DraftValidator.Result validationResult = this.validate(backup, snapshot);
      Problems validation = validationResult.problems();
      boolean privileged = this.isPrivileged(snapshot);

      List<DiffLine> diff = List.of();
      boolean truncated = false;
      boolean unavailable = false;
      int added = 0;
      int removed = 0;
      if (targetFp != null) {
         byte[] current = Files.readAllBytes(target);
         List<String> before = lines(current);
         List<String> after = lines(snapshot);
         if (before.size() > MAX_DIFF_INPUT_LINES || after.size() > MAX_DIFF_INPUT_LINES) {
            unavailable = true;
         } else {
            List<DiffLine> full = diffLines(before, after);
            for (DiffLine line : full) {
               if (line.op() == '+') {
                  added++;
               } else if (line.op() == '-') {
                  removed++;
               }
            }
            List<DiffLine> changed = changedWindow(full);
            truncated = changed.size() > MAX_DIFF_LINES;
            diff = List.copyOf(changed.subList(0, Math.min(changed.size(), MAX_DIFF_LINES)));
         }
      }

      return new Preview(backup, operationOf(backup), snapshotFp, targetFp, privileged, diff, truncated, unavailable,
         added, removed, validation, validationResult.feedback(), !validation.hasErrors());
   }

   private static Operation operationOf(Backup backup) {
      return backup.targetExists() ? Operation.OVERWRITE : Operation.RECREATE;
   }

   private DraftValidator.Result validate(Backup backup, byte[] snapshot) {
      try {
         return DraftValidator.validate(this.context.get(), this.draftTarget(backup), snapshot);
      } catch (RuntimeException e) {
         Problems problems = new Problems();
         problems.error(backup.targetPath(), com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.snapshotCouldValidated", "message", (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage())));
         return new DraftValidator.Result(problems, EditorFeedback.from(problems));
      }
   }

   private boolean isPrivileged(byte[] snapshot) {
      try {
         return DraftInspector.hasPrivilegedActions(DraftDocuments.load(snapshot));
      } catch (Exception e) {
         return false;
      }
   }

   private DraftTarget draftTarget(Backup backup) {
      return new DraftTarget(backup.kind(), null, this.targetFile(backup));
   }

   private Path targetFile(Backup backup) {
      return this.dataDirectory.resolve(backup.kind().directory()).resolve(backup.targetName());
   }

   private Path snapshotFile(Backup backup) {
      return this.dataDirectory.resolve(backup.kind().directory()).resolve(ManagedFileWriter.backupDirectoryName())
         .resolve(backup.snapshotName());
   }

   private static List<String> lines(byte[] bytes) {
      String text;
      try {
         text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
      } catch (CharacterCodingException e) {
         text = new String(bytes, StandardCharsets.UTF_8);
      }

      if (text.isEmpty()) {
         return List.of();
      }

      return List.of(text.split("\r?\n", -1));
   }

   /** Plain LCS line diff, current -> snapshot. Inputs are pre-capped by {@link #MAX_DIFF_INPUT_LINES}. */
   static List<DiffLine> diffLines(List<String> before, List<String> after) {
      int n = before.size();
      int m = after.size();
      int[][] lcs = new int[n + 1][m + 1];
      for (int i = n - 1; i >= 0; i--) {
         for (int j = m - 1; j >= 0; j--) {
            lcs[i][j] = before.get(i).equals(after.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
         }
      }

      List<DiffLine> out = new ArrayList<>();
      int i = 0;
      int j = 0;
      while (i < n && j < m) {
         if (before.get(i).equals(after.get(j))) {
            out.add(new DiffLine(' ', before.get(i)));
            i++;
            j++;
         } else if (lcs[i + 1][j] >= lcs[i][j + 1]) {
            out.add(new DiffLine('-', before.get(i++)));
         } else {
            out.add(new DiffLine('+', after.get(j++)));
         }
      }

      while (i < n) {
         out.add(new DiffLine('-', before.get(i++)));
      }

      while (j < m) {
         out.add(new DiffLine('+', after.get(j++)));
      }

      return out;
   }

   /** Keeps changed lines with one line of context either side; identical regions collapse out. */
   private static List<DiffLine> changedWindow(List<DiffLine> full) {
      boolean[] keep = new boolean[full.size()];
      for (int i = 0; i < full.size(); i++) {
         if (full.get(i).op() != ' ') {
            for (int k = Math.max(0, i - 1); k <= Math.min(full.size() - 1, i + 1); k++) {
               keep[k] = true;
            }
         }
      }

      List<DiffLine> out = new ArrayList<>();
      for (int i = 0; i < full.size(); i++) {
         if (keep[i]) {
            out.add(full.get(i));
         }
      }

      return out;
   }

   // ---- token-bound confirmation ----------------------------------------------------------------------

   /**
    * Starts a restore: resolves the ID, previews it and mints a REVIEW token. Selecting a backup never calls this;
    * the operator must deliberately start Restore. Replaces any earlier pending restore of the same actor.
    */
   public TicketResult beginRestore(EditorActor actor, String id) {
      requireEdit(actor);
      Optional<Backup> found = this.resolve(id);
      if (found.isEmpty()) {
         return new Refused(404, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.gone"));
      }

      Backup backup = found.get();
      if (!backup.restorable()) {
         return new Refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.notRestorable", "reason", backup.unavailableText()));
      }

      Preview preview;
      try {
         preview = this.previewOf(backup);
      } catch (IOException e) {
         return new Refused(500, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.unreadable", "error", messageOf(e)));
      }

      if (preview.privileged() && !EditorPermission.canUsePrivileged(actor)) {
         return new Refused(403, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.privilegedPermission", "permission", EditorPermission.PRIVILEGED));
      }

      synchronized (this.lock) {
         Ticket ticket = this.mint(actor.id(), backup, preview, Stage.REVIEW);
         this.pending.put(actor.id(), ticket);
         return new Issued(ticket, preview);
      }
   }

   /** Moves a REVIEW token to the CONFIRM stage. The REVIEW token is spent; only the returned token can restore. */
   public TicketResult advance(EditorActor actor, String token) {
      requireEdit(actor);
      synchronized (this.lock) {
         Ticket current = this.pending.get(actor.id());
         com.bachcter.velocityconduit.i18n.Text problem = this.check(current, actor, token, Stage.REVIEW);
         if (problem != null) {
            return new Refused(409, problem);
         }

         Ticket next = new Ticket(this.newToken(), current.actor(), current.backupId(), current.kind(), current.targetName(),
            current.snapshotFingerprint(), current.targetFingerprint(), Stage.CONFIRM, this.clock.instant().plus(this.tokenTtl));
         this.pending.put(actor.id(), next);
         return new Issued(next, null);
      }
   }

   /** Cancels the actor's pending restore if the token matches. */
   public boolean cancel(EditorActor actor, String token) {
      synchronized (this.lock) {
         Ticket current = this.pending.get(actor.id());
         if (current == null || token == null || !token.equals(current.token())) {
            return false;
         }

         this.pending.remove(actor.id());
         return true;
      }
   }

   public Optional<Ticket> pending(EditorActor actor) {
      synchronized (this.lock) {
         return Optional.ofNullable(this.pending.get(actor.id()));
      }
   }

   private Ticket mint(UUID actor, Backup backup, Preview preview, Stage stage) {
      return new Ticket(this.newToken(), actor, backup.id(), backup.kind(), backup.targetName(), preview.snapshotFingerprint(),
         preview.targetFingerprint(), stage, this.clock.instant().plus(this.tokenTtl));
   }

   /** Returns a refusal reason, or null when the token is live, the right one, for this actor, stage and time. */
   private com.bachcter.velocityconduit.i18n.Text check(Ticket current, EditorActor actor, String token, Stage stage) {
      if (current == null) {
         return com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.noPending");
      }

      if (token == null || !token.equals(current.token())) {
         return com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.staleToken");
      }

      if (!current.actor().equals(actor.id())) {
         this.pending.remove(actor.id());
         return com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.otherAdmin");
      }

      if (!this.clock.instant().isBefore(current.expiresAt())) {
         this.pending.remove(actor.id());
         return com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.expired");
      }

      if (current.stage() != stage) {
         return com.bachcter.velocityconduit.i18n.Text.of(stage == Stage.CONFIRM ? "diag.backupService.wrongStageReview" : "diag.backupService.wrongStageReviewed");
      }

      return null;
   }

   private String newToken() {
      byte[] bytes = new byte[16];
      this.random.nextBytes(bytes);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
   }

   // ---- restore ---------------------------------------------------------------------------------------

   /**
    * Consumes a CONFIRM token and restores the snapshot. The token is spent whether or not the restore then succeeds;
    * a failure needs a fresh review.
    */
   public RestoreResult restore(EditorActor actor, String token) {
      requireEdit(actor);
      Ticket ticket;
      synchronized (this.lock) {
         Ticket current = this.pending.get(actor.id());
         com.bachcter.velocityconduit.i18n.Text problem = this.check(current, actor, token, Stage.CONFIRM);
         if (problem != null) {
            return RestoreResult.refused(409, problem);
         }

         this.pending.remove(actor.id());
         ticket = current;
      }

      Optional<Backup> found = this.resolve(ticket.backupId());
      if (found.isEmpty()) {
         return RestoreResult.refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.goneStale"));
      }

      Backup backup = found.get();
      if (!backup.restorable()) {
         return RestoreResult.refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.notRestorable", "reason", backup.unavailableText()));
      }

      if (backup.kind() != ticket.kind() || !backup.targetName().equals(ticket.targetName())) {
         return RestoreResult.refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.targetMoved"));
      }

      byte[] snapshot;
      try {
         snapshot = Files.readAllBytes(this.snapshotFile(backup));
      } catch (IOException e) {
         return RestoreResult.refused(500, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.unreadable", "error", messageOf(e)));
      }

      if (!ManagedFileWriter.sha256(snapshot).equals(ticket.snapshotFingerprint())) {
         return RestoreResult.refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.snapshotChanged"));
      }

      if (snapshot.length > MAX_SNAPSHOT_BYTES) {
         return RestoreResult.refused(409, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.snapshotTooLarge"));
      }

      if (this.isPrivileged(snapshot) && !EditorPermission.canUsePrivileged(actor)) {
         return RestoreResult.refused(403, com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.privileged"));
      }

      Path target = this.targetFile(backup);
      boolean recreate = ticket.targetFingerprint() == null;
      DraftTarget draftTarget = this.draftTarget(backup);
      Supplier<DraftValidator.Context> current = this.context;
      ManagedFileWriter.Validator validator = bytes -> DraftValidator.validate(current.get(), draftTarget, bytes).problems();
      String protectedName = backup.snapshotName();
      ManagedFileWriter.Outcome outcome = this.writer.save(target, snapshot, ticket.targetFingerprint(), validator, protectedName);
      if (outcome.saved()) {
         return new RestoreResult(true, 200, com.bachcter.velocityconduit.i18n.Text.of(recreate ? "diag.backupService.recreated"
            : "diag.backupService.restored", "path", backup.targetPath()),
            backup.targetPath(), backup.timestamp(), outcome.backup(), recreate, outcome.problems());
      }

      int status = outcome.problems() != null && outcome.problems().hasErrors() ? 422
         : outcome.error() != null && (outcome.error().contains("changed on disk") || outcome.error().contains("already in progress")) ? 409 : 500;
      com.bachcter.velocityconduit.i18n.Text message = status == 409 && outcome.error() != null && outcome.error().contains("changed on disk")
         ? com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.targetChanged")
         : outcome.errorText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.restoreFailed") : outcome.errorText();
      return new RestoreResult(false, status, message, backup.targetPath(), backup.timestamp(), outcome.backup(), recreate,
         outcome.problems() == null ? new Problems() : outcome.problems());
   }

   // ---- permissions -----------------------------------------------------------------------------------

   private static void requireBrowse(EditorActor actor) {
      if (!EditorPermission.canBrowse(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.youDoHavePermissionBrowse", "browse", EditorPermission.BROWSE));
      }
   }

   private static void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(com.bachcter.velocityconduit.i18n.Text.of("diag.backupService.youDoHavePermissionRestore", "edit", EditorPermission.EDIT));
      }
   }

   private static String messageOf(Exception e) {
      return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
   }
}
