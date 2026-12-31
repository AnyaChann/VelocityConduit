package com.bachcter.velocityconduit.actions;

import java.util.List;
import java.util.Locale;

/** M43d: {@code stop}: nothing comes after it: not in the whole list, or not in the {@code repeat} or the turn it stands in. */
public final class StopAction implements FlowAction {
   public enum What {
      /** The whole run ends, with every list around this one. */
      ALL,
      /** The innermost {@code repeat} ends, and the list goes on after it. */
      REPEAT,
      /** The turn of the innermost {@code repeat} ends, and the next one begins. */
      TURN;

      public final String id = this.name().toLowerCase(Locale.ROOT);
   }

   private final What what;

   public StopAction(What what) {
      this.what = what;
   }

   public What what() {
      return this.what;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      return () -> switch (this.what) {
         case ALL -> Turn.END;
         case REPEAT -> Turn.LEAVE_LOOP;
         case TURN -> Turn.NEXT_TURN;
      };
   }

   @Override
   public List<ActionSequence> lists() {
      return List.of();
   }
}
