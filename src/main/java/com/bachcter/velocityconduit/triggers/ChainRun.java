package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.actions.ChainSettings;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * What every trigger run set off by one real event has in common: the limits (read once, when the event arrives), how
 * many runs the chain has used, whether it was stopped, and the facts the conditions are checked against. Shared by
 * all branches of the chain, including the ones waiting for a delay or a retry, so it is thread safe.
 */
final class ChainRun {
   /**
    * M43b: so many lists and calls of a chain without a limit may wait at the same time. A loop has one waiting, however long
    * it goes on, and one that runs for every player of a large proxy a few thousand. More are only ever reached by a trigger
    * that starts two turns in every turn: it doubles until the memory of the proxy is full.
    */
   static final int MOST_WAITING = 10_000;

   private final ChainSettings settings;
   private final String root;
   private final String file;
   private final ConditionContext conditions;
   private final AtomicLong runs = new AtomicLong();
   private final AtomicInteger waiting = new AtomicInteger();
   private final AtomicBoolean aborted = new AtomicBoolean();
   private final AtomicBoolean limitReported = new AtomicBoolean();

   ChainRun(ChainSettings settings, Trigger root, ConditionContext conditions) {
      this(settings, root.name(), root.file(), conditions);
   }

   /** M43d: one that a command or a trigger without a player has started. @param conditions null when there was no event about a player */
   ChainRun(ChainSettings settings, String root, String file, ConditionContext conditions) {
      this.settings = settings;
      this.root = root;
      this.file = file;
      this.conditions = conditions;
   }

   /** M43d: what the conditions of a trigger look at that is called for this player: the event, when it was about them. */
   ConditionContext conditions(com.velocitypowered.api.proxy.Player player) {
      return this.conditions != null && (this.conditions.playerId() == null || this.conditions.playerId().equals(player.getUniqueId())) ? this.conditions : Facts.of(player);
   }

   ChainSettings settings() {
      return this.settings;
   }

   /** The conditions of every trigger in the chain are checked against the original event, not against a new one. */
   ConditionContext conditions() {
      return this.conditions;
   }

   /**
    * Counts one more trigger run (or call).
    *
    * @param limits the ones that count now: a chain that began without a limit gets one when chain.max-runs is given one
    * @return false when the chain has used up chain.max-runs
    */
   boolean takeRun(ChainSettings limits) {
      long runs = this.runs.incrementAndGet();
      return limits.isEndless() || runs <= limits.maxRuns();
   }

   /** M43b: one of its lists or calls waits. @return false when too many do, and the chain must be stopped */
   boolean waits() {
      return this.waiting.incrementAndGet() <= MOST_WAITING || !this.settings.isEndless();
   }

   void goesOn() {
      this.waiting.decrementAndGet();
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

   /** The trigger the event started, for messages: 'name' (file); of a command only what is typed. */
   String rootLabel() {
      return this.file == null ? "'" + this.root + "'" : "'" + this.root + "' (" + this.file + ")";
   }
}
