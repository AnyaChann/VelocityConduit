package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.text.Component;

/**
 * M17F: disconnects the player from the network, with a message shown on their disconnect screen. Privileged: a draft
 * that adds one needs the privileged editor permission and a console confirmation (see
 * {@link com.bachcter.velocityconduit.editor.DraftInspector}). Without a message the client shows its own "Kicked by an
 * operator". Actions after it still run, but the player is gone.
 */
public final class KickAction implements OutcomeAction {
   /** The client's own text for a kick without a reason. */
   static final String DEFAULT_KEY = "multiplayer.disconnect.kicked";

   private final String message;
   private final List<CommandParameter> parameters;

   /** @param message null for the client's default text */
   public KickAction(String message, List<CommandParameter> parameters) {
      this.message = message;
      this.parameters = List.copyOf(parameters);
   }

   public String message() {
      return this.message;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      if (player == null || !player.isActive()) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.kick.noPlayer")));
      }

      Component reason = this.message == null ? Component.translatable(DEFAULT_KEY) : context.shown(this.message, this.parameters);
      player.disconnect(reason);
      return CompletableFuture.completedFuture(ActionOutcome.success());
   }

   @Override
   public boolean isHeavy() {
      return true;
   }
}
