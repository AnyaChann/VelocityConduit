package com.bachcter.velocityconduit.editor;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.bachcter.velocityconduit.i18n.Text;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M15c.5: an optional journal that lets an open draft survive a proxy restart. Off by default
 * ({@code editor.drafts.journal}); with it off nothing is written and anything left over is deleted.
 *
 * <p>What it is: one small JSON file per admin and kind (M36: {@code <id>.commands.json}, {@code <id>.triggers.json}; an older
 * {@code <id>.json} is still read) in {@code .editor-drafts/} (the target, the file fingerprint the draft was
 * opened against, the text of the file as opened, and the edited text), written atomically with owner-only permissions
 * where the platform has them. What it is not: it is never read as configuration, never applied, and a restored draft is an
 * ordinary pending draft that must still be reviewed, validated, permission-checked and confirmed like any other; the save
 * path still refuses it if the file changed meanwhile. Files older than 24 hours, malformed, oversize, or naming anything
 * but a Commands/Triggers YAML file inside the data folder are deleted unread.
 *
 * <p>The journal is reconciled on a timer ({@link #tick()}), so a crash can lose the last few seconds of edits; an orderly
 * shutdown calls {@link #flushAndFreeze()}, after which the disconnects that shutdown causes can no longer delete entries.
 */
public final class DraftJournal implements DraftSessionManager.Journal {
   public static final String DIRECTORY = ".editor-drafts";
   public static final int VERSION = 1;
   public static final long MAX_AGE_MILLIS = 24L * 60 * 60 * 1000;
   public static final int MAX_FILE_BYTES = 4 * 1024 * 1024;
   private static final int MAX_TEXT_CHARS = 1024 * 1024;

   private static final Pattern FILE = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?:\\.(?:commands|triggers))?\\.json");
   private static final Pattern SOURCE_FILE = Pattern.compile("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");
   private static final Pattern NAME = Pattern.compile("[^\\p{Cntrl}/\\\\]{1,64}");
   private static final Gson GSON = new Gson();

   private final Path dataDirectory;
   private final Path directory;
   private final DraftSessionManager sessions;
   private final BooleanSupplier enabled;
   private final LongSupplier clock;
   private final Consumer<Text> warn;
   // M36: keyed by slot, "<admin>.<kind directory>", the name of the draft's file without ".json"
   private final ConcurrentLinkedQueue<String> dropped = new ConcurrentLinkedQueue<>();
   private final Map<String, String> written = new HashMap<>();
   private boolean frozen;

   public DraftJournal(Path dataDirectory, DraftSessionManager sessions, BooleanSupplier enabled, LongSupplier clock, Consumer<Text> warn) {
      this.dataDirectory = dataDirectory;
      this.directory = dataDirectory.resolve(DIRECTORY);
      this.sessions = sessions;
      this.enabled = enabled;
      this.clock = clock;
      this.warn = warn == null ? message -> { } : warn;
      sessions.setJournal(this);
   }

   public Path directory() {
      return this.directory;
   }

   @Override
   public void dropped(UUID admin, DraftTarget.Kind kind) {
      if (admin != null && kind != null) {
         this.dropped.add(slot(admin, kind));
      }
   }

   private static String slot(UUID admin, DraftTarget.Kind kind) {
      return admin + "." + kind.directory();
   }

   private static String slot(DraftSession.Snapshot snapshot) {
      return slot(snapshot.admin(), snapshot.target().kind());
   }

   private static UUID adminOf(String fileName) {
      return UUID.fromString(fileName.substring(0, 36));
   }

   private static String slotOf(String fileName) {
      return fileName.substring(0, fileName.length() - 5);
   }

   /** Reads the journal back into memory. Call once at startup, only when the journal is on. Returns how many drafts came back. */
   public synchronized int restoreAll() {
      if (!this.enabled.getAsBoolean() || !Files.isDirectory(this.directory)) {
         return 0;
      }

      int restored = 0;
      try (Stream<Path> listing = Files.list(this.directory)) {
         for (Path file : listing.toList()) {
            String name = file.getFileName().toString();
            if (name.endsWith(".tmp")) {
               this.delete(file);
               continue;
            }

            if (!FILE.matcher(name).matches() || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
               continue;
            }

            try {
               DraftSession session = this.read(file, adminOf(name));
               if (session != null && this.sessions.restore(session)) {
                  // a file under the older name is written again under its slot at the next pass
                  if (slotOf(name).equals(slot(session.snapshot()))) {
                     this.written.put(slot(session.snapshot()), key(session.snapshot()));
                  }
                  restored++;
               } else {
                  this.delete(file);
               }
            } catch (Exception e) {
               this.warn.accept(Text.of("log.draftJournal.notRestored", "file", name, "error", e.getClass().getSimpleName()));
               this.delete(file);
            }
         }
      } catch (IOException e) {
         this.warn.accept(Text.of("log.draftJournal.readFailed", "error", e.getClass().getSimpleName()));
      }

      return restored;
   }

   /** One reconcile pass: forget dropped drafts, write changed ones, remove files of admins with no live draft. */
   public synchronized void tick() {
      if (this.frozen) {
         return;
      }

      if (!this.enabled.getAsBoolean()) {
         this.dropped.clear();
         this.written.clear();
         this.purge();
         return;
      }

      String gone;
      while ((gone = this.dropped.poll()) != null) {
         this.written.remove(gone);
         this.delete(this.fileFor(gone));
      }

      Set<String> live = new HashSet<>();
      for (DraftSession.Snapshot snapshot : this.sessions.snapshots()) {
         String slot = slot(snapshot);
         live.add(slot);
         if (!snapshot.changed()) {
            if (this.written.remove(slot) != null) {
               this.delete(this.fileFor(slot));
            }
            continue;
         }

         String key = key(snapshot);
         if (!key.equals(this.written.get(slot))) {
            try {
               this.write(snapshot);
               this.written.put(slot, key);
            } catch (Exception e) {
               this.warn.accept(Text.of("log.draftJournal.writeFailed", "error", e.getClass().getSimpleName()));
            }
         }
      }

      this.written.keySet().removeIf(id -> !live.contains(id));
      if (Files.isDirectory(this.directory)) {
         try (Stream<Path> listing = Files.list(this.directory)) {
            for (Path file : listing.toList()) {
               String name = file.getFileName().toString();
               if (FILE.matcher(name).matches() && !live.contains(slotOf(name))) {
                  this.delete(file);
               }
            }
         } catch (IOException ignored) {
            // Next pass.
         }
      }
   }

   /** Writes every changed draft now and stops all deletions: the proxy is shutting down and its disconnects must not erase the journal. */
   public synchronized void flushAndFreeze() {
      if (!this.frozen && this.enabled.getAsBoolean()) {
         this.dropped.clear();
         this.tick();
      }

      this.frozen = true;
   }

   // ---- files --------------------------------------------------------------------------------------

   private Path fileFor(String slot) {
      return this.directory.resolve(slot + ".json");
   }

   private static String key(DraftSession.Snapshot snapshot) {
      return snapshot.sessionId() + ":" + snapshot.revision();
   }

   private void write(DraftSession.Snapshot snapshot) throws IOException {
      if (snapshot.baseText().length() > MAX_TEXT_CHARS || snapshot.draftText().length() > MAX_TEXT_CHARS
         || snapshot.originalSourceText().length() > MAX_TEXT_CHARS) {
         throw new IOException("draft too large");
      }

      JsonObject json = new JsonObject();
      json.addProperty("v", VERSION);
      json.addProperty("actor", snapshot.admin().toString());
      json.addProperty("kind", snapshot.target().kind().name());
      json.addProperty("name", snapshot.target().name());
      json.addProperty("file", snapshot.target().file().getFileName().toString());
      json.addProperty("manual", snapshot.target().allowManualAppend());
      json.addProperty("editorManaged", snapshot.target().editorManagedCreation());
      if (snapshot.baseFingerprint() != null) {
         json.addProperty("fingerprint", snapshot.baseFingerprint());
      }

      json.addProperty("revision", snapshot.revision());
      json.addProperty("savedAt", this.clock.getAsLong());
      json.addProperty("base", snapshot.baseText());
      json.addProperty("original", snapshot.originalSourceText());
      json.addProperty("draft", snapshot.draftText());
      byte[] bytes = GSON.toJson(json).getBytes(StandardCharsets.UTF_8);
      if (bytes.length > MAX_FILE_BYTES) {
         throw new IOException("draft too large");
      }

      if (!Files.isDirectory(this.directory)) {
         Files.createDirectories(this.directory);
         try {
            Files.setPosixFilePermissions(this.directory, PosixFilePermissions.fromString("rwx------"));
         } catch (UnsupportedOperationException | IOException ignored) {
            // Not a POSIX file system.
         }
      }

      Path target = this.fileFor(slot(snapshot));
      Path temp = this.directory.resolve(slot(snapshot) + ".json.tmp");
      Files.write(temp, bytes);
      try {
         Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------"));
      } catch (UnsupportedOperationException | IOException ignored) {
         // Not a POSIX file system.
      }

      try {
         Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
      } catch (AtomicMoveNotSupportedException e) {
         Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
      }
   }

   /** Validates one entry strictly; null means "do not restore" (the caller deletes the file). */
   private DraftSession read(Path file, UUID admin) throws Exception {
      if (Files.size(file) > MAX_FILE_BYTES) {
         return null;
      }

      JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
      if (json.get("v").getAsInt() != VERSION || !admin.toString().equals(json.get("actor").getAsString())) {
         return null;
      }

      long savedAt = json.get("savedAt").getAsLong();
      long now = this.clock.getAsLong();
      if (now - savedAt > MAX_AGE_MILLIS || savedAt - now > 3_600_000L) {
         return null;
      }

      DraftTarget.Kind kind = DraftTarget.Kind.valueOf(json.get("kind").getAsString());
      String name = json.get("name").getAsString();
      String fileName = json.get("file").getAsString();
      if (!NAME.matcher(name).matches() || !SOURCE_FILE.matcher(fileName).matches()) {
         return null;
      }

      Path source = this.dataDirectory.resolve(kind.directory()).resolve(fileName).normalize();
      if (!source.startsWith(this.dataDirectory.resolve(kind.directory()).normalize())) {
         return null;
      }

      String base = json.get("base").getAsString();
      String original = json.get("original").getAsString();
      String draft = json.get("draft").getAsString();
      if (base.length() > MAX_TEXT_CHARS || original.length() > MAX_TEXT_CHARS || draft.length() > MAX_TEXT_CHARS) {
         return null;
      }

      int revision = json.get("revision").getAsInt();
      if (revision < 0) {
         return null;
      }

      String fingerprint = json.has("fingerprint") ? json.get("fingerprint").getAsString() : null;
      YamlDocument document = DraftDocuments.load(draft);
      DraftTarget target = new DraftTarget(kind, name, source, json.get("manual").getAsBoolean(), json.get("editorManaged").getAsBoolean());
      // The idle clock starts now, on the manager's own clock: a restored draft gets a full idle window to be picked up.
      return DraftSession.restored(admin, target, document, base, fingerprint, original, revision, this.sessions.now());
   }

   private void purge() {
      if (!Files.isDirectory(this.directory)) {
         return;
      }

      try (Stream<Path> listing = Files.list(this.directory)) {
         for (Path file : listing.toList()) {
            String name = file.getFileName().toString();
            if (FILE.matcher(name).matches() || name.endsWith(".tmp")) {
               this.delete(file);
            }
         }
      } catch (IOException ignored) {
         // Next pass.
      }
   }

   private void delete(Path file) {
      try {
         Files.deleteIfExists(file);
      } catch (IOException e) {
         this.warn.accept(Text.of("log.draftJournal.deleteFailed", "error", e.getClass().getSimpleName()));
      }
   }

   /** Test and diagnostics helper: the admins that currently have a journal file (one entry per file). */
   public List<UUID> entries() {
      try (Stream<Path> listing = Files.isDirectory(this.directory) ? Files.list(this.directory) : Stream.<Path>empty()) {
         return listing.map(path -> path.getFileName().toString()).filter(name -> FILE.matcher(name).matches())
            .map(DraftJournal::adminOf).toList();
      } catch (IOException e) {
         return List.of();
      }
   }
}
