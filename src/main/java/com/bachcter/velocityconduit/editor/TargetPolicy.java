package com.bachcter.velocityconduit.editor;

import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Shared YAML source classification and write-confirmation policy. All YAML sources within the server-owned
 * commands/triggers allow-list are editable. Editor ownership comes only from verified registry provenance or the
 * explicit server-side intent to create a not-yet-existing editor source; filenames never grant ownership.
 */
public final class TargetPolicy {
   /** What class a source file belongs to. Source class does not by itself require a console apply token. */
   public enum Source {
      /** YAML source created and still verified by the editor's persistent provenance manifest. */
      MANAGED("editor", false),
      /** The conventional bundled default filename; editing it does not require a separate console confirmation. */
      DEFAULT("default", false),
      /** Any other YAML source, including editor records whose fingerprint or file identity no longer matches. */
      MANUAL("manual", false);

      private final String label;
      private final boolean confirmationRequired;

      Source(String label, boolean confirmationRequired) {
         this.label = label;
         this.confirmationRequired = confirmationRequired;
      }

      public String label() {
         return this.label;
      }

      /** Every supported source class is editable by an actor with the editor permission. */
      public boolean writable() {
         return true;
      }

      public boolean requiresConfirmation() {
         return this.confirmationRequired;
      }
   }

   private TargetPolicy() {
   }

   /**
    * Context-free fallback: classify only the reserved default path. A path string alone cannot prove that a source
    * was created by the editor, so underscore prefixes and other filename conventions are deliberately ignored.
    */
   public static Source classify(String file) {
      if (file == null || file.isBlank()) {
         return Source.MANUAL;
      }

      String normalised = file.replace('\\', '/').toLowerCase(Locale.ROOT);
      int slash = normalised.lastIndexOf('/');
      String name = slash < 0 ? normalised : normalised.substring(slash + 1);
      String directory = slash < 0 ? "" : normalised.substring(0, slash);
      boolean supportedDirectory = directory.equals("commands") || directory.equals("triggers");
      if (supportedDirectory && (name.equals("default.yaml") || name.equals("default.yml"))) {
         return Source.DEFAULT;
      }

      return Source.MANUAL;
   }

   public static Source classify(DefinitionEntry entry) {
      return entry == null ? Source.MANUAL : entry.source();
   }

   public static Source classify(DraftTarget target) {
      if (target == null || target.file() == null) {
         return Source.MANUAL;
      }

      Path file = target.file().toAbsolutePath().normalize();
      Path parent = file.getParent();
      if (parent == null || parent.getFileName() == null
         || !parent.getFileName().toString().equals(target.kind().directory())
         || file.getFileName() == null
         || !file.getFileName().toString().matches("[A-Za-z0-9_-]{1,64}\\.(?i:yml|yaml)")) {
         return Source.MANUAL;
      }

      String filename = file.getFileName().toString();
      if (filename.equalsIgnoreCase("default.yaml") || filename.equalsIgnoreCase("default.yml")) {
         return Source.DEFAULT;
      }
      if (target.editorManagedCreation() && !Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
         return Source.MANAGED;
      }

      Path root = parent.getParent();
      return root == null ? classify(target.sourceName()) : new EditorSourceRegistry(root, false).classify(file, target.kind());
   }

   public static boolean writable(String file) {
      return file != null && !file.isBlank() && classify(file).writable();
   }

   public static boolean writable(DefinitionEntry entry) {
      return entry != null && entry.source().writable();
   }

   public static boolean writable(DraftTarget target) {
      return target != null && target.file() != null && classify(target).writable();
   }

   public static boolean requiresConfirmation(String file) {
      return classify(file).requiresConfirmation();
   }

   public static boolean requiresConfirmation(DefinitionEntry entry) {
      return entry == null || entry.source().requiresConfirmation();
   }

   public static boolean requiresConfirmation(DraftTarget target) {
      return target == null || classify(target).requiresConfirmation();
   }
}
