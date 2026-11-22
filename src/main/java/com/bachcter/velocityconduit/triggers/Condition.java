package com.bachcter.velocityconduit.triggers;

/** A validated trigger condition. Pure: it only looks at the {@link ConditionContext}. */
@FunctionalInterface
public interface Condition {
   /** A trigger without conditions always passes. */
   Condition ALWAYS = context -> true;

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
      return this.test(context) ? null : "conditions";
   }

   /**
    * A condition that names itself when it fails, from a check that only answers true or false.
    *
    * @param label the condition as written, for example {@code server: [lobby]}
    */
   static Condition labeled(String label, Condition check) {
      return new Condition() {
         @Override
         public boolean test(ConditionContext context) {
            return check.test(context);
         }

         @Override
         public String failure(ConditionContext context) {
            return check.test(context) ? null : label;
         }
      };
   }
}
