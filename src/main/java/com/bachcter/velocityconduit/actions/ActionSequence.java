package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

/**
 * Runs steps one after another. A step is either an {@link Action} or a delay.
 *
 * <p>Actions that finish synchronously preserve the old immediate execution model. An {@link OutcomeAction} may also
 * return a completion stage; the sequence does not wait for it, but observes the outcome so a trigger can run
 * {@code on_failure} or {@code on_error}. This keeps command actions fire-and-forget while making their outcome
 * observable.
 */
public final class ActionSequence implements Action {
   public interface Scheduler {
      void schedule(long delayMillis, Runnable task);
   }

   public record Step(Action action, long delayMillis) {
      public static Step of(Action action) {
         return new Step(action, 0L);
      }

      public static Step delay(long millis) {
         return new Step(null, millis);
      }

      public boolean isDelay() {
         return this.action == null;
      }
   }

   /** Details about one action outcome, exposed to trigger-level failure/error handlers. */
   public record Issue(int index, Action action, ActionOutcome outcome) {
      public Issue {
         if (index < 1) {
            throw new IllegalArgumentException("action index must be positive");
         }
      }
   }

   /**
    * Handles an action issue and reports whether the issue was actually consumed by a trigger handler.
    * A false result keeps the legacy ActionSequence fallback logging path.
    */
   @FunctionalInterface
   public interface IssueHandler {
      boolean handle(Issue issue, ExecutionContext context);
   }

   private final String label;
   private final List<Step> steps;
   private final Scheduler scheduler;
   private final BiConsumer<String, Throwable> onError;

   public ActionSequence(String label, List<Step> steps, Scheduler scheduler, BiConsumer<String, Throwable> onError) {
      this.label = label;
      this.steps = List.copyOf(steps);
      this.scheduler = scheduler;
      this.onError = onError;
   }

   public static ActionSequence create(String label, List<Step> steps) {
      return new ActionSequence(label, steps, proxyScheduler(), (message, error) -> VelocityConduit.instance.getLogger().warn(message, error));
   }

   public static Scheduler proxyScheduler() {
      return (delayMillis, task) -> VelocityConduit.instance
         .getProxy()
         .getScheduler()
         .buildTask(VelocityConduit.instance, task)
         .delay(delayMillis, TimeUnit.MILLISECONDS)
         .schedule();
   }

   // A command's sequence runs here (a trigger brings its own handlers): /velocityconduit debug hears each failed action.
   @Override
   public void run(ExecutionContext context) {
      this.run(context,
         (issue, issueContext) -> { this.debugIssue(issue, issueContext); this.onError.accept(this.actionMessage(issue), issue.outcome().error()); },
         (issue, issueContext) -> { this.debugIssue(issue, issueContext); this.onError.accept(this.actionMessage(issue), issue.outcome().error()); });
   }

   private void debugIssue(Issue issue, ExecutionContext context) {
      com.bachcter.velocityconduit.DebugMonitor debug = com.bachcter.velocityconduit.DebugMonitor.active();
      if (debug == null || !debug.isEnabled()) {
         return;
      }

      ActionOutcome outcome = issue.outcome();
      com.bachcter.velocityconduit.i18n.Text reason = outcome.text() != null ? outcome.text()
         : outcome.message() != null && !outcome.message().isBlank() ? com.bachcter.velocityconduit.i18n.Text.raw(outcome.message())
         : outcome.error() != null ? com.bachcter.velocityconduit.i18n.Text.of(outcome.error()) : null;
      debug.commandIssue(this.label, context == null || context.player() == null ? null : context.player().getUniqueId(),
         context == null || context.player() == null ? null : context.player().getUsername(), issue.index(), ActionNames.describe(issue.action()), reason);
   }

   /**
    * Runs the sequence while reporting normal failures and exceptional errors separately.
    *
    * <p>The callbacks are deliberately not part of the sequence itself: a handler can run another sequence without
    * recursively inheriting the parent's handler. The main sequence always continues after a reported issue.
    */
   public void run(
      ExecutionContext context,
      BiConsumer<Issue, ExecutionContext> onFailure,
      BiConsumer<Issue, ExecutionContext> onError
   ) {
      this.runWithHandlers(
         context,
         (issue, issueContext) -> {
            onFailure.accept(issue, issueContext);
            return true;
         },
         (issue, issueContext) -> {
            onError.accept(issue, issueContext);
            return true;
         }
      );
   }

   /**
    * Runs the sequence with handlers that can explicitly decline an issue.
    */
   public void runWithHandlers(
      ExecutionContext context,
      IssueHandler onFailure,
      IssueHandler onError
   ) {
      this.runFrom(context, 0, onFailure, onError);
   }

   public List<Step> steps() {
      return this.steps;
   }

   private void runFrom(
      ExecutionContext context,
      int start,
      IssueHandler onFailure,
      IssueHandler onError
   ) {
      for (int index = start; index < this.steps.size(); index++) {
         if (context.aborted()) {
            return;
         }

         Step step = this.steps.get(index);
         if (step.isDelay()) {
            if (index + 1 < this.steps.size()) {
               this.waitAt(context, index, step.delayMillis(), onFailure, onError);
            }
            return;
         }

         long holds = this.observeAction(index + 1, step.action(), context, onFailure, onError);
         if (holds > 0L && index + 1 < this.steps.size()) {
            this.waitAt(context, index, holds, onFailure, onError);
            return;
         }
      }
   }

   /** The rest of the list runs later, unless the player has left by then. */
   private void waitAt(ExecutionContext context, int index, long millis, IssueHandler onFailure, IssueHandler onError) {
      if (!WaitingRuns.all().start(this, context.player(), millis, this.scheduler, () -> this.resume(context, index + 1, onFailure, onError))
         && WaitingRuns.all().say(System.currentTimeMillis())) {
         this.onError.accept(Messages.server("log.action.noRoomToWait", "label", this.label, "index", index + 1, "count", WaitingRuns.all().size()), null);
      }
   }

   /** Runs one action; returns how many milliseconds the list waits after it ({@link LastingAction}), or 0. */
   private long observeAction(
      int index,
      Action action,
      ExecutionContext context,
      IssueHandler onFailure,
      IssueHandler onError
   ) {
      CompletionStage<ActionOutcome> stage;
      long holds = 0L;
      try {
         if (action instanceof OutcomeAction outcomeAction) {
            stage = outcomeAction.runWithOutcome(context);
         } else if (action instanceof LastingAction lasting) {
            holds = lasting.runFor(context);
            stage = CompletableFuture.completedFuture(ActionOutcome.success());
         } else {
            action.run(context);
            stage = CompletableFuture.completedFuture(ActionOutcome.success());
         }

         if (stage == null) {
            this.reportError(index, action, context,
               new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("runtime.nullStage")), onError);
            return holds;
         }

         stage.whenComplete((outcome, throwable) -> {
            if (throwable != null) {
               Throwable cause = unwrap(throwable);
               this.reportError(index, action, context, cause, onError);
               return;
            }

            if (outcome == null) {
               this.reportError(index, action, context,
                  new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("runtime.nullOutcome")), onError);
               return;
            }

            Issue issue = new Issue(index, action, outcome);
            try {
               boolean handled;
               if (outcome.kind() == ActionOutcome.Kind.FAILURE) {
                  handled = onFailure.handle(issue, context);
               } else if (outcome.kind() == ActionOutcome.Kind.ERROR) {
                  handled = onError.handle(issue, context);
               } else {
                  handled = true;
               }
               if (!handled) {
                  this.onError.accept(this.actionMessage(issue), issue.outcome().error());
               }
            } catch (Exception callbackError) {
               this.onError.accept(
                  Messages.server("log.action.callbackFailed", "label", this.label, "index", index),
                  callbackError
               );
            }
         });
      } catch (StackOverflowError overflow) {
         // A chain that recurses through 'run_trigger'/'then' can exhaust the stack. Swallowing it here would stop
         // the chain silently (no error, no limit report); let it reach the trigger manager, which reports the chain
         // as stopped instead of truncating it.
         throw overflow;
      } catch (Throwable throwable) {
         this.reportError(index, action, context, throwable, onError);
      }
      return holds;
   }

   private void reportError(
      int index,
      Action action,
      ExecutionContext context,
      Throwable error,
      IssueHandler onError
   ) {
      Issue issue = new Issue(index, action, ActionOutcome.error(error));
      try {
         if (!onError.handle(issue, context)) {
            this.onError.accept(this.actionMessage(issue), error);
         }
      } catch (Exception handlerError) {
         this.onError.accept(
            Messages.server("log.action.handlerFailed", "label", this.label, "index", index),
            handlerError
         );
      }
   }

   private void resume(
      ExecutionContext context,
      int index,
      IssueHandler onFailure,
      IssueHandler onError
   ) {
      if (context.player() == null || context.player().isActive()) {
         this.runFrom(context, index, onFailure, onError);
      }
   }

   private String actionMessage(Issue issue) {
      String action = ActionNames.describe(issue.action());
      if (issue.outcome().message() == null || issue.outcome().message().isBlank()) {
         return Messages.server("log.action.failed", "label", this.label, "index", issue.index(), "action", action);
      }

      String reason = issue.outcome().text() == null ? issue.outcome().message() : Messages.server(issue.outcome().text());
      return Messages.server("log.action.failedReason", "label", this.label, "index", issue.index(), "action", action, "reason", reason);
   }

   private static Throwable unwrap(Throwable throwable) {
      if (throwable instanceof CompletionException && throwable.getCause() != null) {
         return throwable.getCause();
      }

      return throwable;
   }
}
