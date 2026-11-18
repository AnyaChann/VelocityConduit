package com.bachcter.velocityconduit.state;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * M17F.3: when each online player was last seen before this visit. The state file's "last seen" is set again as soon as
 * a player joins, before any join trigger runs, so the value from before the visit is kept here for the {@code last_seen}
 * condition, for as long as the player stays online. In memory only.
 */
public final class Visits {
   private static final Map<UUID, Long> PREVIOUS = new ConcurrentHashMap<>();

   private Visits() {
   }

   /** Notes a player's previous last-seen time (epoch millis); a value below 0 (never seen) forgets it. */
   public static void joined(UUID player, long previousLastSeen) {
      if (player == null) {
         return;
      }

      if (previousLastSeen < 0) {
         PREVIOUS.remove(player);
      } else {
         PREVIOUS.put(player, previousLastSeen);
      }
   }

   public static void left(UUID player) {
      if (player != null) {
         PREVIOUS.remove(player);
      }
   }

   /** When the player was last seen before this visit, or -1 for a first visit or a player who is not online. */
   public static long previous(UUID player) {
      Long value = player == null ? null : PREVIOUS.get(player);
      return value == null ? -1L : value;
   }
}
