package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * M43d: {@code for_each}: runs its list once for each of several players, as if each had started it. They run side by side, and
 * the next action waits until all of them are done.
 */
public final class ForEachAction implements FlowAction {
   public static final String STARTED_BY = "started_by";
   /** What its list can read besides everything else: who the list around it runs for; empty when it runs for the proxy. */
   public static final List<CommandParameter> VALUES = List.of(new CommandParameter(STARTED_BY, "word"));
   /** So many begin in one tick, so that a thousand players do not hold up everybody else. */
   private static final int AT_ONCE = 50;
   private static final long TICK_MILLIS = 50L;

   private final Recipients players;
   private final ActionCheck matching;
   private final long every;
   private final ActionSequence list;

   /**
    * @param matching what has to hold for a player, or null
    * @param every    the pause before the next one begins in milliseconds, or 0
    */
   public ForEachAction(Recipients players, ActionCheck matching, long every, ActionSequence list) {
      this.players = players;
      this.matching = matching;
      this.every = every;
      this.list = list;
   }

   public Recipients players() {
      return this.players;
   }

   public ActionCheck matching() {
      return this.matching;
   }

   public long every() {
      return this.every;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      throw new IllegalStateException("for_each needs the run it belongs to");
   }

   @Override
   public Flow begin(ExecutionContext context, ListRun run) {
      return new Everybody(context, run);
   }

   @Override
   public List<ActionSequence> lists() {
      return List.of(this.list);
   }

   private final class Everybody implements Flow {
      private final ListRun run;
      private final ExecutionContext context;
      private final Iterator<Player> left;
      /** One more than are at it, until the last one has begun. */
      private final AtomicInteger open = new AtomicInteger(1);
      private final CompletableFuture<Void> done = new CompletableFuture<>();
      private boolean began;

      Everybody(ExecutionContext context, ListRun run) {
         this.run = run;
         this.left = ForEachAction.this.players.find(context).iterator();
         this.context = context.withValues(Map.of(STARTED_BY, context.player() == null ? "" : context.player().getUsername()));
      }

      @Override
      public Turn next() {
         if (this.began && this.done.isDone()) {
            return Turn.OVER;
         }

         int most = ForEachAction.this.every > 0L ? 1 : AT_ONCE;
         for (int count = 0; count < most && this.left.hasNext(); ) {
            Player player = this.left.next();
            ExecutionContext own = this.context.withPlayer(player);
            if (player.isActive() && (ForEachAction.this.matching == null || ForEachAction.this.matching.holds(own))) {
               count++;
               this.open.incrementAndGet();
               this.run.child(ForEachAction.this.list, own, this::oneIsDone).go();
            }
         }

         if (this.left.hasNext()) {
            return Turn.askAgainIn(ForEachAction.this.every > 0L ? ForEachAction.this.every : TICK_MILLIS);
         }

         if (!this.began) {
            this.began = true;
            this.oneIsDone();
         }

         return this.done.isDone() ? Turn.OVER : Turn.askAgainAfter(this.done);
      }

      private void oneIsDone() {
         if (this.open.decrementAndGet() == 0) {
            this.done.complete(null);
         }
      }
   }
}
