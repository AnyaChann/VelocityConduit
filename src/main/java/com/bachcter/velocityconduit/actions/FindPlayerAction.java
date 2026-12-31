package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.HiddenPlayers;
import com.bachcter.velocityconduit.util.Usefuls;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/** M43c: tells a player on which server another one is. Somebody a vanish plugin hides is not here. */
public final class FindPlayerAction implements VisibleAction {
   /** The values its texts have beside those of the command. */
   public static final List<CommandParameter> VALUES = List.of(new CommandParameter("found_player", "word"), new CommandParameter("found_server", "word"));
   private final String who;
   private final String message;
   private final String offline;
   private final List<CommandParameter> parameters;

   /**
    * @param who     the argument that names the player
    * @param message what is said when they are here
    * @param offline what is said when they are not, or null for the plugin's own words
    */
   public FindPlayerAction(String who, String message, String offline, List<CommandParameter> parameters) {
      this.who = who;
      this.message = message;
      this.offline = offline;
      this.parameters = new ArrayList<>(parameters);
      this.parameters.addAll(VALUES);
   }

   @Override
   public void run(ExecutionContext context) {
      String name = context.argument(this.who);
      Player found = name.isEmpty() ? null : VelocityConduit.instance.getProxy().getPlayer(name).orElse(null);
      if (found == null || HiddenPlayers.hides(found) && found != context.player()) {
         ExecutionContext gone = context.withValues(Map.of("found_player", name, "found_server", ""));
         if (this.offline == null) {
            context.player().sendMessage(Usefuls.PREFIX.append(Component.text(Messages.tr(context.player(), "chat.action.notHere", "player", name), NamedTextColor.RED)));
         } else {
            Usefuls.chat(context.player(), gone.format(this.offline, this.parameters));
         }
         return;
      }

      this.say(context, found);
   }

   private void say(ExecutionContext context, Player found) {
      String server = found.getCurrentServer().map(connection -> connection.getServerInfo().getName()).orElse("-");
      Usefuls.chat(context.player(), context.withValues(Map.of("found_player", found.getUsername(), "found_server", server)).format(this.message, this.parameters));
   }

   /** As if they had looked for themselves: nobody else is asked for. */
   @Override
   public Runnable show(ExecutionContext context) {
      this.say(context, context.player());
      return null;
   }
}
