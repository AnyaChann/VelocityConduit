package com.bachcter.velocityconduit.actions;

/**
 * What a running trigger knows about the chain it belongs to: the group of trigger runs that one real event
 * (a join, a server switch, ...) set off through 'then' and 'run_trigger'. The actions package only needs these two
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
}
