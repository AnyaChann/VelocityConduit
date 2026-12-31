package com.bachcter.velocityconduit.actions;

import java.util.List;

/**
 * M43d: {@code wait_for}: the list goes on once its conditions hold. With {@code within} it waits only so long: then
 * {@code otherwise} runs, and the list ends there, for what comes next counts on the conditions.
 */
public final class WaitForAction implements FlowAction {
   private static final long OFTEN_MILLIS = 250L;
   /** So long it looks often; after that nobody notices a second more. */
   private static final long SOON_MILLIS = 10_000L;
   private static final long SELDOM_MILLIS = 1_000L;

   private final ActionCheck until;
   private final long within;
   private final ActionSequence otherwise;

   /**
    * @param within    in milliseconds; 0 for however long it takes
    * @param otherwise what happens when the time is over, or null
    */
   public WaitForAction(ActionCheck until, long within, ActionSequence otherwise) {
      this.until = until;
      this.within = within;
      this.otherwise = otherwise;
   }

   public ActionCheck until() {
      return this.until;
   }

   public long within() {
      return this.within;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      return new Waiting(context);
   }

   @Override
   public List<ActionSequence> lists() {
      return this.otherwise == null ? List.of() : List.of(this.otherwise);
   }

   @Override
   public List<Part> parts() {
      return this.otherwise == null ? List.of() : List.of(new Part("otherwise", 0, null, this.otherwise));
   }

   private final class Waiting implements Flow {
      private final ExecutionContext context;
      private final long began = Later.millis();
      private boolean late;

      Waiting(ExecutionContext context) {
         this.context = context;
      }

      @Override
      public Turn next() {
         if (this.late || !this.context.isInForce()) {
            return Turn.END;
         }

         if (WaitForAction.this.until.holds(this.context)) {
            return Turn.OVER;
         }

         long waited = Later.millis() - this.began;
         long pause = waited < SOON_MILLIS ? OFTEN_MILLIS : SELDOM_MILLIS;
         if (WaitForAction.this.within > 0L) {
            if (waited >= WaitForAction.this.within) {
               this.late = true;
               return WaitForAction.this.otherwise == null ? Turn.END : Turn.run(WaitForAction.this.otherwise, null);
            }

            pause = Math.min(pause, WaitForAction.this.within - waited);
         }

         return Turn.askAgainIn(pause);
      }
   }
}
