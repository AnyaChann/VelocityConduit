package com.bachcter.velocityconduit.triggers;

@FunctionalInterface
public interface ProxyCondition {
   ProxyCondition ALWAYS = context -> true;

   boolean test(ProxyConditionContext context);
}
