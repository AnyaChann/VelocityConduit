package com.bachcter.velocityconduit.api;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * One line of the trigger run history: one decision, or several identical ones merged.
 *
 * @since 1.7.0
 */
public interface RunRecord {
   /** What happened to the trigger. More outcomes may be added; do not rely on this list being complete. */
   enum Outcome {
      /** It started: its actions are running or have run. */
      RAN,
      /** It did not start; the reason says why. */
      SKIPPED,
      /** It started, and an action failed or threw; the reason names the action. */
      FAILED,
      /** Its chain was stopped; the reason says why. */
      STOPPED
   }

   /** When this decision was first recorded. */
   Instant first();

   /** When it was last recorded; equal to {@link #first()} unless {@link #count()} is above 1. */
   Instant last();

   /** How many identical decisions were merged into this line. */
   int count();

   /** The trigger's name. */
   String trigger();

   /** The player it ran (or did not run) for; empty for a trigger that runs for the proxy. */
   Optional<UUID> playerId();

   /** That player's name at the time; empty for a trigger that runs for the proxy. */
   Optional<String> playerName();

   /** The event that led here, such as {@code join}, {@code interval} or {@code chain}. */
   String event();

   Outcome outcome();

   /** A stable code for the reason, such as {@code runtime.history.skipped.servers}; empty for an ordinary run. */
   Optional<String> reasonCode();

   /** The reason in English; empty for an ordinary run. */
   Optional<String> reason();
}
