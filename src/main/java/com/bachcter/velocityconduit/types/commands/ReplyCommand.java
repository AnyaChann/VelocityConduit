package com.bachcter.velocityconduit.types.commands;

import com.bachcter.velocityconduit.actions.ReplyAction;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandType;

/** M43c: answers the last private message. */
public class ReplyCommand extends BaseCommand {
   private final String message;
   private final String sent;

   public ReplyCommand(BaseCommand base, String message, String sent, String nobody) {
      super(base.name, CommandType.REPLY, base.command, base.parameters, base.isEnabled(), base.aliases, base.sound, base.permission);
      this.message = message;
      this.sent = sent;
      this.action = new ReplyAction(message, sent, nobody, base.parameters);
   }

   public String message() {
      return this.message;
   }

   public String sent() {
      return this.sent;
   }
}
