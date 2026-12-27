package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.Notes;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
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
 * <p>What it is: one of the {@link Notes} per admin and kind ({@code drafts/<id>.commands}, {@code drafts/<id>.triggers}),
 * a small JSON text: the target, the file fingerprint the draft was opened against, the text of the file as opened, and the
 * edited text. (Up to 1.10 it was a file in {@code .editor-drafts/}, which is taken over.) What it is not: it is never read
 * as configuration, never applied, and a restored draft is an ordinary pending draft that must still be reviewed,
 * validated, permission-checked and confirmed like any other; the save path still refuses it if the file changed
 * meanwhile. Entries older than 24 hours, malformed, oversize, or naming anything but a Commands/Triggers YAML file inside
 * the data folder are deleted unread.
 *
 * <p>The journal is reconciled on a timer ({@link #tick()}), so a crash can lose the last few seconds of edits; an orderly
 * shutdown calls {@link #flushAndFreeze()}, after which the disconnects that shutdown causes can no longer delete entries.
 */
public final class DraftJournal implements DraftSessionManager.Journal {
   public static final String NOTES = "drafts/";
   /** Where the entries were up to 1.10, each in a file of its own. */
   public static final String OLD_DIRECTORY = ".editor-drafts";
   public static final int VERSION = 1;
   public static final long MAX_AGE_MILLIS = 24L * 60 * 60 * 1000;
   public static final int MAX_CHARS = 16 * 1024 * 1024;
   private static final int MAX_TEXT_CHARS = FileSize.MAX_BYTES;

   private static final Pattern SLOT = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}(?:\\.(?:commands|triggers))?");
   private static final Pattern SOURCE_FILE = Pattern.compile("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");
   private static final Pattern NAME = Pattern.compile("[^\\p{Cntrl}/\\\\]{1,64}");
   private static final Gson GSON = new Gson();

   private final Path dataDirectory;
   private final Notes notes;
   private final DraftSessionManager sessions;
   private final BooleanSupplier enabled;
   private final LongSupplier clock;
   private final Consumer<Text> warn;
   // M36: keyed by slot, "<admin>.<kind directory>", which is also the name of the entry
   private final ConcurrentLinkedQueue<String> dropped = new ConcurrentLinkedQueue<>();
   private final Map<String, String> written = new HashMap<>();
   /** With the journal off: whether everything there was is deleted. */
   private boolean cleared;
   private boolean frozen;

   public DraftJournal(Path dataDirectory, DraftSessionManager sessions, BooleanSupplier enabled, LongSupplier clock, Consumer<Text> warn) {
      this.dataDirectory = dataDirectory;
      this.notes = Notes.of(dataDirectory);
      this.sessions = sessions;
      this.enabled = enabled;
      this.clock = clock;
      this.warn = warn == null ? message -> { } : warn;
      sessions.setJournal(this);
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

   private static UUID adminOf(String slot) {
      return UUID.fromString(slot.substring(0, 36));
   }

   /** The slots there are entries for. */
   private List<String> slots() throws IOException {
      return this.notes.names(NOTES).stream().map(name -> name.substring(NOTES.length())).toList();
   }

   /** Reads the journal back into memory. Call once at startup, only when the journal is on. Returns how many drafts came back. */
   public synchronized int restoreAll() {
      if (!this.enabled.getAsBoolean()) {
         return 0;
      }

      this.leaveOldFolder(true);
      int restored = 0;
      try {
         for (String slot : this.slots()) {
            try {
               DraftSession session = SLOT.matcher(slot).matches() ? this.read(this.notes.read(NOTES + slot), adminOf(slot)) : null;
               if (session != null && this.sessions.restore(session)) {
                  // an entry under the older name, without the kind, is written again under its slot at the next pass
                  if (slot.equals(slot(session.snapshot()))) {
                     this.written.put(slot, key(session.snapshot()));
                  }
                  restored++;
               } else {
                  this.delete(slot);
               }
            } catch (Exception e) {
               this.warn.accept(Text.of("log.draftJournal.notRestored", "file", slot, "error", e.getClass().getSimpleName()));
               this.delete(slot);
            }
         }
      } catch (IOException e) {
         this.warn.accept(Text.of("log.draftJournal.readFailed", "error", String.valueOf(e)));
      }

      return restored;
   }

   /** One reconcile pass: forget dropped drafts, write changed ones, remove entries of admins with no live draft. */
   public synchronized void tick() {
      if (this.frozen) {
         return;
      }

      if (!this.enabled.getAsBoolean()) {
         this.dropped.clear();
         this.written.clear();
         if (!this.cleared) {
            this.leaveOldFolder(false);
            this.cleared = this.purge(Set.of());
         }

         return;
      }

      this.cleared = false;

      String gone;
      while ((gone = this.dropped.poll()) != null) {
         this.written.remove(gone);
         this.delete(gone);
      }

      Set<String> live = new HashSet<>();
      for (DraftSession.Snapshot snapshot : this.sessions.snapshots()) {
         String slot = slot(snapshot);
         live.add(slot);
         if (!snapshot.changed()) {
            if (this.written.remove(slot) != null) {
               this.delete(slot);
            }
            continue;
         }

         String key = key(snapshot);
         if (!key.equals(this.written.get(slot))) {
            try {
               this.write(snapshot);
               this.written.put(slot, key);
            } catch (Exception e) {
               this.warn.accept(Text.of("log.draftJournal.writeFailed", "error", String.valueOf(e)));
            }
         }
      }

      this.written.keySet().removeIf(id -> !live.contains(id));
      this.purge(live);
   }

   /** Writes every changed draft now and stops all deletions: the proxy is shutting down and its disconnects must not erase the journal. */
   public synchronized void flushAndFreeze() {
      if (!this.frozen && this.enabled.getAsBoolean()) {
         this.dropped.clear();
         this.tick();
      }

      this.frozen = true;
   }

   // ---- entries ------------------------------------------------------------------------------------

   private static String key(DraftSession.Snapshot snapshot) {
      return snapshot.sessionId() + ":" + snapshot.revision();
   }

   private void write(DraftSession.Snapshot snapshot) throws IOException {
      if (snapshot.baseText().length() > MAX_TEXT_CHARS || snapshot.draftText().length() > MAX_TEXT_CHARS
         || snapshot.originalSourceText().length() > MAX_TEXT_CHARS
         || snapshot.typedText() != null && snapshot.typedText().length() > MAX_TEXT_CHARS) {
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
      if (snapshot.typedText() != null) {
         json.addProperty("typed", snapshot.typedText());
      }
      String text = GSON.toJson(json);
      if (text.length() > MAX_CHARS) {
         throw new IOException("draft too large");
      }

      this.notes.write(NOTES + slot(snapshot), text);
   }

   /** Validates one entry strictly; null means "do not restore" (the caller deletes it). */
   private DraftSession read(String text, UUID admin) throws Exception {
      if (text == null || text.length() > MAX_CHARS) {
         return null;
      }

      JsonObject json = JsonParser.parseString(text).getAsJsonObject();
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
      String typed = json.has("typed") ? json.get("typed").getAsString() : null;
      if (base.length() > MAX_TEXT_CHARS || original.length() > MAX_TEXT_CHARS || draft.length() > MAX_TEXT_CHARS
         || typed != null && typed.length() > MAX_TEXT_CHARS) {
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
      return DraftSession.restored(admin, target, document, base, fingerprint, original, typed, revision, this.sessions.now());
   }

   /** Deletes the entries of all other slots. Returns whether that worked. */
   private boolean purge(Set<String> live) {
      try {
         for (String slot : this.slots()) {
            if (!live.contains(slot)) {
               this.notes.write(NOTES + slot, null);
            }
         }

         return true;
      } catch (IOException e) {
         return false; // the next pass tries again
      }
   }

   private void delete(String slot) {
      try {
         this.notes.write(NOTES + slot, null);
      } catch (IOException e) {
         this.warn.accept(Text.of("log.draftJournal.deleteFailed", "error", String.valueOf(e)));
      }
   }

   /** Empties the folder an older version kept its entries in, and removes it unless something else is in there. */
   private void leaveOldFolder(boolean takeOver) {
      Path directory = this.dataDirectory.resolve(OLD_DIRECTORY);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
         return;
      }

      try {
         List<Path> files;
         try (Stream<Path> listing = Files.list(directory)) {
            files = listing.filter(file -> Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)).toList();
         }

         for (Path file : files) {
            this.leaveOldFile(file, takeOver);
         }

         Files.delete(directory);
      } catch (DirectoryNotEmptyException e) {
         // that is not ours
      } catch (IOException e) {
         this.warn.accept(Text.of("log.draftJournal.readFailed", "error", String.valueOf(e)));
      }
   }

   private void leaveOldFile(Path file, boolean takeOver) throws IOException {
      String name = file.getFileName().toString();
      String slot = name.endsWith(".json") ? name.substring(0, name.length() - 5) : "";
      boolean isEntry = SLOT.matcher(slot).matches();
      if (!isEntry && !name.endsWith(".tmp")) {
         return;
      }

      if (isEntry && takeOver && Files.size(file) <= MAX_CHARS) {
         String text;
         try {
            text = Files.readString(file, StandardCharsets.UTF_8);
         } catch (IOException e) {
            text = null;
            this.warn.accept(Text.of("log.draftJournal.notRestored", "file", name, "error", e.getClass().getSimpleName()));
         }

         this.notes.write(NOTES + slot, text);
      }

      Files.delete(file);
   }

   /** Test and diagnostics helper: the admins that currently have a journal entry (one per entry). */
   public List<UUID> entries() {
      try {
         return this.slots().stream().filter(slot -> SLOT.matcher(slot).matches()).map(DraftJournal::adminOf).toList();
      } catch (IOException e) {
         return List.of();
      }
   }
}
