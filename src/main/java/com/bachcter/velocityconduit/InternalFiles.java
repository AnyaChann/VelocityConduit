package com.bachcter.velocityconduit;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The plugin's own bookkeeping files (trigger memory, editor provenance manifest, and any future temporary or
 * generated state) live in one dedicated folder so the data directory keeps only files an operator edits.
 * Files written by older versions next to config.yaml are moved here once, on first use.
 */
public final class InternalFiles {
   /** Folder name inside the plugin data directory. */
   public static final String FOLDER = ".internal";

   private InternalFiles() {
   }

   public static Path directory(Path dataDirectory) {
      return dataDirectory.toAbsolutePath().normalize().resolve(FOLDER);
   }

   /**
    * The location of an internal file, creating the folder and moving a legacy copy from the data directory when the
    * new location is still empty. A failed move leaves the legacy file in place and is reported by the caller's own
    * read/write path; it never throws.
    */
   public static Path resolve(Path dataDirectory, String name) {
      Path dir = directory(dataDirectory);
      Path target = dir.resolve(name);
      Path legacy = dataDirectory.toAbsolutePath().normalize().resolve(name);
      try {
         Files.createDirectories(dir);
         if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS) && Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS)) {
            try {
               Files.move(legacy, target, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
               Files.move(legacy, target);
            }
         }
      } catch (IOException ignored) {
         // Fall through: the caller creates the file fresh, which is the existing behaviour for a missing file.
      }
      return target;
   }
}
