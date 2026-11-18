package com.bachcter.velocityconduit.triggers;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.server.ServerRegisteredEvent;
import com.velocitypowered.api.event.proxy.server.ServerUnregisteredEvent;
import java.util.function.IntSupplier;

/**
 * M17F.2: backend servers added to or removed from the proxy. Kept apart from {@link TriggerListener} because these
 * events are recent: on a Velocity without them only this listener fails to register, and the plugin says so once.
 */
public final class ServerEventsListener {
   private final TriggerManager manager;
   private final IntSupplier onlinePlayers;

   public ServerEventsListener(TriggerManager manager, IntSupplier onlinePlayers) {
      this.manager = manager;
      this.onlinePlayers = onlinePlayers;
   }

   @Subscribe
   public void onRegistered(ServerRegisteredEvent event) {
      this.manager.serverChanged(event.registeredServer().getServerInfo().getName(), true, this.onlinePlayers.getAsInt());
   }

   @Subscribe
   public void onUnregistered(ServerUnregisteredEvent event) {
      this.manager.serverChanged(event.unregisteredServer().getServerInfo().getName(), false, this.onlinePlayers.getAsInt());
   }
}
