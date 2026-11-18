package com.bachcter.velocityconduit.editor;

import java.nio.file.Path;

/**
 * What a draft edits and where it would be written. Every server-resolved YAML source in commands/triggers can host
 * edits. {@code allowManualAppend} identifies the Add-to-file creation flow, while {@code editorManagedCreation}
 * records the server-side intent to create a new editor-owned source. Neither property is inferred from the filename.
 *
 * @param kind the definition kind (command or trigger)
 * @param name the definition's name inside the file
 * @param file the server-resolved YAML source path
 * @param allowManualAppend whether this draft is the approved append-to-existing-file flow
 * @param editorManagedCreation whether a missing target was selected by the editor's implicit new-source flow
 */
public record DraftTarget(
   Kind kind, String name, Path file, boolean allowManualAppend, boolean editorManagedCreation
) {
   /** Existing-definition edits and explicit Add-to-file targets do not imply creation of an owned source. */
   public DraftTarget(Kind kind, String name, Path file, boolean allowManualAppend) {
      this(kind, name, file, allowManualAppend, false);
   }

   public DraftTarget(Kind kind, String name, Path file) {
      this(kind, name, file, false, false);
   }

   public enum Kind {
      COMMAND("commands"),
      TRIGGER("triggers");

      private final String directory;

      Kind(String directory) {
         this.directory = directory;
      }

      public String directory() {
         return this.directory;
      }
   }

   /** The file name as {@code ConfigManager.Source} reports it: {@code commands/some-file.yml}. */
   public String sourceName() {
      return this.kind.directory() + "/" + this.file.getFileName();
   }

   /** Compatibility helper; source ownership is now determined by the registry, never the filename. */
   public boolean isManaged() {
      return TargetPolicy.classify(this) == TargetPolicy.Source.MANAGED;
   }
}
