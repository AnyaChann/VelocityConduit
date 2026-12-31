package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.game.Screens;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.velocitypowered.api.proxy.Player;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43f: {@code sidebar}: lines at the right side of the player's screen, whose values stay up to date. */
public final class SidebarAction implements OutcomeAction, VisibleAction {
   private final List<String> texts;
   private final long refresh;
   private final long duration;
   private final boolean givesWay;
   private final String where;
   private final List<CommandParameter> parameters;

   /**
    * @param refresh  how often its values are read again in milliseconds, or 0
    * @param duration how long it stays in milliseconds; 0 until it is taken away
    * @param givesWay whether a sidebar of the server behind stays, and this one is not shown
    * @param where    the place in the files, which stays the same when they are read again
    */
   public SidebarAction(String title, List<String> lines, long refresh, long duration, boolean givesWay, String where, List<CommandParameter> parameters) {
      List<String> all = new ArrayList<>(List.of(title));
      all.addAll(lines);
      this.texts = List.copyOf(all);
      this.refresh = refresh;
      this.duration = duration;
      this.givesWay = givesWay;
      this.where = where;
      this.parameters = List.copyOf(parameters);
   }

   long refresh() {
      return this.refresh;
   }

   String where() {
      return this.where;
   }

   /** The title and then the lines. */
   LiveScreens.Live texts() {
      return new LiveScreens.Live(this.texts, this.parameters);
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      Player player = context.receiver();
      Text trouble = LiveScreens.trouble(player);
      if (trouble != null) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(trouble));
      }

      if (!this.givesWay || !Screens.all().hasServerSidebar(player)) {
         LiveScreens.all().sidebar(this, context, false);
      }
      return CompletableFuture.completedFuture(ActionOutcome.success());
   }

   @Override
   public void run(ExecutionContext context) {
      this.runWithOutcome(context);
   }

   @Override
   public Runnable show(ExecutionContext context) {
      return LiveScreens.trouble(context.receiver()) != null ? null : LiveScreens.all().sidebar(this, context, true);
   }

   @Override
   public long shownMillis() {
      return this.duration;
   }

   @Override
   public boolean staysUntilTakenAway() {
      return true;
   }
}
