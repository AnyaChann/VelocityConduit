package com.bachcter.velocityconduit.web;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Read-only facts about the running proxy that the editor shows as suggestions, on the Overview page, and uses to test
 * conditions: the registered servers, who is online and what a given player can see. The plugin supplies a proxy-backed
 * implementation; without one (tests, a stopped proxy) nothing is known.
 */
public interface LiveFacts {
   /** What a condition can ask about one online player. */
   /**
    * @param id       M17F: lets the condition test read the player's variables
    * @param protocol M17F: the client's protocol number, for client_version; -1 when unknown
    */
   record OnlinePlayer(String username, String server, Predicate<String> permission, java.util.UUID id, int protocol, String locale, String brand) {
      public OnlinePlayer(String username, String server, Predicate<String> permission, java.util.UUID id) {
         this(username, server, permission, id, -1, null, null);
      }

      public OnlinePlayer(String username, String server, Predicate<String> permission, java.util.UUID id, int protocol) {
         this(username, server, permission, id, protocol, null, null);
      }
   }

   List<String> servers();

   List<String> players();

   Optional<OnlinePlayer> player(String name);

   int onlinePlayers();

   /** M40a: how many players are on a server. */
   record ServerPlayers(String name, int players) {
   }

   /** M40a: every registered server and how many players are on it, in the order of {@link #servers}. */
   List<ServerPlayers> playersByServer();

   /** M40b: a player who is online, and the server they are on ("" while they are between two). */
   record PlayerPlace(String name, String server) {
   }

   /** M40b: everyone online with their server, in the order of {@link #players}. */
   default List<PlayerPlace> playersWithServers() {
      return this.players().stream().map(name -> {
         String server = this.player(name).map(OnlinePlayer::server).orElse(null);
         return new PlayerPlace(name, server == null ? "" : server);
      }).toList();
   }

   /** M43d: whether the proxy itself has a command of that name, so that it does not go on to the player's server. */
   default boolean knowsCommand(String name) {
      return false;
   }

   LiveFacts NONE = new LiveFacts() {
      @Override
      public List<String> servers() {
         return List.of();
      }

      @Override
      public List<String> players() {
         return List.of();
      }

      @Override
      public Optional<OnlinePlayer> player(String name) {
         return Optional.empty();
      }

      @Override
      public int onlinePlayers() {
         return 0;
      }

      @Override
      public List<ServerPlayers> playersByServer() {
         return List.of();
      }
   };
}
