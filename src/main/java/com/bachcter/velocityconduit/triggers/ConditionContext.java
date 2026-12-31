package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.proxy.Player;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * What a condition can look at when an event fires. Plain values instead of a Velocity Player, so conditions can be
 * tested without a proxy.
 *
 * @param username       the player's name
 * @param server         the server they are on now (lower case), or null when there is none (for example while leaving)
 * @param previousServer the server they came from (lower case), or null when they just joined the proxy
 * @param firstJoin      true if this is the first time the proxy has seen the player
 * @param permission     asks whether the player has a permission node
 * @param authMethod     how VeloAuth authenticated the player (lower case, for example login or session) on an
 *                       login event; empty for every other event
 */
/**
 * @param playerId M17F: whose variables a {@code var} condition reads; null when there is no such player (dry run)
 * @param protocol M17F: the protocol number of the player's client, for {@code client_version}; -1 when unknown
 * @param locale   M17F.2: the client's language, lower case with '_' ({@code vi_vn}); null when unknown
 * @param brand    M17F.2: the client's brand, lower case ({@code vanilla}, {@code fabric}); null when not sent (yet)
 * @param player   M43e: the player, for what only the proxy knows of their connection; null in a dry run
 * @param values   M43e: what the event brought ({@code %chat_message%}), by name, null for a name it does not know; may be null
 */
public record ConditionContext(
   String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission, String authMethod,
   java.util.UUID playerId, int protocol, String locale, String brand, Player player, Function<String, String> values
) {
   /** M43e: what is known of a player now. */
   static ConditionContext of(Player player, String server, String previousServer, boolean firstJoin, String authMethod, Function<String, String> values) {
      return new ConditionContext(player.getUsername(), lower(server), lower(previousServer), firstJoin, player::hasPermission, authMethod,
         player.getUniqueId(), TriggerManager.protocol(player), TriggerManager.locale(player), TriggerManager.brand(player), player, values);
   }

   private static String lower(String text) {
      return text == null ? null : text.toLowerCase(java.util.Locale.ROOT);
   }

   public ConditionContext(String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission, String authMethod,
                           java.util.UUID playerId, int protocol, String locale, String brand) {
      this(username, server, previousServer, firstJoin, permission, authMethod, playerId, protocol, locale, brand, null, null);
   }

   public ConditionContext(String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission, String authMethod,
                           java.util.UUID playerId, int protocol) {
      this(username, server, previousServer, firstJoin, permission, authMethod, playerId, protocol, null, null);
   }

   public ConditionContext(String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission, String authMethod,
                           java.util.UUID playerId) {
      this(username, server, previousServer, firstJoin, permission, authMethod, playerId, -1);
   }

   public ConditionContext(String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission, String authMethod) {
      this(username, server, previousServer, firstJoin, permission, authMethod, null);
   }

   /** A context for an event that has no authentication method. */
   public ConditionContext(String username, String server, String previousServer, boolean firstJoin, Predicate<String> permission) {
      this(username, server, previousServer, firstJoin, permission, "");
   }
}
