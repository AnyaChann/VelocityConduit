package com.bachcter.velocityconduit.web;

import java.util.Optional;
import java.util.UUID;

/**
 * M30: who a name means and that player's trigger counters, for Weditor's Recent runs: one player's runs across every
 * trigger, and clearing a player's counters of one trigger. The chat twins are {@code /velocityconduit history player}
 * and {@code /velocityconduit state reset}; the plugin wires the same proxy and state store into both.
 */
public interface PlayerState {
   /** A UUID, an online player's name, or the last known name of a stored player; empty when none of these. */
   Optional<UUID> resolve(String nameOrId);

   /**
    * Clears one player's counters of one trigger (its {@code once}, {@code max_times} and cooldown), the same as
    * {@code /velocityconduit state reset <player> <trigger>}.
    *
    * @param trigger the trigger's name, lower case
    * @return whether anything was cleared
    */
   boolean resetTriggers(UUID player, String trigger);

   /** Before the plugin wires the real one (and in tests that do not need it): nobody is known. */
   PlayerState NONE = new PlayerState() {
      @Override
      public Optional<UUID> resolve(String nameOrId) {
         return Optional.empty();
      }

      @Override
      public boolean resetTriggers(UUID player, String trigger) {
         return false;
      }
   };
}
