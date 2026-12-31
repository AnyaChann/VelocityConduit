package com.bachcter.velocityconduit.state;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M43d: the variables of the network: what {@code set_global} sets and {@code %global:<name>%} reads. They follow the
 * rules of {@link PlayerVars}, but there is no limit on how many there are: their names stand in the owner's files.
 *
 * <p>All are in memory. What has changed is written every few seconds ({@link #flush}), each into a note of its own, so a
 * counter that goes up a thousand times a second costs one write.
 */
public final class Globals {
   private static final String BEGINNING = "global/";
   private static volatile Globals installed = new Globals(null);

   private final Notes notes;
   private final Map<String, String> values = new ConcurrentHashMap<>();
   private final Set<String> changed = new HashSet<>();

   private Globals(Notes notes) {
      this.notes = notes;
   }

   /** Reads all of them from the notes. */
   public static Globals read(Notes notes) throws IOException {
      Globals globals = new Globals(notes);
      for (String name : notes.names(BEGINNING)) {
         String value = notes.read(name);
         if (value != null) {
            globals.values.put(name.substring(BEGINNING.length()), value);
         }
      }

      return globals;
   }

   /** Some that nobody writes down: for the time before the plugin has started, and for checks. */
   public static Globals inMemory() {
      return new Globals(null);
   }

   public static void install(Globals globals) {
      installed = globals;
   }

   /** Those in use. */
   public static Globals all() {
      return installed;
   }

   /** The value, or null when there is none. */
   public String get(String name) {
      return name == null ? null : this.values.get(name);
   }

   /** Never throws; when it is refused, all stays as it was. */
   public synchronized PlayerVars.Change change(String name, PlayerVars.Op op, String value) {
      String before = this.values.get(name);
      PlayerVars.Change change = PlayerVars.apply(before == null ? Map.of() : Map.of(name, before), name, op, value);
      if (change.ok()) {
         if (change.value() == null) {
            this.values.remove(name);
         } else {
            this.values.put(name, change.value());
         }

         this.changed.add(name);
      }

      return change;
   }

   /** Writes what has changed. What cannot be written now is tried again the next time. */
   public void flush() throws IOException {
      Map<String, String> now = new HashMap<>();
      synchronized (this) {
         this.changed.forEach(name -> now.put(name, this.values.get(name)));
         this.changed.clear();
      }

      if (this.notes == null) {
         return;
      }

      try {
         for (Map.Entry<String, String> one : now.entrySet()) {
            this.notes.write(BEGINNING + one.getKey(), one.getValue());
         }
      } catch (IOException | RuntimeException e) {
         synchronized (this) {
            this.changed.addAll(now.keySet());
         }

         throw e;
      }
   }
}
