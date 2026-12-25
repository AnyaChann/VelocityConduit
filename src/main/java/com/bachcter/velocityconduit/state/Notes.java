package com.bachcter.velocityconduit.state;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What VelocityConduit writes down for itself besides the players: which files the editor made, which language files it
 * installed, that a folder was emptied on purpose, the open drafts (M40f). Each is a short text under a name such as
 * {@code editor-files/commands/shop.yml}.
 *
 * <p>They are in {@code state.db} with the players or, where the database cannot be used, in {@code .internal/notes.json}.
 * Up to 1.10 each kind had hidden files of its own, some of them in the folders people work in. Whoever wrote such a
 * file takes it over when it meets one, also later: an older version may have run in between.
 */
public abstract class Notes {
   private static final Map<Path, Notes> INSTALLED = new ConcurrentHashMap<>();

   /** The notes of a data directory. */
   public static Notes of(Path dataDirectory) {
      Path directory = dataDirectory.toAbsolutePath().normalize();
      Notes installed = INSTALLED.get(directory);
      return installed != null ? installed : new JsonNotes(directory, false);
   }

   /** From now on {@link #of} answers with these. */
   public static void install(Path dataDirectory, Notes notes) {
      INSTALLED.put(dataDirectory.toAbsolutePath().normalize(), notes);
   }

   /**
    * What is noted under a name, or null when nothing is.
    *
    * @throws IOException when that cannot be told now; whoever asks then does what can do no harm
    */
   public abstract String read(String name) throws IOException;

   /** Notes a text in place of the one before; null removes it. */
   public abstract void write(String name, String text) throws IOException;

   /** The names that begin like this, in alphabetical order. */
   public abstract List<String> names(String beginning) throws IOException;
}
