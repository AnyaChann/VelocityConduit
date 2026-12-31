package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.triggers.Condition;

/**
 * M43c: what a command asks before it runs, and what happens when it cannot do its work.
 *
 * @param condition     what must be true of the player; {@link Condition#ALWAYS} when nothing is asked
 * @param refused       what the player is told when it is not; null for the plugin's own words
 * @param missing       what the player is told when an argument is missing: a text, empty for how the command is typed, or null
 *                      when the line goes on to the server
 * @param maxTimes      how often one player may use it in all, 0 without an end
 * @param confirmMillis how long the player has to say that they mean it, 0 to not ask
 * @param warmupMillis  how long the player has to stay before it runs, 0 to run at once
 * @param onFailure     runs when an action could not do its work, or null
 * @param onError       runs when an action breaks, or null
 */
public record CommandRules(
   Condition condition, String refused, String missing, int maxTimes, long confirmMillis, long warmupMillis, ActionSequence onFailure, ActionSequence onError
) {
   public static final CommandRules NONE = new CommandRules(Condition.ALWAYS, null, null, 0, 0L, 0L, null, null);

   /**
    * These rules for a way to type a command: what it does not say itself is as the command says. Its conditions and
    * limits stay its own, those of the command are asked as well.
    */
   CommandRules within(CommandRules command) {
      return new CommandRules(this.condition, this.refused, this.missing == null ? command.missing : this.missing, this.maxTimes,
         this.confirmMillis == 0L ? command.confirmMillis : this.confirmMillis, this.warmupMillis == 0L ? command.warmupMillis : this.warmupMillis,
         this.onFailure == null ? command.onFailure : this.onFailure, this.onError == null ? command.onError : this.onError);
   }
}
