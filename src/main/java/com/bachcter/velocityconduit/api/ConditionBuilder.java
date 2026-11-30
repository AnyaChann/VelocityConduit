package com.bachcter.velocityconduit.api;

/**
 * Declares one condition of your plugin, from {@link ConduitRegistrar#condition(String, ConditionValue, ConditionCheck)}.
 *
 * <pre>{@code
 * registrar.condition("has_quest", ConditionValue.TEXT_OR_LIST, (context, quest) -> quests.has(context.playerId().orElse(null), quest))
 *    .labels("has the quest", "does not have the quest")
 *    .shown("a quest the player has taken (one or a list)")
 *    .example("conditions:\n  - quests_plus_has_quest: dragon")
 *    .register();
 * }</pre>
 *
 * @since 1.7.0
 */
public interface ConditionBuilder {
   /**
    * The words the editors read it with: "The player <i>has the quest</i> dragon". Required.
    *
    * @param label        as it holds
    * @param negatedLabel as it does not hold
    */
   ConditionBuilder labels(String label, String negatedLabel);

   /** What the value is, in a few words. Required. */
   ConditionBuilder shown(String help);

   /** The {@code conditions:} list of a trigger that uses it, as YAML, for the Wiki. Required; it must load without an error. */
   ConditionBuilder example(String yaml);

   /**
    * Registers it.
    *
    * @throws IllegalArgumentException when the name is not valid or taken, a required part is missing, or a limit is
    *                                  reached (16 conditions)
    * @throws IllegalStateException    after the registration window
    */
   void register();
}
