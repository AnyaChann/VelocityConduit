import com.velocitypowered.api.event.player.PlayerClientBrandEvent;
import com.velocitypowered.api.event.player.ServerPreConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyPreShutdownEvent;
import com.velocitypowered.api.event.proxy.ProxyReloadEvent;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.AuthCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.BrandListener;
import com.bachcter.velocityconduit.triggers.LifecycleListener;
import com.bachcter.velocityconduit.triggers.ShutdownListener;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerListener;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M17i: what Velocity offers, brought in. Logins from three sources (VeloAuth, the console command, online mode) with
 * one login per source per visit; server_connect that can stop a move; brand_received; proxy_start / proxy_reload /
 * proxy_shutdown. Real Velocity events through the real listeners and TriggerManager; only players and the proxy are
 * recording fakes.
 */
public final class M17ICheck {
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

   private static final ActionSequence.Scheduler NOW = (delay, task) -> task.run();

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M17ICheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, String server, boolean onlineMode, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M17ICheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "isActive": return Boolean.TRUE;
            case "isOnlineMode": return onlineMode;
            case "hasPermission": return Boolean.FALSE;
            case "getCurrentServer": return server == null ? Optional.empty() : Optional.of(on(server));
            case "getClientBrand": return "fabric";
            case "sendMessage":
               if (args != null && args.length > 0 && args[0] instanceof Component component) {
                  received.add(PlainTextComponentSerializer.plainText().serialize(component));
               }
               return null;
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            case "toString": return "FakePlayer[" + name + "]";
            default:
               Class<?> type = method.getReturnType();
               if (type == boolean.class) return false;
               if (type == int.class || type == long.class) return 0;
               if (type == Optional.class) return Optional.empty();
               return null;
         }
      });
   }

   private static RegisteredServer server(String name) {
      ServerInfo info = new ServerInfo(name, new InetSocketAddress("127.0.0.1", 25570));
      return (RegisteredServer) Proxy.newProxyInstance(M17ICheck.class.getClassLoader(), new Class<?>[] {RegisteredServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getServerInfo" -> info;
         case "hashCode" -> System.identityHashCode(p);
         case "equals" -> p == a[0];
         default -> null;
      });
   }

   private static TriggerSet triggers(String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries().toString());
      }

      return set;
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m17i");
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), NOW, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(triggers(
         "triggers:",
         "  login-external:",
         "    on: external_auth_success",
         "    actions:",
         "      - type: message",
         "        message: \"external %auth_method%\"",
         "  login-veloauth:",
         "    on: veloauth_auth_success",
         "    actions:",
         "      - type: message",
         "        message: \"veloauth %auth_method%\"",
         "  login-premium:",
         "    on: online_mode_auth_success",
         "    actions:",
         "      - type: message",
         "        message: \"premium-event %auth_method%\"",
         "  vip-only:",
         "    on: server_connect",
         "    to: vip",
         "    cancel: true",
         "    actions:",
         "      - type: message",
         "        message: \"no %target_server% from %previous_server%\"",
         "  watch-moves:",
         "    on: server_connect",
         "    actions:",
         "      - type: message",
         "        message: \"moving to %target_server%\"",
         "  brand:",
         "    on: brand_received",
         "    conditions:",
         "      - client_brand: fabric",
         "    actions:",
         "      - type: message",
         "        message: \"brand ok\"",
         "  reloaded:",
         "    on: proxy_reload",
         "    actions:",
         "      - type: broadcast",
         "        message: \"reloaded\"",
         "  shutting:",
         "    on: proxy_shutdown",
         "    actions:",
         "      - type: broadcast",
         "        message: \"bye all\"",
         "  started:",
         "    on: proxy_start",
         "    actions:",
         "      - type: broadcast",
         "        message: \"up %trigger%\""));

      section("logins: one event per source, each once per visit");
      List<String> got = new CopyOnWriteArrayList<>();
      Player alex = player("Alex", "lobby", false, got);
      ConsoleCommandSource console = (ConsoleCommandSource) Proxy.newProxyInstance(M17ICheck.class.getClassLoader(), new Class<?>[] {ConsoleCommandSource.class}, (p, m, a) -> {
         if (m.getName().equals("hasPermission")) return true;
         Class<?> type = m.getReturnType();
         return type == boolean.class ? false : null;
      });
      ProxyServer proxy = (ProxyServer) Proxy.newProxyInstance(M17ICheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getPlayer" -> a[0] instanceof String name && name.equalsIgnoreCase("Alex") ? Optional.of(alex) : Optional.empty();
         case "getAllPlayers" -> List.of(alex);
         case "getPlayerCount" -> 1;
         default -> null;
      });
      AuthCommand command = new AuthCommand(proxy, manager);
      check(command.run(console, "Alex", "nlogin", null) == 1 && got.contains("external nlogin"), "the console command starts external_auth_success with the method it names");
      command.run(console, "Alex", "nlogin", null);
      check(got.stream().filter(line -> line.startsWith("external ")).count() == 1, "a second report in the same visit from the same source starts nothing");
      manager.authenticated(alex, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", null);
      manager.authenticated(alex, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", null);
      check(got.stream().filter(line -> line.startsWith("veloauth ")).count() == 1 && got.stream().filter(line -> line.startsWith("external ")).count() == 1
            && got.stream().noneMatch(line -> line.startsWith("premium-event")),
         "each source counts once per visit on its own: VeloAuth's report runs only its own event, beside the command's");
      CommandSource notConsole = alex;
      check(command.run(notConsole, "Alex", "x", null) == 0, "a player cannot report a login, only the console");
      check(command.run(console, "Nobody", "x", null) == 0 && command.run(console, "Alex", "bad method!", null) == 0, "an offline player or a bad method name is refused");
      manager.disconnected(alex);
      got.clear();
      check(command.run(console, "alex", null, null) == 1 && got.contains("external external"), "after a new visit it counts again; without a method it is external");
      manager.disconnected(alex);

      List<String> premiumGot = new CopyOnWriteArrayList<>();
      Player premium = player("Steve", "lobby", true, premiumGot);
      Player offline = player("Bea", "lobby", false, new CopyOnWriteArrayList<>());
      manager.connected(premium, null);
      check(premiumGot.stream().noneMatch(line -> line.startsWith("premium-event")), "online mode does not count as a login unless online-mode-auth is on");
      manager.disconnected(premium);
      premiumGot.clear();
      manager.onlineModeAuth(() -> true);
      manager.connected(premium, null);
      List<String> offlineGot = new CopyOnWriteArrayList<>();
      Player offlineWatched = player("Cy", "lobby", false, offlineGot);
      manager.connected(offlineWatched, null);
      check(premiumGot.contains("premium-event premium") && offlineGot.stream().noneMatch(line -> line.startsWith("premium-event")), "with online-mode-auth an online-mode player's join is a premium login; an offline player waits for their login plugin");
      manager.onlineModeAuth(null);

      Problems settings = new Problems();
      YamlDocument config = YamlDocument.create(new ByteArrayInputStream("integrations:\n  online-mode-auth: true\n".getBytes(StandardCharsets.UTF_8)));
      Problems wrong = new Problems();
      YamlDocument wrongConfig = YamlDocument.create(new ByteArrayInputStream("integrations:\n  online-mode-auth: maybe\n".getBytes(StandardCharsets.UTF_8)));
      check(IntegrationSettings.parse(config, settings, java.util.Set.of("veloauth")).onlineModeAuth() && settings.warnings() == 0
            && !IntegrationSettings.parse(wrongConfig, wrong, java.util.Set.of("veloauth")).onlineModeAuth() && wrong.warnings() == 1
            && !IntegrationSettings.DEFAULTS.onlineModeAuth(), "integrations.online-mode-auth: true; anything else warns; off by default");
      check(RegistrySet.builtIns().build().events().find("online_mode_auth_success").requires().isEmpty()
            && RegistrySet.builtIns().build().events().find("external_auth_success").requires().isEmpty(), "the proxy's and the command's login events need no integration");
      check("veloauth".equals(RegistrySet.builtIns().build().events().find("veloauth_auth_success").requires()), "VeloAuth's login event needs VeloAuth");
      check(RegistrySet.builtIns().build().events().find("auth_success") == null
            && com.bachcter.velocityconduit.triggers.TriggerEventRegistry.replacedBy("auth_success").size() == 3, "auth_success is gone and names its three replacements");

      section("server_connect: before a move, and it can stop it");
      TriggerListener listener = new TriggerListener(manager);
      List<String> moving = new CopyOnWriteArrayList<>();
      Player mover = player("Dan", "lobby", false, moving);
      ServerPreConnectEvent toVip = new ServerPreConnectEvent(mover, server("vip"), server("lobby"));
      listener.onServerPreConnect(toVip);
      check(!toVip.getResult().isAllowed() && moving.contains("no vip from lobby") && moving.contains("moving to vip"),
         "a move to vip is stopped by the trigger with cancel: true, and both triggers see %target_server% and %previous_server%");
      moving.clear();
      ServerPreConnectEvent toSurvival = new ServerPreConnectEvent(mover, server("survival"), server("lobby"));
      listener.onServerPreConnect(toSurvival);
      check(toSurvival.getResult().isAllowed() && moving.equals(List.of("moving to survival")), "to: vip leaves other moves alone");
      moving.clear();
      ServerPreConnectEvent first = new ServerPreConnectEvent(mover, server("vip"));
      listener.onServerPreConnect(first);
      check(first.getResult().isAllowed() && moving.isEmpty(), "the first server of a visit is never stopped and starts nothing");
      Problems loading = new Problems();
      YamlDocument warnDoc = YamlDocument.create(new ByteArrayInputStream("triggers:\n  t:\n    on: join\n    cancel: true\n    actions:\n      - type: message\n        message: hi\n".getBytes(StandardCharsets.UTF_8)));
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/t.yml", warnDoc.getSection("triggers"))), loading, ChainSettings.DEFAULTS);
      check(loading.entries().stream().anyMatch(e -> e.toString().contains("on: command or on: server_connect")), "cancel on an event that cannot be stopped warns");

      section("brand_received and the proxy's own events");
      List<String> branded = new CopyOnWriteArrayList<>();
      new BrandListener(manager).onBrand(new PlayerClientBrandEvent(player("Eve", "lobby", false, branded), "fabric"));
      check(branded.contains("brand ok"), "a real PlayerClientBrandEvent runs brand_received; client_brand is known by then");

      VelocityConduit plugin = new VelocityConduit();
      java.lang.reflect.Field field = VelocityConduit.class.getDeclaredField("proxy");
      field.setAccessible(true);
      field.set(plugin, proxy);
      VelocityConduit previous = VelocityConduit.instance;
      VelocityConduit.instance = plugin;
      try {
         got.clear();
         LifecycleListener lifecycle = new LifecycleListener(manager, () -> 1);
         lifecycle.onReload(new ProxyReloadEvent());
         boolean preShutdown = hasClass("com.velocitypowered.api.event.proxy.ProxyPreShutdownEvent");
         if (preShutdown) {
            preShutdown(manager);
         }
         manager.proxyEvent(TriggerType.PROXY_START, 1, Map.of());
         check(got.contains("reloaded") && got.contains("bye all") == preShutdown && got.contains("up proxy_start"),
            preShutdown ? "real ProxyReloadEvent and ProxyPreShutdownEvent, and the plugin's own start, run their proxy-wide triggers"
               : "without ProxyPreShutdownEvent (Velocity 3.3.0), ProxyReloadEvent and the plugin's own start still run their triggers");
         // Velocity reads every method's event type when it registers a listener: proxy_reload and proxy_shutdown live
         // in listeners of their own, so a Velocity without ProxyPreShutdownEvent only refuses the shutdown one.
         check(readable(LifecycleListener.class), "the proxy_reload listener registers on this Velocity");
         check(readable(ShutdownListener.class) == preShutdown, preShutdown ? "the proxy_shutdown listener registers on this Velocity"
            : "the proxy_shutdown listener is the only one this Velocity refuses");
         got.clear();
         manager.tick(List.of(), System.currentTimeMillis() + 3_600_000L);
         check(got.isEmpty(), "the proxy clock runs none of them");
      } finally {
         VelocityConduit.instance = previous;
      }

      store.close();
      System.out.println();
      System.out.println("M17ICheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static boolean hasClass(String name) {
      try {
         Class.forName(name, false, M17ICheck.class.getClassLoader());
         return true;
      } catch (ClassNotFoundException missing) {
         return false;
      }
   }

   /** What Velocity's event manager does first when it registers a listener: read its methods and their types. */
   private static boolean readable(Class<?> listener) {
      try {
         for (java.lang.reflect.Method method : listener.getDeclaredMethods()) {
            method.getParameterTypes();
         }
         return true;
      } catch (LinkageError missing) {
         return false;
      }
   }

   /** Only called where ProxyPreShutdownEvent exists (Velocity 3.4.0 and newer). */
   private static void preShutdown(TriggerManager manager) {
      new ShutdownListener(manager, () -> 1).onPreShutdown(new ProxyPreShutdownEvent());
   }
}
