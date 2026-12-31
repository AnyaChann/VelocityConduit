package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Messages;
import com.velocitypowered.api.proxy.Player;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * M43b: one run of a list of actions, from its first action to the end of its last, with every pause between.
 *
 * <p>An action may hold lists itself ({@link FlowAction}). The run keeps its place in each of them on its own, not on the
 * stack of a thread: a loop can turn for days, and a list deep inside others costs no more than one that stands alone. One
 * thread works on it at a time; while it waits, none does.
 */
public final class ListRun {
   /** So many actions inside other actions in one go, a loop without a pause for instance; then others get their turn. */
   private static final int STRETCH = 1_000;

   /** How a step of the way ended. */
   private enum After {
      /** The next one can follow at once. */
      GO_ON,
      /** The rest comes later, maybe already on another thread. */
      WAIT,
      /** Nothing comes any more. */
      END
   }

   /** Where the run stands in one list. */
   private static final class Place {
      final ActionSequence list;
      final ExecutionContext context;
      /** The action that holds the list, or null for the outermost. */
      final FlowAction.Flow holder;
      final Place outside;
      int next;

      Place(ActionSequence list, ExecutionContext context, FlowAction.Flow holder, Place outside) {
         this.list = list;
         this.context = context;
         this.holder = holder;
         this.outside = outside;
      }

      boolean isThrough() {
         return this.next >= this.list.steps().size();
      }
   }

   private final ActionSequence.IssueHandler onFailure;
   private final ActionSequence.IssueHandler onError;
   private final LoadBook.Entry book;
   private final OneAtATime.Ticket ticket;
   /** M43d: the run one of whose actions has started this one, or null. */
   private final ListRun parent;
   /** M43d: what is done when it is over, or null. */
   private final Runnable whenOver;
   private final AtomicBoolean over = new AtomicBoolean();
   /** Somebody else has ended it, and with it what it has started. */
   private volatile boolean stopped;
   private Place place;
   /** The action that is asked what comes next when the pause it wanted is over. */
   private FlowAction.Flow asked;
   private volatile WaitingRuns.Kept pause;
   private volatile Thread worker;
   private volatile boolean last;

   /**
    * @param book   where its work is written down, or null
    * @param ticket what it holds until it is over, or null; with one, a pause at the very end counts as well
    */
   ListRun(
      ActionSequence list, ExecutionContext context, ActionSequence.IssueHandler onFailure, ActionSequence.IssueHandler onError,
      LoadBook.Entry book, OneAtATime.Ticket ticket
   ) {
      this(list, context, onFailure, onError, book, ticket, null, null);
   }

   private ListRun(
      ActionSequence list, ExecutionContext context, ActionSequence.IssueHandler onFailure, ActionSequence.IssueHandler onError,
      LoadBook.Entry book, OneAtATime.Ticket ticket, ListRun parent, Runnable whenOver
   ) {
      this.place = new Place(list, context, null, null);
      this.onFailure = onFailure;
      this.onError = onError;
      this.book = book;
      this.ticket = ticket;
      this.parent = parent;
      this.whenOver = whenOver;
      if (ticket != null) {
         ticket.holds(this);
      }
   }

   /**
    * M43d: a run of its own for a list inside one of its actions, for another player for instance. It hears of failures as this
    * one does, and ends when somebody ends this one; when this one ends by itself, it goes on.
    *
    * @param whenOver called once, when it is over, however it ends
    */
   ListRun child(ActionSequence list, ExecutionContext context, Runnable whenOver) {
      return new ListRun(list, context, this.onFailure, this.onError, this.book, null, this, whenOver);
   }

   /** Ends it where it stands. What it is doing right now is finished; nothing after that is begun. */
   public void end() {
      this.stopped = true;
      this.finish();
   }

   private boolean isStopped() {
      for (ListRun run = this; run != null; run = run.parent) {
         if (run.stopped) {
            return true;
         }
      }

      return false;
   }

   /** Whether a pause at the very end of the list counts, because somebody has to know when it is over. */
   private boolean isAwaited() {
      return this.ticket != null || this.whenOver != null;
   }

   private void finish() {
      if (this.over.compareAndSet(false, true)) {
         WaitingRuns.Kept waits = this.pause;
         if (waits != null) {
            waits.drop();
         }

         if (this.ticket != null) {
            this.ticket.giveBack();
         }

         if (this.whenOver != null) {
            this.whenOver.run();
         }
      }
   }

   public boolean isOver() {
      return this.over.get() || this.isStopped();
   }

   /** Whether this very thread is at its last action: what that action starts comes after this run, not beside it. */
   boolean isEndingHere() {
      return this.last && this.worker == Thread.currentThread();
   }

   /** Works on until something has to wait, or everything is done. */
   void go() {
      long began = this.book == null ? 0L : this.book.begin();
      After after = After.END;
      this.worker = Thread.currentThread();
      try {
         after = this.work();
      } finally {
         if (this.book != null) {
            this.book.end(began);
         }

         // when it waits, another thread may be at it by now
         if (after != After.WAIT) {
            this.finish();
         }
      }
   }

   private After work() {
      int inside = 0;
      if (this.asked != null && !this.isOver()) {
         FlowAction.Flow flow = this.asked;
         this.asked = null;
         After after = this.follow(flow);
         if (after != After.GO_ON) {
            return after;
         }
      }

      while (!this.isOver()) {
         Place at = this.place;
         if (at.context.aborted()) {
            return After.END;
         }

         if (at.holder != null && ++inside > STRETCH) {
            return this.pause(0L);
         }

         After after = at.isThrough() ? this.leave(at) : this.step(at);
         if (after != After.GO_ON) {
            return after;
         }
      }

      return After.END;
   }

   private After step(Place at) {
      ActionSequence.Step step = at.list.steps().get(at.next++);
      // a pause at the very end holds up nobody, unless somebody has to know when this run is over
      boolean ends = at.holder == null && at.isThrough();
      if (step.check() != null) {
         try {
            if (!step.check().holds(at.context)) {
               return After.GO_ON;
            }
         } catch (Exception error) {
            at.list.reportError(at.next, step.action(), at.context, error, this.onError);
            return After.GO_ON;
         }
      }

      if (!step.isDelay() && NotYetIn.leavesOut(step, at.context)) {
         return After.GO_ON;
      }

      if (step.isDelay()) {
         return ends && !this.isAwaited() ? After.END : this.pause(step.delayMillis());
      }

      if (step.action() instanceof FlowAction action) {
         FlowAction.Flow flow;
         try {
            flow = action.begin(at.context, this);
         } catch (Exception error) {
            this.failed(at, error);
            return After.GO_ON;
         }

         return this.follow(flow);
      }

      this.last = ends;
      ActionSequence.Observed observed = at.list.observeAction(at.next, step, at.context, this.onFailure, this.onError);
      if (ends && !this.isAwaited()) {
         return After.GO_ON;
      }

      if (step.waits() && !observed.done().toCompletableFuture().isDone()) {
         return this.pause(observed.holds(), observed.done());
      }

      return observed.holds() <= 0L ? After.GO_ON : this.pause(observed.holds());
   }

   /** An action that holds lists cannot go on; the list it stands in does. */
   private void failed(Place at, Exception error) {
      Action action = at.list.steps().get(at.next - 1).action();
      if (error instanceof FlowAction.Failed failure) {
         at.list.reportFailure(at.next, action, at.context, failure.text(), this.onFailure);
      } else {
         at.list.reportError(at.next, action, at.context, error, this.onError);
      }
   }

   /** The list is through: on in the one around it, as the action that holds it says. */
   private After leave(Place at) {
      if (at.holder == null) {
         return After.END;
      }

      this.place = at.outside;
      return this.follow(at.holder);
   }

   /** M43d: {@code stop} for the innermost loop. @param again with its next turn; otherwise it is over */
   private After leaveLoop(boolean again) {
      for (Place at = this.place; at.holder != null; at = at.outside) {
         if (at.holder.isLoop()) {
            this.place = at.outside;
            return again ? this.follow(at.holder) : After.GO_ON;
         }
      }

      return After.END;
   }

   /** Does what the action says comes next. */
   private After follow(FlowAction.Flow flow) {
      Place at = this.place;
      FlowAction.Turn turn;
      try {
         turn = flow.next();
      } catch (Exception error) {
         this.failed(at, error);
         return After.GO_ON;
      }

      if (turn == FlowAction.Turn.END) {
         return After.END;
      }

      if (turn == FlowAction.Turn.LEAVE_LOOP || turn == FlowAction.Turn.NEXT_TURN) {
         return this.leaveLoop(turn == FlowAction.Turn.NEXT_TURN);
      }

      if (turn.list() != null) {
         this.place = new Place(turn.list(), turn.context() == null ? at.context : turn.context(), flow, at);
         return After.GO_ON;
      }

      if (turn.until() != null) {
         this.asked = flow;
         return this.pause(0L, turn.until());
      }

      if (turn.pause() <= 0L) {
         return After.GO_ON;
      }

      this.asked = flow;
      return this.pause(turn.pause());
   }

   private After pause(long millis) {
      return this.pause(millis, null);
   }

   /**
    * The rest comes later, unless the player has left by then.
    *
    * @param until what is waited for first, however long it takes, or null
    */
   private After pause(long millis, CompletionStage<?> until) {
      Place at = this.place;
      Player player = at.context.player();
      if (player != null && !player.isActive()) {
         return After.END;
      }

      WaitingRuns.Kept kept = WaitingRuns.all().keep(at.list, player, this::resume, this::dropped);
      if (kept == null) {
         if (WaitingRuns.all().say(System.currentTimeMillis())) {
            at.list.logged(Messages.server("log.action.noRoomToWait", "label", at.list.label(), "index", at.next, "count", WaitingRuns.all().size()), null);
         }
         return After.END;
      }

      this.pause = kept;
      this.worker = null;
      if (this.book != null) {
         this.book.waits();
      }

      if (at.context.chain() != null && !at.context.chain().waits(millis)) {
         kept.drop();
         return After.WAIT;
      }

      if (this.isOver()) {
         kept.drop();
      } else if (until == null) {
         kept.after(millis, at.list.scheduler());
      } else {
         until.whenComplete((done, error) -> kept.after(millis, at.list.scheduler()));
      }

      return After.WAIT;
   }

   /** The pause is over, one way or the other. */
   private void woke() {
      if (this.book != null) {
         this.book.goesOn();
      }

      ChainLink chain = this.place.context.chain();
      if (chain != null) {
         chain.goesOn();
      }
   }

   /** The player has left, or somebody has ended it: nothing comes after the pause. */
   private void dropped() {
      this.woke();
      this.finish();
   }

   private void resume() {
      this.woke();
      Player player = this.place.context.player();
      if (player == null || player.isActive()) {
         this.go();
      } else {
         this.finish();
      }
   }
}
