package com.bachcter.velocityconduit.web;

import java.util.HashMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * A tiny fixed-window rate limiter for the unauthenticated {@code redeem} endpoint (M10a design §4 / scope §7). It
 * keeps a bounded count per key (the remote host) and is a no-op beyond that; it exists to slow token guessing, not as
 * a general quota system.
 *
 * <p>Two bounds keep the map from growing without limit under a flood of unique keys: expired windows are purged on
 * every call, and the total number of tracked keys is capped. When the cap is reached and every tracked window is
 * still live, a brand-new key is refused rather than allowed to evict a live window: evicting the soonest-expiring
 * window would let an attacker whose budget is exhausted (the oldest, soonest-expiring window) be reclaimed by a
 * flood of distinct keys. Refusing new keys keeps memory bounded without ever releasing another host's budget.
 */
public final class RateLimiter {
   /** The default ceiling on tracked keys; past this a new key is refused while the existing live windows are kept. */
   public static final int DEFAULT_MAX_KEYS = 10_000;

   private final int max;
   private final long windowMillis;
   private final LongSupplier clock;
   private final int maxKeys;
   private final Map<String, Window> windows = new HashMap<>();

   public RateLimiter(int max, long windowMillis, LongSupplier clock) {
      this(max, windowMillis, clock, DEFAULT_MAX_KEYS);
   }

   public RateLimiter(int max, long windowMillis, LongSupplier clock, int maxKeys) {
      this.max = max;
      this.windowMillis = windowMillis;
      this.clock = clock;
      this.maxKeys = Math.max(1, maxKeys);
   }

   /** Whether one more attempt for {@code key} is allowed within the current window. */
   public synchronized boolean allow(String key) {
      long now = this.clock.getAsLong();
      this.purgeExpired(now);
      Window window = this.windows.get(key);
      if (window == null) {
         if (this.windows.size() >= this.maxKeys) {
            // Never evict a live window: that would let a unique-key flood reclaim the budget of the
            // oldest (soonest-expiring) host, which is exactly the blocked attacker. Refuse the new key.
            return false;
         }

         this.windows.put(key, new Window(1, now + this.windowMillis));
         return true;
      }

      if (window.count() >= this.max) {
         return false;
      }

      this.windows.put(key, new Window(window.count() + 1, window.resetAt()));
      return true;
   }

   /** The number of live windows; expired entries are dropped first. Exposed for tests. */
   public synchronized int trackedKeys() {
      this.purgeExpired(this.clock.getAsLong());
      return this.windows.size();
   }

   private void purgeExpired(long now) {
      this.windows.entrySet().removeIf(entry -> entry.getValue().resetAt() <= now);
   }

   private record Window(int count, long resetAt) {
   }
}
