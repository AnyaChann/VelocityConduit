package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;

/** Sends a message to the player the action runs for, or to whom it says. */
public final class MessageSelfAction implements VisibleAction {
   private final String message;
   private final List<CommandParameter> parameters;

   public MessageSelfAction(String message, List<CommandParameter> parameters) {
      this.message = message;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      Usefuls.chat(context.receiver(), context.format(this.message, this.parameters));
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
