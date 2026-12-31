package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** M43c: answers the player of the last private message, whoever of the two wrote it. */
public final class ReplyAction implements VisibleAction {
   /** The value that names whom the message goes to, as in {@code message_other_player}. */
   public static final CommandParameter OTHER = new CommandParameter("otherPlayer", "player");
   private final String message;
   private final String sent;
   private final String nobody;
   private final List<CommandParameter> parameters;

   /**
    * @param message what the other player reads
    * @param sent    what the one who answers reads, or null for nothing
    * @param nobody  what they read when there is nobody to answer, or null for the plugin's own words
    */
   public ReplyAction(String message, String sent, String nobody, List<CommandParameter> parameters) {
      this.message = message;
      this.sent = sent;
      this.nobody = nobody;
      this.parameters = new ArrayList<>(parameters);
      this.parameters.add(OTHER);
   }

   @Override
   public void run(ExecutionContext context) {
      Player player = context.player();
      UUID id = PrivateMessages.last(player);
      Player other = id == null ? null : VelocityConduit.instance.getProxy().getPlayer(id).orElse(null);
      if (other == null) {
         if (this.nobody == null) {
            player.sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(player, "chat.action.nobodyToAnswer"), NamedTextColor.RED)));
         } else {
            Usefuls.chat(player, context.format(this.nobody, this.parameters));
         }
         return;
      }

      deliver(context.withValues(Map.of(OTHER.name, other.getUsername())), other, this.message, this.sent, this.parameters);
   }

   /** One private message: to the other player, and what the sender reads of it. */
   static void deliver(ExecutionContext context, Player other, String message, String sent, List<CommandParameter> parameters) {
      Usefuls.chat(other, context.format(message, parameters));
      if (sent != null) {
         Usefuls.chat(context.player(), context.format(sent, parameters));
      }

      PrivateMessages.sent(context.player(), other);
   }

   /** The viewer reads what both would get. */
   @Override
   public Runnable show(ExecutionContext context) {
      Usefuls.chat(context.player(), context.format(this.message, this.parameters));
      if (this.sent != null) {
         Usefuls.chat(context.player(), context.format(this.sent, this.parameters));
      }
      return null;
   }
}
