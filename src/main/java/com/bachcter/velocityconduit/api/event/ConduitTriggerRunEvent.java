package com.bachcter.velocityconduit.api.event;

import com.bachcter.velocityconduit.api.RunRecord;
import java.util.Objects;
import java.util.Optional;

/**
 * Posted for every decision the trigger runtime makes about a trigger, the same decisions {@code /velocityconduit history}
 * keeps: it ran, it was skipped (and why), an action failed, a chain stopped. VelocityConduit does not wait for
 * listeners, and a decision cannot be changed from here.
 *
 * @since 1.7.0
 */
public final class ConduitTriggerRunEvent {
   private final RunRecord record;
   private final String plugin;

   /**
    * @param record the decision, as one history line with a count of 1
    * @param plugin the id of the plugin that started it through the API, or null
    */
   public ConduitTriggerRunEvent(RunRecord record, String plugin) {
      this.record = Objects.requireNonNull(record, "record");
      this.plugin = plugin;
   }

   /** The decision, as one history line with a count of 1. */
   public RunRecord record() {
      return this.record;
   }

   /** The id of the plugin that started the trigger through the API; empty when an event or another trigger did. */
   public Optional<String> plugin() {
      return Optional.ofNullable(this.plugin);
   }

   @Override
   public String toString() {
      return "ConduitTriggerRunEvent[" + this.record.trigger() + " " + this.record.outcome() + "]";
   }
}
