package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * Runs one command from a trigger: 'console_command' (the proxy console runs it) or 'player_command' (the player runs
 * it, on the proxy or by sending it to their backend server). The text goes through the same placeholder filling as
 * every other action.
 *
 * <p>Outcome semantics are intentionally conservative:
 * <ul>
 *   <li>a console command returning {@code false} is a normal failure because the proxy did not execute it;</li>
 *   <li>a player command on Velocity returning {@code false} is treated as success because forwarding to a backend is
 *       an expected behavior and Velocity does not expose the reason in the boolean result;</li>
 *   <li>a backend player command is considered accepted once {@code spoofChatInput} returns; backend execution is not
 *       observable from the proxy;</li>
 *   <li>an exceptional completion is an error.</li>
 * </ul>
 */
public final class CommandAction implements OutcomeAction {
   public enum Mode {
      CONSOLE,
      PLAYER_PROXY,
      PLAYER_BACKEND
   }

   private final Mode mode;
   private final String command;
   private final List<CommandParameter> parameters;

   public CommandAction(Mode mode, String command, List<CommandParameter> parameters) {
      this.mode = mode;
      this.command = command;
      this.parameters = parameters;
   }

   public Mode mode() {
      return this.mode;
   }

   public String command() {
      return this.command;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      ExecutionContext.Filled filled = this.mode == Mode.CONSOLE
         ? context.fillConsole(this.command, this.parameters)
         : new ExecutionContext.Filled(context.fill(this.command, this.parameters), null);
      if (filled.refused() != null) {
         // M27c: a player's value with a space would add arguments to the console's command
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("runtime.consoleValueRefused", "placeholder", filled.refused())));
      }
      String line = filled.text().trim();
      if (line.isEmpty()) {
         return CompletableFuture.completedFuture(ActionOutcome.success());
      }

      Player player = context.receiver();
      ProxyServer proxy = VelocityConduit.instance.getProxy();

      try {
         return switch (this.mode) {
            case CONSOLE -> this.execute(proxy, proxy.getConsoleCommandSource(), withoutSlash(line), true);
            case PLAYER_PROXY -> {
               if (player == null || !player.isActive()) {
                  yield CompletableFuture.completedFuture(ActionOutcome.success());
               }

               if (context.chain() != null) {
                  OwnCommands.about(player.getUniqueId(), withoutSlash(line), context.chain().triggers());
               }

               // false can mean FORWARDED, which is an expected result for player-originated commands.
               yield this.execute(proxy, player, withoutSlash(line), false);
            }
            case PLAYER_BACKEND -> {
               if (player == null || !player.isActive()) {
                  yield CompletableFuture.completedFuture(ActionOutcome.success());
               }

               player.spoofChatInput(line);
               yield CompletableFuture.completedFuture(ActionOutcome.success());
            }
         };
      } catch (Throwable throwable) {
         return CompletableFuture.completedFuture(
            ActionOutcome.error(Text.of("runtime.commandFailed", "command", line), throwable)
         );
      }
   }

   @Override
   public boolean isHeavy() {
      return true;
   }

   private static String withoutSlash(String line) {
      return line.startsWith("/") ? line.substring(1).trim() : line;
   }

   private CompletionStage<ActionOutcome> execute(ProxyServer proxy, CommandSource source, String line, boolean falseIsFailure) {
      CompletableFuture<Boolean> result = proxy.getCommandManager().executeAsync(source, line);
      if (result == null) {
         return CompletableFuture.completedFuture(ActionOutcome.error(
            new Text.LocalizedState(Text.of("runtime.nullFuture"))
         ));
      }

      return result.handle((handled, error) -> {
         if (error != null) {
            return ActionOutcome.error(
               Text.of("runtime.commandFailed", "command", line),
               unwrap(error)
            );
         }

         if (Boolean.TRUE.equals(handled)) {
            return ActionOutcome.success();
         }

         if (falseIsFailure) {
            return ActionOutcome.failure(Text.of("runtime.commandFailed", "command", line));
         }

         return ActionOutcome.success();
      });
   }

   private static Throwable unwrap(Throwable throwable) {
      if (throwable.getCause() != null
         && (throwable instanceof java.util.concurrent.CompletionException
             || throwable instanceof java.util.concurrent.ExecutionException)) {
         return throwable.getCause();
      }

      return throwable;
   }
}
