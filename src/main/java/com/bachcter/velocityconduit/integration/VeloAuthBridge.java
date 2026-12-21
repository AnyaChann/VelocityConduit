package com.bachcter.velocityconduit.integration;

import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Messages;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.function.BiConsumer;

/**
 * Listens to VeloAuth's {@code PlayerAuthenticatedEvent} without depending on VeloAuth at compile or load time: the
 * event class is looked up by name in VeloAuth's own class loader and read through reflection (it only exposes
 * {@code getPlayer()}, {@code getMethod()} and, optionally, {@code getServerName()}). When VeloAuth is missing, or is a
 * version without the event, nothing is registered (discovery lives in {@link VeloAuthIntegration}) and this plugin works as before; only 'veloauth_auth_success' triggers
 * never run.
 *
 * <p>Nothing here throws into Velocity's event system: a malformed event is reported through {@code onError}.
 */
public final class VeloAuthBridge {
   public static final String PLUGIN_ID = "veloauth";
   public static final String EVENT_CLASS = "net.rafalohaki.veloauth.api.event.PlayerAuthenticatedEvent";

   /** What the bridge hands over for every event. */
   @FunctionalInterface
   public interface Listener {
      /**
       * @param method one of login, register, totp, premium, session (from VeloAuth's event), premium, offline, bedrock (seen through its auth server, M33a)
       * @param server the server the player can play on, or null when the event does not say
       */
      void authenticated(Player player, String method, String server);
   }

   private final Class<?> eventClass;
   private final Method getPlayer;
   private final Method getMethod;
   private final Method getServerName;
   private final Listener listener;
   private final BiConsumer<String, Throwable> onError;

   private VeloAuthBridge(Class<?> eventClass, Method getPlayer, Method getMethod, Method getServerName, Listener listener, BiConsumer<String, Throwable> onError) {
      this.eventClass = eventClass;
      this.getPlayer = getPlayer;
      this.getMethod = getMethod;
      this.getServerName = getServerName;
      this.listener = listener;
      this.onError = onError;
   }

   /**
    * Prepares a bridge for the given event class.
    *
    * @throws IllegalArgumentException when the class does not have the getters the bridge needs
    */
   public static VeloAuthBridge create(Class<?> eventClass, Listener listener, BiConsumer<String, Throwable> onError) {
      Method player = getter(eventClass, "getPlayer");
      Method method = getter(eventClass, "getMethod");
      if (player == null || !Player.class.isAssignableFrom(player.getReturnType())) {
         throw new IllegalArgumentException(eventClass.getName() + " has no getPlayer() returning a Player");
      }

      if (method == null || method.getReturnType() != String.class) {
         throw new IllegalArgumentException(eventClass.getName() + " has no getMethod() returning a String");
      }

      Method server = getter(eventClass, "getServerName");
      if (server != null && server.getReturnType() != String.class) {
         server = null;
      }

      return new VeloAuthBridge(eventClass, player, method, server, listener, onError);
   }

   private static Method getter(Class<?> type, String name) {
      try {
         return type.getMethod(name);
      } catch (NoSuchMethodException e) {
         return null;
      }
   }

   /** Handles one event; safe to call with anything. */
   public void handle(Object event) {
      try {
         if (!this.eventClass.isInstance(event)) {
            return;
         }

         Player player = (Player)this.getPlayer.invoke(event);
         String method = (String)this.getMethod.invoke(event);
         String server = this.getServerName == null ? null : (String)this.getServerName.invoke(event);
         this.listener.authenticated(player, method, server);
      } catch (InvocationTargetException e) {
         this.onError.accept(Messages.server("log.veloauth.readFailed"), e.getCause() == null ? e : e.getCause());
      } catch (Exception e) {
         this.onError.accept(Messages.server("log.veloauth.handleFailed"), e);
      }
   }

   /** Starts delivering events to the listener. */
   @SuppressWarnings({"unchecked", "rawtypes"}) // the optional plugin's event class is found by name at run time, so the handler is registered with a raw type
   public void registerWith(EventManager events, Object plugin) {
      EventHandler<Object> handler = this::handle;
      events.register(plugin, (Class)this.eventClass, handler);
   }
}
