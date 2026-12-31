package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.Usefuls;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43c: turns a player variable from {@code on} to {@code off} and back, and says which it is now. */
public final class ToggleAction implements OutcomeAction, VisibleAction {
   public static final String ON = "on";
   public static final String OFF = "off";
   private final String variable;
   private final boolean startsOn;
   private final String saysOn;
   private final String saysOff;
   private final List<CommandParameter> parameters;

   /** @param startsOn what it is for a player who has never used it */
   public ToggleAction(String variable, boolean startsOn, String saysOn, String saysOff, List<CommandParameter> parameters) {
      this.variable = variable;
      this.startsOn = startsOn;
      this.saysOn = saysOn;
      this.saysOff = saysOff;
      this.parameters = List.copyOf(parameters);
   }

   public String variable() {
      return this.variable;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      StateStore store = PlayerVars.store();
      if (context.player() == null || store == null) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(Text.of("diag.playerVars.noPlayer")));
      }

      String now = store.var(context.player().getUniqueId(), this.variable);
      boolean on = !(now == null ? this.startsOn : now.equalsIgnoreCase(ON));
      PlayerVars.Change change = store.changeVar(context.player().getUniqueId(), this.variable, PlayerVars.Op.SET, on ? ON : OFF);
      if (!change.ok()) {
         context.player().sendMessage(Usefuls.PREFIX.append(net.kyori.adventure.text.Component.text(
            com.bachcter.velocityconduit.i18n.Messages.render(context.player(), change.reason()), net.kyori.adventure.text.format.NamedTextColor.RED)));
         return CompletableFuture.completedFuture(ActionOutcome.failure(change.reason()));
      }

      this.say(context, on);
      return CompletableFuture.completedFuture(ActionOutcome.success());
   }

   private void say(ExecutionContext context, boolean on) {
      Usefuls.chat(context.player(), context.format(on ? this.saysOn : this.saysOff, this.parameters));
   }

   /** Both of its texts, one after the other; the variable stays as it is. */
   @Override
   public Runnable show(ExecutionContext context) {
      this.say(context, !this.startsOn);
      this.say(context, this.startsOn);
      return null;
   }
}
