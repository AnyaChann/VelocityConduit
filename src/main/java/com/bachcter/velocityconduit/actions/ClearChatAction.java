package com.bachcter.velocityconduit.actions;

import net.kyori.adventure.text.Component;

/** M43d: moves what stands in the player's chat out of sight with empty lines: nobody can delete it from a client. */
public final class ClearChatAction implements VisibleAction {
   /** The client keeps the last 100 lines. */
   static final int LINES = 100;
   static final int MOST = 1_000;

   private final Component empty;

   public ClearChatAction(int lines) {
      this.empty = Component.text(" " + "\n ".repeat(lines - 1));
   }

   @Override
   public void run(ExecutionContext context) {
      context.receiver().sendMessage(this.empty);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
