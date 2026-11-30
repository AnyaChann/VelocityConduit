package com.bachcter.velocityconduit.addon;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/** M32b: at most {@code max} uses per key in any window of {@code windowMillis}. Thread-safe. */
final class RateLimit {
   private final int max;
   private final long windowMillis;
   private final LongSupplier clock;
   private final Map<String, Deque<Long>> uses = new HashMap<>();

   RateLimit(int max, long windowMillis, LongSupplier clock) {
      this.max = max;
      this.windowMillis = windowMillis;
      this.clock = clock;
   }

   /** Takes one use for the key; false (and nothing taken) when the key has had {@code max} uses in the window. */
   synchronized boolean tryTake(String key) {
      long now = this.clock.getAsLong();
      Deque<Long> recent = this.uses.computeIfAbsent(key, ignored -> new ArrayDeque<>());
      while (!recent.isEmpty() && now - recent.peekFirst() >= this.windowMillis) {
         recent.pollFirst();
      }

      if (recent.size() >= this.max) {
         return false;
      }

      recent.addLast(now);
      return true;
   }
}
