package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.CookieReceiveEvent;

/** M43e: a game says what a cookie holds. An answer to our own question stays here: the server behind has not asked for it. */
public final class CookieListener {
   private final TriggerManager manager;

   public CookieListener(TriggerManager manager) {
      this.manager = manager;
   }

   @Subscribe
   public void onCookie(CookieReceiveEvent event) {
      if (this.manager.cookie(event.getPlayer(), event.getOriginalKey().asString(), event.getOriginalData())) {
         event.setResult(CookieReceiveEvent.ForwardResult.handled());
      }
   }
}
