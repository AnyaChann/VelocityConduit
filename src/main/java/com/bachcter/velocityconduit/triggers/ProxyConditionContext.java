package com.bachcter.velocityconduit.triggers;

import java.util.function.Function;

/**
 * Facts available to a proxy-wide trigger condition. No Player object is involved.
 *
 * @param values M43e: what the event brought, by name; null for a name it does not know
 */
public record ProxyConditionContext(int onlinePlayers, Function<String, String> values) {
   public ProxyConditionContext {
      if (onlinePlayers < 0) {
         throw new IllegalArgumentException("onlinePlayers cannot be negative");
      }

      values = values == null ? name -> null : values;
   }

   public ProxyConditionContext(int onlinePlayers) {
      this(onlinePlayers, null);
   }

   /** Null when the event did not bring it. */
   String value(String name) {
      return this.values.apply(name);
   }
}
