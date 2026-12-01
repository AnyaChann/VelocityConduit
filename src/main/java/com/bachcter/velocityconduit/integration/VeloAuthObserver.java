package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Optional;
import java.util.function.BiConsumer;

/**
 * M33a: follows a VeloAuth that publishes no login event (the published build) by watching where the player goes.
 *
 * <p>VeloAuth denies every connection to a server other than its auth server until the player has logged in (its
 * {@code ServerPreConnectEvent} handler runs first and fails closed). So the moment a player is on a server that is not
 * the auth server, VeloAuth has let them through: that is the login. The auth server is recognised by VeloAuth itself,
 * {@code getConnectionManager().isAuthServer(RegisteredServer)}, read by reflection, which covers both its
 * {@code external} and {@code embedded} modes (the embedded one is registered with the proxy too).
 * {@link com.bachcter.velocityconduit.triggers.TriggerManager#authenticated} keeps it to once per visit.
 *
 * <p>{@code %auth_method%} is what can be seen: {@code premium} for an online-mode account, {@code bedrock} for a player
 * who skipped the auth server without being premium (VeloAuth's Floodgate bypass), {@code offline} for everyone else
 * (a password login, a registration or a session; VeloAuth does not say which).
 */
public final class VeloAuthObserver {
   /** What it asks VeloAuth. */
   public interface AuthServers {
      boolean isAuthServer(RegisteredServer server) throws Exception;
   }

   private final AuthServers authServers;
   private final VeloAuthBridge.Listener listener;
   private final BiConsumer<String, Throwable> onError;

   public VeloAuthObserver(AuthServers authServers, VeloAuthBridge.Listener listener, BiConsumer<String, Throwable> onError) {
      this.authServers = authServers;
      this.listener = listener;
      this.onError = onError;
   }

   /**
    * VeloAuth's own auth-server check on its plugin instance, or empty when the instance does not have it: a public
    * {@code getConnectionManager()} whose type has a public {@code boolean isAuthServer(RegisteredServer)}.
    */
   public static Optional<AuthServers> lookup(Object veloAuth) {
      if (veloAuth == null) {
         return Optional.empty();
      }

      Method manager = publicMethod(veloAuth.getClass(), "getConnectionManager");
      if (manager == null) {
         return Optional.empty();
      }

      Method check = publicMethod(manager.getReturnType(), "isAuthServer", RegisteredServer.class);
      if (check == null || check.getReturnType() != boolean.class) {
         return Optional.empty();
      }

      return Optional.of(server -> {
         Object connections = manager.invoke(veloAuth);
         if (connections == null) {
            throw new IllegalStateException("VeloAuth has no connection manager yet");
         }

         return (Boolean)check.invoke(connections, server);
      });
   }

   private static Method publicMethod(Class<?> type, String name, Class<?>... parameters) {
      try {
         Method method = type.getMethod(name, parameters);
         return Modifier.isPublic(method.getDeclaringClass().getModifiers()) && !Modifier.isStatic(method.getModifiers()) ? method : null;
      } catch (NoSuchMethodException | SecurityException e) {
         return null;
      }
   }

   /** How the player logged in, as far as it can be seen. */
   public static String method(Player player, RegisteredServer previous) {
      if (player.isOnlineMode()) {
         return "premium";
      }

      return previous == null ? "bedrock" : "offline";
   }

   /** Handles one arrival on a server; safe to call with anything. */
   public void handle(ServerPostConnectEvent event) {
      try {
         Player player = event.getPlayer();
         Optional<ServerConnection> now = player.getCurrentServer();
         if (now.isEmpty() || this.authServers.isAuthServer(now.get().getServer())) {
            return;
         }

         this.listener.authenticated(player, method(player, event.getPreviousServer()), null);
      } catch (InvocationTargetException e) {
         this.onError.accept(Messages.server("log.veloauth.observeFailed"), e.getCause() == null ? e : e.getCause());
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.veloauth.observeFailed"), e);
      }
   }

   /** Starts watching arrivals. */
   public void registerWith(EventManager events, Object plugin) {
      events.register(plugin, ServerPostConnectEvent.class, this::handle);
   }
}
