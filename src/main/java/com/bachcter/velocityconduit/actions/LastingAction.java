package com.bachcter.velocityconduit.actions;

/** An action that takes its time: the next one in the list begins when it is over. */
public interface LastingAction extends Action {
   /** Runs the action and says for how many milliseconds the list waits then; 0 to go on at once. */
   long runFor(ExecutionContext context);

   @Override
   default void run(ExecutionContext context) {
      this.runFor(context);
   }
}
