package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.PlayerClientBrandEvent;

/** M17i: a client reported its brand. Its own listener, so a Velocity without the event only loses brand_received. */
public final class BrandListener {
   private final TriggerManager manager;

   public BrandListener(TriggerManager manager) {
      this.manager = manager;
   }

   @Subscribe
   public void onBrand(PlayerClientBrandEvent event) {
      this.manager.brandReceived(event.getPlayer());
   }
}
