package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.AliasAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/**
 * M17F.2: another name for a command, such as /h for /home. The target runs as the player, with the player's own
 * permissions (decision 5): on the proxy when the proxy knows the command, otherwise on their backend server.
 */
public class AliasCommand extends BaseCommand {
   final String runs;

   public AliasCommand(BaseCommand base, String runs) {
      super(base.name, CommandType.ALIAS, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.runs = runs;
      this.action = new AliasAction(runs, base.parameters);
   }

   public String runs() {
      return this.runs;
   }
}
