package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.FindPlayerAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** M43c: on which server a player is. */
public class FindCommand extends BaseCommand {
   private final String who;
   private final String message;
   private final String offline;

   public FindCommand(BaseCommand base, String who, String message, String offline) {
      super(base.name, CommandType.FIND, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.who = who;
      this.message = message;
      this.offline = offline;
      this.action = new FindPlayerAction(who, message, offline, base.parameters);
   }

   public String who() {
      return this.who;
   }

   public String message() {
      return this.message;
   }

   public String offline() {
      return this.offline;
   }
}
