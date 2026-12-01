package com.bachcter.velocityconduit.integration;

import java.util.Set;

/**
 * M33e: what {@link MaintenanceIntegration} asks kennytv's Maintenance, in plain Java types, so the integration itself
 * never names a Maintenance class. {@link MaintenanceHook} implements it against Maintenance's API.
 */
interface MaintenanceAccess {
   /** Whether the whole network is in maintenance. */
   boolean enabled();

   /** Whether the named backend server is in maintenance (Maintenance's per-server mode). */
   boolean serverInMaintenance(String server);

   /** The servers in maintenance, as Maintenance names them. */
   Set<String> maintenanceServers();

   /** Hears maintenance turned on or off, for the network and for one server. */
   void listen(Changes changes);

   /** Stops passing changes on (Maintenance has no way to remove a listener). */
   void close();

   interface Changes {
      void network(boolean enabled);

      void server(String server, boolean enabled);
   }
}
