package com.bachcter.velocityconduit.editor;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LastingAction;
import com.bachcter.velocityconduit.actions.VisibleAction;
import com.bachcter.velocityconduit.web.RateLimiter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * M40b: plays a {@link ShowPlan} for one online player. A player is shown one thing at a time: a new one ends the one
 * before. Only {@link VisibleAction#showing} is ever called, so nothing else can happen.
 */
public final class ShowMe {
   /** How long someone waits between two uses. */
   public static final long PAUSE = 1_000L;
   /** While something is made it is played again after every change; the page waits half a second for the next one. */
   private static final int TRIES = 20;
   private static final long TRIES_IN = 5_000L;

   private final Function<UUID, Optional<Player>> byId;
   private final Function<String, Optional<Player>> byName;
   private final ActionSequence.Scheduler scheduler;
   private final Consumer<Throwable> onError;
   private final RateLimiter pause;
   private final RateLimiter tries;
   private final Map<UUID, Run> runs = new ConcurrentHashMap<>();

   public ShowMe(
      Function<UUID, Optional<Player>> byId, Function<String, Optional<Player>> byName, ActionSequence.Scheduler scheduler, Consumer<Throwable> onError, LongSupplier clock
   ) {
      this.byId = byId;
      this.byName = byName;
      this.scheduler = scheduler;
      this.onError = onError;
      this.pause = new RateLimiter(1, PAUSE, clock);
      this.tries = new RateLimiter(TRIES, TRIES_IN, clock);
   }

   public Optional<Player> player(UUID id) {
      return this.byId.apply(id);
   }

   public Optional<Player> player(String name) {
      return name == null || name.isBlank() ? Optional.empty() : this.byName.apply(name.trim());
   }

   /** Whether {@code presser} may start one now; false for a moment after the last one. */
   public boolean ready(UUID presser) {
      return this.pause.allow(presser.toString());
   }

   /** As {@link #ready}, for something that is still being made. */
   public boolean mayTry(UUID presser) {
      return this.tries.allow(presser.toString());
   }

   /** Whether the player is being shown something now. */
   public boolean showing(UUID viewer) {
      return this.runs.containsKey(viewer);
   }

   public void start(Player viewer, ShowPlan plan) {
      Run run = new Run(viewer, plan);
      Run before = this.runs.put(viewer.getUniqueId(), run);
      if (before != null) {
         before.stop();
      }
      run.from(0);
   }

   /** Ends what the player is being shown and takes it off their screen; false when there was nothing. */
   public boolean stop(UUID viewer) {
      Run run = this.runs.remove(viewer);
      if (run == null) {
         return false;
      }
      run.stop();
      return true;
   }

   /** For checks: how many players are being shown something. */
   public int running() {
      return this.runs.size();
   }

   /**
    * Something on the viewer's screen that Stop takes away.
    *
    * @param ours whether the preview has to end it: a boss bar, an animation and what would stay too long. The game ends the rest
    */
   private record Shown(String type, Runnable takeAway, boolean ours) {
   }

   private final class Run {
      private final Player viewer;
      private final ShowPlan plan;
      private final ExecutionContext context;
      private final List<Shown> shown = new ArrayList<>();
      private boolean over;
      private boolean stopped;

      private Run(Player viewer, ShowPlan plan) {
         this.viewer = viewer;
         this.plan = plan;
         this.context = new ExecutionContext(viewer, plan.valuesFor(viewer.getUsername()));
      }

      private synchronized void from(int start) {
         for (int index = start; index < this.plan.steps().size(); index++) {
            if (this.stopped) {
               return;
            }
            if (!this.viewer.isActive()) {
               this.stopped = true;
               this.forget();
               return;
            }

            ShowPlan.Step step = this.plan.steps().get(index);
            long holds = step.isWait() ? step.previewMillis() : this.show(step);
            if (holds > 0L && index + 1 < this.plan.steps().size()) {
               int next = index + 1;
               ShowMe.this.scheduler.schedule(holds, () -> this.from(next));
               return;
            }
         }

         this.over = true;
         this.forgetWhenEmpty();
      }

      /** Returns how many milliseconds the next step waits for it. */
      private long show(ShowPlan.Step step) {
         VisibleAction action = step.action();
         VisibleAction.Showing showing;
         try {
            showing = action.showing(this.context.withValues(step.values()));
         } catch (RuntimeException error) {
            ShowMe.this.onError.accept(error);
            return 0L;
         }

         long millis = showing.millis();
         if (showing.takeAway() != null) {
            boolean stays = action.staysUntilTakenAway() || action instanceof LastingAction;
            if (!stays) {
               // the new one is on the screen in its place, so there is nothing left of the one before
               this.shown.removeIf(one -> one.type().equals(step.type()));
            }
            boolean endless = millis == 0L || millis > step.limit();
            Shown one = new Shown(step.type(), showing.takeAway(), stays || endless);
            this.shown.add(one);
            ShowMe.this.scheduler.schedule(endless ? step.limit() : millis, () -> this.end(one));
         }
         return showing.waits() ? Math.min(millis, step.limit()) : 0L;
      }

      private synchronized void end(Shown one) {
         if (this.shown.remove(one) && one.ours()) {
            this.takeAway(one);
         }
         this.forgetWhenEmpty();
      }

      private synchronized void stop() {
         this.stopped = true;
         for (Shown one : this.shown) {
            this.takeAway(one);
         }
         this.shown.clear();
      }

      private void takeAway(Shown one) {
         try {
            if (this.viewer.isActive()) {
               one.takeAway().run();
            }
         } catch (RuntimeException error) {
            ShowMe.this.onError.accept(error);
         }
      }

      private void forgetWhenEmpty() {
         if (this.over && this.shown.isEmpty()) {
            this.forget();
         }
      }

      private void forget() {
         ShowMe.this.runs.remove(this.viewer.getUniqueId(), this);
      }
   }
}
