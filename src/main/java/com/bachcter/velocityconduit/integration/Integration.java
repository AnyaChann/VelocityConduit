package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.velocitypowered.api.proxy.ProxyServer;
import java.util.function.BiConsumer;
import org.slf4j.Logger;

/**
 * One connection between this plugin and the outside: another plugin's API or the proxy itself.
 *
 * <p>Life cycle, driven only by {@link IntegrationManager}: {@link #discover} (before the registries are built, so a
 * later milestone can contribute vocabulary), then {@link #start} for integrations that reported ACTIVE (once the
 * trigger runtime exists), then {@link #stop}. An implementation must load without the other plugin: it either looks
 * it up by name ({@link VeloAuthBridge}), or (M33) compiles against its published API jar ({@code provided}, never
 * shaded) and keeps every reference to it in a hook class that is loaded only once the plugin is found
 * ({@link PluginApiIntegration}).
 */
public interface Integration {
   /** M32c: ADDON is another plugin that adds vocabulary through VelocityConduit's API. */
   enum Kind { PROXY, PLUGIN, ADDON }

   /** What discovery found. {@code state} is never DISABLED or FAILED here; the manager assigns those. */
   record Discovery(IntegrationState state, String version, Text words) {
      public Discovery {
         if (state == IntegrationState.DISABLED || state == IntegrationState.FAILED) {
            throw new IllegalArgumentException("discovery cannot report " + state);
         }
         version = version == null ? "" : version;
         words = words == null ? Text.raw("") : words;
      }

      public Discovery(IntegrationState state, String version, String reason) {
         this(state, version, Text.raw(reason));
      }

      /** Why, in the proxy's language; {@link #words} has it for each reader in their own. */
      public String reason() {
         return Messages.server(this.words);
      }

      public static Discovery active(String version) {
         return new Discovery(IntegrationState.ACTIVE, version, "");
      }

      public static Discovery absent(String reason) {
         return new Discovery(IntegrationState.ABSENT, "", reason);
      }

      public static Discovery absent(Text words) {
         return new Discovery(IntegrationState.ABSENT, "", words);
      }

      public static Discovery incompatible(String version, String reason) {
         return new Discovery(IntegrationState.INCOMPATIBLE, version, reason);
      }

      public static Discovery incompatible(String version, Text words) {
         return new Discovery(IntegrationState.INCOMPATIBLE, version, words);
      }
   }

   /** What every integration may use. */
   record Context(Object plugin, ProxyServer proxy, Logger logger) {
   }

   /** M33: where an integration's own events go (a trigger event it declared in {@link #contribute}). */
   interface Events {
      Events NONE = new Events() {
         @Override
         public void player(com.bachcter.velocityconduit.triggers.TriggerType type, com.velocitypowered.api.proxy.Player player, java.util.Map<String, String> values) {
         }

         @Override
         public void proxy(com.bachcter.velocityconduit.triggers.TriggerType type, java.util.Map<String, String> values) {
         }
      };

      /** A player event happened: that player's triggers on it run, with the event's values. Never runs them on the caller's thread. */
      void player(com.bachcter.velocityconduit.triggers.TriggerType type, com.velocitypowered.api.proxy.Player player, java.util.Map<String, String> values);

      /** A proxy event happened: its triggers run once for the proxy. */
      void proxy(com.bachcter.velocityconduit.triggers.TriggerType type, java.util.Map<String, String> values);

      /** M33f: a login plugin reports a login: that source's login event runs, once per visit, with the method. */
      default void login(com.bachcter.velocityconduit.triggers.TriggerType source, com.velocitypowered.api.proxy.Player player, String method) {
      }
   }

   /** Where an integration hands data to this plugin once it is running. */
   record Services(VeloAuthBridge.Listener authenticated, Events events) {
      public Services(VeloAuthBridge.Listener authenticated) {
         this(authenticated, Events.NONE);
      }

      public Services {
         events = events == null ? Events.NONE : events;
      }

      /** The same services with the listener replaced (the manager wraps it per integration). */
      public Services withAuthenticated(VeloAuthBridge.Listener listener) {
         return new Services(listener, this.events);
      }

      /** M33: the same services with the event sink replaced (the manager gates it per integration). */
      public Services withEvents(Events events) {
         return new Services(this.authenticated, events);
      }
   }

   /** Stable lower-case id, also the key under {@code integrations:} in the configuration. */
   String id();

   String displayName();

   Kind kind();

   /** Looks for the other side. May throw; the manager turns that into FAILED. Must not register listeners. */
   Discovery discover(Context context) throws Exception;

   /**
    * Placeholders this integration offers, as {@code %<id>_<name>%}: every name must start with the integration's id and an
    * underscore. They are registered whatever the integration's state (a text that uses one stays valid), and give an
    * empty value while the integration is not ACTIVE. Called while the registries are being built; return fresh,
    * side-effect-free declarations. A resolver must answer quickly from cached data: it runs while a message is built.
    */
   default java.util.List<com.bachcter.velocityconduit.registry.PlaceholderRegistry.Entry> placeholders() {
      return java.util.List.of();
   }

   /**
    * Adds events, conditions or other vocabulary to the registries being built. Pure declaration, called more than once
    * (a trial build first), so it must not have side effects. Mark what it adds with {@code needing(id)} so the plugin
    * can warn about definitions that use it while the integration is not active.
    */
   default void contribute(com.bachcter.velocityconduit.registry.RegistrySet.Builder builder) {
   }

   /**
    * The same detection as {@link #discover} but with no side effects and no console output, for
    * {@code integrations check}. The default is {@code discover}, which suits an integration that has none.
    */
   default Discovery probe(Context context) throws Exception {
      return this.discover(context);
   }

   /**
    * Begins delivering data. Only called after {@link #discover} reported ACTIVE.
    *
    * @param errors counts and logs a problem inside a foreign call; never throw instead of using it
    */
   default void start(Context context, Services services, BiConsumer<String, Throwable> errors) throws Exception {
   }

   default void stop() {
   }
}
