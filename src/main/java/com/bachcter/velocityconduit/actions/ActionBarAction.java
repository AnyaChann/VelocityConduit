package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.types.CommandParameter;
import java.util.List;

/** Shows a single line above the hotbar. */
public final class ActionBarAction implements VisibleAction {
   private final String message;
   private final List<CommandParameter> parameters;

   public ActionBarAction(String message, List<CommandParameter> parameters) {
      this.message = message;
      this.parameters = parameters;
   }

   @Override
   public void run(ExecutionContext context) {
      Animations.all().plainBar(context.receiver());
      context.receiver().sendActionBar(context.shown(this.message, this.parameters));
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return () -> context.receiver().sendActionBar(net.kyori.adventure.text.Component.empty());
   }

   @Override
   public long shownMillis() {
      return Animations.BAR_SHOWN;
   }
}