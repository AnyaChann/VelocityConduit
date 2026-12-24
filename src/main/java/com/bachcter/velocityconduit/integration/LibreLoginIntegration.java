package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * M38c: LibreLogin as a login source, {@code librelogin_auth_success}, once per visit like the other login plugins.
 * LibreLogin has an event bus of its own; its {@code AuthenticatedEvent} says how the player got in. Read by reflection,
 * by class name in LibreLogin's own class loader (as checked in 0.24.0).
 */
public final class LibreLoginIntegration extends PluginApiIntegration {
   public static final String ID = "librelogin";
   private static final String API = "xyz.kyngs.librelogin.api.";

   private volatile Bus bus;
   private volatile Consumer<Object> listener;

   private record Bus(Object provider, Object authenticated, Method subscribe, Method unsubscribe, Method player, Method reason) {
   }

   public LibreLoginIntegration() {
      super(ID, "LibreLogin", ID);
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object bootstrap = container.getInstance().orElse(null);
      if (bootstrap == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = bootstrap.getClass().getClassLoader();
      Object plugin = Class.forName(API + "provider.LibreLoginProvider", false, loader).getMethod("getLibreLogin").invoke(bootstrap);
      Object provider = plugin == null ? null : Class.forName(API + "LibreLoginPlugin", false, loader).getMethod("getEventProvider").invoke(plugin);
      if (provider == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      Class<?> providerType = Class.forName(API + "event.EventProvider", false, loader);
      Object types = providerType.getMethod("getTypes").invoke(provider);
      Class<?> event = Class.forName(API + "event.events.AuthenticatedEvent", false, loader);
      this.bus = new Bus(provider, Class.forName(API + "event.EventTypes", false, loader).getField("authenticated").get(types),
         providerType.getMethod("subscribe", Class.forName(API + "event.EventType", false, loader), Consumer.class),
         providerType.getMethod("unsubscribe", Consumer.class), event.getMethod("getPlayer"), event.getMethod("getReason"));
      return null;
   }

   @Override
   protected void listen(Context context, Services services) throws ReflectiveOperationException {
      Bus found = this.bus;
      if (found == null) {
         return;
      }

      // LibreLogin calls its listeners in the middle of letting the player in: nothing may be thrown back at it
      Consumer<Object> heard = event -> {
         if (!this.active()) {
            return;
         }

         try {
            if (found.player().invoke(event) instanceof Player player) {
               services.events().login(TriggerType.LIBRELOGIN_AUTH_SUCCESS, player, method(found.reason().invoke(event)));
            }
         } catch (InvocationTargetException e) {
            this.failed(e.getCause() == null ? e : e.getCause());
         } catch (Exception | LinkageError e) {
            this.failed(e);
         }
      };
      found.subscribe().invoke(found.provider(), found.authenticated(), heard);
      this.listener = heard;
   }

   /** LOGIN, REGISTER, PREMIUM and SESSION are this plugin's own words for {@code %auth_method%} already. */
   private static String method(Object reason) {
      return reason instanceof Enum<?> known ? known.name().toLowerCase(Locale.ROOT) : "login";
   }

   @Override
   public void stop() {
      Bus found = this.bus;
      Consumer<Object> heard = this.listener;
      if (found != null && heard != null) {
         try {
            found.unsubscribe().invoke(found.provider(), heard);
         } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // the proxy is stopping, and LibreLogin with it
         }
      }
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(new TriggerEventRegistry.Event("librelogin_auth_success", TriggerType.LIBRELOGIN_AUTH_SUCCESS, TriggerEventRegistry.ExecutionContext.PLAYER,
            Set.of(TriggerEventRegistry.Capability.EVENT_SOURCE, TriggerEventRegistry.Capability.AUTH_METHOD_VALUE), "")
         .shown("A player logs in with LibreLogin",
            "When LibreLogin lets the player in. %auth_method% is login, register, session (remembered) or premium. Once per visit. Needs LibreLogin.", "Logins")
         .from("LibreLogin")
         .needing(ID)
         .withExample("libre-welcome:\n  on: librelogin_auth_success\n  actions:\n    - type: message\n      message: \"<green>Signed in (%auth_method%)\""));
   }
}
