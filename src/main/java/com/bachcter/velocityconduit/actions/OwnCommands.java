package com.bachcter.velocityconduit.actions;

import java.util.Collection;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M43e: the commands that triggers have players run. A trigger that waits for {@code /spawn} and lets the player run
 * {@code /spawn} would start itself again and again, as fast as the processor can; so a command does not start the triggers
 * that led to it.
 */
public final class OwnCommands {
   /** The proxy tells of a command within moments, but not on the same thread. */
   private static final long KEPT_MILLIS = 3_000L;
   private static final Map<String, Long> RUN = new ConcurrentHashMap<>();

   private OwnCommands() {
   }

   private static String key(UUID player, String line, String trigger) {
      return player + "\n" + line.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT) + "\n" + trigger.toLowerCase(Locale.ROOT);
   }

   /** A player is about to run this line because of these triggers. */
   static void about(UUID player, String line, Collection<String> triggers) {
      long now = System.currentTimeMillis();
      if (RUN.size() > 1_000) {
         RUN.values().removeIf(until -> until < now);
      }

      triggers.forEach(trigger -> RUN.put(key(player, line, trigger), now + KEPT_MILLIS));
   }

   /** Whether the player runs this line because of this trigger. */
   public static boolean ledTo(UUID player, String line, String trigger) {
      if (RUN.isEmpty()) {
         return false;
      }

      Long until = RUN.get(key(player, line, trigger));
      return until != null && until >= System.currentTimeMillis();
   }
}
