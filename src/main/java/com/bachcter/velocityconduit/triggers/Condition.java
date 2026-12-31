package com.bachcter.velocityconduit.triggers;

import java.util.Set;

/** A validated trigger condition. Pure: it only looks at the {@link ConditionContext}. */
@FunctionalInterface
public interface Condition {
   /** A trigger without conditions always passes. */
   Condition ALWAYS = context -> true;

   /** What one says that only knows that it failed. */
   String UNSAID = "conditions";

   boolean test(ConditionContext context);

   /**
    * M20: the same evaluation as {@link #test}, but saying what failed: the condition as written in the YAML
    * ({@code server: [lobby]}), or null when it passes. Call this <b>instead of</b> {@link #test}, never after it: a
    * {@code chance} condition rolls again on every evaluation, so a second one could disagree with the first.
    *
    * <p>Conditions built by {@link ConditionParser} name the entry that failed; any other condition only knows that it
    * failed and answers {@code "conditions"}.
    */
   default String failure(ConditionContext context) {
      return this.test(context) ? null : UNSAID;
   }

   /**
    * M43b: the servers (lower case) without which it cannot hold, or null when it can hold anywhere. A look at everybody
    * leaves out what cannot hold where a player is.
    */
   default Set<String> servers() {
      return null;
   }

   /** M43b: about what it costs to ask, from 0 for what is at hand to 9 for what another plugin answers. {@link #test} asks the cheap ones first. */
   default int cost() {
      return 5;
   }

   /**
    * A condition that names itself when it fails, from a check that only answers true or false.
    *
    * @param label the condition as written, for example {@code server: [lobby]}
    */
   static Condition labeled(String label, Condition check) {
      return labeled(label, check, check.cost());
   }

   /** The same, knowing what it costs to ask. */
   static Condition labeled(String label, Condition check, int cost) {
      return new Condition() {
         @Override
         public Set<String> servers() {
            return check.servers();
         }

         @Override
         public int cost() {
            return cost;
         }

         @Override
         public boolean test(ConditionContext context) {
            return check.test(context);
         }

         @Override
         public String failure(ConditionContext context) {
            String why = check.failure(context);
            // M43e: one that compares two values says what they were
            return why == null ? null : why.equals(UNSAID) ? label : label + " (" + (why.length() > 60 ? why.substring(0, 59) + "…" : why) + ")";
         }
      };
   }
}
