package com.bachcter.velocityconduit.actions;

/** M43d: takes the boss bars away that VelocityConduit shows the player, those of animations too. */
public final class ClearBossbarAction implements VisibleAction {
   @Override
   public void run(ExecutionContext context) {
      ShownBars.clear(context.receiver());
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
