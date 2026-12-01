package com.bachcter.velocityconduit.integration;

import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.ProxyCondition;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.plugin.PluginContainer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * M33e: kennytv's Maintenance. Proxy events when maintenance starts or ends (for the network and for one server),
 * conditions on both for players and for proxy-wide triggers, and two placeholders. Read-only: starting maintenance
 * stays Maintenance's own command.
 */
public final class MaintenanceIntegration extends PluginApiIntegration {
   public static final String ID = "maintenance";
   static final String ENABLED = "maintenance_enabled";
   /** The events' value: on or off (a value may not share a placeholder's name). */
   static final String STATE = "maintenance_state";
   static final String SERVER = "maintenance_server";

   private volatile MaintenanceAccess access;

   public MaintenanceIntegration() {
      super(ID, "Maintenance", "maintenance");
   }

   @Override
   protected String connect(Context context, PluginContainer container) {
      try {
         this.access = MaintenanceHook.connect();
         return null;
      } catch (IllegalStateException e) {
         return Messages.server("log.integration.plugin.apiNotReady");
      }
   }

   @Override
   protected void listen(Context context, Services services) {
      MaintenanceAccess maintenance = this.access;
      if (maintenance == null) {
         return;
      }

      maintenance.listen(new MaintenanceAccess.Changes() {
         @Override
         public void network(boolean enabled) {
            services.events().proxy(TriggerType.MAINTENANCE_CHANGED, Map.of(STATE, enabled ? "on" : "off"));
         }

         @Override
         public void server(String server, boolean enabled) {
            services.events().proxy(TriggerType.MAINTENANCE_SERVER_CHANGED, Map.of(SERVER, server == null ? "" : server, STATE, enabled ? "on" : "off"));
         }
      });
   }

   @Override
   public void stop() {
      MaintenanceAccess maintenance = this.access;
      if (maintenance != null) {
         maintenance.close();
      }
   }

   /** Whether the network is in maintenance; null when that cannot be known (not active, or Maintenance failed). */
   private Boolean enabled() {
      MaintenanceAccess maintenance = this.access;
      return maintenance == null ? null : this.guarded(maintenance::enabled, null);
   }

   private boolean anyInMaintenance(List<String> servers) {
      MaintenanceAccess maintenance = this.access;
      return maintenance != null && this.guarded(() -> servers.stream().anyMatch(maintenance::serverInMaintenance), false);
   }

   @Override
   public List<PlaceholderRegistry.Entry> placeholders() {
      return List.of(
         new PlaceholderRegistry.Entry(ENABLED, PlaceholderRegistry.Scope.PROXY, "true while the network is in maintenance (Maintenance), false otherwise",
            player -> {
               Boolean on = this.enabled();
               return on == null ? "" : String.valueOf(on);
            })
            .withExample("message: \"Maintenance: %maintenance_enabled%\""),
         new PlaceholderRegistry.Entry("maintenance_servers", PlaceholderRegistry.Scope.PROXY, "the backend servers in maintenance (Maintenance), separated by commas",
            player -> {
               MaintenanceAccess maintenance = this.access;
               return maintenance == null ? "" : this.guarded(() -> String.join(", ", new TreeSet<>(maintenance.maintenanceServers())), "");
            })
            .withExample("message: \"Closed for maintenance: %maintenance_servers%\""));
   }

   @Override
   public List<TriggerEventRegistry.Event> events() {
      return List.of(
         TriggerEventRegistry.Event.of("maintenance_changed", TriggerType.MAINTENANCE_CHANGED, TriggerEventRegistry.ExecutionContext.PROXY,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("Maintenance starts or ends", "When Maintenance turns maintenance mode on or off for the whole network. %maintenance_state% is on or off. Runs once for the proxy. Needs Maintenance.", "The network")
            .from("Maintenance")
            .needing(ID)
            .withExample("maintenance-notice:\n  on: maintenance_changed\n  actions:\n    - type: broadcast\n      message: \"<yellow>Maintenance is now %maintenance_state%\"")
            .providing(STATE),
         TriggerEventRegistry.Event.of("maintenance_server_changed", TriggerType.MAINTENANCE_SERVER_CHANGED, TriggerEventRegistry.ExecutionContext.PROXY,
               TriggerEventRegistry.Capability.EVENT_SOURCE)
            .shown("A server's maintenance starts or ends", "When Maintenance turns maintenance on or off for one backend server. %maintenance_server% is the server, %maintenance_state% on or off. Runs once for the proxy. Needs Maintenance.", "The network")
            .from("Maintenance")
            .needing(ID)
            .withExample("server-closed:\n  on: maintenance_server_changed\n  actions:\n    - type: broadcast\n      message: \"<gray>Maintenance on %maintenance_server% is now %maintenance_state%\"")
            .providing(SERVER, STATE));
   }

   /** true or false (a quoted "true" too); null after reporting the error. */
   private static Boolean flag(String id, Object value, String at, Problems problems) {
      Boolean expected = value instanceof Boolean flag ? flag
         : value instanceof String text && (text.equalsIgnoreCase("true") || text.equalsIgnoreCase("false")) ? Boolean.valueOf(text) : null;
      if (expected == null) {
         problems.error(at, Text.of("diag.integrations.flagValue", "condition", id));
      }

      return expected;
   }

   /** One server name or a list; null after reporting the error. */
   private static List<String> servers(String id, Object value, String at, Problems problems) {
      List<String> names = new ArrayList<>();
      for (Object item : value instanceof List<?> list ? list : value == null ? List.of() : List.of(value)) {
         String name = item instanceof List<?> || item instanceof Map<?, ?> ? "" : String.valueOf(item).trim();
         if (name.isEmpty()) {
            problems.error(at, Text.of("diag.addon.conditionTexts", "condition", id));
            return null;
         }

         names.add(name);
      }

      if (names.isEmpty()) {
         problems.error(at, Text.of("diag.addon.conditionTexts", "condition", id));
         return null;
      }

      return List.copyOf(names);
   }

   private ConditionRegistry.Leaf maintenanceLeaf(ConditionRegistry.Scope scope) {
      ConditionRegistry.Leaf leaf = new ConditionRegistry.Leaf("maintenance", scope, ConditionRegistry.ValueKind.BOOLEAN, Boolean.TRUE,
         "the whole network is in maintenance (Maintenance); false checks that it is not", List.of());
      leaf = scope == ConditionRegistry.Scope.PLAYER
         ? leaf.checkedBy((ConditionRegistry.PlayerHandler)(value, at, problems) -> {
            Boolean wanted = flag("maintenance", value, at, problems);
            return wanted == null ? null : context -> wanted.equals(this.enabled());
         }, ConditionRegistry.Fact.PLUGIN)
         : leaf.checkedBy((ConditionRegistry.ProxyHandler)(value, at, problems) -> {
            Boolean wanted = flag("maintenance", value, at, problems);
            return wanted == null ? null : (ProxyCondition)context -> wanted.equals(this.enabled());
         }, ConditionRegistry.Fact.PLUGIN);
      return leaf.needing(ID).withExample(scope == ConditionRegistry.Scope.PLAYER
         ? "conditions:\n  - maintenance: false"
         : "proxy_conditions:\n  - maintenance: true");
   }

   private ConditionRegistry.Leaf serverLeaf(ConditionRegistry.Scope scope) {
      ConditionRegistry.Leaf leaf = new ConditionRegistry.Leaf("maintenance_server", scope, ConditionRegistry.ValueKind.TEXT_OR_LIST, "",
         "the backend server (or any server of a list) is in maintenance (Maintenance)", List.of());
      leaf = scope == ConditionRegistry.Scope.PLAYER
         ? leaf.checkedBy((ConditionRegistry.PlayerHandler)(value, at, problems) -> {
            List<String> names = servers("maintenance_server", value, at, problems);
            return names == null ? null : context -> this.anyInMaintenance(names);
         }, ConditionRegistry.Fact.PLUGIN)
         : leaf.checkedBy((ConditionRegistry.ProxyHandler)(value, at, problems) -> {
            List<String> names = servers("maintenance_server", value, at, problems);
            return names == null ? null : (ProxyCondition)context -> this.anyInMaintenance(names);
         }, ConditionRegistry.Fact.PLUGIN);
      return leaf.needing(ID).withExample(scope == ConditionRegistry.Scope.PLAYER
         ? "conditions:\n  - maintenance_server: survival"
         : "proxy_conditions:\n  - maintenance_server: [survival, creative]");
   }

   @Override
   public List<LabelledLeaf> conditions() {
      return List.of(
         new LabelledLeaf(this.maintenanceLeaf(ConditionRegistry.Scope.PLAYER), "network is in maintenance", "network is not in maintenance"),
         new LabelledLeaf(this.maintenanceLeaf(ConditionRegistry.Scope.PROXY), "network is in maintenance", "network is not in maintenance"),
         new LabelledLeaf(this.serverLeaf(ConditionRegistry.Scope.PLAYER), "server is in maintenance", "server is not in maintenance"),
         new LabelledLeaf(this.serverLeaf(ConditionRegistry.Scope.PROXY), "server is in maintenance", "server is not in maintenance"));
   }
}
