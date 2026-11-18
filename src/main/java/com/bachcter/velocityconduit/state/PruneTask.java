package com.bachcter.velocityconduit.state;

import com.bachcter.velocityconduit.i18n.Messages;
import java.time.Duration;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Deletes players the proxy has not seen for a long time (config.yaml: state.prune-after). Meant to be run
 * periodically. The setting is read on every run, so changing it with a reload needs no rescheduling; while it is off
 * a run does nothing. Players who are online are never deleted. Never throws.
 */
public final class PruneTask implements Runnable {
   private final StateStore store;
   private final Supplier<Duration> pruneAfter;
   private final Predicate<UUID> online;
   private final LongSupplier clock;
   private final Consumer<String> info;
   private final BiConsumer<String, Throwable> onError;

   public PruneTask(
      StateStore store,
      Supplier<Duration> pruneAfter,
      Predicate<UUID> online,
      LongSupplier clock,
      Consumer<String> info,
      BiConsumer<String, Throwable> onError
   ) {
      this.store = store;
      this.pruneAfter = pruneAfter;
      this.online = online;
      this.clock = clock;
      this.info = info;
      this.onError = onError;
   }

   @Override
   public void run() {
      try {
         Duration after = this.pruneAfter.get();
         if (after == null) {
            return;
         }

         int removed = this.store.prune(this.clock.getAsLong() - after.toMillis(), this.online);
         if (removed > 0) {
            this.info.accept(Messages.server("log.state.pruned", "count", removed, "after", describe(after)));
         }
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.state.pruneFailed"), e);
      }
   }

   private static String describe(Duration duration) {
      return duration.toMillis() % 86_400_000L == 0 ? duration.toDays() + "d" : duration.toHours() + "h";
   }
}
