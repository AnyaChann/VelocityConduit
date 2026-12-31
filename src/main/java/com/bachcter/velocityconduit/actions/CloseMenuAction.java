package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Text;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43f: {@code close_menu}: closes the menu, dialog or book the player has open, a menu of the server behind as well. */
public final class CloseMenuAction implements OutcomeAction {
   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Text trouble = LiveScreens.trouble(context.receiver());
      if (trouble == null) {
         Screens.all().closeEverything(context.receiver());
      }
      return CompletableFuture.completedFuture(trouble == null ? ActionOutcome.success() : ActionOutcome.failure(trouble));
   }
}
