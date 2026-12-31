package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.MessageOtherPlayerAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

public class MessageOtherPlayerCommand extends BaseCommand {
   String message;

   private final String sent;

   /** @param sent M43c: what the one who types it reads, or null for nothing */
   public MessageOtherPlayerCommand(BaseCommand base, String message, String sent) {
      super(base.name, CommandType.MESSAGE_OTHER_PLAYER, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.message = message;
      this.action = new MessageOtherPlayerAction(message, sent, base.parameters);
      this.sent = sent;
   }

   /** The message as written (M31: the dry run shows it with the typed values). */
   public String message() {
      return this.message;
   }

   public String sent() {
      return this.sent;
   }
}