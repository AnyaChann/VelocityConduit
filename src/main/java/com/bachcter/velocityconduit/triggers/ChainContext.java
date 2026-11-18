package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ChainLink;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import java.util.List;

/**
 * One trigger run's place in a chain: the shared {@link ChainRun} plus the path of triggers that led here (the one
 * that started the event first, the running trigger last). The path is what lets a refused call tell whether it is
 * part of a loop, and how deep the chain is. Immutable.
 */
final class ChainContext implements ChainLink {
   private final ChainRun run;
   private final TriggerManager manager;
   private final List<String> path;

   ChainContext(ChainRun run, TriggerManager manager, List<String> path) {
      this.run = run;
      this.manager = manager;
      this.path = List.copyOf(path);
   }

   ChainRun run() {
      return this.run;
   }

   List<String> path() {
      return this.path;
   }

   @Override
   public boolean aborted() {
      return this.run.aborted();
   }

   @Override
   public void call(String target, ExecutionContext context) {
      this.manager.call(this, target, context);
   }
}
