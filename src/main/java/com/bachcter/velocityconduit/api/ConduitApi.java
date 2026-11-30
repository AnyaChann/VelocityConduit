package com.bachcter.velocityconduit.api;

import java.util.List;

/**
 * VelocityConduit's API, from {@link ConduitProvider#get()}.
 *
 * <p>Until {@link #isReady()} is true (the definitions are not loaded yet) every read answers empty. Every method may be
 * called from any thread.
 *
 * @since 1.7.0
 */
public interface ConduitApi {
   /**
    * The API's major version, 1 for now. Within one major version the API only grows: nothing is removed, renamed or
    * given another meaning. A breaking change raises it, together with VelocityConduit's own major version.
    */
   int apiVersion();

   /** The version of the running VelocityConduit, such as {@code 1.7.0}. */
   String pluginVersion();

   /**
    * True once VelocityConduit has loaded its definitions, at the end of the proxy's {@code ProxyInitializeEvent}; false
    * before, and again once the proxy is stopping.
    */
   boolean isReady();

   /** The commands and triggers that are loaded now. */
   Definitions definitions();

   /** Every integration (VelocityConduit's connections to the proxy and to other plugins) and where it stands. */
   List<IntegrationInfo> integrations();

   /** The recent trigger decisions, as {@code /velocityconduit history} shows them. */
   History history();

   /**
    * Starting the triggers the admin marked {@code external: true}, for your plugin.
    *
    * @param plugin your plugin's main instance (usually {@code this})
    * @throws IllegalArgumentException when {@code plugin} is not a plugin instance known to Velocity, or is VelocityConduit
    */
   Triggers triggers(Object plugin);

   /**
    * Player variables: read any, write your plugin's own.
    *
    * @param plugin your plugin's main instance (usually {@code this})
    * @throws IllegalArgumentException when {@code plugin} is not a plugin instance known to Velocity, or is VelocityConduit
    */
   PlayerVariables variables(Object plugin);

   /**
    * Your plugin's handle for adding to VelocityConduit's vocabulary. Call it during the proxy's
    * {@code ProxyInitializeEvent}, from a handler at any order but {@code PostOrder.LAST}, or from your plugin's
    * constructor: VelocityConduit builds its vocabulary in its own {@code LAST} handler, and the window closes there.
    * Calling it twice gives the same handle.
    *
    * @param plugin your plugin's main instance (usually {@code this})
    * @throws IllegalStateException    after the window has closed
    * @throws IllegalArgumentException when {@code plugin} is not a plugin instance known to Velocity, or is VelocityConduit
    */
   ConduitRegistrar registrar(Object plugin);
}
