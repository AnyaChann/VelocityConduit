package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionStage;

/** M43b: an action that holds lists of actions of its own, and says which of them runs when. */
public interface FlowAction extends Action {
   /**
    * One run of it begins. What it has to remember while its lists run belongs into the answer, for the same action runs for
    * many players at once.
    */
   Flow begin(ExecutionContext context);

   /** M43d: the same for one that starts runs of its own ({@link ListRun#child}). */
   default Flow begin(ExecutionContext context, ListRun run) {
      return this.begin(context);
   }

   /** Every list in it, for those who read a definition without running it: who calls whom, previews, warnings. */
   List<ActionSequence> lists();

   /**
    * M43f: whether its lists run when the player presses something, some time later or never, and not with the list it stands in:
    * a menu, a dialog.
    */
   default boolean runsWhenPressed() {
      return false;
   }

   /** M43d: the same lists with what each of them is. */
   default List<Part> parts() {
      List<Part> parts = new ArrayList<>();
      this.lists().forEach(list -> parts.add(new Part("actions", 0, null, list)));
      return parts;
   }

   /**
    * One list of the action.
    *
    * @param key    the field it stands in: {@code actions}, {@code branches}, {@code items}, {@code parts}, {@code else}, {@code otherwise}
    * @param number which one of {@code branches}, {@code items} or {@code parts}, from 1; 0 for the others
    * @param check  what has to hold for it, or null
    */
   record Part(String key, int number, ActionCheck check, ActionSequence list) {
   }

   /** Outside a list, which is where it belongs, it is a list with one action. */
   @Override
   default void run(ExecutionContext context) {
      ActionSequence.create(ActionNames.typeOf(this), List.of(ActionSequence.Step.of(this))).run(context);
   }

   /** One run of a {@link FlowAction}. Asked by one thread at a time. */
   interface Flow {
      /** What comes next: asked when the action begins, and again when the list or the pause it named is over. */
      Turn next();

      /** M43d: whether its lists run in turns, which {@code stop} can leave. */
      default boolean isLoop() {
         return false;
      }
   }

   /** M43d: it cannot do what it says, for instance count to a word. That is a failure, not an error of the plugin. */
   final class Failed extends RuntimeException {
      private static final long serialVersionUID = 1L;
      private final transient Text text;

      public Failed(Text text) {
         super(text.english(), null, false, false);
         this.text = text;
      }

      Text text() {
         return this.text;
      }
   }

   /**
    * What comes next in a {@link Flow}: a list, a pause, or neither when the action is over.
    *
    * @param list    the list that runs now, or null
    * @param context who and what it runs with; null for the same as the action
    * @param pause   how many milliseconds to wait before the next question; only without a list
    * @param until   M43d: what to wait for before the next question, however long it takes; only without a list
    */
   record Turn(ActionSequence list, ExecutionContext context, long pause, CompletionStage<?> until) {
      public static final Turn OVER = new Turn(null, null, 0L);
      /** M43d: nothing of the whole run comes after this. */
      static final Turn END = new Turn(null, null, -1L);
      /** M43d: on behind the innermost loop. */
      static final Turn LEAVE_LOOP = new Turn(null, null, -2L);
      /** M43d: on with the next turn of the innermost loop. */
      static final Turn NEXT_TURN = new Turn(null, null, -3L);

      public Turn(ActionSequence list, ExecutionContext context, long pause) {
         this(list, context, pause, null);
      }

      public static Turn run(ActionSequence list, ExecutionContext context) {
         return new Turn(list, context, 0L);
      }

      public static Turn askAgainIn(long millis) {
         return new Turn(null, null, Math.max(1L, millis));
      }

      public static Turn askAgainAfter(CompletionStage<?> done) {
         return new Turn(null, null, 0L, done);
      }
   }
}
