package com.bachcter.velocityconduit.state;

import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Durable per-player state that triggers need: whether the proxy has seen a player before (first_join), when it
 * last saw them (so old players can be pruned), and how often each trigger has run for them (once, cooldown,
 * max_times). The key is the player UUID; trigger counters are keyed by trigger name.
 *
 * <p>Implementations must be thread safe: events arrive on Velocity's event threads.
 */
public interface StateStore {
   /**
    * Records the player as seen. Atomic: when two joins race, exactly one caller gets true.
    *
    * @return true if the player had never been seen before
    */
   boolean markSeen(UUID id);

   boolean hasSeen(UUID id);

   /** Number of players that are stored. */
   int seenCount();

   /** Records that the player was active now (joined or left). Creates the player if unknown. */
   void touch(UUID id);

   /**
    * Remembers the player's current user name, so an admin can refer to a player who is offline (the store itself is
    * keyed by UUID). Does nothing for an unknown player or a blank name.
    */
   void rememberName(UUID id, String name);

   /**
    * Stored players whose last known name matches (ignoring case), the most recently active first. Players that were
    * stored before names were recorded have no name and are never found.
    */
   List<UUID> findByName(String name);

   /** M43c: the names of stored players that begin like this (ignoring case), in alphabetical order, at most so many. */
   default List<String> namesFrom(String start, int most) {
      return List.of();
   }

   /** When the player was last active (epoch millis), or -1 if the player is unknown. */
   long lastSeen(UUID id);

   /**
    * Decides whether a trigger may run for the player now and, if so, records the run. Atomic per player, so two
    * events racing for the same trigger cannot both pass a limit of one.
    *
    * @param cooldownMillis minimum time since the previous run; 0 for none
    * @param maxTimes       maximum number of runs ever; 0 for unlimited
    * @return true if the trigger may run (and the run was counted)
    */
   boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes);

   /** How many times the trigger has run for the player. */
   int runCount(UUID id, String trigger);

   /**
    * Forgets the run counters of one trigger (or of every trigger when trigger is null) for the player.
    *
    * @return true if anything was removed
    */
   boolean resetTriggers(UUID id, String trigger);

   /**
    * Forgets the player completely, so they count as new again (first_join fires again).
    *
    * @return true if the player was stored
    */
   boolean forget(UUID id);

   /**
    * Removes players that were last active before the cutoff and are not online right now.
    *
    * @return how many players were removed
    */
   int prune(long cutoffMillis, Predicate<UUID> online);

   /** M43e: how long the visits of the player have lasted together (milliseconds), as far as they were counted. */
   default long played(UUID id) {
      return 0L;
   }

   /** M43e: that much more of the current visit is over. */
   default void addPlayed(UUID id, long millis) {
   }

   /** M17F: a player's variable, or null when it is not set (or the store keeps none). */
   default String var(UUID id, String name) {
      return null;
   }

   /** M17F: every variable of a player; empty when none. */
   default java.util.Map<String, String> vars(UUID id) {
      return java.util.Map.of();
   }

   /** M17F: sets, adds to or removes a variable, atomically for that player. A store without variables refuses. */
   default PlayerVars.Change changeVar(UUID id, String name, PlayerVars.Op op, String value) {
      return new PlayerVars.Change(false, null, java.util.Map.of(), com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.unavailable"));
   }

   /**
    * False while the stored state cannot be read. Until it can, nobody counts as new, a trigger with a limit does not
    * run and a variable cannot be changed.
    */
   default boolean available() {
      return true;
   }

   /** Writes pending changes to disk now (blocking). A no-op when nothing changed. */
   void flush();

   /** Final flush; no further background writes are scheduled afterwards. */
   void close();
}
