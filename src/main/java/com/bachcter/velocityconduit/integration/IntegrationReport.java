package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;

/** An immutable snapshot of one integration for the console, Chat and Weditor. Holds no secrets. */
public record IntegrationReport(
   String id, String displayName, Integration.Kind kind, IntegrationState state, String version, Text words, long errors, String lastError
) {
   public IntegrationReport {
      words = words == null ? Text.raw("") : words;
   }

   public IntegrationReport(String id, String displayName, Integration.Kind kind, IntegrationState state, String version, String reason, long errors, String lastError) {
      this(id, displayName, kind, state, version, Text.raw(reason), errors, lastError);
   }

   /** Why it is in this state, in the proxy's language; {@link #words} has it for each reader in their own. */
   public String reason() {
      return Messages.server(this.words);
   }

   public boolean active() {
      return this.state == IntegrationState.ACTIVE;
   }
}
