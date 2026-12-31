package com.bachcter.velocityconduit.actions;

import java.util.concurrent.CompletionStage;

public interface OutcomeAction extends Action {
   CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context);

   @Override
   default void run(ExecutionContext context) {
      runWithOutcome(context);
   }

   /** M43d: whether it gives the proxy or a server work, so that it is spread when it is for many players at once ({@link ToOthers}). */
   default boolean isHeavy() {
      return false;
   }
}
