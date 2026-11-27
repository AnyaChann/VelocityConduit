package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.types.ConsoleCommandType;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Runs a validated sequence of console/player commands (the "to-run" steps). */
public final class ConsoleStepsAction implements Action {
   private final List<ConsoleCommandType> steps;
   private final List<CommandParameter> parameters;

   /** @param steps already validated by {@link ConsoleCommandType#parseSteps} */
   public ConsoleStepsAction(List<ConsoleCommandType> steps, List<CommandParameter> parameters) {
      this.steps = List.copyOf(steps);
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      Player player = context.player();
      ProxyServer proxy = VelocityConduit.instance.getProxy();

      for (ConsoleCommandType step : this.steps) {
         boolean console = step.getExecutesOn().equals(ConsoleCommandType.ConsoleExecutesOn.CONSOLE);
         ExecutionContext.Filled filled = console ? context.fillConsole(step.getCommand(), this.parameters)
            : new ExecutionContext.Filled(context.fill(step.getCommand(), this.parameters), null);
         if (filled.refused() != null) {
            // M27c: a player's value with a space would add arguments to the console's command; this step is skipped
            Usefuls.log(Messages.server("runtime.consoleValueRefused", "placeholder", filled.refused()));
            continue;
         }
         String line = filled.text();
         if (step.getExecutesOn().equals(ConsoleCommandType.ConsoleExecutesOn.PLAYER)) {
            if (step.getRunsOn().equals(ConsoleCommandType.ConsoleCommandServer.VELOCITY)) {
               proxy.getCommandManager().executeAsync(player, line);
            } else {
               player.spoofChatInput(line);
            }
         } else if (step.getExecutesOn().equals(ConsoleCommandType.ConsoleExecutesOn.CONSOLE)) {
            if (step.getRunsOn().equals(ConsoleCommandType.ConsoleCommandServer.VELOCITY)) {
               proxy.getCommandManager().executeAsync(proxy.getConsoleCommandSource(), line);
            } else {
               player.sendMessage(
                  Usefuls.PREFIX
                     .append(Component.text(Messages.tr(player, "chat.action.consoleProxyOnly"), NamedTextColor.RED))
               );
            }
         }
      }
   }
}
