package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import net.kyori.adventure.text.Component;

/** Sends a message to every online player, optionally only to those with a permission. */
public final class BroadcastAction implements Action {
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
      Component component = Usefuls.linkifyComponent(context.format(this.message, this.parameters));
      boolean filtered = this.viewPermission != null && !this.viewPermission.trim().isEmpty();

      VelocityConduit.instance.getProxy().getAllPlayers().forEach(recipient -> {
         if (!filtered || recipient.hasPermission(this.viewPermission)) {
            recipient.sendMessage(component);
         }
      });
   }
}
