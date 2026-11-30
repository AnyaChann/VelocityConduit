package com.bachcter.velocityconduit.api;

import java.util.Optional;

/**
 * What {@link Triggers#run} did.
 *
 * @since 1.7.0
 */
public interface RunResult {
   /** More statuses may be added; do not rely on this list being complete. */
   enum Status {
      /** It started: its actions are running or have run. */
      RAN,
      /** Its conditions, {@code once}, {@code max_times} or cooldown said no. */
      SKIPPED,
      /** It was not started at all: not loaded, not callable, the player offline, or too many runs in one second. */
      REFUSED
   }

   Status status();

   /** A stable code for the reason, such as {@code runtime.history.skipped.cooldown}; empty when it ran. */
   Optional<String> reasonCode();

   /** The reason in English; empty when it ran. */
   Optional<String> reason();
}
