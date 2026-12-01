package com.bachcter.velocityconduit.integration;

import java.util.UUID;

/**
 * M33b: what {@link LuckPermsIntegration} asks LuckPerms, in plain Java types, so the integration itself never names a
 * LuckPerms class. {@link LuckPermsHook} implements it against LuckPerms' API; it reads only the cached data LuckPerms
 * keeps for online players and never loads an offline user. A player LuckPerms has not loaded gives empty answers.
 */
interface LuckPermsAccess {
   /** The player's primary group, or empty. */
   String group(UUID player);

   /** The prefix LuckPerms resolved for the player (as LuckPerms stores it, with its formatting), or empty. */
   String prefix(UUID player);

   String suffix(UUID player);

   /** A meta value of the player, or empty. */
   String meta(UUID player, String key);

   /** Whether the player is in the group, directly or through inheritance. */
   boolean inGroup(UUID player, String group);

   /** The permission as LuckPerms resolves it for the player (with its contexts). */
   boolean has(UUID player, String permission);

   /** Hears group changes of users (added or removed parents); the listener decides whether the player is online. */
   void listen(Object plugin, GroupChanges changes);

   /** Stops listening. */
   void close();

   interface GroupChanges {
      void changed(UUID player, String group, boolean added);
   }
}
