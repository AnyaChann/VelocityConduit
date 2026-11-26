package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyReloadEvent;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * M17i: the proxy reloading its configuration. Kept apart from {@link TriggerListener} and from
 * {@link ShutdownListener}: on a Velocity without one of these events only that listener fails to register (Velocity
 * reads every method's event type when it registers a listener). ({@code proxy_start} is run by the plugin itself once
 * it is ready, because its own start happens inside the proxy's start event.)
 */
public final class LifecycleListener {
   private final TriggerManager manager;
   private final IntSupplier onlinePlayers;

   public LifecycleListener(TriggerManager manager, IntSupplier onlinePlayers) {
      this.manager = manager;
      this.onlinePlayers = onlinePlayers;
   }

   @Subscribe
   public void onReload(ProxyReloadEvent event) {
      this.manager.proxyEvent(TriggerType.PROXY_RELOAD, this.onlinePlayers.getAsInt(), Map.of());
   }
}
