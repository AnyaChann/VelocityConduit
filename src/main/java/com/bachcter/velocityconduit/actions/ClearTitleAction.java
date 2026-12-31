package com.bachcter.velocityconduit.actions;

import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.animation.LineSettings.Place;
import com.velocitypowered.api.proxy.Player;

/**
 * M17F: removes the title the player sees now. With {@code reset: true} it also forgets the fade times a previous
 * title set, so the next title uses the client's defaults.
 */
public final class ClearTitleAction implements VisibleAction {
   private final boolean reset;

   public ClearTitleAction(boolean reset) {
      this.reset = reset;
   }

   public boolean reset() {
      return this.reset;
   }

   @Override
   public void run(ExecutionContext context) {
      Player player = context.receiver();
      if (player == null) {
         return;
      }

      Animations.all().plain(player, Place.TITLE, 0L);
      if (this.reset) {
         player.resetTitle();
      } else {
         player.clearTitle();
      }
   }

   @Override
   public Runnable show(ExecutionContext context) {
      this.run(context);
      return null;
   }
}
