package com.bachcter.velocityconduit.api;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Player variables, from {@link ConduitApi#variables(Object)}: the short texts an admin's triggers set with
 * {@code set_var} and read with the {@code var} condition and {@code %var:<name>%}. They are kept in VelocityConduit's
 * state file, so they survive a restart.
 *
 * <p>Your plugin reads every variable, and writes only its own: names that start with {@link #namespace()} and an
 * underscore ({@code quests_plus_stage}). It has room for {@value #MAX_PER_PLUGIN} of them per player, apart from the
 * admin's. A value is stored and shown as plain text: {@code <red>} or {@code &c} stays text.
 *
 * @since 1.7.0
 */
public interface PlayerVariables {
   /** How many variables one plugin may keep per player. */
   int MAX_PER_PLUGIN = 200;
   /** The longest value, in characters. */
   int MAX_VALUE_LENGTH = 1_000;

   /** The prefix of the names your plugin may write: its id with every {@code -} turned into {@code _}. */
   String namespace();

   /** A player's variable, any name; empty when it is not set or VelocityConduit is not ready. */
   Optional<String> get(UUID player, String name);

   /** Every variable of a player, any name. Immutable; empty when there is none or VelocityConduit is not ready. */
   Map<String, String> all(UUID player);

   /**
    * Sets one of your plugin's variables for a player (online or not).
    *
    * @param name  {@code <namespace>_<name>}: lower case letters, digits and {@code _}, 32 characters at most
    * @throws IllegalArgumentException when the name is not one of yours or not valid, or the value is longer than
    *                                  {@value #MAX_VALUE_LENGTH} characters
    * @throws IllegalStateException    when the player already has {@value #MAX_PER_PLUGIN} of your variables and this is
    *                                  a new one, or before VelocityConduit is ready
    */
   void set(UUID player, String name, String value);

   /**
    * Removes one of your plugin's variables.
    *
    * @return true when it was set
    * @throws IllegalArgumentException when the name is not one of yours
    * @throws IllegalStateException    before VelocityConduit is ready
    */
   boolean remove(UUID player, String name);
}
