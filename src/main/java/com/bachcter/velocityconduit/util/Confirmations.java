package com.bachcter.velocityconduit.util;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * M43c: who was asked whether they mean the command they typed ({@code confirm}). One question for each player: a second
 * command that asks takes the place of the first. In memory only.
 */
public final class Confirmations {
   private record Asked(String line, long until) {
   }

   private final Map<UUID, Asked> asked = new ConcurrentHashMap<>();
   private final LongSupplier nanos;

   public Confirmations(LongSupplier nanos) {
      this.nanos = nanos;
   }

   /**
    * @param line the whole line they typed: "yes" to one line is no yes to another
    * @return true when they were asked about this very line and are still in time; otherwise they are asked now
    */
   public boolean confirms(UUID player, String line, long millis) {
      long now = this.nanos.getAsLong();
      boolean[] yes = new boolean[1];
      this.asked.compute(player, (id, before) -> {
         yes[0] = before != null && before.line().equals(line) && before.until() - now > 0L;
         return yes[0] ? null : new Asked(line, now + millis * 1_000_000L);
      });
      return yes[0];
   }

   public void left(UUID player) {
      this.asked.remove(player);
   }

   /** How many questions are open; for the checks. */
   public int size() {
      return this.asked.size();
   }
}
