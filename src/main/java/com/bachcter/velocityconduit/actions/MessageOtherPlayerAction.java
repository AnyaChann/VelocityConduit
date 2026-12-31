package com.bachcter.velocityconduit.actions;

import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** Sends a message to the player named by the "otherPlayer" argument. */
public final class MessageOtherPlayerAction implements VisibleAction {
   private final String message;
   /** M43c: what the one who writes reads, or null for nothing. */
   private final String sent;
   private final List<CommandParameter> parameters;

   public MessageOtherPlayerAction(String message, List<CommandParameter> parameters) {
      this(message, null, parameters);
   }

   public MessageOtherPlayerAction(String message, String sent, List<CommandParameter> parameters) {
      this.message = message;
      this.sent = sent;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      String targetName = context.argument("otherPlayer");
      Player target = targetName.isEmpty() ? null : VelocityConduit.instance.getProxy().getPlayer(targetName).orElse(null);
      if (target == null) {
         context.player().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(context.player(), "chat.action.playerNotFound"), NamedTextColor.RED)));
         return;
      }

      ReplyAction.deliver(context, target, this.message, this.sent, this.parameters);
   }

   /** The viewer reads what the other player would get. */
   @Override
   public Runnable show(ExecutionContext context) {
      Usefuls.chat(context.player(), context.format(this.message, this.parameters));
      if (this.sent != null) {
         Usefuls.chat(context.player(), context.format(this.sent, this.parameters));
      }
      return null;
   }
}
