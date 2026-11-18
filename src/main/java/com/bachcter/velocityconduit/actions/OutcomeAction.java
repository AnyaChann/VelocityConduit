package com.bachcter.velocityconduit.actions;

import java.util.concurrent.CompletionStage;

public interface OutcomeAction extends Action {
   CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context);

   @Override
   default void run(ExecutionContext context) {
      runWithOutcome(context);
   }
}
