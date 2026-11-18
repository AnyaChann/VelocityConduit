import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.util.ProxyVersion;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandParameter;
import com.bachcter.velocityconduit.util.CommandValidator;
import com.bachcter.velocityconduit.util.Problems;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;

/** M16d.1: parameterised placeholders and the proxy's own facts. */
public final class M16dCheck {
   private static int checks;

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   private static <T> T fake(Class<T> type, java.lang.reflect.InvocationHandler handler) {
      return type.cast(Proxy.newProxyInstance(M16dCheck.class.getClassLoader(), new Class<?>[] {type}, handler));
   }

   public static void main(String[] args) throws Exception {
      parameterised();
      proxyFacts();
      System.out.println("M16dCheck: " + checks + " checks passed");
   }

   private static void parameterised() {
      PlaceholderRegistry registry = PlaceholderRegistry.builder()
         .add(PlaceholderRegistry.Entry.parameterised("lookup", PlaceholderRegistry.Scope.PROXY, "", (p, arg) -> "got-" + arg))
         .add(new PlaceholderRegistry.Entry("plain", PlaceholderRegistry.Scope.PROXY, "", p -> "P"))
         .build();
      check(registry.replace("%lookup:lobby%", null).equals("got-lobby"), "a parameterised placeholder receives its argument");
      check(registry.replace("%lookup:a.b-c_1%", null).equals("got-a.b-c_1"), "an argument may hold letters, digits, . - and _");
      check(registry.replace("%lookup% %plain:x%", null).equals("%lookup% %plain:x%"), "a missing argument, or an argument on a plain placeholder, leaves the text as written");
      check(registry.replace("%lookup:bad name% %lookup:a%b%", null).equals("%lookup:bad name% got-ab%"), "an argument with a space is not a placeholder; the next valid one still is");
      String longArg = "a".repeat(PlaceholderRegistry.MAX_ARGUMENT_LENGTH + 1);
      check(registry.replace("%lookup:" + longArg + "%", null).equals("%lookup:" + longArg + "%"), "an over-long argument is not a placeholder");
      StringBuilder many = new StringBuilder();
      for (int i = 0; i < PlaceholderRegistry.MAX_TOKENS + 10; i++) {
         many.append("%lookup:x").append(i).append('%');
      }
      check(registry.valuesIn(many.toString(), null).size() == PlaceholderRegistry.MAX_TOKENS, "one text resolves at most " + PlaceholderRegistry.MAX_TOKENS + " distinct tokens");
      List<PlaceholderRegistry.Reference> refs = PlaceholderRegistry.references("a %x% b %y:z% c %nope");
      check(refs.size() == 2 && refs.get(0).argument() == null && "z".equals(refs.get(1).argument()) && refs.get(1).name().equals("y"), "references() lists names and arguments");
   }

   private static void proxyFacts() throws Exception {
      Logger logger = fake(Logger.class, (p, m, a) -> m.getReturnType() == boolean.class ? Boolean.FALSE : null);
      RegisteredServer lobby = fake(RegisteredServer.class, (p, m, a) -> m.getName().equals("getPlayersConnected") ? List.of(1, 2, 3, 4) : null);
      RegisteredServer empty = fake(RegisteredServer.class, (p, m, a) -> m.getName().equals("getPlayersConnected") ? List.of() : null);
      PluginManager plugins = fake(PluginManager.class, (p, m, a) -> m.getName().equals("getPlugin") ? Optional.empty() : null);
      ProxyServer proxy = fake(ProxyServer.class, (p, m, a) -> switch (m.getName()) {
         case "getVersion" -> new ProxyVersion("Velocity", "Velocity Team", "3.4.0");
         case "getPluginManager" -> plugins;
         case "getAllServers" -> List.of(lobby, empty);
         case "getServer" -> Optional.ofNullable(Map.of("lobby", lobby, "empty", empty).get(a[0]));
         case "getPlayerCount" -> 4;
         default -> null;
      });

      VelocityConduit plugin = new VelocityConduit();
      Field proxyField = VelocityConduit.class.getDeclaredField("proxy");
      proxyField.setAccessible(true);
      proxyField.set(plugin, proxy);
      Field registries = VelocityConduit.class.getDeclaredField("registries");
      registries.setAccessible(true);

      IntegrationManager manager = IntegrationManager.builtIns(new Integration.Context(new Object(), proxy, logger), () -> IntegrationSettings.DEFAULTS);
      manager.discover();
      RegistrySet.Builder builder = RegistrySet.coreBuilder();
      manager.contribute(builder);
      RegistrySet set = builder.build();
      registries.set(plugin, set);
      VelocityConduit.instance = plugin;

      for (String name : List.of("proxy_server_count", "proxy_server_online", "proxy_client_brand", "proxy_client_version", "proxy_protocol", "proxy_virtual_host")) {
         check(set.placeholders().isKnown(name) && set.placeholders().find(name).requires().equals("proxy"), name + " is registered and belongs to the proxy integration");
      }
      check(set.placeholders().find("proxy_total_players").requires().isEmpty(), "the built-in %proxy_total_players% is untouched");

      Player steve = fake(Player.class, (p, m, a) -> switch (m.getName()) {
         case "getClientBrand" -> "fabric";
         case "getProtocolVersion" -> ProtocolVersion.getProtocolVersion(767);
         case "getVirtualHost" -> Optional.of(InetSocketAddress.createUnresolved("play.example.com", 25565));
         case "getUsername" -> "Steve";
         case "getUniqueId" -> new UUID(0, 1);
         default -> null;
      });
      Player bare = fake(Player.class, (p, m, a) -> switch (m.getName()) {
         case "getClientBrand" -> null;
         case "getProtocolVersion" -> ProtocolVersion.UNKNOWN;
         case "getVirtualHost" -> Optional.empty();
         default -> null;
      });
      List<CommandParameter> none = List.of();
      ExecutionContext context = ExecutionContext.of(steve);
      check(context.fill("%proxy_server_count%|%proxy_server_online:lobby%|%proxy_server_online:empty%|%proxy_server_online:nope%", none).equals("2|4|0|Unknown"),
         "server count, online players on a named server, an empty one, and an unknown name");
      check(context.fill("%proxy_client_brand%|%proxy_protocol%|%proxy_virtual_host%", none).equals("fabric|767|play.example.com"), "client brand, protocol number and virtual host");
      check(context.fill("%proxy_client_version%", none).equals(ProtocolVersion.getProtocolVersion(767).getMostRecentSupportedVersion()), "client version is the newest version the protocol covers");
      check(ExecutionContext.of(bare).fill("%proxy_client_brand%|%proxy_virtual_host%", none).equals("Unknown|Unknown"), "a missing brand or virtual host reads Unknown");
      check(ExecutionContext.forProxy(n -> "").fill("%proxy_server_online:lobby% %proxy_server_count% %proxy_client_brand%", none).equals("4 2 %proxy_client_brand%"),
         "with no player the server facts are filled and the player facts stay as written");
      check(manager.report("proxy").orElseThrow().errors() == 0, "no errors were counted");

      Problems unknown = new Problems();
      CommandValidator.warnUnknownPlaceholders("%proxy_server_online:lobby% %proxy_server_count% %proxy_server_online%", none, "message", "commands/x.yml > c", unknown);
      check(unknown.warnings() == 1 && unknown.entries().get(0).toString().contains("needs an argument"), "the validator accepts the new placeholders and warns about a missing argument only " + unknown.entries());
      Problems proxyTrigger = new Problems();
      CommandValidator.rejectPlayerPlaceholders("%proxy_server_online:lobby% %proxy_server_count% %proxy_client_brand% %proxy_protocol%", "message", "triggers/x.yml > t", proxyTrigger);
      check(proxyTrigger.errors() == 2, "a proxy-wide trigger may use the server facts but not the player facts " + proxyTrigger.entries());
      VelocityConduit.instance = null;
   }
}
