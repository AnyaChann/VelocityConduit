import com.bachcter.velocityconduit.i18n.Messages;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.VeloAuthIntegration;
import com.bachcter.velocityconduit.integration.VeloAuthObserver;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.slf4j.Logger;

/**
 * M33a: VeloAuth as it is published (no login event) is followed through its auth server; the fork's event is still
 * preferred; anything else is incompatible. Fake VeloAuth builds are compiled into their own class loaders, as in
 * M16aCheck; no proxy.
 */
public final class M33aCheck {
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

   // ------------------------------------------------------------ fakes

   private static final ClassLoader LOADER = M33aCheck.class.getClassLoader();

   private static ProxyServer proxy(Map<String, PluginContainer> plugins, List<Object[]> registered) {
      EventManager events = (EventManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {EventManager.class}, (p, m, a) -> {
         if (m.getName().equals("register") && a.length == 3 && a[2] instanceof EventHandler) {
            registered.add(a);
         }
         return null;
      });
      PluginManager manager = (PluginManager)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginManager.class},
         (p, m, a) -> m.getName().equals("getPlugin") ? Optional.ofNullable(plugins.get((String)a[0])) : null);
      return (ProxyServer)Proxy.newProxyInstance(LOADER, new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getEventManager" -> events;
         case "getPluginManager" -> manager;
         default -> null;
      });
   }

   private static PluginContainer container(Object instance, String version) {
      PluginDescription description = (PluginDescription)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginDescription.class},
         (p, m, a) -> m.getName().equals("getVersion") ? Optional.ofNullable(version) : null);
      return (PluginContainer)Proxy.newProxyInstance(LOADER, new Class<?>[] {PluginContainer.class}, (p, m, a) -> switch (m.getName()) {
         case "getDescription" -> description;
         case "getInstance" -> Optional.ofNullable(instance);
         default -> null;
      });
   }

   private static Integration.Context context(Object veloAuth, List<Object[]> registered) {
      Logger quiet = (Logger)Proxy.newProxyInstance(LOADER, new Class<?>[] {Logger.class},
         (p, m, a) -> m.getReturnType() == boolean.class ? Boolean.FALSE : null);
      return new Integration.Context(new Object(), proxy(Map.of("veloauth", container(veloAuth, "1.6.1")), registered), quiet);
   }

   private static RegisteredServer server(String name) {
      ServerInfo info = new ServerInfo(name, InetSocketAddress.createUnresolved("localhost", 25565));
      return (RegisteredServer)Proxy.newProxyInstance(LOADER, new Class<?>[] {RegisteredServer.class},
         (p, m, a) -> switch (m.getName()) {
            case "getServerInfo" -> info;
            case "equals" -> p == a[0];
            case "hashCode" -> System.identityHashCode(p);
            default -> null;
         });
   }

   private static Player player(String name, boolean online, RegisteredServer on) {
      ServerConnection connection = on == null ? null : (ServerConnection)Proxy.newProxyInstance(LOADER, new Class<?>[] {ServerConnection.class},
         (p, m, a) -> m.getName().equals("getServer") ? on : null);
      return (Player)Proxy.newProxyInstance(LOADER, new Class<?>[] {Player.class}, (p, m, a) -> switch (m.getName()) {
         case "getUsername" -> name;
         case "isOnlineMode" -> online;
         case "getCurrentServer" -> Optional.ofNullable(connection);
         case "equals" -> p == a[0];
         case "hashCode" -> System.identityHashCode(p);
         default -> null;
      });
   }

   /** Compiles a fake VeloAuth (its main class plus the given extra files) into its own class loader; returns its instance. */
   private static Object veloAuth(Path out, String main, Map<String, String> files) throws Exception {
      Path src = out.resolve("src");
      List<String> paths = new ArrayList<>();
      Map<String, String> all = new LinkedHashMap<>(files);
      all.put("net/rafalohaki/veloauth/VeloAuth.java", main);
      for (Map.Entry<String, String> file : all.entrySet()) {
         Path path = src.resolve(file.getKey());
         Files.createDirectories(path.getParent());
         Files.writeString(path, file.getValue());
         paths.add(path.toString());
      }
      List<String> args = new ArrayList<>(List.of("-proc:none", "-nowarn", "-cp", System.getProperty("java.class.path"), "-d", out.toString()));
      args.addAll(paths);
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      int result = compiler.run(null, null, null, args.toArray(String[]::new));
      if (result != 0) {
         throw new IllegalStateException("the fake VeloAuth in " + out + " does not compile");
      }
      URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, LOADER);
      return loader.loadClass("net.rafalohaki.veloauth.VeloAuth").getConstructor().newInstance();
   }

   private static final String CONNECTION_MANAGER = """
      package net.rafalohaki.veloauth.connection;
      public class ConnectionManager {
        public static String fail = "";
        public boolean isAuthServer(com.velocitypowered.api.proxy.server.RegisteredServer server) {
          if (!fail.isEmpty()) throw new IllegalStateException(fail);
          return server.getServerInfo().getName().equals("auth");
        }
      }
      """;

   private static final String PUBLISHED = """
      package net.rafalohaki.veloauth;
      public class VeloAuth {
        public static boolean ready = true;
        private final net.rafalohaki.veloauth.connection.ConnectionManager connections = new net.rafalohaki.veloauth.connection.ConnectionManager();
        public net.rafalohaki.veloauth.connection.ConnectionManager getConnectionManager() { return ready ? connections : null; }
      }
      """;

   private static final String EVENT = """
      package net.rafalohaki.veloauth.api.event;
      public class PlayerAuthenticatedEvent {
        public com.velocitypowered.api.proxy.Player getPlayer() { return null; }
        public String getMethod() { return "login"; }
      }
      """;

   private static final String BAD_EVENT = """
      package net.rafalohaki.veloauth.api.event;
      public class PlayerAuthenticatedEvent { public String getMethod() { return "login"; } }
      """;

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m33a");

      section("which way VeloAuth is followed");
      Object published = veloAuth(dir.resolve("published"), PUBLISHED, Map.of("net/rafalohaki/veloauth/connection/ConnectionManager.java", CONNECTION_MANAGER));
      VeloAuthIntegration integration = new VeloAuthIntegration();
      Integration.Discovery found = integration.discover(context(published, new ArrayList<>()));
      check(found.state() == IntegrationState.ACTIVE && found.version().equals("1.6.1"), "VeloAuth as published (no login event): ACTIVE " + found);
      check(found.reason().equals(Messages.server("log.veloauth.byAuthServer")), "its report says it is followed through its auth server");

      Object fork = veloAuth(dir.resolve("fork"), PUBLISHED, Map.of(
         "net/rafalohaki/veloauth/connection/ConnectionManager.java", CONNECTION_MANAGER,
         "net/rafalohaki/veloauth/api/event/PlayerAuthenticatedEvent.java", EVENT));
      List<Object[]> forkRegistered = new ArrayList<>();
      IntegrationManager forkManager = new IntegrationManager(context(fork, forkRegistered), List.of(new VeloAuthIntegration()), Set.of());
      forkManager.discover();
      forkManager.start(new Integration.Services((player, method, server) -> {
      }));
      check(forkManager.report("veloauth").orElseThrow().reason().equals(Messages.server("log.veloauth.byEvent"))
         && forkRegistered.size() == 1 && ((Class<?>)forkRegistered.get(0)[1]).getName().endsWith("PlayerAuthenticatedEvent"),
         "a build with the login event: the event is preferred, and only it is listened to");

      Object badEventButManager = veloAuth(dir.resolve("bad-event"), PUBLISHED, Map.of(
         "net/rafalohaki/veloauth/connection/ConnectionManager.java", CONNECTION_MANAGER,
         "net/rafalohaki/veloauth/api/event/PlayerAuthenticatedEvent.java", BAD_EVENT));
      found = new VeloAuthIntegration().discover(context(badEventButManager, new ArrayList<>()));
      check(found.state() == IntegrationState.ACTIVE && found.reason().equals(Messages.server("log.veloauth.byAuthServer")),
         "an event of the wrong shape, but the auth server readable: followed through the auth server");

      Object neither = veloAuth(dir.resolve("neither"), "package net.rafalohaki.veloauth;\npublic class VeloAuth {}\n", Map.of());
      found = new VeloAuthIntegration().discover(context(neither, new ArrayList<>()));
      check(found.state() == IntegrationState.INCOMPATIBLE && found.reason().equals(Messages.server("log.veloauth.noEvent")),
         "neither an event nor getConnectionManager(): INCOMPATIBLE, saying so");

      Object wrongType = veloAuth(dir.resolve("wrong-type"), PUBLISHED, Map.of("net/rafalohaki/veloauth/connection/ConnectionManager.java", """
         package net.rafalohaki.veloauth.connection;
         public class ConnectionManager { public String isAuthServer(com.velocitypowered.api.proxy.server.RegisteredServer s) { return "yes"; } }
         """));
      check(new VeloAuthIntegration().discover(context(wrongType, new ArrayList<>())).state() == IntegrationState.INCOMPATIBLE,
         "isAuthServer that does not answer a boolean: INCOMPATIBLE, never guessed");

      Object hidden = veloAuth(dir.resolve("hidden"), PUBLISHED.replace("public class VeloAuth", "public class VeloAuth")
            .replace("public net.rafalohaki.veloauth.connection.ConnectionManager getConnectionManager()", "net.rafalohaki.veloauth.connection.ConnectionManager getConnectionManager()"),
         Map.of("net/rafalohaki/veloauth/connection/ConnectionManager.java", CONNECTION_MANAGER));
      check(new VeloAuthIntegration().discover(context(hidden, new ArrayList<>())).state() == IntegrationState.INCOMPATIBLE,
         "a getConnectionManager() that is not public is not used");

      section("a login is the first server that is not the auth server");
      List<Object[]> registered = new ArrayList<>();
      IntegrationManager manager = new IntegrationManager(context(published, registered), List.of(new VeloAuthIntegration()), Set.of());
      manager.discover();
      List<String> got = new ArrayList<>();
      manager.start(new Integration.Services((player, method, server) -> got.add(player.getUsername() + "|" + method + "|" + server)));
      check(manager.isActive("veloauth") && registered.size() == 1 && registered.get(0)[1] == ServerPostConnectEvent.class,
         "start listens to ServerPostConnectEvent only");
      @SuppressWarnings("unchecked")
      EventHandler<ServerPostConnectEvent> arrive = (EventHandler<ServerPostConnectEvent>)registered.get(0)[2];

      RegisteredServer auth = server("auth");
      RegisteredServer lobby = server("lobby");
      RegisteredServer survival = server("survival");
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, auth), null));
      check(got.isEmpty(), "arriving on the auth server is not a login");
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, lobby), auth));
      check(got.equals(List.of("Alex|offline|null")), "auth server, then lobby: logged in, offline (password, registration or session) " + got);
      got.clear();
      arrive.execute(new ServerPostConnectEvent(player("Notch", true, lobby), auth));
      check(got.equals(List.of("Notch|premium|null")), "an online-mode account through the auth server: premium " + got);
      got.clear();
      arrive.execute(new ServerPostConnectEvent(player("Notch", true, survival), null));
      check(got.equals(List.of("Notch|premium|null")), "an online-mode account that skipped the auth server: premium " + got);
      got.clear();
      arrive.execute(new ServerPostConnectEvent(player("Bedrock_Steve", false, lobby), null));
      check(got.equals(List.of("Bedrock_Steve|bedrock|null")), "not premium, straight to a backend (VeloAuth's Floodgate bypass): bedrock " + got);
      got.clear();
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, survival), lobby));
      check(got.equals(List.of("Alex|offline|null")), "every later arrival is reported too; TriggerManager keeps it to once per visit (M5Runtime) " + got);
      got.clear();
      arrive.execute(new ServerPostConnectEvent(player("Gone", false, null), auth));
      check(got.isEmpty() && manager.report("veloauth").orElseThrow().errors() == 0, "a player who is on no server any more: nothing, and no error");

      section("VeloAuth not answering");
      Class<?> connectionManager = published.getClass().getClassLoader().loadClass("net.rafalohaki.veloauth.connection.ConnectionManager");
      connectionManager.getField("fail").set(null, "boom");
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, lobby), auth));
      IntegrationReport report = manager.report("veloauth").orElseThrow();
      check(got.isEmpty() && report.errors() == 1 && report.lastError().equals(Messages.server("log.veloauth.observeFailed")),
         "isAuthServer throws: no login, one error counted (the failure threshold applies)");
      connectionManager.getField("fail").set(null, "");
      published.getClass().getField("ready").set(null, false);
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, lobby), auth));
      check(got.isEmpty() && manager.report("veloauth").orElseThrow().errors() == 2, "no connection manager yet: no login, an error, never a guess");
      published.getClass().getField("ready").set(null, true);
      arrive.execute(new ServerPostConnectEvent(player("Alex", false, lobby), auth));
      check(got.equals(List.of("Alex|offline|null")), "and it works again once VeloAuth answers");

      section("the observer on its own");
      List<String> direct = new ArrayList<>();
      List<String> errors = new ArrayList<>();
      VeloAuthObserver observer = new VeloAuthObserver(server -> server == auth, (player, method, server) -> direct.add(method), (message, error) -> errors.add(message));
      observer.handle(new ServerPostConnectEvent(player("Alex", false, auth), null));
      observer.handle(new ServerPostConnectEvent(player("Alex", false, lobby), auth));
      check(direct.equals(List.of("offline")) && errors.isEmpty(), "with any auth-server test: the same rule " + direct);
      check(VeloAuthObserver.lookup(null).isEmpty() && VeloAuthObserver.lookup(new Object()).isEmpty(), "lookup of nothing, or of an object without it, is empty");

      section("the words for it");
      check(ConditionParser.AUTH_METHODS.containsAll(List.of("offline", "bedrock", "premium")), "auth_method knows offline and bedrock, so a condition on them loads without a warning");
      check(!Messages.server("log.label.installed").contains("{") && !Messages.server("log.label.installed").startsWith("log."),
         "the start-up list of installed plugins has its label (an entry carries how it is followed in brackets)");

      System.out.println("M33aCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
