package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyPreShutdownEvent;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * M17i: the proxy about to shut down, while players are still connected. ProxyPreShutdownEvent arrived in Velocity
 * 3.4.0; on 3.3.0 this listener alone fails to register, so only {@code proxy_shutdown} triggers are lost there.
 */
public final class ShutdownListener {
   private final TriggerManager manager;
   private final IntSupplier onlinePlayers;

   public ShutdownListener(TriggerManager manager, IntSupplier onlinePlayers) {
      this.manager = manager;
      this.onlinePlayers = onlinePlayers;
   }

   @Subscribe
   public void onPreShutdown(ProxyPreShutdownEvent event) {
      this.manager.proxyEvent(TriggerType.PROXY_SHUTDOWN, this.onlinePlayers.getAsInt(), Map.of());
   }
}
