package com.bachcter.velocityconduit.editor;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ExecutionContext;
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
 * before. Only {@link com.bachcter.velocityconduit.actions.VisibleAction#show} is ever called, so nothing else can happen.
 */
public final class ShowMe {
   /** How long someone waits between two uses. */
   public static final long PAUSE = 1_000L;

   private final Function<UUID, Optional<Player>> byId;
   private final Function<String, Optional<Player>> byName;
   private final ActionSequence.Scheduler scheduler;
   private final Consumer<Throwable> onError;
   private final RateLimiter pause;
   private final Map<UUID, Run> runs = new ConcurrentHashMap<>();

   public ShowMe(
      Function<UUID, Optional<Player>> byId, Function<String, Optional<Player>> byName, ActionSequence.Scheduler scheduler, Consumer<Throwable> onError, LongSupplier clock
   ) {
      this.byId = byId;
      this.byName = byName;
      this.scheduler = scheduler;
      this.onError = onError;
      this.pause = new RateLimiter(1, PAUSE, clock);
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

   /** Something on the viewer's screen that Stop takes away. */
   private record Shown(ShowPlan.Step step, Runnable takeAway) {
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
            if (step.isWait()) {
               int next = index + 1;
               ShowMe.this.scheduler.schedule(step.previewMillis(), () -> this.from(next));
               return;
            }
            this.show(step);
         }

         this.over = true;
         this.shown.removeIf(one -> !this.timed(one.step()));
         this.forgetWhenEmpty();
      }

      private void show(ShowPlan.Step step) {
         Runnable takeAway;
         try {
            takeAway = step.action().show(this.context);
         } catch (RuntimeException error) {
            ShowMe.this.onError.accept(error);
            return;
         }
         if (takeAway == null) {
            return;
         }

         if (!step.action().staysUntilTakenAway()) {
            // the new one is on the screen in its place, so there is nothing left of the one before
            this.shown.removeIf(one -> one.step().type().equals(step.type()));
         }
         Shown one = new Shown(step, takeAway);
         this.shown.add(one);
         if (this.timed(step)) {
            ShowMe.this.scheduler.schedule(step.previewMillis(), () -> this.end(one));
         }
      }

      /** Whether the preview itself takes it away: a boss bar always, anything else when it would stay too long. */
      private boolean timed(ShowPlan.Step step) {
         return step.action().staysUntilTakenAway() || step.cut();
      }

      private synchronized void end(Shown one) {
         if (this.shown.remove(one)) {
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
