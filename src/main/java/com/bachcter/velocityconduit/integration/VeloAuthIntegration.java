package com.bachcter.velocityconduit.integration;

import com.velocitypowered.api.plugin.PluginContainer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * VeloAuth, found by plugin id and read through {@link VeloAuthBridge}. Behaviour and messages are those of the
 * former {@code VeloAuthBridge.register}: nothing is registered when VeloAuth is missing or lacks the event. The start-up console shows one line per integration, written by the plugin from the reports (M16f).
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
         .shown("A player logs in with VeloAuth", "After a successful VeloAuth login, once the player can play. %auth_method% is how they logged in (login, register, totp, premium, session). Needs VeloAuth.", "Logins")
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
      this.eventClass = found.state() == IntegrationState.ACTIVE ? this.probed : null;
      return found;
   }

   @Override
   public Discovery probe(Context context) {
      return this.detect(context, false);
   }

   private Class<?> probed;

   /** Looks for VeloAuth; {@code announce} prints the start-up console lines (discover only, not check). */
   private Discovery detect(Context context, boolean announce) {
      this.probed = null;
      Optional<PluginContainer> container = context.proxy().getPluginManager().getPlugin(VeloAuthBridge.PLUGIN_ID);
      if (container.isEmpty()) {
         String reason = Messages.server("log.veloauth.notInstalled");
         return Discovery.absent(reason);
      }

      String version = container.get().getDescription().getVersion().orElse("");
      Object instance = container.get().getInstance().orElse(null);
      if (instance == null) {
         String reason = Messages.server("log.veloauth.noInstance");
         return Discovery.absent(reason);
      }

      Class<?> type;
      try {
         type = Class.forName(VeloAuthBridge.EVENT_CLASS, false, instance.getClass().getClassLoader());
      } catch (ClassNotFoundException e) {
         String reason = Messages.server("log.veloauth.noEvent");
         return Discovery.incompatible(version, reason);
      }

      // Same shape check as before, now at discovery so an unusable event is INCOMPATIBLE rather than a late failure.
      try {
         VeloAuthBridge.create(type, (player, method, server) -> {
         }, (message, error) -> {
         });
      } catch (IllegalArgumentException e) {
         if (announce) {
            context.logger().warn(Messages.server("log.veloauth.connectFailed"), e);
         }
         return Discovery.incompatible(version, e.getMessage());
      }

      this.probed = type;
      return Discovery.active(version);
   }

   @Override
   public void start(Context context, Services services, BiConsumer<String, Throwable> errors) {
      if (this.eventClass == null) {
         return;
      }

      VeloAuthBridge bridge = VeloAuthBridge.create(this.eventClass, services.authenticated(), errors);
      bridge.registerWith(context.proxy().getEventManager(), context.plugin());
   }
}
