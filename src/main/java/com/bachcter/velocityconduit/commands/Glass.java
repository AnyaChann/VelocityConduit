package com.bachcter.velocityconduit.commands;

import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.MenuAction;
import com.bachcter.velocityconduit.game.DialogLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.game.Screens;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.util.function.Function;

/** M44c: what the chat editor can put on somebody's screen besides chat. Checks have one of their own. */
interface Glass {
   Glass GAME = new Glass() {
      @Override
      public boolean dialogs(CommandSource source) {
         return source instanceof Player player && Screens.all().hasDialogs(player);
      }

      @Override
      public boolean chests(CommandSource source) {
         return source instanceof Player player && Screens.all().trouble(player) == null;
      }

      @Override
      public boolean item(CommandSource source, String name) {
         return source instanceof Player player && Screens.all().hasItem(player, name);
      }

      @Override
      public boolean dialog(CommandSource source, DialogLook look, DialogLook.Ears ears) {
         return source instanceof Player player && Screens.all().dialog(player, look, ears);
      }

      @Override
      public boolean chest(CommandSource source, MenuLook look, MenuLook.Ears ears) {
         return source instanceof Player player && Screens.all().menu(player, look, ears);
      }

      @Override
      public void change(CommandSource source, MenuLook look, MenuLook.Ears ears) {
         if (source instanceof Player player) {
            Screens.all().changeMenu(player, ears, look);
         }
      }

      @Override
      public void close(CommandSource source, MenuLook.Ears ears) {
         if (source instanceof Player player) {
            Screens.all().closeMenu(player, ears);
         }
      }

      @Override
      public boolean look(CommandSource source, MenuAction menu, Function<String, String> values, Runnable closed) {
         return source instanceof Player player && menu.show(new ExecutionContext(player, values), closed);
      }
   };

   /** Whether their game has dialogs: 1.21.6 and newer. */
   boolean dialogs(CommandSource source);

   boolean chests(CommandSource source);

   /** Whether their game knows an item. */
   boolean item(CommandSource source, String name);

   /** @return false when it cannot be shown */
   boolean dialog(CommandSource source, DialogLook look, DialogLook.Ears ears);

   boolean chest(CommandSource source, MenuLook look, MenuLook.Ears ears);

   void change(CommandSource source, MenuLook look, MenuLook.Ears ears);

   void close(CommandSource source, MenuLook.Ears ears);

   /** A menu as its players see it, where nothing happens. @param closed what comes when they have seen enough */
   boolean look(CommandSource source, MenuAction menu, Function<String, String> values, Runnable closed);
}
