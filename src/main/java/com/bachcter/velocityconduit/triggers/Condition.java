package com.bachcter.velocityconduit.triggers;

/** A validated trigger condition. Pure: it only looks at the {@link ConditionContext}. */
@FunctionalInterface
public interface Condition {
   /** A trigger without conditions always passes. */
   Condition ALWAYS = context -> true;

   boolean test(ConditionContext context);
}
