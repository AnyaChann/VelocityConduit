package com.bachcter.velocityconduit.api;

import java.util.Optional;
import java.util.UUID;

/**
 * Who a placeholder is filled for, or a condition is checked for. Empty parts are unknown: a placeholder used by a
 * trigger that runs for the proxy has no player.
 *
 * @since 1.7.0
 */
public interface PlayerContext {
   Optional<UUID> playerId();

   Optional<String> playerName();

   /** The backend server the player is on. */
   Optional<String> server();
}
