package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.state.Globals;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** M43d: like {@link SetVarAction}, for a value that belongs to the network and not to a player. */
public final class SetGlobalAction implements OutcomeAction {
   private final String name;
   private final PlayerVars.Op op;
   private final String value;
   private final List<CommandParameter> parameters;

   public SetGlobalAction(String name, PlayerVars.Op op, String value, List<CommandParameter> parameters) {
      this.name = name;
      this.op = op;
      this.value = value;
      this.parameters = List.copyOf(parameters);
   }

   public String name() {
      return this.name;
   }

   public PlayerVars.Op op() {
      return this.op;
   }

   @Override
   public CompletionStage<ActionOutcome> runWithOutcome(ExecutionContext context) {
      PlayerVars.Change change = Globals.all().change(this.name, this.op, this.value == null ? null : context.fill(this.value, this.parameters));
      return CompletableFuture.completedFuture(change.ok() ? ActionOutcome.success() : ActionOutcome.failure(change.reason()));
   }
}
