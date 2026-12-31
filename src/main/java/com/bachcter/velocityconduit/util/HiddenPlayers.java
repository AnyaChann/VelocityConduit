package com.bachcter.velocityconduit.util;

import com.velocitypowered.api.proxy.Player;
import java.util.UUID;
import java.util.function.Function;

/**
 * M43c: who must not be given away: staff hidden by a vanish plugin. Lists of players, the search for one and the names
 * offered while somebody types leave them out.
 */
public final class HiddenPlayers {
   private static volatile Function<UUID, Boolean> source;

   private HiddenPlayers() {
   }

   /** @param hidden says whether a player is hidden; null when it cannot tell. Null for no source */
   public static void install(Function<UUID, Boolean> hidden) {
      source = hidden;
   }

   /** Whether the player must not be shown. When a vanish plugin is there and cannot say, nobody is. */
   public static boolean hides(Player player) {
      Function<UUID, Boolean> asked = source;
      return asked != null && !Boolean.FALSE.equals(asked.apply(player.getUniqueId()));
   }
}
