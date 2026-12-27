package com.bachcter.velocityconduit.actions;

/**
 * M40b: an action one player can be shown without anything happening on the network. <i>Show me</i> plays these and
 * nothing else: an action that does not say so itself is left out, so a new kind of action is never played by mistake.
 */
public interface VisibleAction extends Action {
   /**
    * Shows the action to {@link ExecutionContext#player()} and to nobody else. It must not run a command, move a player,
    * or change anything that is kept.
    *
    * @return takes away again what is still on the screen, or null when there is nothing to take away (a chat message)
    */
   Runnable show(ExecutionContext context);

   /** How long it stays on the screen by itself, in milliseconds; 0 when it does not say. */
   default long shownMillis() {
      return 0L;
   }

   /**
    * What a viewer is shown.
    *
    * @param takeAway ends it; null when there is nothing to take away
    * @param millis   how long it stays by itself; 0 when it does not say
    * @param waits    whether the next action waits until it is over
    */
   record Showing(Runnable takeAway, long millis, boolean waits) {
   }

   /** As {@link #show}, for an action that only knows how long it takes once it has the viewer's own values. */
   default Showing showing(ExecutionContext context) {
      return new Showing(this.show(context), this.shownMillis(), false);
   }

   /** Whether it stays on the screen until someone takes it away. Otherwise the game removes it after {@link #shownMillis}. */
   default boolean staysUntilTakenAway() {
      return false;
   }
}
