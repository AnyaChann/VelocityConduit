package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * M17F.2: moves the player to another server address, outside this proxy, with the client's transfer (1.20.5 and
 * newer). Privileged: it sends a player to a host outside the network. An older client is a failure (nothing is sent).
 * The host is not looked up here; the client resolves it.
 */
public final class TransferAction implements OutcomeAction {
   /** The first protocol with transfers: Minecraft 1.20.5. */
   public static final int MIN_PROTOCOL = 766;

   private final String host;
   private final int port;
   private final List<CommandParameter> parameters;

   public TransferAction(String host, int port, List<CommandParameter> parameters) {
      this.host = host;
      this.port = port;
      this.parameters = List.copyOf(parameters);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      if (player == null || !player.isActive()) {
         return done(ActionOutcome.failure(Text.of("runtime.transfer.noPlayer")));
      }

      int protocol = com.bachcter.velocityconduit.triggers.TriggerManager.protocol(player);
      if (protocol < MIN_PROTOCOL) {
         return done(ActionOutcome.failure(Text.of("runtime.transfer.oldClient")));
      }

      String target = context.fill(this.host, this.parameters).trim();
      if (target.isEmpty()) {
         return done(ActionOutcome.failure(Text.of("runtime.transfer.noHost")));
      }

      try {
         player.transferToHost(InetSocketAddress.createUnresolved(target, this.port));
         return done(ActionOutcome.success());
      } catch (RuntimeException e) {
         return done(ActionOutcome.error(Text.of("runtime.transfer.failed", "host", target + ":" + this.port), e));
      }
   }

   private static CompletionStage<ActionOutcome> done(ActionOutcome outcome) {
      return CompletableFuture.completedFuture(outcome);
   }

   @Override
   public boolean isHeavy() {
      return true;
   }
}
