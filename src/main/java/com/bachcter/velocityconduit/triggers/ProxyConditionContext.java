package com.bachcter.velocityconduit.triggers;

/** Facts available to a proxy-wide trigger condition. No Player object is involved. */
public record ProxyConditionContext(int onlinePlayers) {
   public ProxyConditionContext {
      if (onlinePlayers < 0) {
         throw new IllegalArgumentException("onlinePlayers cannot be negative");
      }
   }
}
