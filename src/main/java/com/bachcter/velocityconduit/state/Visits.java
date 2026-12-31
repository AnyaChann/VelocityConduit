package com.bachcter.velocityconduit.state;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * M17F.3: when each online player was last seen before this visit. The state file's "last seen" is set again as soon as
 * a player joins, before any join trigger runs, so the value from before the visit is kept here for the {@code last_seen}
 * condition, for as long as the player stays online. In memory only.
 *
 * <p>M43e: also since when they have been here ({@code online_for}), and with it how long they have played altogether
 * ({@code playtime}): what the store knows, and what has not been written there yet.
 */
public final class Visits {
   private static final Map<UUID, Long> PREVIOUS = new ConcurrentHashMap<>();

   /** When a visit began, and up to when its time is in the store. */
   private record Visit(long since, long counted) {
   }

   private static final Map<UUID, Visit> VISITS = new ConcurrentHashMap<>();
   private static volatile LongSupplier clock = System::currentTimeMillis;

   private Visits() {
   }

   /** For checks: the clock the visits are measured with; null for the real one. */
   public static void useClock(LongSupplier millis) {
      clock = millis == null ? System::currentTimeMillis : millis;
   }

   /** How long this visit has lasted, in milliseconds; -1 for somebody who is not online. */
   public static long lasted(UUID player) {
      Visit visit = player == null ? null : VISITS.get(player);
      return visit == null ? -1L : Math.max(0L, clock.getAsLong() - visit.since());
   }

   /** How long all visits have lasted together, in milliseconds; -1 for somebody who is not online. */
   public static long playtime(UUID player) {
      Visit visit = player == null ? null : VISITS.get(player);
      StateStore store = PlayerVars.store();
      return visit == null ? -1L : (store == null ? 0L : store.played(player)) + Math.max(0L, clock.getAsLong() - visit.counted());
   }

   /** Writes down how long everybody has been here; now and then, so that a proxy that is killed loses minutes and not a day. */
   public static void count(StateStore store) {
      VISITS.keySet().forEach(player -> count(store, player));
   }

   private static void count(StateStore store, UUID player) {
      long[] more = {0L};
      VISITS.computeIfPresent(player, (id, visit) -> {
         long now = clock.getAsLong();
         more[0] = now - visit.counted();
         return new Visit(visit.since(), Math.max(now, visit.counted()));
      });
      if (more[0] > 0L && store != null) {
         store.addPlayed(player, more[0]);
      }
   }

   /** Notes a player's previous last-seen time (epoch millis); a value below 0 (never seen) forgets it. */
   public static void joined(UUID player, long previousLastSeen) {
      if (player == null) {
         return;
      }

      long now = clock.getAsLong();
      VISITS.put(player, new Visit(now, now));
      if (previousLastSeen < 0) {
         PREVIOUS.remove(player);
      } else {
         PREVIOUS.put(player, previousLastSeen);
      }
   }

   /** @param store where the time of this visit is added */
   public static void left(UUID player, StateStore store) {
      if (player != null) {
         count(store, player);
         VISITS.remove(player);
         PREVIOUS.remove(player);
      }
   }

   /** When the player was last seen before this visit, or -1 for a first visit or a player who is not online. */
   public static long previous(UUID player) {
      Long value = player == null ? null : PREVIOUS.get(player);
      return value == null ? -1L : value;
   }
}
