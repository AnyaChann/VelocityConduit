package com.bachcter.velocityconduit.triggers;

import java.util.concurrent.TimeUnit;

/**
 * M43b: how fast a look at everybody goes on. It works for a share of each 50 milliseconds and rests for what is left of
 * them, so that the proxy's own work never waits for it. The share is 2 ms; only when a look has so much to do that it would
 * not be done within its second does it take more, 10 ms at the most, and with more than that to do the looks come less often.
 */
final class Pace {
   private static final long BEAT_NANOS = TimeUnit.MILLISECONDS.toNanos(50L);
   private static final long LEAST_NANOS = TimeUnit.MILLISECONDS.toNanos(2L);
   private static final long MOST_NANOS = TimeUnit.MILLISECONDS.toNanos(10L);
   /** A look aims to be done after so many beats, before the next one is due. */
   private static final int BEATS = 16;

   /** For a look that is to be done when it returns. */
   static final Pace NONE = new Pace(Long.MAX_VALUE);

   private final long share;
   private long began;
   private long worked;

   private Pace(long share) {
      this.share = share;
      this.began = System.nanoTime();
   }

   /** @param before how long the look before was busy, in nanoseconds */
   static Pace after(long before) {
      return new Pace(Math.max(LEAST_NANOS, Math.min(MOST_NANOS, before / BEATS)));
   }

   /** Whether its share of this beat is used up. */
   boolean isTired() {
      return this.share != Long.MAX_VALUE && System.nanoTime() - this.began >= this.share;
   }

   /** Rests until the next beat. @return false when the thread is asked to stop */
   boolean rest() {
      long now = System.nanoTime();
      this.worked += now - this.began;
      long wait = BEAT_NANOS - (now - this.began) % BEAT_NANOS;
      try {
         TimeUnit.NANOSECONDS.sleep(wait);
      } catch (InterruptedException stop) {
         Thread.currentThread().interrupt();
         return false;
      }

      this.began = System.nanoTime();
      return true;
   }

   /** How long it has been busy in all, in nanoseconds. */
   long worked() {
      return this.worked + System.nanoTime() - this.began;
   }
}
