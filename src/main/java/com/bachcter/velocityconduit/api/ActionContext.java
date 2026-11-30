package com.bachcter.velocityconduit.api;

import com.velocitypowered.api.proxy.Player;
import java.util.Map;
import java.util.Optional;

/**
 * One run of one of your actions.
 *
 * @since 1.7.0
 */
public interface ActionContext {
   /** The player it runs for; empty in a trigger that runs for the proxy. */
   Optional<Player> player();

   /**
    * The fields as the admin wrote them, filled (placeholders and the event's values put in as plain text). An optional
    * field that was left out is absent. Immutable.
    */
   Map<String, String> fields();

   /** One field, filled; empty text when it was left out. */
   String field(String key);
}
