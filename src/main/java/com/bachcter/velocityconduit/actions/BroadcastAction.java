package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.util.List;

/** Sends a message to every online player, optionally only to those with a permission. */
public final class BroadcastAction implements VisibleAction {
   private final String message;
   private final String viewPermission;
   private final List<CommandParameter> parameters;

   public BroadcastAction(String message, String viewPermission, List<CommandParameter> parameters) {
      this.message = message;
      this.viewPermission = viewPermission;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      boolean filtered = this.viewPermission != null && !this.viewPermission.trim().isEmpty();
      List<Player> recipients = VelocityConduit.instance.getProxy().getAllPlayers().stream()
         .filter(recipient -> !filtered || recipient.hasPermission(this.viewPermission)).toList();
      Usefuls.chat(recipients, context.format(this.message, this.parameters));
   }

   /** The viewer alone reads it, whether or not they have the permission to see the real one. */
   @Override
   public Runnable show(ExecutionContext context) {
      Usefuls.chat(context.player(), context.format(this.message, this.parameters));
      return null;
   }
}
