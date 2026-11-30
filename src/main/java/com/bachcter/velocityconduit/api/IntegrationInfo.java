package com.bachcter.velocityconduit.api;

/**
 * One of VelocityConduit's integrations, as {@code /velocityconduit integrations} lists it.
 *
 * @since 1.7.0
 */
public interface IntegrationInfo {
   /** What an integration connects to. More kinds may be added; do not rely on this list being complete. */
   enum Kind {
      /** The Velocity proxy itself. */
      PROXY,
      /** Another plugin that VelocityConduit reads. */
      PLUGIN,
      /** Another plugin that uses VelocityConduit's API to add events, placeholders or conditions. */
      ADDON
   }

   /** Where an integration stands. More states may be added; do not rely on this list being complete. */
   enum State {
      /** Switched off in {@code config.yaml}. */
      DISABLED,
      /** The other plugin is not installed. */
      ABSENT,
      /** Installed, but not in a form VelocityConduit can use. */
      INCOMPATIBLE,
      /** Working. */
      ACTIVE,
      /** It failed while starting, or made too many errors and was switched off. */
      FAILED
   }

   /** Its stable id, such as {@code proxy} or {@code veloauth}. */
   String id();

   /** Its name for people. */
   String displayName();

   Kind kind();

   State state();

   /** The other side's version, or empty when it is not known. */
   String version();

   /** Why it is not active, in the server's language; empty when it is. */
   String reason();

   /** How many errors it has made since the proxy started. */
   long errors();
}
