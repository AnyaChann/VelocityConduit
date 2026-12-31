package com.bachcter.velocityconduit.util;

import com.bachcter.velocityconduit.actions.ActionSequence;
import com.velocitypowered.api.proxy.Player;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * M43c: who waits for a command to begin ({@code warmup}). It begins when they are still on the server they typed it on. A
 * player waits once for each command. In memory only.
 */
public final class Warmups {
   private record Key(UUID player, String command) {
   }

   private final Map<Key, Long> waiting = new ConcurrentHashMap<>();
   private final LongSupplier nanos;
   private final ActionSequence.Scheduler scheduler;

   public Warmups(LongSupplier nanos, ActionSequence.Scheduler scheduler) {
      this.nanos = nanos;
      this.scheduler = scheduler;
   }

   /**
    * @param then runs when the wait is over, unless the player has left the proxy: true when they stayed on the server
    * @return 0 when the wait begins now, otherwise the milliseconds that are left of the one before
    */
   public long begin(Player player, String command, long millis, java.util.function.Consumer<Boolean> then) {
      Key key = new Key(player.getUniqueId(), command);
      long now = this.nanos.getAsLong();
      Long until = this.waiting.putIfAbsent(key, now + millis * 1_000_000L);
      if (until != null) {
         return Math.max(1L, (until - now) / 1_000_000L);
      }

      Object server = player.getCurrentServer().orElse(null);
      this.scheduler.schedule(millis, () -> {
         this.waiting.remove(key);
         if (player.isActive()) {
            // the connection, not the server's name: whoever left and came back did not stay
            then.accept(player.getCurrentServer().orElse(null) == server);
         }
      });
      return 0L;
   }

   /** How many wait; for the checks. */
   public int size() {
      return this.waiting.size();
   }
}
