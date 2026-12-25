package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * M17F: what a {@code type: server} command does: sends the player to its server, then shows its message; when the
 * player is already there, or the move fails, the player is told why in their language.
 */
public final class ServerShortcutAction implements OutcomeAction {
   private final ConnectAction connect;
   private final String server;
   private final String message;
   private final List<CommandParameter> parameters;

   /** @param message shown after the player arrives; null for none */
   public ServerShortcutAction(ConnectAction connect, String server, String message, List<CommandParameter> parameters) {
      this.connect = connect;
      this.server = server;
      this.message = message;
      this.parameters = List.copyOf(parameters);
   }

   /** M40b: what it does as separate actions: the move, then the message, when there is one. */
   public List<Action> parts() {
      return this.message == null ? List.of(this.connect) : List.of(this.connect, new MessageSelfAction(this.message, this.parameters));
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.player();
      if (player == null) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.connect.noPlayer")));
      }

      String name = context.fill(this.server, this.parameters).trim();
      boolean there = player.getCurrentServer().map(current -> current.getServerInfo().getName().equalsIgnoreCase(name)).orElse(false);
      if (there) {
         tell(player, Text.of("chat.server.alreadyThere", "server", name));
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      return this.connect.runWithOutcome(context).thenApply(outcome -> {
         if (outcome.kind() == ActionOutcome.Kind.SUCCESS) {
            if (this.message != null) {
               player.sendMessage(Usefuls.linkifyComponent(context.format(this.message, this.parameters)));
            }
         } else {
            tell(player, outcome.text() == null ? Text.of("runtime.connect.failed", "server", name) : outcome.text());
         }

         return outcome;
      });
   }

   private static void tell(Player player, Text text) {
      player.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.render(player, text), NamedTextColor.RED)));
   }
}
