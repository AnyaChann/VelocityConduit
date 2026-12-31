package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.UnaryOperator;

/**
 * What every way of keeping the players has in common: what an operation does to one player, and when changes are saved.
 * A store itself only looks a player up, replaces them, and saves.
 *
 * <ul>
 *   <li>Every change is one atomic step on one player ({@link #change}), so racing events cannot both pass a limit.
 *   <li>Changes are saved a moment later, together, on the scheduler (the proxy's async pool), not on an event thread.
 *   <li>While the stored state cannot be read ({@link StateException}) nothing is guessed: nobody counts as new, a
 *       trigger with a limit does not run and no variable changes. No reward is ever given twice because of it.
 * </ul>
 */
abstract class AbstractStateStore implements StateStore {
   /** After the first change, wait this long so a burst of joins results in one save. */
   static final long SAVE_DELAY_MILLIS = 2000L;
   private static final long LONGEST_RETRY_MILLIS = 60_000L;

   private final String fileName;
   protected final ActionSequence.Scheduler scheduler;
   protected final BiConsumer<String, Throwable> onError;
   protected final LongSupplier clock;
   private final AtomicBoolean dirty = new AtomicBoolean();
   private final AtomicBoolean saveScheduled = new AtomicBoolean();
   private int failures;
   private volatile boolean closed;

   AbstractStateStore(String fileName, ActionSequence.Scheduler scheduler, BiConsumer<String, Throwable> onError, LongSupplier clock) {
      this.fileName = fileName;
      this.scheduler = scheduler;
      this.onError = onError;
      this.clock = clock;
   }

   /** The player, or null when unknown. */
   protected abstract PlayerState get(UUID id);

   /**
    * Replaces the player with what {@code change} makes of them, atomically for that player. It is given null for an
    * unknown player and returns null to forget them, or the same object to change nothing. Calls {@link #changed()}.
    */
   protected abstract void change(UUID id, UnaryOperator<PlayerState> change);

   /** Puts every change since the last save on the disk. One call at a time. */
   protected abstract void save() throws Exception;

   /** How long after a change it is saved. */
   protected long saveDelay() {
      return SAVE_DELAY_MILLIS;
   }

   protected final boolean isClosed() {
      return this.closed;
   }

   // ---------------------------------------------------------------- saving

   protected final void changed() {
      this.dirty.set(true);
      this.schedule(this.saveDelay());
   }

   private void schedule(long delayMillis) {
      if (!this.closed && this.saveScheduled.compareAndSet(false, true)) {
         this.scheduler.schedule(delayMillis, () -> {
            this.saveScheduled.set(false);
            this.flush();
         });
      }
   }

   @Override
   public final void flush() {
      this.saveNow();
   }

   /** @return false when there was something to save and it could not be saved; it is tried again later */
   protected final synchronized boolean saveNow() {
      if (!this.dirty.compareAndSet(true, false)) {
         return true;
      }

      try {
         this.save();
         this.failures = 0;
         return true;
      } catch (Exception | OutOfMemoryError e) {
         this.dirty.set(true);
         // a full disk stays full for a while: try less and less often, and say so now and then instead of every time
         if (this.failures++ % 10 == 0 || this.closed) {
            this.onError.accept(Messages.server(this.closed ? "log.state.saveFailedAtStop" : "log.state.saveFailed", "fileName", this.fileName), e);
         }

         this.schedule(Math.min(LONGEST_RETRY_MILLIS, SAVE_DELAY_MILLIS << Math.min(this.failures, 6)));
         return false;
      }
   }

   @Override
   public void close() {
      this.closed = true;
      this.flush();
   }

   // ---------------------------------------------------------------- one player

   /** Something read from the player; {@code unknown} without one, {@code unreadable} while the state cannot be read. */
   private <T> T ask(UUID id, T unknown, T unreadable, Function<PlayerState, T> question) {
      try {
         PlayerState state = this.get(id);
         return state == null ? unknown : question.apply(state);
      } catch (StateException e) {
         return unreadable;
      }
   }

   /** Like {@link #change}, but while the state cannot be read nothing happens. */
   private void tryChange(UUID id, UnaryOperator<PlayerState> change) {
      try {
         this.change(id, change);
      } catch (StateException e) {
         // the store has reported it
      }
   }

   private PlayerState orNew(PlayerState state) {
      return state == null ? PlayerState.metAt(this.clock.getAsLong()) : state;
   }

   @Override
   public boolean markSeen(UUID id) {
      boolean[] added = {false};
      this.tryChange(id, state -> {
         added[0] = state == null;
         return this.orNew(state);
      });
      return added[0];
   }

   @Override
   public boolean hasSeen(UUID id) {
      return this.ask(id, false, true, state -> true);
   }

   @Override
   public void touch(UUID id) {
      long now = this.clock.getAsLong();
      this.tryChange(id, state -> state == null ? PlayerState.metAt(now) : state.activeAt(now));
   }

   @Override
   public void rememberName(UUID id, String name) {
      if (name != null && !name.isBlank()) {
         this.tryChange(id, state -> state == null ? null : state.named(name));
      }
   }

   @Override
   public long lastSeen(UUID id) {
      return this.ask(id, -1L, -1L, PlayerState::last);
   }

   @Override
   public long played(UUID id) {
      return this.ask(id, 0L, 0L, PlayerState::played);
   }

   @Override
   public void addPlayed(UUID id, long millis) {
      this.tryChange(id, state -> state == null ? null : state.playedFor(millis));
   }

   @Override
   public boolean tryClaim(UUID id, String trigger, long cooldownMillis, int maxTimes) {
      long now = this.clock.getAsLong();
      boolean[] allowed = {false};
      this.tryChange(id, state -> {
         PlayerState current = state == null ? PlayerState.metAt(now) : state;
         allowed[0] = current.mayRun(trigger, now, cooldownMillis, maxTimes);
         return allowed[0] ? current.ran(trigger, now) : current;
      });
      return allowed[0];
   }

   @Override
   public int runCount(UUID id, String trigger) {
      return this.ask(id, 0, 0, state -> {
         PlayerState.Run run = state.runs().get(trigger);
         return run == null ? 0 : run.count();
      });
   }

   @Override
   public boolean resetTriggers(UUID id, String trigger) {
      boolean[] changed = {false};
      this.tryChange(id, state -> {
         PlayerState reset = state == null ? null : state.withoutRuns(trigger);
         changed[0] = reset != state;
         return reset;
      });
      return changed[0];
   }

   @Override
   public boolean forget(UUID id) {
      boolean[] known = {false};
      this.tryChange(id, state -> {
         known[0] = state != null;
         return null;
      });
      return known[0];
   }

   @Override
   public String var(UUID id, String name) {
      return this.ask(id, null, null, state -> state.vars().get(name));
   }

   @Override
   public Map<String, String> vars(UUID id) {
      return this.ask(id, Map.of(), Map.of(), PlayerState::vars);
   }

   @Override
   public PlayerVars.Change changeVar(UUID id, String name, PlayerVars.Op op, String value) {
      PlayerVars.Change[] result = {new PlayerVars.Change(false, null, Map.of(), Text.of("diag.playerVars.unavailable"))};
      this.tryChange(id, state -> {
         result[0] = PlayerVars.apply(state == null ? Map.of() : state.vars(), name, op, value);
         return state == null && result[0].vars().isEmpty() ? null : this.orNew(state).withVars(result[0].vars());
      });
      return result[0];
   }
}
