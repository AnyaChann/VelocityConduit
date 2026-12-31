package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * M43d: one action for others than the player it runs for ({@code to}). What they read is about the player it runs for, and
 * is only worked out once. What gives a server or the proxy work, moving them for instance, is spread: {@link #AT_ONCE}
 * players in every tick.
 */
final class ToOthers implements OutcomeAction {
   static final int AT_ONCE = 50;
   private static final long TICK_MILLIS = 50L;

   private final Action action;
   private final Recipients to;
   private final ActionSequence.Scheduler scheduler;

   ToOthers(Action action, Recipients to, ActionSequence.Scheduler scheduler) {
      this.action = action;
      this.to = to;
      this.scheduler = scheduler;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      List<Player> players;
      try {
         players = this.to.find(context);
      } catch (FlowAction.Failed failed) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(failed.text()));
      }

      if (players.isEmpty()) {
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      if (players.size() == 1) {
         return this.one(context.withReceiver(players.get(0)));
      }

      Together together = new Together(players.size());
      boolean heavy = this.action instanceof OutcomeAction outcome && outcome.isHeavy();
      this.some(context.forMany(), players, 0, heavy ? AT_ONCE : players.size(), together);
      return together.done;
   }

   private void some(ExecutionContext context, List<Player> players, int from, int most, Together together) {
      int to = Math.min(players.size(), from + most);
      for (Player player : players.subList(from, to)) {
         CompletionStage<ActionOutcome> one;
         try {
            one = this.one(context.withReceiver(player));
         } catch (RuntimeException e) {
            one = CompletableFuture.completedFuture(ActionOutcome.error(e));
         }

         one.whenComplete((outcome, error) -> together.add(error != null ? ActionOutcome.error(error) : outcome));
      }

      if (to < players.size()) {
         this.scheduler.schedule(TICK_MILLIS, () -> this.some(context, players, to, most, together));
      }
   }

   private CompletionStage<ActionOutcome> one(ExecutionContext context) {
      if (this.action instanceof OutcomeAction outcome) {
         CompletionStage<ActionOutcome> stage = outcome.runWithOutcome(context);
         return stage != null ? stage : CompletableFuture.completedFuture(ActionOutcome.error(new Text.LocalizedState(Text.of("runtime.nullStage"))));
      }

      this.action.run(context);
      return CompletableFuture.completedFuture(ActionOutcome.success());
   }

   /** What came of it for all of them together. */
   private static final class Together {
      private final int all;
      private final CompletableFuture<ActionOutcome> done = new CompletableFuture<>();
      private final AtomicInteger left;
      private int bad;
      private ActionOutcome first;

      Together(int all) {
         this.all = all;
         this.left = new AtomicInteger(all);
      }

      void add(ActionOutcome outcome) {
         if (outcome == null || outcome.kind() != ActionOutcome.Kind.SUCCESS) {
            synchronized (this) {
               this.bad++;
               this.first = this.first == null ? outcome : this.first;
            }
         }

         if (this.left.decrementAndGet() == 0) {
            this.done.complete(this.outcome());
         }
      }

      private synchronized ActionOutcome outcome() {
         if (this.bad == 0) {
            return ActionOutcome.success();
         }

         Text reason = this.first == null ? Text.of("runtime.nullOutcome") : this.first.text() == null ? Text.raw(String.valueOf(this.first.message())) : this.first.text();
         Text all = Text.of("runtime.to.some", "count", this.bad, "all", this.all, "reason", reason);
         return this.first != null && this.first.kind() == ActionOutcome.Kind.FAILURE ? ActionOutcome.failure(all) : ActionOutcome.error(all, this.first == null ? null : this.first.error());
      }
   }
}
