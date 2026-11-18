package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.BroadcastAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

public class BroadcastCommand extends BaseCommand {
   public String viewPermission;
   public String message;

   public BroadcastCommand(BaseCommand base, String message, String viewPermission) {
      super(base.name, CommandType.BROADCAST, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.viewPermission = viewPermission;
      this.message = message;
      this.action = new BroadcastAction(message, viewPermission, base.parameters);
   }
}