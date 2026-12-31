package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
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

   /**
    * One action, or a pause.
    *
    * @param check what has to hold for it, or null; when it does not, the list goes on with the next one (M43d)
    * @param to    who it is for, or null for the player it runs for (M43d)
    * @param waits whether the next one waits until this one is done (M43d)
    */
   public record Step(Action action, long delayMillis, ActionCheck check, Recipients to, boolean waits) {
      public Step(Action action, long delayMillis) {
         this(action, delayMillis, null, null, false);
      }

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

   /** M43b: the one clock of the plugin, {@link Later}. */
   public static Scheduler proxyScheduler() {
      return Later::run;
   }

   @Override
   public void run(ExecutionContext context) {
      this.runForCommand(context, null, null);
   }

   /**
    * A command's actions run here (a trigger brings its own handlers): /velocityconduit debug hears each failed action.
    *
    * @param book   where its work is written down, or null
    * @param ticket what it holds until it is over ({@code while-running}), or null
    */
   public void runForCommand(ExecutionContext context, LoadBook.Entry book, OneAtATime.Ticket ticket) {
      this.runForCommand(context, null, null, book, ticket);
   }

   /**
    * M43c: the same for a command that says what follows a failure.
    *
    * @param onFailure runs when an action could not do its work, or null: then the console says so
    * @param onError   runs when an action breaks, or null: then the console says so
    */
   public void runForCommand(ExecutionContext context, ActionSequence onFailure, ActionSequence onError, LoadBook.Entry book, OneAtATime.Ticket ticket) {
      this.runWithHandlers(context, this.telling(onFailure), this.telling(onError), book, ticket);
   }

   private IssueHandler telling(ActionSequence handler) {
      return (issue, issueContext) -> {
         this.debugIssue(issue, issueContext);
         if (handler == null) {
            this.onError.accept(this.actionMessage(issue), issue.outcome().error());
         } else {
            handler.run(issueContext.withValues(IssueValues.of(issueContext, issue)));
         }
         return true;
      };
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
      this.runWithHandlers(context, onFailure, onError, null, null);
   }

   /**
    * M43b: the same for a command or trigger whose work is written down.
    *
    * @param book   where, or null
    * @param ticket what it holds while it runs ({@code while-running}), or null
    */
   public void runWithHandlers(
      ExecutionContext context,
      IssueHandler onFailure,
      IssueHandler onError,
      LoadBook.Entry book,
      OneAtATime.Ticket ticket
   ) {
      new ListRun(this, context, onFailure, onError, book, ticket).go();
   }

   public List<Step> steps() {
      return this.steps;
   }

   /** What it is called in the console. */
   public String label() {
      return this.label;
   }

   Scheduler scheduler() {
      return this.scheduler;
   }

   void logged(String message, Throwable error) {
      this.onError.accept(message, error);
   }

   /** M43d: every trigger it may call, also from inside its other actions, in the order they are written. */
   public List<RunTriggerAction> calls() {
      return this.calls(true);
   }

   /** M43f: the same without those behind a click ({@link FlowAction#runsWhenPressed}): two menus may well open each other. */
   public List<RunTriggerAction> callsByItself() {
      return this.calls(false);
   }

   private List<RunTriggerAction> calls(boolean pressed) {
      List<RunTriggerAction> calls = new java.util.ArrayList<>();
      for (Step step : this.everyStep(pressed)) {
         if (step.action() instanceof RunTriggerAction call) {
            calls.add(call);
         } else if (step.action() instanceof RunRandomAction random) {
            calls.addAll(random.choices()); // M17F.3: every target it may draw is a possible call
         }
      }

      return calls;
   }

   /** M43d: every step, those inside others too, in the order they are written. */
   public List<Step> everyStep() {
      return this.everyStep(true);
   }

   private List<Step> everyStep(boolean pressed) {
      List<Step> all = new java.util.ArrayList<>();
      java.util.ArrayDeque<Step> open = new java.util.ArrayDeque<>(this.steps);
      while (!open.isEmpty()) {
         Step step = open.pop();
         all.add(step);
         if (step.action() instanceof FlowAction flow && (pressed || !flow.runsWhenPressed())) {
            List<Step> inside = flow.lists().stream().flatMap(list -> list.steps().stream()).toList();
            for (int at = inside.size() - 1; at >= 0; at--) {
               open.push(inside.get(at));
            }
         }
      }

      return all;
   }

   /**
    * What came of beginning one action.
    *
    * @param holds how many milliseconds the list waits after it ({@link LastingAction}), or 0
    * @param done  is over when the action is and whoever wants to know of a failure has been told
    */
   record Observed(long holds, CompletionStage<?> done) {
      private static final CompletionStage<?> AT_ONCE = CompletableFuture.completedFuture(null);
   }

   /** Runs one action. */
   Observed observeAction(
      int index,
      Step step,
      ExecutionContext context,
      IssueHandler onFailure,
      IssueHandler onError
   ) {
      Action action = step.action();
      Action runs = step.to() == null ? action : new ToOthers(action, step.to(), this.scheduler);
      CompletionStage<ActionOutcome> stage;
      long holds = 0L;
      try {
         if (runs instanceof OutcomeAction outcomeAction) {
            stage = outcomeAction.runWithOutcome(context);
         } else if (runs instanceof LastingAction lasting) {
            holds = lasting.runFor(context);
            stage = CompletableFuture.completedFuture(ActionOutcome.success());
         } else {
            runs.run(context);
            stage = CompletableFuture.completedFuture(ActionOutcome.success());
         }

         if (stage == null) {
            this.reportError(index, action, context,
               new com.bachcter.velocityconduit.i18n.Text.LocalizedState(com.bachcter.velocityconduit.i18n.Text.of("runtime.nullStage")), onError);
            return new Observed(holds, Observed.AT_ONCE);
         }

         return new Observed(holds, stage.whenComplete((outcome, throwable) -> {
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
         }));
      } catch (StackOverflowError overflow) {
         // A chain that recurses through 'run_trigger'/'then' can exhaust the stack. Swallowing it here would stop
         // the chain silently (no error, no limit report); let it reach the trigger manager, which reports the chain
         // as stopped instead of truncating it.
         throw overflow;
      } catch (FlowAction.Failed failed) {
         this.reportFailure(index, action, context, failed.text(), onFailure);
      } catch (Throwable throwable) {
         this.reportError(index, action, context, throwable, onError);
      }
      return new Observed(holds, Observed.AT_ONCE);
   }

   /** M43d: an action could not do what it says. */
   void reportFailure(int index, Action action, ExecutionContext context, com.bachcter.velocityconduit.i18n.Text reason, IssueHandler onFailure) {
      Issue issue = new Issue(index, action, ActionOutcome.failure(reason));
      try {
         if (!onFailure.handle(issue, context)) {
            this.onError.accept(this.actionMessage(issue), null);
         }
      } catch (Exception handlerError) {
         this.onError.accept(Messages.server("log.action.callbackFailed", "label", this.label, "index", index), handlerError);
      }
   }

   void reportError(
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
