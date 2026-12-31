package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.BookLook;
import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43f: {@code book}: opens a book on the player's screen. */
public final class BookAction implements OutcomeAction, VisibleAction {
   private final List<String> pages;
   private final List<CommandParameter> parameters;

   public BookAction(List<String> pages, List<CommandParameter> parameters) {
      this.pages = List.copyOf(pages);
      this.parameters = List.copyOf(parameters);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      Text trouble = LiveScreens.trouble(player);
      if (trouble == null) {
         Screens.all().book(player, new BookLook(this.pages.stream().map(page -> context.shown(page, this.parameters)).toList()));
      }
      return CompletableFuture.completedFuture(trouble == null ? ActionOutcome.success() : ActionOutcome.failure(trouble));
   }

   @Override
   public void run(ExecutionContext context) {
      this.runWithOutcome(context);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      Player player = context.receiver();
      return () -> Screens.all().closeEverything(player);
   }

   @Override
   public boolean staysUntilTakenAway() {
      return true;
   }
}
