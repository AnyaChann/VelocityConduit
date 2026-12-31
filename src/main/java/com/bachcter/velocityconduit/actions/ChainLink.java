package com.bachcter.velocityconduit.actions;

/**
 * What a running trigger knows about the chain it belongs to: the group of trigger runs that one real event
 * (a join, a server switch, ...) set off through 'then' and 'run_trigger'. The actions package only needs these
 * questions; the trigger code implements them, so actions never depend on triggers.
 */
public interface ChainLink {
   /** True once the chain was stopped (a broken reference or a refused call). No step of the chain runs after that. */
   boolean aborted();

   /**
    * A 'run_trigger' step (or a 'then' entry): runs the named trigger for the same player if its conditions and
    * limits allow it. Does not wait for the called trigger to finish.
    *
    * @param context the context of the calling trigger
    */
   void call(String target, ExecutionContext context);

   /** M43e: the triggers that led here, the first one first. */
   default java.util.Collection<String> triggers() {
      return java.util.List.of();
   }

   /**
    * M43b: a list of the chain pauses. {@link #goesOn} follows when the pause is over, also when nothing comes after it.
    *
    * @return false when the chain was stopped for it, because it grows without end: the list ends here
    */
   default boolean waits(long millis) {
      return true;
   }

   default void goesOn() {
   }
}
