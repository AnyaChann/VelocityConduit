package com.bachcter.velocityconduit.api;

/**
 * Declares one trigger event of your plugin, from {@link ConduitRegistrar#event(String)}.
 *
 * <pre>{@code
 * ConduitEvent questDone = registrar.event("quest_done")
 *    .shown("A quest is finished", "When a player hands in a quest. %quests_plus_quest% is the quest's id.")
 *    .values("quest", "reward")
 *    .example("""
 *       quest-done:
 *         on: quests_plus_quest_done
 *         actions:
 *           - type: title
 *             title: "<gold>%quests_plus_quest% done!"
 *       """)
 *    .register();
 * }</pre>
 *
 * @since 1.7.0
 */
public interface EventBuilder {
   /** Its triggers run once for the proxy, with no player (the default is once for a player). */
   EventBuilder forProxy();

   /**
    * How the editors list it: a short label and one sentence. Required.
    *
    * @param label       such as "A quest is finished"
    * @param description one sentence: when it fires, and the values it fills
    */
   EventBuilder shown(String label, String description);

   /** The values it fills for its triggers' actions, read as {@code %<namespace>_<value>%}; at most 8. */
   EventBuilder values(String... names);

   /** One whole trigger that listens to it, as YAML, for the Wiki. Required; it must load without an error. */
   EventBuilder example(String yaml);

   /**
    * Registers it.
    *
    * @throws IllegalArgumentException when a name is not valid or taken, a required part is missing, or a limit is
    *                                  reached (16 events)
    * @throws IllegalStateException    after the registration window
    */
   ConduitEvent register();
}
