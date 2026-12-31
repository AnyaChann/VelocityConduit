package com.bachcter.velocityconduit.actions;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.DoubleSupplier;

/**
 * M17F.3: {@code type: run_random}: starts one of several triggers, picked at random each time, optionally weighted. It
 * is a {@code run_trigger} whose target is drawn when the step runs, so every rule of a chain call applies to the one
 * picked (it must listen to 'chain'; its conditions and limits decide whether it starts). The chain graph and the
 * editors' previews see every possible target through {@link #choices()}.
 */
public final class RunRandomAction implements Action {
   private static volatile DoubleSupplier random = () -> ThreadLocalRandom.current().nextDouble();

   private final List<RunTriggerAction> choices;
   private final List<Integer> weights;
   private final int total;

   /** @param weights one whole number above 0 per target */
   public RunRandomAction(List<String> targets, List<Integer> weights, String where) {
      List<RunTriggerAction> calls = new ArrayList<>();
      for (String target : targets) {
         calls.add(new RunTriggerAction(target, where));
      }

      this.choices = List.copyOf(calls);
      this.weights = List.copyOf(weights);
      this.total = weights.stream().mapToInt(Integer::intValue).sum();
   }

   /** For checks: the source of numbers in [0, 1) the draw uses. */
   public static void useRandom(DoubleSupplier replacement) {
      random = replacement == null ? () -> ThreadLocalRandom.current().nextDouble() : replacement;
   }

   /** A number in [0, 1). */
   static double draw() {
      return random.getAsDouble();
   }

   /** One call per possible target, in the order written. */
   public List<RunTriggerAction> choices() {
      return this.choices;
   }

   public List<Integer> weights() {
      return this.weights;
   }

   /** The call a draw of {@code value} in [0, 1) picks. */
   public RunTriggerAction pick(double value) {
      double point = Math.min(Math.max(value, 0.0), Math.nextDown(1.0)) * this.total;
      int sum = 0;
      for (int i = 0; i < this.choices.size(); i++) {
         sum += this.weights.get(i);
         if (point < sum) {
            return this.choices.get(i);
         }
      }

      return this.choices.get(this.choices.size() - 1);
   }

   @Override
   public void run(ExecutionContext context) {
      this.pick(draw()).run(context);
   }
}
