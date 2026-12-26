package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ConnectAction;
import com.bachcter.velocityconduit.actions.ServerChoice;
import com.bachcter.velocityconduit.actions.ServerShortcutAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** M17F: a shortcut such as /lobby that sends the player to a backend server. */
public class ServerCommand extends BaseCommand {
   final ServerChoice server;
   final String message;

   public ServerCommand(BaseCommand base, ServerChoice server, String message) {
      super(base.name, CommandType.SERVER, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.server = server;
      this.message = message;
      this.action = new ServerShortcutAction(new ConnectAction(server, base.parameters), message, base.parameters);
   }

   /** The server as written, or several (M40e), which may hold placeholders (M31: the dry run fills the typed values). */
   public ServerChoice server() {
      return this.server;
   }

   /** The message shown after the player arrives, or null. */
   public String message() {
      return this.message;
   }
}
