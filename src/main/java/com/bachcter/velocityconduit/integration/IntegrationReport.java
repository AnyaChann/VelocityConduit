package com.bachcter.velocityconduit.integration;

/** An immutable snapshot of one integration for the console, Chat and Weditor. Holds no secrets. */
public record IntegrationReport(
   String id, String displayName, Integration.Kind kind, IntegrationState state, String version, String reason, long errors, String lastError
) {
   public boolean active() {
      return this.state == IntegrationState.ACTIVE;
   }
}
