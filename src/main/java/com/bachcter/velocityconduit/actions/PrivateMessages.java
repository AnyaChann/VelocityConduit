package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** M43c: with whom each player last exchanged a private message, so {@code type: reply} knows whom to answer. In memory, while they are online. */
public final class PrivateMessages {
   private static final Map<UUID, UUID> LAST = new ConcurrentHashMap<>();

   private PrivateMessages() {
   }

   static void sent(Player from, Player to) {
      LAST.put(from.getUniqueId(), to.getUniqueId());
      LAST.put(to.getUniqueId(), from.getUniqueId());
   }

   /** The other one of the last message, or null. */
   static UUID last(Player player) {
      return LAST.get(player.getUniqueId());
   }

   public static void left(Player player) {
      LAST.remove(player.getUniqueId());
   }
}
