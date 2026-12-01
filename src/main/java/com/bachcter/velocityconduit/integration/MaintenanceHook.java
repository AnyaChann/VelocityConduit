package com.bachcter.velocityconduit.integration;

import eu.kennytv.maintenance.api.Maintenance;
import eu.kennytv.maintenance.api.MaintenanceProvider;
import eu.kennytv.maintenance.api.event.MaintenanceChangedEvent;
import eu.kennytv.maintenance.api.event.manager.EventListener;
import eu.kennytv.maintenance.api.event.proxy.ServerMaintenanceChangedEvent;
import eu.kennytv.maintenance.api.proxy.MaintenanceProxy;
import eu.kennytv.maintenance.api.proxy.Server;
import java.util.Set;

/**
 * M33e: the only class that names Maintenance's API (maintenance-api-proxy 5.0.0, provided by Maintenance at run time).
 * Loaded only after Maintenance was found, by {@link MaintenanceIntegration}.
 */
final class MaintenanceHook implements MaintenanceAccess {
   private final Maintenance api;
   private volatile boolean closed;

   MaintenanceHook(Maintenance api) {
      this.api = api;
   }

   /** Maintenance's API; throws IllegalStateException while Maintenance has not loaded yet. */
   static MaintenanceAccess connect() {
      Maintenance api = MaintenanceProvider.get();
      if (api == null) {
         throw new IllegalStateException("MaintenanceProvider.get() is null");
      }

      return new MaintenanceHook(api);
   }

   @Override
   public boolean enabled() {
      return this.api.isMaintenance();
   }

   @Override
   public boolean serverInMaintenance(String server) {
      if (!(this.api instanceof MaintenanceProxy proxy) || server == null || server.isBlank()) {
         return false;
      }

      Server found = proxy.getServer(server.trim());
      return found != null && proxy.isMaintenance(found);
   }

   @Override
   public Set<String> maintenanceServers() {
      return this.api instanceof MaintenanceProxy proxy ? proxy.getMaintenanceServers() : Set.of();
   }

   @Override
   public void listen(Changes changes) {
      this.api.getEventManager().registerListener(new EventListener<MaintenanceChangedEvent>() {
         @Override
         public void onEvent(MaintenanceChangedEvent event) {
            if (!MaintenanceHook.this.closed) {
               changes.network(event.isMaintenance());
            }
         }
      }, MaintenanceChangedEvent.class);
      this.api.getEventManager().registerListener(new EventListener<ServerMaintenanceChangedEvent>() {
         @Override
         public void onEvent(ServerMaintenanceChangedEvent event) {
            if (!MaintenanceHook.this.closed && event.getServer() != null) {
               changes.server(event.getServer().getName(), event.isMaintenance());
            }
         }
      }, ServerMaintenanceChangedEvent.class);
   }

   @Override
   public void close() {
      this.closed = true;
   }
}
