import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.util.ProxyVersion;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * M16 follow-up: VeloAuth's login event and login-method condition are declared by the VeloAuth integration, not by the
 * core registries, and the production composition (core + contributions) is identical to the full built-in set.
 */
public final class M16VocabularyCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   private static <T> T fake(Class<T> type, java.lang.reflect.InvocationHandler handler) {
      return type.cast(Proxy.newProxyInstance(M16VocabularyCheck.class.getClassLoader(), new Class<?>[] {type}, handler));
   }

   public static void main(String[] args) throws Exception {
      RegistrySet core = RegistrySet.coreBuilder().build();
      RegistrySet full = RegistrySet.builtIns().build();

      // One login event per source: the proxy's and the command's are core, VeloAuth's belongs to the VeloAuth integration
      check(core.events().find("online_mode_auth_success") != null && core.events().find("online_mode_auth_success").requires().isEmpty()
            && core.events().find("external_auth_success") != null && core.events().find("external_auth_success").requires().isEmpty(),
         "the core event registry has the proxy's and the command's login events, needing no integration");
      check(core.events().find("veloauth_auth_success") == null, "VeloAuth's login event is not in the core registry");
      check(core.events().find("auth_success") == null, "the shared auth_success event is gone");
      check(core.conditions().find(ConditionRegistry.Scope.PLAYER, "auth_method") != null, "the core condition registry has auth_method");
      check(core.events().find("chain").capabilities().contains(TriggerEventRegistry.Capability.AUTH_METHOD_VALUE), "a chained trigger still carries the login method");
      check(full.events().find("veloauth_auth_success") != null && full.conditions().find(ConditionRegistry.Scope.PLAYER, "auth_method") != null, "builtIns() still offers both");

      ProxyServer proxy = fake(ProxyServer.class, (p, m, a) -> switch (m.getName()) {
         case "getVersion" -> new ProxyVersion("Velocity", "Velocity Team", "3.4.0");
         case "getPluginManager" -> fake(PluginManager.class, (pp, mm, aa) -> mm.getName().equals("getPlugin") ? Optional.empty() : null);
         default -> null;
      });
      IntegrationManager manager = IntegrationManager.builtIns(new Integration.Context(new Object(), proxy, null), () -> IntegrationSettings.DEFAULTS);
      manager.discover();
      RegistrySet.Builder builder = RegistrySet.coreBuilder();
      manager.contribute(builder);
      RegistrySet production = builder.build();
      check(manager.report("veloauth").orElseThrow().state() == IntegrationState.ABSENT, "VeloAuth is reported absent; its vocabulary is still declared");

      check(production.events().ids().equals(full.events().ids()), "production event ids and order equal the full set: " + production.events().ids());
      check(production.events().ids().indexOf("veloauth_auth_success") == production.events().ids().indexOf("disconnect") + 1, "VeloAuth's login event sits right after disconnect, where the login event always was");
      check(production.events().presentations().equals(full.events().presentations()), "event presentation (labels, groups, requires) is identical");
      check(production.events().capabilities().equals(full.events().capabilities()) && production.events().contexts().equals(full.events().contexts()), "event capabilities and contexts are identical");
      check(production.conditions().describe().equals(full.conditions().describe()), "condition vocabulary (order, labels, options, requires) is identical");
      List<String> leaves = production.conditions().leaves(ConditionRegistry.Scope.PLAYER).stream().map(ConditionRegistry.Leaf::id).collect(Collectors.toList());
      check(leaves.indexOf("auth_method") == leaves.indexOf("first_join") + 1, "auth_method sits right after first_join");
      check(production.placeholders().names().equals(full.placeholders().names()) || production.placeholders().names().containsAll(full.placeholders().names()),
         "the full set's placeholders are all there (the proxy integration adds its own)");

      // the same, with VeloAuth switched off: still declared, because definitions that use it must stay valid
      IntegrationManager off = IntegrationManager.builtIns(new Integration.Context(new Object(), proxy, null),
         () -> IntegrationSettings.disabling(java.util.Set.of("veloauth")));
      off.discover();
      RegistrySet.Builder offBuilder = RegistrySet.coreBuilder();
      off.contribute(offBuilder);
      check(offBuilder.build().events().find("veloauth_auth_success") != null, "with integrations.veloauth: off the event is still declared");
      System.out.println("M16VocabularyCheck: " + checks + " checks passed");
   }
}
