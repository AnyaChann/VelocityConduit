package com.bachcter.velocityconduit.api;

/**
 * Checks one of your conditions. It runs while a trigger is being decided, on that thread: answer at once from your
 * plugin's own data (a cache). A call that throws means the condition is not met, and a call slower than 50 ms counts
 * as an error against your plugin (too many and VelocityConduit stops calling it).
 *
 * @since 1.7.0
 */
@FunctionalInterface
public interface ConditionCheck {
   /**
    * @param value the value written in the trigger (one of them for {@link ConditionValue#TEXT_OR_LIST}; empty for
    *              {@link ConditionValue#BOOLEAN})
    * @return whether the condition holds for this player
    */
   boolean test(PlayerContext context, String value) throws Exception;
}
