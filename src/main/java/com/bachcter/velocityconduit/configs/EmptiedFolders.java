package com.bachcter.velocityconduit.configs;

import com.bachcter.velocityconduit.state.Notes;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

/**
 * The folders of definitions ({@code commands}, {@code triggers}) whose last file was deleted in the editor. The examples
 * go into a folder without any file, so without this note they would come back with the next reload.
 */
public final class EmptiedFolders {
   private static final String NOTES = "emptied/";
   /** Up to 1.10 this file in the folder itself said so. */
   private static final String OLD_MARKER = ".editor-no-default-seed";

   private EmptiedFolders() {
   }

   /** Whether the folder is empty because somebody wanted it so; also true when that cannot be told now. */
   public static boolean contains(Path folder) {
      Path marker = folder.resolve(OLD_MARKER);
      try {
         if (Files.isRegularFile(marker, LinkOption.NOFOLLOW_LINKS)) {
            add(folder);
            Files.delete(marker);
         }

         return notes(folder).read(name(folder)) != null;
      } catch (IOException e) {
         return true;
      }
   }

   public static void add(Path folder) throws IOException {
      notes(folder).write(name(folder), "yes");
   }

   /** It has a file again, or was removed altogether. */
   public static void remove(Path folder) {
      try {
         Files.deleteIfExists(folder.resolve(OLD_MARKER));
         notes(folder).write(name(folder), null);
      } catch (IOException e) {
         // it only matters once the folder is empty again: then the examples stay away
      }
   }

   private static Notes notes(Path folder) {
      return Notes.of(folder.toAbsolutePath().getParent());
   }

   private static String name(Path folder) {
      return NOTES + folder.getFileName();
   }
}
