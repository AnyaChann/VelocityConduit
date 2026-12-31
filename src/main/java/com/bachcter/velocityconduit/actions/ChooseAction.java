package com.bachcter.velocityconduit.actions;

import java.util.ArrayList;
import java.util.List;

/** M43d: {@code choose}: runs the first of its branches whose conditions hold, and {@code else} when none does. */
public final class ChooseAction implements FlowAction {
   /** @param check what has to hold for the branch */
   public record Branch(ActionCheck check, ActionSequence list) {
   }

   private final List<Branch> branches;
   private final ActionSequence otherwise;

   /** @param otherwise null when nothing happens then */
   public ChooseAction(List<Branch> branches, ActionSequence otherwise) {
      this.branches = List.copyOf(branches);
      this.otherwise = otherwise;
   }

   @Override
   public Flow begin(ExecutionContext context) {
      return new Once(this.choose(context));
   }

   private ActionSequence choose(ExecutionContext context) {
      for (Branch branch : this.branches) {
         if (branch.check().holds(context)) {
            return branch.list();
         }
      }

      return this.otherwise;
   }

   @Override
   public List<ActionSequence> lists() {
      return this.parts().stream().map(Part::list).toList();
   }

   @Override
   public List<Part> parts() {
      List<Part> parts = new ArrayList<>();
      for (Branch branch : this.branches) {
         parts.add(new Part("branches", parts.size() + 1, branch.check(), branch.list()));
      }

      if (this.otherwise != null) {
         parts.add(new Part("else", 0, null, this.otherwise));
      }

      return parts;
   }

   /** One list, and then the action is over. */
   static final class Once implements Flow {
      private ActionSequence list;

      Once(ActionSequence list) {
         this.list = list;
      }

      @Override
      public Turn next() {
         ActionSequence now = this.list;
         this.list = null;
         return now == null ? Turn.OVER : Turn.run(now, null);
      }
   }
}
