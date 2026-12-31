package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.Map;

/**
 * M43d: {@code repeat}: runs its list again and again: so many times, as long as something holds, or for good. One for good
 * ends when the player leaves, at a {@code stop}, or when the command or trigger it stands in is switched off or changed.
 */
public final class RepeatAction implements FlowAction {
   public static final String TURN = "turn";
   public static final String TURNS_LEFT = "turns_left";
   /** What its list can read besides everything else. */
   public static final List<CommandParameter> VALUES = List.of(new CommandParameter(TURN, "word"), new CommandParameter(TURNS_LEFT, "word"));
   /**
    * One that has no pause and may go on for good makes at most one turn in a tick of the game: more would only be seen as work
    * of the processor.
    */
   static final long TICK_MILLIS = 50L;

   private final String times;
   private final List<CommandParameter> parameters;
   private final ActionCheck check;
   private final long every;
   private final ActionSequence list;

   /**
    * @param times how often, a number or something that is filled with one; null for as long as {@code check} holds
    * @param check what has to hold before each turn, or null
    * @param every the pause between two turns in milliseconds, or 0
    */
   public RepeatAction(String times, List<CommandParameter> parameters, ActionCheck check, long every, ActionSequence list) {
      this.times = times;
      this.parameters = List.copyOf(parameters);
      this.check = check;
      this.every = every;
      this.list = list;
   }

   /** Whether nothing in the action itself brings it to an end. */
   public boolean isForGood() {
      return this.times == null && this.check == null;
   }

   public String times() {
      return this.times;
   }

   public ActionCheck check() {
      return this.check;
   }

   public long every() {
      return this.every;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      return new Loop(context, this.count(context));
   }

   /** How many turns, or -1 for no end. */
   private long count(ExecutionContext context) {
      if (this.times == null) {
         return -1L;
      }

      String text = context.fill(this.times, this.parameters).trim();
      if (!text.matches("\\d{1,18}")) {
         throw new Failed(Text.of("runtime.repeat.notANumber", "text", text));
      }

      return Long.parseLong(text);
   }

   @Override
   public List<ActionSequence> lists() {
      return List.of(this.list);
   }

   private final class Loop implements Flow {
      private final ExecutionContext context;
      private final long count;
      private long turn;
      private long began;
      private boolean paused;

      Loop(ExecutionContext context, long count) {
         this.context = context;
         this.count = count;
      }

      @Override
      public boolean isLoop() {
         return true;
      }

      @Override
      public Turn next() {
         if (this.count >= 0L && this.turn >= this.count) {
            return Turn.OVER;
         }

         if (this.count < 0L && !this.context.isInForce()) {
            return Turn.END;
         }

         if (this.turn > 0L && !this.paused) {
            long pause = RepeatAction.this.every;
            if (this.count < 0L) {
               pause = Math.max(pause, TICK_MILLIS - (Later.millis() - this.began));
            }

            if (pause > 0L) {
               this.paused = true;
               return Turn.askAgainIn(pause);
            }
         }

         this.paused = false;
         this.began = Later.millis();
         ExecutionContext now = this.context.withValues(Map.of(
            TURN, String.valueOf(this.turn + 1L), TURNS_LEFT, this.count < 0L ? "" : String.valueOf(this.count - this.turn - 1L)
         ));
         if (RepeatAction.this.check != null && !RepeatAction.this.check.holds(now)) {
            return Turn.OVER;
         }

         this.turn++;
         return Turn.run(RepeatAction.this.list, now);
      }
   }
}
