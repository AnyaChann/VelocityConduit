package com.bachcter.velocityconduit.types;

import com.bachcter.velocityconduit.i18n.Messages;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * M38d: when each player last ran each command that has a {@code cooldown}. Kept in memory only, so a restart clears it;
 * a reload and leaving the network do not. The time of the last run is kept and not the end of the wait, so a cooldown
 * that is made shorter counts at once.
 */
public final class CommandCooldowns {
   /** A player with this permission never waits. */
   public static final String BYPASS = "velocityconduit.cooldown.bypass";
   private static final long PRUNE_EVERY_NANOS = 60_000_000_000L;

   private record Key(UUID player, String command) {
   }

   private record Run(long at, long waitNanos) {
   }

   private final Map<Key, Run> runs = new ConcurrentHashMap<>();
   private final LongSupplier nanos;
   private long prunedAt;

   public CommandCooldowns() {
      this(System::nanoTime);
   }

   /** @param nanos a clock that only goes forward, as {@link System#nanoTime} */
   public CommandCooldowns(LongSupplier nanos) {
      this.nanos = nanos;
      this.prunedAt = nanos.getAsLong();
   }

   /**
    * Starts the wait when the command may run now. Of two runs at the same moment only one gets through.
    *
    * @param command what is counted: the command's name, or {@code name child} for a subcommand
    * @return 0 when it may run, otherwise the milliseconds that are left (at least 1)
    */
   public long tryRun(UUID player, String command, long cooldownMillis) {
      if (cooldownMillis <= 0L) {
         return 0L;
      }

      long now = this.nanos.getAsLong();
      this.prune(now);
      long wait = cooldownMillis * 1_000_000L;
      long[] left = new long[1];
      this.runs.compute(new Key(player, command.toLowerCase(Locale.ROOT)), (key, last) -> {
         left[0] = last == null ? 0L : wait - (now - last.at());
         return left[0] > 0L ? last : new Run(now, wait);
      });
      return left[0] <= 0L ? 0L : Math.max(1L, (left[0] + 999_999L) / 1_000_000L);
   }

   /** M43c: the milliseconds that are left of a wait, without beginning one; 0 when it may run. */
   public long left(UUID player, String command, long cooldownMillis) {
      Run last = this.runs.get(new Key(player, command.toLowerCase(Locale.ROOT)));
      long left = last == null ? 0L : cooldownMillis * 1_000_000L - (this.nanos.getAsLong() - last.at());
      return left <= 0L ? 0L : Math.max(1L, (left + 999_999L) / 1_000_000L);
   }

   /** How many waits are remembered; for the checks. */
   public int size() {
      return this.runs.size();
   }

   private synchronized void prune(long now) {
      if (now - this.prunedAt < PRUNE_EVERY_NANOS) {
         return;
      }

      this.prunedAt = now;
      this.runs.values().removeIf(run -> now - run.at() >= run.waitNanos());
   }

   /** "12 seconds", "1 minute 30 seconds", "2 hours 5 minutes": the two largest parts, never less than what is left. */
   public static String words(String language, long millis) {
      long seconds = Math.max(1L, (millis + 999L) / 1000L);
      if (seconds >= 3600L) {
         seconds = (seconds + 59L) / 60L * 60L;
      }
      if (seconds >= 86_400L) {
         seconds = (seconds + 3599L) / 3600L * 3600L;
      }

      List<String> parts = new ArrayList<>();
      long[] sizes = {86_400L, 3600L, 60L, 1L};
      String[] units = {"chat.command.wait.days", "chat.command.wait.hours", "chat.command.wait.minutes", "chat.command.wait.seconds"};
      for (int i = 0; i < sizes.length && parts.size() < 2; i++) {
         long count = seconds / sizes[i];
         seconds %= sizes[i];
         if (count > 0L) {
            parts.add(Messages.format(language, units[i], "count", count));
         }
      }

      return String.join(" ", parts);
   }
}
