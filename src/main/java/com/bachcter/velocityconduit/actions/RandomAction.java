package com.bachcter.velocityconduit.actions;

import java.util.ArrayList;
import java.util.List;

/** M43d: {@code random}: runs one of its branches, drawn each time; one with twice the weight comes twice as often. */
public final class RandomAction implements FlowAction {
   public record Branch(int weight, ActionSequence list) {
   }

   private final List<Branch> branches;
   private final long total;

   /** @param branches at least one, each with a weight above 0 */
   public RandomAction(List<Branch> branches) {
      this.branches = List.copyOf(branches);
      this.total = branches.stream().mapToLong(Branch::weight).sum();
   }

   public List<Branch> branches() {
      return this.branches;
   }

   /** The branch a draw of {@code value} in [0, 1) picks. */
   Branch pick(double value) {
      double left = Math.min(Math.max(value, 0.0), Math.nextDown(1.0)) * this.total;
      for (Branch branch : this.branches) {
         left -= branch.weight();
         if (left < 0.0) {
            return branch;
         }
      }

      return this.branches.get(this.branches.size() - 1);
   }

   @Override
   public Flow begin(ExecutionContext context) {
      return new ChooseAction.Once(this.pick(RunRandomAction.draw()).list());
   }

   @Override
   public List<ActionSequence> lists() {
      return this.branches.stream().map(Branch::list).toList();
   }

   @Override
   public List<Part> parts() {
      List<Part> parts = new ArrayList<>();
      for (Branch branch : this.branches) {
         parts.add(new Part("branches", parts.size() + 1, null, branch.list()));
      }

      return parts;
   }
}
