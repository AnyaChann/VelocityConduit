package com.bachcter.velocityconduit.api;

/**
 * What an admin writes after your condition's name, and how it reaches your {@link ConditionCheck}.
 *
 * @since 1.7.0
 */
public enum ConditionValue {
   /** One text ({@code - quests_plus_has_quest: dragon}); the check gets it. */
   TEXT,
   /** One text or a list ({@code [dragon, goblin]}); the condition holds when the check holds for any of them. */
   TEXT_OR_LIST,
   /**
    * {@code true} or {@code false}: the check is called with an empty value and says whether the fact holds;
    * {@code true} needs it to hold, {@code false} needs it not to.
    */
   BOOLEAN
}
