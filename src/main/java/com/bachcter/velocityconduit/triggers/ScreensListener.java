package com.bachcter.velocityconduit.triggers;

import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.util.BlockedCommands;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.connection.PostLoginEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.proxy.Player;

/** M43f: tells {@link Screens} who comes, and that somebody who writes or types a command is not away. */
@SuppressWarnings("deprecation") // the order by name is the only way Velocity 3.3.0 knows
public final class ScreensListener {
   @Subscribe(order = PostOrder.FIRST)
   public void onLogin(PostLoginEvent event) {
      Screens.all().arrives(event.getPlayer(), event.getPlayer().hasPermission(EditorPermission.BROWSE));
   }

   @Subscribe(order = PostOrder.FIRST)
   public void onChat(PlayerChatEvent event) {
      Screens.all().active(event.getPlayer());
   }

   @Subscribe(order = PostOrder.FIRST)
   public void onCommand(CommandExecuteEvent event) {
      if (event.getCommandSource() instanceof Player player && BlockedCommands.typed(event)) {
         Screens.all().active(player);
      }
   }
}
