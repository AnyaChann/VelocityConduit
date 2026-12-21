package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.proxy.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * M33f: a login plugin that fires its own Velocity events after a login and a registration (LimboAuth, AuthMeVelocity).
 * Each is a login source of its own, {@code <id>_auth_success}, run once per visit with {@code %auth_method%} login or
 * register, like VeloAuth's. The events are read by reflection, by class name in the plugin's own class loader (those
 * plugins publish no API jar to build against); a missing class or accessor makes the integration incompatible.
 */
public final class LoginPluginIntegration extends PluginApiIntegration {
   /** One event of the plugin: its class, the {@code %auth_method%} it means, and the getters from it to the player. */
   public record LoginEvent(String className, String method, List<String> toPlayer) {
   }

   private final TriggerType source;
   private final List<LoginEvent> declared;
   /** A public {@code boolean <name>(Player)} on the plugin's main class that says a player still needs to log in, or null. */
   private final String needsLogin;
   private final String description;
   private final String example;
   private volatile List<Bound> bound = List.of();
   private volatile Object instance;
   private volatile Method needsLoginMethod;

   private record Bound(Class<?> type, String method, List<Method> toPlayer) {
   }

   public LoginPluginIntegration(String id, String displayName, String pluginId, TriggerType source, List<LoginEvent> events, String needsLogin,
                                 String description, String example) {
      super(id, displayName, pluginId);
      this.source = source;
      this.declared = List.copyOf(events);
      this.needsLogin = needsLogin;
      this.description = description;
      this.example = example;
   }

   /** LimboAuth (Elytrium), as checked in 1.1.14: its Post events carry a LimboPlayer, whose proxy player is the one. */
   public static LoginPluginIntegration limboAuth() {
      List<String> toPlayer = List.of("getPlayer", "getProxyPlayer");
      // LimboAuth fires nothing when it lets a player through without a password (a remembered session, a premium or
      // Floodgate player); LimboAuth#needAuth(Player) tells, once they reach a server
      return new LoginPluginIntegration("limboauth", "LimboAuth", "limboauth", TriggerType.LIMBOAUTH_AUTH_SUCCESS, List.of(
            new LoginEvent("net.elytrium.limboauth.event.PostAuthorizationEvent", "login", toPlayer),
            new LoginEvent("net.elytrium.limboauth.event.PostRegisterEvent", "register", toPlayer)), "needAuth",
         "After a LimboAuth login (in its virtual server, before the player is sent on), or when LimboAuth lets the player through without a password, as they reach a server. %auth_method% is login, register, session (remembered) or premium. Once per visit. Needs LimboAuth.",
         "limbo-welcome:\n  on: limboauth_auth_success\n  actions:\n    - type: message\n      message: \"<green>Signed in (%auth_method%)\"");
   }

   /** AuthMeVelocity, as checked in 4.3.0: AuthMe on a backend logged the player in, and AuthMeVelocity tells the proxy. */
   public static LoginPluginIntegration authMeVelocity() {
      List<String> toPlayer = List.of("player");
      return new LoginPluginIntegration("authmevelocity", "AuthMeVelocity", "authmevelocity", TriggerType.AUTHMEVELOCITY_AUTH_SUCCESS, List.of(
            new LoginEvent("io.github._4drian3d.authmevelocity.api.velocity.event.ProxyLoginEvent", "login", toPlayer),
            new LoginEvent("io.github._4drian3d.authmevelocity.api.velocity.event.ProxyRegisterEvent", "register", toPlayer)), null,
         "When AuthMeVelocity reports that AuthMe, on a backend server, logged the player in or registered them. %auth_method% is login or register. Once per visit. Needs AuthMeVelocity.",
         "authme-welcome:\n  on: authmevelocity_auth_success\n  actions:\n    - type: message\n      message: \"<green>Welcome back, %player_name%\"");
   }

   @Override
   protected String connect(Context context, PluginContainer container) throws ReflectiveOperationException {
      Object instance = container.getInstance().orElse(null);
      if (instance == null) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }

      ClassLoader loader = instance.getClass().getClassLoader();
      List<Bound> found = new ArrayList<>();
      for (LoginEvent event : this.declared) {
         Class<?> type = Class.forName(event.className(), false, loader);
         List<Method> chain = new ArrayList<>();
         Class<?> at = type;
         for (String getter : event.toPlayer()) {
            Method method = at.getMethod(getter);
            if (Modifier.isStatic(method.getModifiers())) {
               throw new NoSuchMethodException(at.getName() + "." + getter + " is static");
            }
            chain.add(method);
            at = method.getReturnType();
         }

         if (!Player.class.isAssignableFrom(at)) {
            return Messages.server("log.integration.login.noPlayer", "event", type.getSimpleName());
         }

         found.add(new Bound(type, event.method(), List.copyOf(chain)));
      }

      this.bound = List.copyOf(found);
      this.instance = instance;
      this.needsLoginMethod = null;
      if (this.needsLogin != null) {
         try {
            Method check = instance.getClass().getMethod(this.needsLogin, Player.class);
            this.needsLoginMethod = check.getReturnType() == boolean.class && !Modifier.isStatic(check.getModifiers()) ? check : null;
         } catch (NoSuchMethodException e) {
            // an older or newer build without it: logins with a password are still reported
         }
      }

      return null;
   }

   @Override
   @SuppressWarnings({"unchecked", "rawtypes"}) // the optional plugin's event class is found by name at run time, so the handler is registered with a raw type
   protected void listen(Context context, Services services) {
      for (Bound event : this.bound) {
         EventHandler<Object> handler = fired -> this.handle(event, fired, services);
         context.proxy().getEventManager().register(context.plugin(), (Class)event.type(), handler);
      }

      if (this.needsLoginMethod != null) {
         context.proxy().getEventManager().register(context.plugin(), com.velocitypowered.api.event.player.ServerPostConnectEvent.class,
            arrived -> this.passed(arrived.getPlayer(), services));
      }
   }

   /**
    * A player reached a server: if the plugin says they need no login (it let them through without a password), that
    * is their login, session or premium. After a login with a password the plugin says the same, but that visit's
    * login was already reported, and a login source runs once per visit.
    */
   private void passed(Player player, Services services) {
      try {
         Method check = this.needsLoginMethod;
         if (check != null && player != null && !Boolean.TRUE.equals(check.invoke(this.instance, player))) {
            services.events().login(this.source, player, player.isOnlineMode() ? "premium" : "session");
         }
      } catch (InvocationTargetException e) {
         this.failed(e.getCause() == null ? e : e.getCause());
      } catch (Exception | LinkageError e) {
         this.failed(e);
      }
   }

   /** One of its events: the player it is about logged in (or registered). Safe to call with anything. */
   private void handle(Bound event, Object fired, Services services) {
      if (!event.type().isInstance(fired)) {
         return;
      }

      try {
         Object at = fired;
         for (Method getter : event.toPlayer()) {
            at = at == null ? null : getter.invoke(at);
         }

         if (at instanceof Player player) {
            services.events().login(this.source, player, event.method());
         }
      } catch (InvocationTargetException e) {
         this.failed(e.getCause() == null ? e : e.getCause());
      } catch (Exception | LinkageError e) {
         this.failed(e);
      }
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(new TriggerEventRegistry.Event(this.id() + "_auth_success", this.source, TriggerEventRegistry.ExecutionContext.PLAYER,
            java.util.Set.of(TriggerEventRegistry.Capability.EVENT_SOURCE, TriggerEventRegistry.Capability.AUTH_METHOD_VALUE), "")
         .shown("A player logs in with " + this.displayName(), this.description, "Logins")
         .from(this.displayName())
         .needing(this.id())
         .withExample(this.example));
   }
}
