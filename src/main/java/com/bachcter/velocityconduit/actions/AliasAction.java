package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Predicate;

/**
 * M17F.2: what a {@code type: alias} command does: the player runs the target command, with their own permissions. A
 * command the proxy knows runs on the proxy; any other is sent to the player's backend server, as if they had typed it.
 */
public final class AliasAction implements OutcomeAction {
   private final String line;
   private final List<CommandParameter> parameters;
   private final Predicate<String> proxyKnows;

   public AliasAction(String line, List<CommandParameter> parameters) {
      this(line, parameters, name -> VelocityConduit.instance.getProxy().getCommandManager().hasCommand(name));
   }

   /** For checks: which command names the proxy knows. */
   public AliasAction(String line, List<CommandParameter> parameters, Predicate<String> proxyKnows) {
      this.line = line;
      this.parameters = List.copyOf(parameters);
      this.proxyKnows = proxyKnows;
   }

   /** The filled command line, without '/', with no trailing space when an optional argument was left out. */
   public String filled(ExecutionContext context) {
      return context.fill(this.line, this.parameters).trim().replaceFirst("^/+", "").replaceAll("\\s+", " ");
   }

   /** Whether this line runs on the proxy (true) or goes to the backend (false). */
   public boolean onProxy(String filled) {
      String name = (filled.contains(" ") ? filled.substring(0, filled.indexOf(' ')) : filled).toLowerCase(Locale.ROOT);
      return this.proxyKnows.test(name);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.player();
      if (player == null || !player.isActive()) {
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      String text = this.filled(context);
      if (text.isEmpty()) {
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      try {
         if (!this.onProxy(text)) {
            player.spoofChatInput("/" + text);
            return CompletableFuture.completedFuture(ActionOutcome.success());
         }

         ProxyServer proxy = VelocityConduit.instance.getProxy();
         CompletableFuture<Boolean> result = proxy.getCommandManager().executeAsync(player, text);
         if (result == null) {
            return CompletableFuture.completedFuture(ActionOutcome.error(new Text.LocalizedState(Text.of("runtime.nullFuture"))));
         }

         return result.handle((handled, error) -> error == null ? ActionOutcome.success()
            : ActionOutcome.error(Text.of("runtime.commandFailed", "command", text), error));
      } catch (RuntimeException e) {
         return CompletableFuture.completedFuture(ActionOutcome.error(Text.of("runtime.commandFailed", "command", text), e));
      }
   }
}
