package com.bachcter.velocityconduit.commands;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import java.util.List;
import java.util.Locale;

/**
 * M40a: the plugin's own command also works in the proxy's console with the slash that players type. Without this, Velocity
 * answers {@code /vc weditor} with "This command does not exist", although that is how every guide writes it.
 */
public final class ConsoleSlash {
   private final List<String> names;

   /** @param names what the root command answers to, in lower case and without a slash */
   public ConsoleSlash(List<String> names) {
      this.names = List.copyOf(names);
   }

   @Subscribe
   public void onCommand(CommandExecuteEvent event) {
      CommandExecuteEvent.CommandResult result = event.getResult();
      if (event.getCommandSource() instanceof ConsoleCommandSource && result.isAllowed() && !result.isForwardToServer() && result.getCommand().isEmpty()) {
         String line = this.withoutSlash(event.getCommand());
         if (line != null) {
            event.setResult(CommandExecuteEvent.CommandResult.command(line));
         }
      }
   }

   /** The line as the console takes it, or null when it has no slash or is another command. */
   String withoutSlash(String line) {
      if (line == null || !line.startsWith("/")) {
         return null;
      }

      String rest = line.substring(1);
      return this.names.contains(rest.split("\\s", 2)[0].toLowerCase(Locale.ROOT)) ? rest : null;
   }
}
