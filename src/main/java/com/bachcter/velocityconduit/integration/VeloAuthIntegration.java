package com.bachcter.velocityconduit.integration;

import com.velocitypowered.api.plugin.PluginContainer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * VeloAuth, found by plugin id. A login is read from VeloAuth's own event through {@link VeloAuthBridge} when the
 * VeloAuth build has one, otherwise (M33a, the published VeloAuth) seen by {@link VeloAuthObserver} when the player
 * leaves VeloAuth's auth server. Nothing is registered when VeloAuth is missing or offers neither. The start-up console
 * shows one line per integration, written by the plugin from the reports (M16f); the report's reason says which way
 * VeloAuth is followed.
 */
public final class VeloAuthIntegration implements Integration {
   public static final String ID = "veloauth";

   private Class<?> eventClass;

   /**
    * VeloAuth's own login event: declared here, so its events belong to it and another login plugin's integration can
    * declare its own the same way. The {@code auth_method} condition stays core: every login source reports a method.
    */
   public static TriggerEventRegistry.Event authSuccessEvent() {
      return new TriggerEventRegistry.Event("veloauth_auth_success", TriggerType.VELOAUTH_AUTH_SUCCESS, TriggerEventRegistry.ExecutionContext.PLAYER,
         Set.of(TriggerEventRegistry.Capability.EVENT_SOURCE, TriggerEventRegistry.Capability.AUTH_METHOD_VALUE),
         "Needs VeloAuth; without it the trigger is valid but never fires.")
         .shown("A player logs in with VeloAuth", "After a successful VeloAuth login, once the player can play (once per visit). %auth_method% is how they logged in: premium, offline (a password, a registration or a session) or bedrock (Floodgate) with VeloAuth as published; login, register, totp, premium or session with a VeloAuth build that has its own login event. Needs VeloAuth.", "Logins")
         .from("VeloAuth")
         .needing(ID)
         .withExample("login-welcome:\n  on: veloauth_auth_success\n  actions:\n    - type: message\n      message: \"<green>Signed in with %auth_method%\"");
   }

   /** For a standalone event registry that wants the shipped vocabulary ({@code addBuiltIns}). */
   public static void declareEvents(TriggerEventRegistry.Builder builder) {
      builder.addAfter("disconnect", authSuccessEvent());
   }

   @Override
   public void contribute(RegistrySet.Builder builder) {
      builder.eventAfter("disconnect", authSuccessEvent());
   }

   @Override
   public String id() {
      return ID;
   }

   @Override
   public String displayName() {
      return "VeloAuth";
   }

   @Override
   public Kind kind() {
      return Kind.PLUGIN;
   }

   @Override
   public Discovery discover(Context context) {
      Discovery found = this.detect(context, true);
      boolean active = found.state() == IntegrationState.ACTIVE;
      this.eventClass = active ? this.probed : null;
      this.authServers = active ? this.probedAuthServers : null;
      return found;
   }

   @Override
   public Discovery probe(Context context) {
      return this.detect(context, false);
   }

   private Class<?> probed;
   private VeloAuthObserver.AuthServers probedAuthServers;
   private VeloAuthObserver.AuthServers authServers;

   /**
    * Looks for VeloAuth; {@code announce} prints the start-up console lines (discover only, not check). A login is
    * known from the fork's event when VeloAuth has it, otherwise (M33a) by watching VeloAuth's auth server, which the
    * published VeloAuth needs; without either, VeloAuth is incompatible.
    */
   private Discovery detect(Context context, boolean announce) {
      this.probed = null;
      this.probedAuthServers = null;
      Optional<PluginContainer> container = context.proxy().getPluginManager().getPlugin(VeloAuthBridge.PLUGIN_ID);
      if (container.isEmpty()) {
         Text reason = Text.of("log.veloauth.notInstalled");
         return Discovery.absent(reason);
      }

      String version = container.get().getDescription().getVersion().orElse("");
      Object instance = container.get().getInstance().orElse(null);
      if (instance == null) {
         Text reason = Text.of("log.veloauth.noInstance");
         return Discovery.absent(reason);
      }

      Class<?> type = null;
      try {
         type = Class.forName(VeloAuthBridge.EVENT_CLASS, false, instance.getClass().getClassLoader());
      } catch (ClassNotFoundException e) {
         // the published VeloAuth: watched through its auth server below
      }

      String eventProblem = null;
      if (type != null) {
         // Same shape check as before, at discovery so an unusable event is never a late failure.
         try {
            VeloAuthBridge.create(type, (player, method, server) -> {
            }, (message, error) -> {
            });
            this.probed = type;
            return new Discovery(IntegrationState.ACTIVE, version, Text.of("log.veloauth.byEvent"));
         } catch (IllegalArgumentException e) {
            if (announce) {
               context.logger().warn(Messages.server("log.veloauth.connectFailed"), e);
            }
            eventProblem = e.getMessage();
         }
      }

      Optional<VeloAuthObserver.AuthServers> authServers = VeloAuthObserver.lookup(instance);
      if (authServers.isPresent()) {
         this.probedAuthServers = authServers.get();
         return new Discovery(IntegrationState.ACTIVE, version, Text.of("log.veloauth.byAuthServer"));
      }

      return Discovery.incompatible(version, eventProblem != null ? Text.raw(eventProblem) : Text.of("log.veloauth.noEvent"));
   }

   @Override
   public void start(Context context, Services services, BiConsumer<String, Throwable> errors) {
      if (this.eventClass != null) {
         VeloAuthBridge bridge = VeloAuthBridge.create(this.eventClass, services.authenticated(), errors);
         bridge.registerWith(context.proxy().getEventManager(), context.plugin());
      } else if (this.authServers != null) {
         new VeloAuthObserver(this.authServers, services.authenticated(), errors)
            .registerWith(context.proxy().getEventManager(), context.plugin());
      }
   }
}
