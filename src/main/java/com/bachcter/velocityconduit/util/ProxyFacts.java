package com.bachcter.velocityconduit.util;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.types.ArgumentType;

/** M43c: what a typed argument is compared with: the servers of this proxy, and everybody who has ever been on it. */
public final class ProxyFacts {
   private ProxyFacts() {
   }

   public static ArgumentType.Facts of(ProxyServer proxy, StateStore store) {
      return new ArgumentType.Facts() {
         @Override
         public String server(String typed) {
            return proxy.getServer(typed).map(server -> server.getServerInfo().getName()).orElse(null);
         }

         @Override
         public String player(String typed) {
            String online = proxy.getPlayer(typed).map(Player::getUsername).orElse(null);
            // while the state cannot be read nobody can say who has been here: the word stands as it was typed
            return online != null ? online : !store.available() || !store.findByName(typed).isEmpty() ? typed : null;
         }
      };
   }
}
