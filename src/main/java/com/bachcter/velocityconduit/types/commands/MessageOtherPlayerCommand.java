package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.MessageOtherPlayerAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

public class MessageOtherPlayerCommand extends BaseCommand {
   String message;

   public MessageOtherPlayerCommand(BaseCommand base, String message) {
      super(base.name, CommandType.MESSAGE_OTHER_PLAYER, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.message = message;
      this.action = new MessageOtherPlayerAction(message, base.parameters);
   }

   /** The message as written (M31: the dry run shows it with the typed values). */
   public String message() {
      return this.message;
   }
}