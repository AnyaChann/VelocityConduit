package com.bachcter.velocityconduit.editor;

import com.bachcter.velocityconduit.InternalFiles;
import com.bachcter.velocityconduit.state.Notes;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Persistent provenance for YAML files created through editor-managed flows.
 *
 * <p>Ownership is never inferred from the filename. Each entry contains a stable source ID, the last committed
 * content hash, and a stable filesystem file key. A stale hash or changed file key downgrades the source to MANUAL
 * until an authorized, confirmed editor save refreshes the entry. Filesystems without stable file identity fail
 * closed and keep the source on the confirmation path.
 *
 * <p>Each entry is one of the {@link Notes}. Up to 1.10 they were lines of the file {@code .editor-owned-sources}, which
 * is taken over when it is there. Its first form only stored names; those cannot prove provenance, so they are dropped
 * and such sources are MANUAL once. This is deliberately fail-closed: the next write requires the normal confirmation.
 */
public final class EditorSourceRegistry {
   private static final String NOTES = "editor-files/";
   private static final String OLD_FILE = ".editor-owned-sources";
   private static final String OLD_HEADER = "# velocityconduit-editor-source-registry-v2";
   private static final String FILE_KEY_UNAVAILABLE = "-";
   private static final String SOURCE_PATH = "(commands|triggers)/[a-z0-9_-]{1,64}\\.(yml|yaml)";

   private record Entry(String sourceId, String sha256, String fileKey) {
      /** The entry a note holds, or null when it makes no sense: missing provenance is safer than a false one. */
      static Entry parse(String text) {
         String[] fields = text == null ? new String[0] : text.split("\t", -1);
         if (fields.length != 3 || !fields[1].matches("[a-f0-9]{64}")) {
            return null;
         }

         try {
            UUID.fromString(fields[0]);
            if (!FILE_KEY_UNAVAILABLE.equals(fields[2])) {
               Base64.getUrlDecoder().decode(fields[2]);
            }

            return new Entry(fields[0], fields[1], fields[2]);
         } catch (IllegalArgumentException malformed) {
            return null;
         }
      }

      @Override
      public String toString() {
         return this.sourceId + "\t" + this.sha256 + "\t" + this.fileKey;
      }
   }

   private final Path root;
   private final Notes notes;

   public EditorSourceRegistry(Path root) {
      this(root, true);
   }

   /**
    * @param initialise whether to take over what an older version has written
    */
   public EditorSourceRegistry(Path root, boolean initialise) {
      this.root = root.toAbsolutePath().normalize();
      this.notes = Notes.of(this.root);
      if (initialise) {
         this.takeOver();
      }
   }

   public synchronized TargetPolicy.Source classify(DraftTarget.Kind kind, String name) {
      if (!validName(name)) {
         return TargetPolicy.Source.MANUAL;
      }
      if (isDefaultName(name)) {
         return TargetPolicy.Source.DEFAULT;
      }

      try {
         Entry entry = this.entry(key(kind, name));
         if (entry == null || !matches(entry, path(kind, name))) {
            return TargetPolicy.Source.MANUAL;
         }
         return TargetPolicy.Source.MANAGED;
      } catch (IOException | RuntimeException unavailable) {
         // Broken or unreadable provenance must never grant the editor-managed fast path.
         return TargetPolicy.Source.MANUAL;
      }
   }

   public synchronized TargetPolicy.Source classify(Path file, DraftTarget.Kind kind) {
      if (file == null || file.getFileName() == null) {
         return TargetPolicy.Source.MANUAL;
      }
      Path expected = path(kind, file.getFileName().toString());
      if (!file.toAbsolutePath().normalize().equals(expected)) {
         return TargetPolicy.Source.MANUAL;
      }
      return this.classify(kind, file.getFileName().toString());
   }

   /** True when any record exists, even if its current fingerprint is stale. */
   public synchronized boolean hasRecord(DraftTarget.Kind kind, String name) {
      return this.entry(key(kind, name)) != null;
   }

   /**
    * Register the current file as editor-created, or refresh an existing record after an explicitly confirmed save.
    * The file must already exist; this captures its post-commit bytes and filesystem identity.
    *
    * @return false when files have no identity here (Java on Windows gives none): nothing is recorded and the file counts as
    *    written by hand. That is how such a server is meant to work, and no reason for a warning
    * @throws IOException when the record could not be written
    */
   public synchronized boolean markEditor(DraftTarget.Kind kind, String name) throws IOException {
      return this.markEditor(kind, name, false);
   }

   /**
    * Register the committed file. Existing source IDs are preserved only when the caller verified the source
    * immediately before an authorized editor save; stale/manual same-path records start a new source identity.
    */
   public synchronized boolean markEditor(DraftTarget.Kind kind, String name, boolean preserveExistingSourceId) throws IOException {
      if (!validName(name) || isDefaultName(name)) {
         throw new IOException("invalid or reserved editor-owned YAML filename");
      }

      Path file = path(kind, name);
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         throw new IOException("cannot register editor ownership for a missing or non-regular YAML file");
      }

      String fileKey = encodedFileKey(file);
      if (fileKey == null) {
         return false;
      }

      Entry previous = this.entry(key(kind, name));
      String sourceId = preserveExistingSourceId && previous != null
         ? previous.sourceId() : UUID.randomUUID().toString();
      this.write(key(kind, name), new Entry(sourceId, ManagedFileWriter.sha256(Files.readAllBytes(file)), fileKey));
      return true;
   }

   public synchronized void unmark(DraftTarget.Kind kind, String name) throws IOException {
      this.write(key(kind, name), null);
   }

   /**
    * Move trusted provenance with a file rename. An existing but stale record is removed rather than transferred.
    * The filesystem move preserves the underlying file key where supported.
    */
   public synchronized boolean move(DraftTarget.Kind kind, String oldName, String newName) throws IOException {
      Entry previous = this.entry(key(kind, oldName));
      if (previous == null) {
         return false;
      }

      if (!validName(newName) || isDefaultName(newName) || !matches(previous, path(kind, oldName))) {
         this.write(key(kind, oldName), null);
         return false;
      }

      // Keep the old entry until the filesystem rename succeeds. The caller removes it after success, or
      // removes the new entry on rollback, so a rejected rename never strips provenance from the restored source.
      this.write(key(kind, newName), previous);
      return true;
   }

   /** Files the editor made up to 1.10, or while such a version ran again. */
   private void takeOver() {
      Path file = InternalFiles.resolve(this.root, OLD_FILE);
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         return;
      }

      try {
         List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
         if (!lines.isEmpty() && OLD_HEADER.equals(lines.get(0))) {
            for (String line : lines) {
               String[] fields = line.trim().split("\t", 2);
               Entry entry = fields.length < 2 ? null : Entry.parse(fields[1]);
               if (entry != null && fields[0].matches(SOURCE_PATH)) {
                  this.write(fields[0], entry);
               }
            }
         }

         Files.delete(file);
      } catch (IOException e) {
         // the file stays for the next start; until then its sources count as manual, which only asks for more confirmation
      }
   }

   /** The record of a file; null when there is none, or when that cannot be told now, which is as good as none. */
   private Entry entry(String key) {
      try {
         return Entry.parse(this.notes.read(NOTES + key));
      } catch (IOException unreadable) {
         return null;
      }
   }

   private void write(String key, Entry entry) throws IOException {
      this.notes.write(NOTES + key, entry == null ? null : entry.toString());
   }

   private static boolean matches(Entry entry, Path file) throws IOException {
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         return false;
      }
      if (!entry.sha256().equals(ManagedFileWriter.sha256(Files.readAllBytes(file)))) {
         return false;
      }

      // A content hash alone cannot distinguish a deleted-and-recreated identical file. If the filesystem does
      // not expose a stable file identity, fail closed and keep this source on the confirmation path.
      if (FILE_KEY_UNAVAILABLE.equals(entry.fileKey())) {
         return false;
      }
      String currentFileKey = encodedFileKey(file);
      return currentFileKey != null && entry.fileKey().equals(currentFileKey);
   }

   /** What tells the file from another one put in its place under the same name; null where the system does not say. */
   private static String encodedFileKey(Path file) throws IOException {
      Object key = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).fileKey();
      if (key == null) {
         return null;
      }
      return Base64.getUrlEncoder().withoutPadding()
         .encodeToString(key.toString().getBytes(StandardCharsets.UTF_8));
   }

   private Path path(DraftTarget.Kind kind, String name) {
      return this.root.resolve(kind.directory()).resolve(name).toAbsolutePath().normalize();
   }

   private static boolean validName(String name) {
      return name != null && name.matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");
   }

   private static boolean isDefaultName(String name) {
      return name.equalsIgnoreCase("default.yaml") || name.equalsIgnoreCase("default.yml");
   }

   private static String key(DraftTarget.Kind kind, String name) {
      return kind.directory() + "/" + name.toLowerCase(Locale.ROOT);
   }
}
