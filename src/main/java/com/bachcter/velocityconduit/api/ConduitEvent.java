package com.bachcter.velocityconduit.api;

import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.Map;

/**
 * One of your plugin's trigger events, from {@link EventBuilder#register()}. Fire it whenever the moment it describes
 * happens: the admin's triggers that listen to it ({@code on: <id>}) run as for any event, on the proxy's scheduler.
 *
 * @since 1.7.0
 */
public interface ConduitEvent {
   /** How many events one plugin may fire in any one second; more are dropped. */
   int MAX_FIRES_PER_SECOND = 5_000;

   /** The id an admin writes after {@code on:}: {@code <namespace>_<name>}. */
   String id();

   /** True for an event that runs its triggers once for the proxy rather than for a player. */
   boolean forProxy();

   /** The values it fills, as an admin writes them: {@code %<namespace>_<value>%}. */
   List<String> placeholders();

   /**
    * Fires a player event.
    *
    * @param values the values by the names given to {@link EventBuilder#values}; one left out is empty. Shown as plain
    *               text, 1,000 characters at most each.
    * @return true when it was handed to the triggers; false when your plugin is switched off or failing, the player is
    *         offline, or your plugin fired more than {@value #MAX_FIRES_PER_SECOND} events in the last second
    * @throws IllegalArgumentException for a value name that was not declared or a value that is too long, or when
    *                                  this is a proxy event
    * @throws IllegalStateException    before VelocityConduit is ready
    */
   boolean fire(Player player, Map<String, String> values);

   /**
    * Fires a proxy event ({@link EventBuilder#forProxy()}).
    *
    * @return as {@link #fire(Player, Map)}
    * @throws IllegalArgumentException as {@link #fire(Player, Map)}, or when this is a player event
    * @throws IllegalStateException    before VelocityConduit is ready
    */
   boolean fire(Map<String, String> values);
}
