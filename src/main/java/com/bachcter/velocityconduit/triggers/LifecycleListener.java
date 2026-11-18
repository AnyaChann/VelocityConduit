package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyPreShutdownEvent;
import com.velocitypowered.api.event.proxy.ProxyReloadEvent;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * M17i: the proxy reloading its configuration and about to shut down. Kept apart from {@link TriggerListener}: on a
 * Velocity without these events only this listener fails to register. ({@code proxy_start} is run by the plugin itself
 * once it is ready, because its own start happens inside the proxy's start event.)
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

   @Subscribe
   public void onPreShutdown(ProxyPreShutdownEvent event) {
      this.manager.proxyEvent(TriggerType.PROXY_SHUTDOWN, this.onlinePlayers.getAsInt(), Map.of());
   }
}
