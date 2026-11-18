package com.bachcter.velocityconduit.integration;

/** Where an integration stands. Only {@link #ACTIVE} means its data or events can reach this plugin. */
public enum IntegrationState {
   /** Switched off in the configuration (wired in M16b; the manager already honours a disabled set). */
   DISABLED,
   /** The other plugin is not installed, or has no usable instance. */
   ABSENT,
   /** Installed, but the class or method this plugin expects is missing or has another shape. */
   INCOMPATIBLE,
   ACTIVE,
   /** Detection or start-up threw, so the integration was left unbound. */
   FAILED
}
