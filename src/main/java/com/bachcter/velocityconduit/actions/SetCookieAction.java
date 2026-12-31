package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.key.Key;

/** M43d: stores a text in the player's client, which another network can ask for after a transfer (Minecraft 1.20.5 and newer). */
public final class SetCookieAction implements OutcomeAction {
   /** What the game allows. */
   static final int MOST_BYTES = 5_120;

   private final Key key;
   private final String value;
   private final List<CommandParameter> parameters;

   public SetCookieAction(Key key, String value, List<CommandParameter> parameters) {
      this.key = key;
      this.value = value;
      this.parameters = List.copyOf(parameters);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      return CompletableFuture.completedFuture(this.store(context));
   }

   private ActionOutcome store(ExecutionContext context) {
      var player = context.receiver();
      if (com.bachcter.velocityconduit.triggers.TriggerManager.protocol(player) < TransferAction.MIN_PROTOCOL) {
         return ActionOutcome.failure(Text.of("runtime.oldClient", "version", "1.20.5"));
      }

      byte[] bytes = context.fill(this.value, this.parameters).getBytes(StandardCharsets.UTF_8);
      if (bytes.length > MOST_BYTES) {
         return ActionOutcome.failure(Text.of("runtime.setCookie.tooLong", "max", MOST_BYTES));
      }

      player.storeCookie(this.key, bytes);
      return ActionOutcome.success();
   }
}
