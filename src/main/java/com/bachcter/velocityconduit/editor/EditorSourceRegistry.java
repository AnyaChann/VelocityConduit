package com.bachcter.velocityconduit.editor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent provenance for YAML files created through editor-managed flows.
 *
 * <p>Ownership is never inferred from the filename. Each entry contains a stable source ID, the last committed
 * content hash, and a stable filesystem file key. A stale hash or changed file key downgrades the source to MANUAL
 * until an authorized, confirmed editor save refreshes the manifest. Filesystems without stable file identity fail
 * closed and keep the source on the confirmation path.
 *
 * <p>The v1 registry only stored names, and the earlier underscore migration inferred ownership from names. Those
 * records cannot prove provenance, so upgrading discards them and treats those sources as MANUAL once. This is
 * deliberately fail-closed: the next write requires the normal confirmation flow.
 */
public final class EditorSourceRegistry {
   private static final String INDEX = ".editor-owned-sources";
   private static final String HEADER = "# velocityconduit-editor-source-registry-v2";
   private static final String WARNING =
      "# WARNING: This file is managed automatically by VelocityConduit. Do not edit, rename, or delete it manually.\n" +
      "# It records verified ownership of YAML files; changing it can make editor-managed files appear manual\n" +
      "# and alter the editor's confirmation flow. Leave this file untouched; use supported command/editor workflows\n" +
      "# for changes, and back up the data directory before any manual maintenance.\n";
   private static final String FILE_KEY_UNAVAILABLE = "-";
   private static final String SOURCE_PATH = "(commands|triggers)/[a-z0-9_-]{1,64}\\.(yml|yaml)";

   private record Entry(String path, String sourceId, String sha256, String fileKey) {
   }

   private final Path root;
   private final Path indexFile;

   public EditorSourceRegistry(Path root) {
      this(root, true);
   }

   /**
    * @param initialise whether to initialise or safely upgrade the persistent registry
    */
   public EditorSourceRegistry(Path root, boolean initialise) {
      this.root = root.toAbsolutePath().normalize();
      this.indexFile = com.bachcter.velocityconduit.InternalFiles.resolve(this.root, INDEX);
      if (initialise) {
         this.initialiseManifest();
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
         Entry entry = this.entries().get(key(kind, name));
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

   /** True when any manifest record exists, even if its current fingerprint is stale. */
   public synchronized boolean hasRecord(DraftTarget.Kind kind, String name) {
      try {
         return this.entries().containsKey(key(kind, name));
      } catch (RuntimeException unavailable) {
         return false;
      }
   }

   /**
    * Register the current file as editor-created, or refresh an existing record after an explicitly confirmed save.
    * The file must already exist; this captures its post-commit bytes and filesystem identity.
    */
   public synchronized void markEditor(DraftTarget.Kind kind, String name) throws IOException {
      this.markEditor(kind, name, false);
   }

   /**
    * Register the committed file. Existing source IDs are preserved only when the caller verified the source
    * immediately before an authorized editor save; stale/manual same-path records start a new source identity.
    */
   public synchronized void markEditor(DraftTarget.Kind kind, String name, boolean preserveExistingSourceId) throws IOException {
      if (!validName(name) || isDefaultName(name)) {
         throw new IOException("invalid or reserved editor-owned YAML filename");
      }

      Path file = path(kind, name);
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
         throw new IOException("cannot register editor ownership for a missing or non-regular YAML file");
      }

      Map<String, Entry> values = this.entries();
      String entryKey = key(kind, name);
      Entry previous = values.get(entryKey);
      String sourceId = preserveExistingSourceId && previous != null
         ? previous.sourceId() : UUID.randomUUID().toString();
      values.put(entryKey, entry(entryKey, sourceId, file));
      this.write(values);
   }

   public synchronized void unmark(DraftTarget.Kind kind, String name) throws IOException {
      Map<String, Entry> values = this.entries();
      if (values.remove(key(kind, name)) != null) {
         this.write(values);
      }
   }

   /**
    * Move trusted provenance with a file rename. An existing but stale record is removed rather than transferred.
    * The filesystem move preserves the underlying file key where supported.
    */
   public synchronized boolean move(DraftTarget.Kind kind, String oldName, String newName) throws IOException {
      Map<String, Entry> values = this.entries();
      String oldKey = key(kind, oldName);
      Entry previous = values.get(oldKey);
      if (previous == null) {
         return false;
      }

      if (!validName(newName) || isDefaultName(newName) || !matches(previous, path(kind, oldName))) {
         values.remove(oldKey);
         this.write(values);
         return false;
      }

      // Keep the old entry until the filesystem rename succeeds. The caller removes it after success, or
      // removes the new entry on rollback, so a rejected rename never strips provenance from the restored source.
      String newKey = key(kind, newName);
      values.put(newKey, new Entry(newKey, previous.sourceId(), previous.sha256(), previous.fileKey()));
      this.write(values);
      return true;
   }

   private void initialiseManifest() {
      Path index = this.indexFile;
      try {
         if (Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS)) {
            boolean currentVersion;
            try (var reader = Files.newBufferedReader(index, StandardCharsets.UTF_8)) {
               currentVersion = HEADER.equals(reader.readLine());
            }
            if (currentVersion) {
               // Upgrade older v2 manifests too; otherwise existing installations would never see the warning
               // unless a subsequent editor operation happened to rewrite the registry.
               String existing = Files.readString(index, StandardCharsets.UTF_8);
               if (!existing.contains("# WARNING: This file is managed automatically by VelocityConduit")) {
                  this.write(this.entries());
               }
               return;
            }
         }

         // A v1 name-only record cannot establish provenance. Replace it with an empty v2 manifest; sources remain
         // on disk and will be treated as manual until deliberately registered through an editor-owned creation.
         this.write(Map.of());
      } catch (IOException e) {
         throw new IllegalStateException("Could not initialise the editor-owned YAML source registry.", e);
      }
   }

   private synchronized Map<String, Entry> entries() {
      Map<String, Entry> values = new LinkedHashMap<>();
      Path index = this.indexFile;
      if (!Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS)) {
         return values;
      }

      try (var reader = Files.newBufferedReader(index, StandardCharsets.UTF_8)) {
         if (!HEADER.equals(reader.readLine())) {
            return values;
         }

         String line;
         while ((line = reader.readLine()) != null) {
            String[] fields = line.trim().split("\\t", -1);
            if (fields.length != 4) {
               continue;
            }
            String entryPath = fields[0].toLowerCase(Locale.ROOT);
            String sourceId = fields[1];
            String hash = fields[2].toLowerCase(Locale.ROOT);
            String fileKey = fields[3];
            if (!entryPath.matches(SOURCE_PATH) || !hash.matches("[a-f0-9]{64}")) {
               continue;
            }
            try {
               UUID.fromString(sourceId);
               if (!FILE_KEY_UNAVAILABLE.equals(fileKey)) {
                  Base64.getUrlDecoder().decode(fileKey);
               }
               values.put(entryPath, new Entry(entryPath, sourceId, hash, fileKey));
            } catch (IllegalArgumentException malformed) {
               // Ignore malformed entries. Missing provenance is safer than a false editor-owned classification.
            }
         }
      } catch (IOException e) {
         throw new IllegalStateException("Could not read the editor-owned YAML source registry.", e);
      }
      return values;
   }

   private void write(Map<String, Entry> values) throws IOException {
      Files.createDirectories(this.indexFile.getParent());
      Path temp = Files.createTempFile(this.indexFile.getParent(), INDEX + ".", ".tmp");
      try {
         StringBuilder body = new StringBuilder(HEADER).append('\n').append(WARNING);
         values.values().stream()
            .sorted(java.util.Comparator.comparing(Entry::path))
            .forEach(entry -> body.append(entry.path()).append('\t')
               .append(entry.sourceId()).append('\t')
               .append(entry.sha256()).append('\t')
               .append(entry.fileKey()).append('\n'));
         Files.writeString(temp, body, StandardCharsets.UTF_8, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
         try {
            Files.move(temp, this.indexFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING,
               java.nio.file.StandardCopyOption.ATOMIC_MOVE);
         } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temp, this.indexFile, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
         }
      } finally {
         Files.deleteIfExists(temp);
      }
   }

   private static Entry entry(String path, String sourceId, Path file) throws IOException {
      byte[] bytes = Files.readAllBytes(file);
      String fileKey = encodedFileKey(file);
      if (fileKey == null) {
         throw new IOException("the filesystem does not expose a stable file identity; this source will remain manual");
      }
      return new Entry(path, sourceId, ManagedFileWriter.sha256(bytes), fileKey);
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
