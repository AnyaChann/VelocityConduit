package com.bachcter.velocityconduit;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.web.LiveFacts;
import java.util.List;
import java.util.Optional;

/** {@link LiveFacts} read from the running Velocity proxy at the moment they are asked for (Weditor, and the chat condition test). */
public final class ProxyLiveFacts implements LiveFacts {
   private final ProxyServer proxy;

   public ProxyLiveFacts(ProxyServer proxy) {
      this.proxy = proxy;
   }

   @Override
   public List<String> servers() {
      return this.proxy.getAllServers().stream()
         .map(server -> server.getServerInfo().getName())
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .toList();
   }

   @Override
   public List<String> players() {
      return this.proxy.getAllPlayers().stream()
         .map(Player::getUsername)
         .sorted(String.CASE_INSENSITIVE_ORDER)
         .toList();
   }

   @Override
   public Optional<OnlinePlayer> player(String name) {
      if (name == null || name.isBlank()) {
         return Optional.empty();
      }

      return this.proxy.getPlayer(name).map(player -> new OnlinePlayer(
         player.getUsername(),
         player.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse(null),
         player::hasPermission,
         player.getUniqueId(),
         com.bachcter.velocityconduit.triggers.TriggerManager.protocol(player),
         com.bachcter.velocityconduit.triggers.TriggerManager.locale(player),
         com.bachcter.velocityconduit.triggers.TriggerManager.brand(player)
      ));
   }

   @Override
   public int onlinePlayers() {
      return this.proxy.getPlayerCount();
   }

   @Override
   public List<ServerPlayers> playersByServer() {
      return this.proxy.getAllServers().stream()
         .map(server -> new ServerPlayers(server.getServerInfo().getName(), server.getPlayersConnected().size()))
         .sorted(java.util.Comparator.comparing(ServerPlayers::name, String.CASE_INSENSITIVE_ORDER))
         .toList();
   }

   @Override
   public boolean knowsCommand(String name) {
      return this.proxy.getCommandManager().hasCommand(name);
   }
}
