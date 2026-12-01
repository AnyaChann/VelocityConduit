import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.MaintenanceIntegration;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.ProxyCondition;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import eu.kennytv.maintenance.api.MaintenanceProvider;
import eu.kennytv.maintenance.api.event.MaintenanceChangedEvent;
import eu.kennytv.maintenance.api.event.manager.EventListener;
import eu.kennytv.maintenance.api.event.manager.MaintenanceEvent;
import eu.kennytv.maintenance.api.event.proxy.ServerMaintenanceChangedEvent;
import eu.kennytv.maintenance.api.proxy.MaintenanceProxy;
import eu.kennytv.maintenance.api.proxy.Server;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * M33e: kennytv's Maintenance with its real API (maintenance-api-proxy 5.0.0): a fake MaintenanceProxy set through
 * MaintenanceProvider as Maintenance does, its events delivered to the listeners the integration registered. No proxy.
 */
public final class M33eCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }

   private static void section(String name) {
      System.out.println("-- " + name);
   }

   private static final ClassLoader LOADER = M33eCheck.class.getClassLoader();

   @FunctionalInterface
   private interface Answer {
      Object answer(Object[] args) throws Exception;
   }

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, Map<String, Object> answers) {
      return (T)Proxy.newProxyInstance(LOADER, new Class<?>[] {type}, (p, m, a) -> {
         if (answers.containsKey(m.getName())) {
            Object answer = answers.get(m.getName());
            return answer instanceof Answer x ? x.answer(a) : answer;
         }

         return switch (m.getName()) {
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> m.getReturnType() == boolean.class ? Boolean.FALSE : null;
         };
      });
   }

   // ------------------------------------------------------------ a fake Maintenance

   private static boolean network;
   private static final Set<String> MAINTAINED = new LinkedHashSet<>();
   private static final Map<Class<?>, List<EventListener<?>>> LISTENERS = new HashMap<>();
   private static RuntimeException failing;

   private static Server server(String name) {
      return fake(Server.class, Map.of("getName", name, "isRegisteredServer", true));
   }

   private static MaintenanceProxy maintenance() {
      eu.kennytv.maintenance.api.event.manager.EventManager events = fake(eu.kennytv.maintenance.api.event.manager.EventManager.class, Map.of(
         "registerListener", (Answer)args -> {
            LISTENERS.computeIfAbsent((Class<?>)args[1], key -> new ArrayList<>()).add((EventListener<?>)args[0]);
            return null;
         }));
      return fake(MaintenanceProxy.class, Map.of(
         "isMaintenance", (Answer)args -> {
            if (failing != null) {
               throw failing;
            }
            return args == null || args.length == 0 ? network : MAINTAINED.contains(((Server)args[0]).getName());
         },
         "getServer", (Answer)args -> Set.of("survival", "creative", "lobby").contains((String)args[0]) ? server((String)args[0]) : null,
         "getMaintenanceServers", (Answer)args -> Set.copyOf(MAINTAINED),
         "getEventManager", events));
   }

   @SuppressWarnings({"unchecked", "rawtypes"})
   private static void publish(MaintenanceEvent event) {
      for (EventListener listener : LISTENERS.getOrDefault(event.getClass(), List.of())) {
         listener.onEvent(event);
      }
   }

   // ------------------------------------------------------------ a fake proxy

   private static Integration.Context context(boolean installed) {
      PluginDescription description = fake(PluginDescription.class, Map.of("getId", "maintenance", "getVersion", Optional.of("5.0.0")));
      PluginContainer container = fake(PluginContainer.class, Map.of("getDescription", description, "getInstance", Optional.of(new Object())));
      PluginManager plugins = fake(PluginManager.class, Map.of("getPlugin", (Answer)args -> installed && "maintenance".equals(args[0]) ? Optional.of(container) : Optional.empty()));
      ProxyServer proxy = fake(ProxyServer.class, Map.of("getPluginManager", plugins, "getEventManager", fake(EventManager.class, Map.of())));
      return new Integration.Context(new Object(), proxy, null);
   }

   private static RegistrySet registries(IntegrationManager manager) {
      RegistrySet.Builder builder = RegistrySet.coreBuilder();
      manager.contribute(builder);
      return builder.build();
   }

   private static boolean player(RegistrySet registries, String id, Object value) {
      Condition parsed = registries.conditions().find(ConditionRegistry.Scope.PLAYER, id).player().parse(value, "test", new Problems());
      return parsed != null && parsed.test(new ConditionContext("Alex", "lobby", null, false, node -> false, "", UUID.randomUUID()));
   }

   private static boolean proxy(RegistrySet registries, String id, Object value) {
      ProxyCondition parsed = registries.conditions().find(ConditionRegistry.Scope.PROXY, id).proxy().parse(value, "test", new Problems());
      return parsed != null && parsed.test(new ProxyConditionContext(3));
   }

   private static String placeholder(RegistrySet registries, String name) {
      return registries.placeholders().find(name).value((Player)null);
   }

   private static void provide(Object maintenance) throws Exception {
      java.lang.reflect.Field field = MaintenanceProvider.class.getDeclaredField("maintenance");
      field.setAccessible(true);
      field.set(null, maintenance);
   }

   public static void main(String[] args) throws Exception {
      section("the class that is loaded without Maintenance never names it");
      byte[] integrationClass;
      try (var in = LOADER.getResourceAsStream("com/bachcter/velocityconduit/integration/MaintenanceIntegration.class")) {
         integrationClass = in.readAllBytes();
      }
      check(!new String(integrationClass, StandardCharsets.ISO_8859_1).contains("eu/kennytv"), "MaintenanceIntegration has no reference to eu.kennytv (only MaintenanceHook does)");

      section("not installed, or not ready");
      IntegrationManager absent = new IntegrationManager(context(false), List.of(new MaintenanceIntegration()), Set.of());
      absent.discover();
      RegistrySet without = registries(absent);
      check(absent.report("maintenance").orElseThrow().state() == IntegrationState.ABSENT, "Maintenance missing: ABSENT");
      check(without.events().find("maintenance_changed") != null && without.events().find("maintenance_changed").context() == TriggerEventRegistry.ExecutionContext.PROXY
         && without.conditions().find(ConditionRegistry.Scope.PROXY, "maintenance") != null && without.placeholders().isKnown("maintenance_servers"),
         "its vocabulary is declared anyway; its events are proxy events, its conditions exist for proxy-wide triggers too");
      check(!player(without, "maintenance", true) && !player(without, "maintenance", false) && placeholder(without, "maintenance_enabled").isEmpty(),
         "while missing: maintenance: true or false are not met, placeholders empty");

      provide(null);
      IntegrationManager notReady = new IntegrationManager(context(true), List.of(new MaintenanceIntegration()), Set.of());
      notReady.discover();
      check(notReady.report("maintenance").orElseThrow().state() == IntegrationState.INCOMPATIBLE
         && notReady.report("maintenance").orElseThrow().reason().equals(Messages.server("log.integration.plugin.apiNotReady")), "MaintenanceProvider empty: INCOMPATIBLE, not ready");

      section("reading it");
      provide(maintenance());
      IntegrationManager manager = new IntegrationManager(context(true), List.of(new MaintenanceIntegration()), Set.of());
      manager.discover();
      List<String> heard = new ArrayList<>();
      manager.start(new Integration.Services((p, m, s) -> {
      }, new Integration.Events() {
         public void player(TriggerType type, Player player, Map<String, String> values) {
            heard.add(type.id + "|" + player.getUsername() + "|" + values);
         }

         public void proxy(TriggerType type, Map<String, String> values) {
            heard.add(type.id + "|proxy|" + new java.util.TreeMap<>(values));
         }
      }));
      RegistrySet registries = registries(manager);
      check(manager.isActive("maintenance"), "installed and set: ACTIVE");
      check(placeholder(registries, "maintenance_enabled").equals("false") && !player(registries, "maintenance", true)
         && player(registries, "maintenance", false) && proxy(registries, "maintenance", false), "no maintenance: %maintenance_enabled% false, maintenance: false met");
      network = true;
      MAINTAINED.addAll(List.of("survival", "creative"));
      check(placeholder(registries, "maintenance_enabled").equals("true") && player(registries, "maintenance", true) && proxy(registries, "maintenance", "true"),
         "maintenance on: true for players and for proxy-wide triggers");
      check(placeholder(registries, "maintenance_servers").equals("creative, survival"), "%maintenance_servers% lists them, sorted");
      check(player(registries, "maintenance_server", "survival") && proxy(registries, "maintenance_server", List.of("lobby", "creative"))
         && !player(registries, "maintenance_server", "lobby") && !player(registries, "maintenance_server", "nowhere"), "maintenance_server: a server or any of a list");
      Problems problems = new Problems();
      check(registries.conditions().find(ConditionRegistry.Scope.PLAYER, "maintenance").player().parse("soon", "here", problems) == null && problems.errors() == 1,
         "maintenance: soon is an error (true or false)");

      section("its events");
      publish(new MaintenanceChangedEvent(true));
      check(heard.equals(List.of("maintenance_changed|proxy|{maintenance_state=on}")), "maintenance turned on: maintenance_changed for the proxy " + heard);
      heard.clear();
      publish(new ServerMaintenanceChangedEvent(server("survival"), false));
      check(heard.equals(List.of("maintenance_server_changed|proxy|{maintenance_server=survival, maintenance_state=off}")),
         "one server's maintenance ended: maintenance_server_changed with the server " + heard);
      heard.clear();

      section("failures and switching off");
      failing = new IllegalStateException("broken");
      check(!player(registries, "maintenance", true) && !player(registries, "maintenance", false) && placeholder(registries, "maintenance_enabled").isEmpty(),
         "Maintenance throwing: neither true nor false is met, the placeholder is empty, never thrown on");
      check(manager.report("maintenance").orElseThrow().errors() >= 2, "and it is counted against the integration");
      failing = null;
      manager.stop();
      publish(new MaintenanceChangedEvent(false));
      check(heard.isEmpty(), "stopped: its listeners pass nothing on (Maintenance cannot remove them)");

      IntegrationManager off = new IntegrationManager(context(true), List.of(new MaintenanceIntegration()),
         () -> IntegrationSettings.disabling(Set.of("maintenance")), System::currentTimeMillis);
      off.discover();
      RegistrySet offRegistries = registries(off);
      check(off.report("maintenance").orElseThrow().state() == IntegrationState.DISABLED && !player(offRegistries, "maintenance", true)
         && placeholder(offRegistries, "maintenance_enabled").isEmpty(), "integrations.maintenance: off: DISABLED, nothing met, placeholders empty");
      RegistrySet full = RegistrySet.builtIns().build();
      check(full.events().find("maintenance_server_changed") != null && full.conditions().find(ConditionRegistry.Scope.PROXY, "maintenance_server") != null
         && full.placeholders().isKnown("maintenance_enabled") && IntegrationManager.CONFIGURABLE_IDS.contains("maintenance"),
         "the full vocabulary includes it, and config.yaml accepts integrations.maintenance");

      System.out.println("M33eCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
