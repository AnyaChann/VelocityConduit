package com.bachcter.velocityconduit.actions;

import java.util.Locale;
import java.util.Map;

/**
 * M43d: what every command and trigger says in the files that are in force. A list that may go on for good looks here in
 * each of its turns: when the command or trigger it belongs to is switched off, taken away or written anew, it ends.
 */
public final class LiveDefinitions {
   private static volatile Map<String, String> now = Map.of();

   private LiveDefinitions() {
   }

   /** The files were read. @param definitions what each one says, by {@code c:<command>} and {@code t:<trigger>} */
   public static void are(Map<String, String> definitions) {
      now = Map.copyOf(definitions);
   }

   public static Origin command(String name) {
      return of("c:" + name.toLowerCase(Locale.ROOT));
   }

   public static Origin trigger(String name) {
      return of("t:" + name.toLowerCase(Locale.ROOT));
   }

   private static Origin of(String key) {
      String text = now.get(key);
      return text == null ? null : new Origin(key, text);
   }

   /** The command or trigger a run belongs to, as it was when the run began. */
   public record Origin(String key, String text) {
      boolean isInForce() {
         return this.text.equals(now.get(this.key));
      }
   }
}
