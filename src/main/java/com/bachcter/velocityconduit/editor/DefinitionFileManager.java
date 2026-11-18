package com.bachcter.velocityconduit.editor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * File-level CRUD for the two allow-listed YAML source directories. Requests carry a basename, never a path; the server
 * derives the physical path from the requested kind and its own data directory. Writes use ManagedFileWriter so they
 * are backed up, reloaded and rolled back if the real loader rejects the new configuration.
 */
public final class DefinitionFileManager {
   public record FileEntry(
      String name, String path, String origin, int definitions, long sizeBytes, String fingerprint
   ) {
   }

   public record Mutation(
      int status, boolean changed, boolean confirmationRequired, boolean defaultRecreated,
      String path, String origin, String backup, com.bachcter.velocityconduit.i18n.Text text
   ) {
      /** The message in English. */
      public String message() {
         return this.text == null ? null : this.text.english();
      }

      static Mutation failure(int status, com.bachcter.velocityconduit.i18n.Text message) {
         return new Mutation(status, false, false, false, null, null, null, message);
      }

      static Mutation confirmation(String path, String origin, com.bachcter.velocityconduit.i18n.Text message) {
         return new Mutation(409, false, true, false, path, origin, null, message);
      }
   }

   private static final Predicate<String> YAML_NAME = name ->
      name != null && name.matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)");
   private final Path dataDirectory;
   private final ManagedFileWriter writer;
   private final EditorSourceRegistry sources;
   private static final String NO_DEFAULT_SEED_MARKER = ".editor-no-default-seed";

   public DefinitionFileManager(Path dataDirectory, ManagedFileWriter writer) {
      this(dataDirectory, writer, new EditorSourceRegistry(dataDirectory));
   }

   public DefinitionFileManager(Path dataDirectory, ManagedFileWriter writer, EditorSourceRegistry sources) {
      this.dataDirectory = Objects.requireNonNull(dataDirectory).toAbsolutePath().normalize();
      // A null writer is used by read-only dry-run/editor fixtures. Listing remains available; mutations refuse.
      this.writer = writer;
      this.sources = Objects.requireNonNull(sources);
   }

   public List<FileEntry> list(DraftTarget.Kind kind, List<DefinitionEntry> definitions) throws IOException {
      Path directory = this.directory(kind);
      if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
         return List.of();
      }

      List<FileEntry> files = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         for (Path path : listing.filter(candidate -> Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS))
            .filter(candidate -> isYamlName(candidate.getFileName().toString()))
            .sorted(Comparator.comparing(candidate -> candidate.getFileName().toString().toLowerCase(Locale.ROOT)))
            .toList()) {
            String name = path.getFileName().toString();
            String relative = relativePath(kind, name);
            int count = (int)definitions.stream().filter(entry -> entry.file().equals(relative)).count();
            files.add(new FileEntry(
               name, relative, this.sources.classify(kind, name).label(), count, Files.size(path),
               ManagedFileWriter.fingerprint(path)
            ));
         }
      }

      return List.copyOf(files);
   }

   public Mutation create(EditorActor actor, DraftTarget.Kind kind, String rawName) {
      this.requireEdit(actor);
      if (this.writer == null) {
         return Mutation.failure(503, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileMutationsUnavailableRead"));
      }
      String name = normaliseName(rawName, true);
      if (name == null) {
         return Mutation.failure(400, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.useFileNameSuchAs"));
      }

      Path directory = this.directory(kind);
      Path target = directory.resolve(name).normalize();
      if (!target.getParent().equals(directory) || Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
         return Mutation.failure(409, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileNameAlreadyExists"));
      }

      String wrapper = kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers";
      byte[] bytes = (wrapper + ": {}\n").getBytes(StandardCharsets.UTF_8);
      ManagedFileWriter.Outcome outcome = this.writer.createFile(target, bytes);
      if (!outcome.saved()) {
         int status = outcome.error() != null && outcome.error().contains("already exists") ? 409 : 500;
         return Mutation.failure(status, outcome.errorText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.createFailed") : outcome.errorText());
      }

      clearNoDefaultSeedMarker(directory);
      try {
         // Record ownership only after the writer has created the file and the reload accepted it, so the manifest
         // captures the actual committed hash and filesystem identity (not an assumed path).
         this.sources.markEditor(kind, name);
      } catch (Exception e) {
         return new Mutation(201, true, false, false, relativePath(kind, name), TargetPolicy.Source.MANUAL.label(),
            outcome.backup(), com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.createdYamlFileButEditor"));
      }
      String origin = this.sources.classify(kind, name).label();
      com.bachcter.velocityconduit.i18n.Text message = com.bachcter.velocityconduit.i18n.Text.of("editor".equals(origin)
         ? "diag.fileManager.created"
         : "diag.fileManager.createdUnverified");
      return new Mutation(201, true, false, false, relativePath(kind, name), origin, outcome.backup(), message);
   }

   public Mutation rename(EditorActor actor, DraftTarget.Kind kind, String rawOldName, String rawNewName,
                          String expectedFingerprint, boolean confirmed) {
      this.requireEdit(actor);
      if (this.writer == null) {
         return Mutation.failure(503, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileMutationsUnavailableRead"));
      }
      String oldName = normaliseName(rawOldName, false);
      String newName = normaliseName(rawNewName, true);
      if (oldName == null || newName == null) {
         return Mutation.failure(400, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.invalidYamlFilenameUseBasename"));
      }
      if (oldName.equals(newName)) {
         return Mutation.failure(400, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.newFilenameSameAsCurrent"));
      }

      Path directory = this.directory(kind);
      Path source = directory.resolve(oldName).normalize();
      Path target = directory.resolve(newName).normalize();
      if (!source.getParent().equals(directory) || !target.getParent().equals(directory)) {
         return Mutation.failure(400, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFilesCanOnlyRenamed"));
      }
      if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
         return Mutation.failure(404, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.sourceYamlFileWasFound"));
      }
      String origin = this.sources.classify(kind, oldName).label();
      if (!"editor".equals(origin) && !confirmed) {
         return Mutation.confirmation(relativePath(kind, oldName), origin,
            com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.renamingDefaultManualYamlFile"));
      }
      if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
         return Mutation.failure(409, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileDestinationNameAlready"));
      }

      boolean editorOwned;
      try { editorOwned = this.sources.move(kind, oldName, newName); }
      catch (Exception e) { return Mutation.failure(500, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.couldPreserveEditorOwnership", "error", message(e))); }
      ManagedFileWriter.Outcome outcome = this.writer.renameFile(source, target, expectedFingerprint);
      if (!outcome.saved()) {
         if (editorOwned) try { this.sources.unmark(kind, newName); } catch (IOException ignored) { }
         return Mutation.failure(statusFor(outcome.error()), outcome.errorText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.renameFailed") : outcome.errorText());
      }

       clearNoDefaultSeedMarker(directory);
      try { if (editorOwned) this.sources.unmark(kind, oldName); } catch (IOException ignored) { }
      com.bachcter.velocityconduit.i18n.Text renameMessage = outcome.warningText() == null
         ? com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.renamed")
         : com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.renamedWarning", "warning", outcome.warningText());
      return new Mutation(200, true, false, false, relativePath(kind, newName), this.sources.classify(kind, newName).label(),
         outcome.backup(), renameMessage);
   }

   public Mutation delete(EditorActor actor, DraftTarget.Kind kind, String rawName,
                          String expectedFingerprint, boolean confirmed) {
      this.requireEdit(actor);
      if (this.writer == null) {
         return Mutation.failure(503, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileMutationsUnavailableRead"));
      }
      String name = normaliseName(rawName, false);
      if (name == null) {
         return Mutation.failure(400, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.invalidYamlFilename"));
      }

      Path directory = this.directory(kind);
      Path target = directory.resolve(name).normalize();
      if (!target.getParent().equals(directory) || !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
         return Mutation.failure(404, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.yamlFileWasFound"));
      }
      String relative = relativePath(kind, name);
      String origin = this.sources.classify(kind, name).label();
      if (!"editor".equals(origin) && !confirmed) {
         return Mutation.confirmation(relative, origin,
            com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.deletingYamlFileRemovesEvery", "origin", origin));
      }
      long otherYamlFiles;
      try (Stream<Path> listing = Files.list(directory)) {
         otherYamlFiles = listing.filter(path -> !path.equals(target))
            .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
            .filter(path -> isYamlName(path.getFileName().toString())).count();
      } catch (IOException e) {
         return Mutation.failure(500, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.couldInspectYamlDirectory", "error", message(e)));
      }

       Path noSeedMarker = directory.resolve(NO_DEFAULT_SEED_MARKER);
       boolean markerAlreadyExisted = Files.exists(noSeedMarker, LinkOption.NOFOLLOW_LINKS);
       if (otherYamlFiles == 0 && !markerAlreadyExisted) {
          try {
             Files.writeString(noSeedMarker, "intentional-empty\\n", StandardCharsets.UTF_8,
                java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE);
          } catch (IOException e) {
             return Mutation.failure(500, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.couldPreserveEmptyDirectoryChoice", "error", message(e)));
          }
       }

       boolean hadManifestRecord = this.sources.hasRecord(kind, name);
       try {
          // Remove provenance before deleting the file. This prevents a failed cleanup or later same-name recreation
          // from inheriting a stale editor-owned record.
          this.sources.unmark(kind, name);
       } catch (Exception e) {
          if (otherYamlFiles == 0 && !markerAlreadyExisted) {
             try { Files.deleteIfExists(noSeedMarker); } catch (IOException ignored) { }
          }
          return Mutation.failure(500, com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.couldRemoveYamlSourceProvenance", "error", message(e)));
       }

       ManagedFileWriter.Outcome outcome = this.writer.deleteFile(target, expectedFingerprint);
       if (!outcome.saved()) {
          if (hadManifestRecord && "editor".equals(origin) && Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
             try {
                // Restore ownership only if the bytes are exactly the expected pre-delete version. A concurrent
                // external edit must not be promoted to editor-owned during rollback.
                if (expectedFingerprint != null && expectedFingerprint.equals(ManagedFileWriter.fingerprint(target))) {
                   this.sources.markEditor(kind, name);
                }
             } catch (Exception ignored) {
                // Fail closed: the restored file remains manual if its ownership record cannot be restored.
             }
          }
          if (otherYamlFiles == 0 && !markerAlreadyExisted) {
             try {
                Files.deleteIfExists(noSeedMarker);
             } catch (IOException ignored) {
                // Preserve the original delete failure; an orphan marker only suppresses future default seeding.
             }
          }
          return Mutation.failure(statusFor(outcome.error()), outcome.errorText() == null ? com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.deleteFailed") : outcome.errorText());
       }

       // If this was the last YAML source, the marker deliberately prevents ConfigManager from restoring the template.
       // The backup retains the deleted bytes and a later create/rename clears the marker.
       com.bachcter.velocityconduit.i18n.Text message = com.bachcter.velocityconduit.i18n.Text.of(otherYamlFiles == 0
          ? "diag.fileManager.deletedLast"
          : "diag.fileManager.deleted");
       return new Mutation(200, true, false, false, relative, origin, outcome.backup(), message);
    }

   private static void clearNoDefaultSeedMarker(Path directory) {
      try {
         Files.deleteIfExists(directory.resolve(NO_DEFAULT_SEED_MARKER));
      } catch (IOException ignored) {
         // The YAML source now exists; the marker is ignored while the directory contains a YAML file.
      }
   }

   public Path dataDirectory() {
      return this.dataDirectory;
   }

   private Path directory(DraftTarget.Kind kind) {
      return this.dataDirectory.resolve(kind == DraftTarget.Kind.COMMAND ? "commands" : "triggers").normalize();
   }

   private static String relativePath(DraftTarget.Kind kind, String name) {
      return (kind == DraftTarget.Kind.COMMAND ? "commands/" : "triggers/") + name;
   }

   private static boolean isDefaultName(String name) {
      return name != null && (name.equalsIgnoreCase("default.yaml") || name.equalsIgnoreCase("default.yml"));
   }

   private static boolean isYamlName(String name) {
      if (name == null || name.startsWith(".")) {
         return false;
      }
      String lower = name.toLowerCase(Locale.ROOT);
      return lower.endsWith(".yml") || lower.endsWith(".yaml");
   }

   private static String normaliseName(String raw, boolean reserveDefault) {
      if (raw == null) {
         return null;
      }
      String name = raw.trim();
      if (!YAML_NAME.test(name)) {
         return null;
      }
      if (reserveDefault && isDefaultName(name)) {
         return null;
      }
      return name;
   }

   private static int statusFor(String error) {
      if (error == null) {
         return 500;
      }
      String lower = error.toLowerCase(Locale.ROOT);
      if (lower.contains("changed on disk") || lower.contains("already exists") || lower.contains("another editor file operation")) {
         return 409;
      }
      if (lower.contains("no longer exists") || lower.contains("not found")) {
         return 404;
      }
      return 500;
   }

   private void requireEdit(EditorActor actor) {
      if (!EditorPermission.canEdit(actor)) {
         throw new EditorService.EditorPermissionException(
            com.bachcter.velocityconduit.i18n.Text.of("diag.fileManager.youDoHavePermissionEdit", "edit", EditorPermission.EDIT));
      }
   }

   private static String message(Exception e) {
      return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
   }
}
