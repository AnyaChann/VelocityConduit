package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.command.PostCommandInvocationEvent;
import com.velocitypowered.api.proxy.Player;

/** M43e: a player's command has been carried out. A listener of its own: a Velocity without this event loses only {@code command_done}. */
public final class CommandDoneListener {
   private final TriggerManager manager;

   public CommandDoneListener(TriggerManager manager) {
      this.manager = manager;
   }

   @Subscribe
   public void onDone(PostCommandInvocationEvent event) {
      if (event.getCommandSource() instanceof Player player) {
         this.manager.commandDone(player, event.getCommand(), result(event.getResult() == null ? "" : event.getResult().name()));
      }
   }

   /** How a trigger reads Velocity's word for it; a word that is new counts as done. */
   public static String result(String velocity) {
      return switch (velocity) {
         case "SYNTAX_ERROR" -> "wrong";
         case "EXCEPTION" -> "failed";
         case "FORWARDED" -> "server";
         default -> "done";
      };
   }
}
