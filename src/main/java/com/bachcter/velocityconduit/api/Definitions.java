package com.bachcter.velocityconduit.api;

import java.util.List;
import java.util.Optional;

/**
 * The commands and triggers VelocityConduit has loaded. A definition that is disabled ({@code enabled: false}) or did not
 * load because of an error is not live and is not listed. Each call reads the live set again, so it follows
 * {@code /velocityconduit reload}, an editor apply, a restore or an import.
 *
 * @since 1.7.0
 */
public interface Definitions {
   /** The loaded commands, in load order. Immutable. */
   List<CommandInfo> commands();

   /** The loaded triggers, in load order. Immutable. */
   List<TriggerInfo> triggers();

   /** The loaded command with this name, ignoring case (aliases are not names). */
   Optional<CommandInfo> command(String name);

   /** The loaded trigger with this name, ignoring case. */
   Optional<TriggerInfo> trigger(String name);
}
