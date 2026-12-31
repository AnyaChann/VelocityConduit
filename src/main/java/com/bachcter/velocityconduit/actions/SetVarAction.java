package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * M17F: sets, adds to or removes one of the player's variables. The value may hold placeholders; it is filled as plain
 * text when the action runs. A change that breaks a limit (a non-number for {@code add}, a value or a variable too
 * many) is a failure, so a trigger's {@code on_failure} can react to it.
 */
public final class SetVarAction implements OutcomeAction {
   private final String name;
   private final PlayerVars.Op op;
   private final String value;
   private final List<CommandParameter> parameters;

   public SetVarAction(String name, PlayerVars.Op op, String value, List<CommandParameter> parameters) {
      this.name = name;
      this.op = op;
      this.value = value;
      this.parameters = List.copyOf(parameters);
   }

   public String name() {
      return this.name;
   }

   String value() {
      return this.value;
   }

   public PlayerVars.Op op() {
      return this.op;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      StateStore store = PlayerVars.store();
      if (context.receiver() == null || store == null) {
         return CompletableFuture.completedFuture(ActionOutcome.failure(com.bachcter.velocityconduit.i18n.Text.of("diag.playerVars.noPlayer")));
      }

      String filled = this.value == null ? null : context.fill(this.value, this.parameters);
      PlayerVars.Change change = store.changeVar(context.receiver().getUniqueId(), this.name, this.op, filled);
      return CompletableFuture.completedFuture(change.ok() ? ActionOutcome.success() : ActionOutcome.failure(change.reason()));
   }
}
