package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;

/** Shows a single line above the hotbar. */
public final class ActionBarAction implements Action {
   private final String message;
   private final List<CommandParameter> parameters;

   public ActionBarAction(String message, List<CommandParameter> parameters) {
      this.message = message;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      context.player().sendActionBar(context.format(this.message, this.parameters));
   }
}