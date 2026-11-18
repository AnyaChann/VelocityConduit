package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ChainSettings;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * What every trigger run set off by one real event has in common: the limits (read once, when the event arrives), how
 * many runs the chain has used, whether it was stopped, and the facts the conditions are checked against. Shared by
 * all branches of the chain, including the ones waiting for a delay or a retry, so it is thread safe.
 */
final class ChainRun {
   private final ChainSettings settings;
   private final String root;
   private final String file;
   private final ConditionContext conditions;
   private final AtomicInteger runs = new AtomicInteger();
   private final AtomicBoolean aborted = new AtomicBoolean();
   private final AtomicBoolean limitReported = new AtomicBoolean();

   ChainRun(ChainSettings settings, Trigger root, ConditionContext conditions) {
      this.settings = settings;
      this.root = root.name();
      this.file = root.file();
      this.conditions = conditions;
   }

   ChainSettings settings() {
      return this.settings;
   }

   /** The conditions of every trigger in the chain are checked against the original event, not against a new one. */
   ConditionContext conditions() {
      return this.conditions;
   }

   /** Counts one more trigger run (or call). @return false when the chain has used up chain.max-runs */
   boolean takeRun() {
      return this.runs.incrementAndGet() <= this.settings.maxRuns();
   }

   boolean aborted() {
      return this.aborted.get();
   }

   /** Stops the chain. @return true for the first caller only, so the reason is reported once */
   boolean abort() {
      return this.aborted.compareAndSet(false, true);
   }

   /** @return true for the first caller only, so a limit is reported once per event */
   boolean firstLimitReport() {
      return this.limitReported.compareAndSet(false, true);
   }

   /** The trigger the event started, for messages: 'name' (file). */
   String rootLabel() {
      return "'" + this.root + "' (" + this.file + ")";
   }
}
