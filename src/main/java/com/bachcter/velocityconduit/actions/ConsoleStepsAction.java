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
         String line = context.fill(step.getCommand(), this.parameters);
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
