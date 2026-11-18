package com.bachcter.velocityconduit.editor;

import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.settings.dumper.DumperSettings;
import dev.dejvokep.boostedyaml.settings.general.GeneralSettings;
import dev.dejvokep.boostedyaml.settings.loader.LoaderSettings;
import dev.dejvokep.boostedyaml.settings.updater.UpdaterSettings;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads draft documents with exactly the settings {@code ConfigManager} uses, so the editor edits the same node tree
 * the loader would see. Reads a file into memory first (never keeping a handle open), which matters on Windows.
 */
public final class DraftDocuments {
   private DraftDocuments() {
   }

   public static YamlDocument load(byte[] bytes) throws Exception {
      return YamlDocument.create(
         new ByteArrayInputStream(bytes),
         GeneralSettings.builder().setUseDefaults(false).build(),
         LoaderSettings.builder().setAutoUpdate(false).build(),
         DumperSettings.DEFAULT,
         UpdaterSettings.DEFAULT
      );
   }

   public static YamlDocument load(String text) throws Exception {
      return load(text.getBytes(StandardCharsets.UTF_8));
   }

   /** Parses the target file, or returns an empty document when it does not exist yet (a brand-new managed file). */
   public static YamlDocument read(Path file) throws Exception {
      if (!Files.exists(file)) {
         return load(new byte[0]);
      }

      return load(Files.readAllBytes(file));
   }
}
