import com.velocitypowered.api.event.EventHandler;
import com.velocitypowered.api.event.EventManager;
import com.velocitypowered.api.plugin.PluginContainer;
import com.velocitypowered.api.plugin.PluginDescription;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import com.velocitypowered.api.util.ProxyVersion;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.ProxyIntegration;
import com.bachcter.velocityconduit.integration.VeloAuthIntegration;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.slf4j.Logger;

/** M16a: the Integration Manager and the VeloAuth integration, with fake plugins only (no proxy). */
public final class M16aCheck {
   private static int checks;
   private static final List<String> warnings = new ArrayList<>();

   private static void check(boolean ok, String what) {
      checks++;
      if (!ok) {
         System.out.println("FAIL: " + what);
         System.exit(1);
      }
   }

   public static void main(String[] args) throws Exception {
      Logger logger = (Logger)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, (proxy, method, a) -> {
         if (method.getName().equals("warn") && a != null && a.length > 0 && a[0] instanceof String s) {
            warnings.add(s);
         }
         return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
      });
      // StartupConsole writes through the plugin instance's logger, as in StartupConsoleCheck.
      com.bachcter.velocityconduit.VelocityConduit plugin = new com.bachcter.velocityconduit.VelocityConduit();
      java.lang.reflect.Field loggerField = com.bachcter.velocityconduit.VelocityConduit.class.getDeclaredField("logger");
      loggerField.setAccessible(true);
      loggerField.set(plugin, logger);
      com.bachcter.velocityconduit.VelocityConduit.instance = plugin;
      manager(logger);
      proxyIntegration();
      veloAuth(logger);
      System.out.println("M16aCheck: " + checks + " checks passed");
   }

   // ------------------------------------------------------------ fakes

   private static final class Fake implements Integration {
      final String id;
      final Kind kind;
      final List<String> calls;
      Discovery result = Discovery.active("1.0");
      Throwable discoverThrows;
      Throwable startThrows;
      Throwable stopThrows;
      BiConsumer<String, Throwable> sink;

      Fake(String id, Kind kind, List<String> calls) {
         this.id = id;
         this.kind = kind;
         this.calls = calls;
      }

      public String id() { return this.id; }
      public String displayName() { return this.id.toUpperCase(); }
      public Kind kind() { return this.kind; }

      public Discovery discover(Context context) throws Exception {
         this.calls.add("discover:" + this.id);
         sneaky(this.discoverThrows);
         return this.result;
      }

      public void start(Context context, Services services, BiConsumer<String, Throwable> errors) throws Exception {
         this.calls.add("start:" + this.id);
         this.sink = errors;
         sneaky(this.startThrows);
      }

      public void stop() {
         this.calls.add("stop:" + this.id);
         if (this.stopThrows != null) {
            sneaky(this.stopThrows);
         }
      }
   }

   @SuppressWarnings("unchecked")
   private static <T extends Throwable> void sneaky(Throwable t) throws T {
      if (t != null) {
         throw (T)t;
      }
   }

   private static ProxyServer proxy(Map<String, PluginContainer> plugins, List<Object[]> registered) {
      EventManager events = (EventManager)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {EventManager.class}, (p, m, a) -> {
         if (m.getName().equals("register") && a.length == 3 && a[2] instanceof EventHandler) {
            registered.add(a);
         }
         return null;
      });
      PluginManager manager = (PluginManager)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {PluginManager.class}, (p, m, a) -> {
         if (m.getName().equals("getPlugin")) {
            return Optional.ofNullable(plugins.get((String)a[0]));
         }
         return null;
      });
      return (ProxyServer)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getEventManager" -> events;
         case "getPluginManager" -> manager;
         case "getVersion" -> new ProxyVersion("Velocity", "Velocity Team", "3.4.0");
         default -> null;
      });
   }

   private static PluginContainer container(Object instance, String version) {
      PluginDescription description = (PluginDescription)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {PluginDescription.class},
         (p, m, a) -> m.getName().equals("getVersion") ? Optional.ofNullable(version) : null);
      return (PluginContainer)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {PluginContainer.class}, (p, m, a) -> switch (m.getName()) {
         case "getDescription" -> description;
         case "getInstance" -> Optional.ofNullable(instance);
         default -> null;
      });
   }

   private static IntegrationReport only(IntegrationManager manager, String id) {
      return manager.report(id).orElseThrow();
   }

   // ------------------------------------------------------------ the manager

   private static void manager(Logger logger) {
      List<String> calls = new ArrayList<>();
      Fake ok = new Fake("ok", Integration.Kind.PLUGIN, calls);
      Fake absent = new Fake("absent", Integration.Kind.PLUGIN, calls);
      absent.result = Integration.Discovery.absent("not installed");
      Fake incompatible = new Fake("incompatible", Integration.Kind.PLUGIN, calls);
      incompatible.result = Integration.Discovery.incompatible("2.0", "no such method");
      Fake throwing = new Fake("throwing", Integration.Kind.PLUGIN, calls);
      throwing.discoverThrows = new IllegalStateException("boom");
      Fake linkage = new Fake("linkage", Integration.Kind.PLUGIN, calls);
      linkage.discoverThrows = new NoClassDefFoundError("missing/Thing");
      Fake startFails = new Fake("startfails", Integration.Kind.PLUGIN, calls);
      startFails.startThrows = new NoClassDefFoundError("late/Thing");
      Fake off = new Fake("off", Integration.Kind.PLUGIN, calls);
      Fake stopFails = new Fake("stopfails", Integration.Kind.PLUGIN, calls);
      stopFails.stopThrows = new IllegalStateException("stop boom");
      Fake pretendProxy = new Fake("proxyish", Integration.Kind.PROXY, calls);

      Integration.Context context = new Integration.Context(new Object(), proxy(Map.of(), new ArrayList<>()), logger);
      IntegrationManager manager = new IntegrationManager(context,
         List.of(pretendProxy, ok, absent, incompatible, throwing, linkage, startFails, off, stopFails), Set.of("off", "proxyish"));

      check(manager.reports().stream().map(IntegrationReport::id).toList().equals(
         List.of("proxyish", "ok", "absent", "incompatible", "throwing", "linkage", "startfails", "off", "stopfails")), "reports keep registration order");

      warnings.clear();
      manager.discover();
      check(only(manager, "ok").state() == IntegrationState.ACTIVE && only(manager, "ok").version().equals("1.0"), "an ACTIVE integration reports its version");
      check(only(manager, "absent").state() == IntegrationState.ABSENT && only(manager, "absent").reason().equals("not installed"), "ABSENT keeps its reason");
      check(only(manager, "incompatible").state() == IntegrationState.INCOMPATIBLE && only(manager, "incompatible").version().equals("2.0"), "INCOMPATIBLE keeps version and reason");
      check(only(manager, "throwing").state() == IntegrationState.FAILED && only(manager, "throwing").reason().equals("boom") && only(manager, "throwing").errors() == 1, "an exception in discover becomes FAILED with the message");
      check(only(manager, "linkage").state() == IntegrationState.FAILED, "a LinkageError in discover becomes FAILED too");
      check(only(manager, "off").state() == IntegrationState.DISABLED && !calls.contains("discover:off"), "a disabled integration is not even discovered");
      check(only(manager, "proxyish").state() == IntegrationState.ACTIVE, "a PROXY integration cannot be disabled");
      check(!manager.isActive("absent") && manager.isActive("ok") && !manager.isActive("nope"), "isActive is true only for ACTIVE, false for unknown ids");
      check(manager.report("nope").isEmpty(), "an unknown id has no report");
      check(warnings.size() == 2, "each failure was logged once " + warnings);

      calls.clear();
      manager.start(new Integration.Services((player, method, server) -> {
      }));
      check(calls.contains("start:ok") && calls.contains("start:startfails") && calls.contains("start:stopfails") && calls.contains("start:proxyish"), "every ACTIVE integration is started");
      check(calls.stream().noneMatch(c -> c.equals("start:absent") || c.equals("start:incompatible") || c.equals("start:throwing") || c.equals("start:off")), "nothing else is started");
      check(only(manager, "startfails").state() == IntegrationState.FAILED, "a throwing start becomes FAILED");
      check(only(manager, "ok").state() == IntegrationState.ACTIVE, "and does not stop the others");

      ok.sink.accept("a foreign call failed", new RuntimeException("x"));
      ok.sink.accept("again", new RuntimeException("y"));
      check(only(manager, "ok").errors() == 2 && only(manager, "ok").lastError().equals("again"), "the error sink counts and remembers the last error");
      check(only(manager, "ok").state() == IntegrationState.ACTIVE, "errors alone do not change the state in M16a");

      calls.clear();
      manager.stop();
      check(calls.contains("stop:ok") && calls.contains("stop:stopfails") && !calls.contains("stop:startfails") && !calls.contains("stop:absent"), "stop reaches ACTIVE integrations only, even after one throws");

      boolean duplicate = false;
      try {
         new IntegrationManager(context, List.of(ok, new Fake("ok", Integration.Kind.PLUGIN, calls)), Set.of());
      } catch (IllegalArgumentException e) {
         duplicate = true;
      }
      check(duplicate, "a duplicate id is refused");

      boolean bad = false;
      try {
         new Integration.Discovery(IntegrationState.FAILED, "", "");
      } catch (IllegalArgumentException e) {
         bad = true;
      }
      check(bad, "discovery cannot claim FAILED or DISABLED");
   }

   private static void proxyIntegration() {
      Integration.Context context = new Integration.Context(new Object(), proxy(Map.of(), new ArrayList<>()), null);
      Integration.Discovery found = new ProxyIntegration().discover(context);
      check(found.state() == IntegrationState.ACTIVE && found.version().equals("3.4.0"), "the proxy integration is always ACTIVE and reports the proxy version");
      IntegrationManager manager = IntegrationManager.builtIns(context, () -> com.bachcter.velocityconduit.integration.IntegrationSettings.disabling(Set.of("proxy", "veloauth")));
      manager.discover();
      check(manager.isActive("proxy") && only(manager, "veloauth").state() == IntegrationState.DISABLED, "built-ins: proxy first and not disableable; veloauth can be disabled");
      check(manager.reports().get(0).id().equals("proxy") && manager.reports().get(0).kind() == Integration.Kind.PROXY, "the proxy is listed first");
   }

   // ------------------------------------------------------------ VeloAuth, with a real class loader

   private static void veloAuth(Logger logger) throws Exception {
      // 1. not installed
      List<Object[]> registered = new ArrayList<>();
      Integration.Context none = new Integration.Context(new Object(), proxy(Map.of(), registered), logger);
      VeloAuthIntegration integration = new VeloAuthIntegration();
      Integration.Discovery found = integration.discover(none);
      check(found.state() == IntegrationState.ABSENT && !found.reason().isEmpty(), "VeloAuth missing: ABSENT with a reason");

      // 2. installed without an instance
      Integration.Context noInstance = new Integration.Context(new Object(), proxy(Map.of("veloauth", container(null, "1.0")), registered), logger);
      check(integration.discover(noInstance).state() == IntegrationState.ABSENT, "VeloAuth without an instance: ABSENT");

      // 3. installed but the event class is not in its class loader
      Integration.Context noEvent = new Integration.Context(new Object(), proxy(Map.of("veloauth", container(new Object(), "0.9")), registered), logger);
      found = integration.discover(noEvent);
      check(found.state() == IntegrationState.INCOMPATIBLE && found.version().equals("0.9"), "VeloAuth without PlayerAuthenticatedEvent: INCOMPATIBLE, version kept");

      // 4. an event with the wrong shape, then the right one, each loaded from its own class loader
      Path dir = Files.createTempDirectory("m16a");
      Object badPlugin = loadPlugin(dir.resolve("bad"), "public class PlayerAuthenticatedEvent { public String getMethod() { return \"login\"; } }");
      found = integration.discover(new Integration.Context(new Object(), proxy(Map.of("veloauth", container(badPlugin, "1.1")), registered), logger));
      check(found.state() == IntegrationState.INCOMPATIBLE && found.reason().contains("getPlayer"), "an event without getPlayer(): INCOMPATIBLE naming it");

      Object goodPlugin = loadPlugin(dir.resolve("good"),
         "public class PlayerAuthenticatedEvent {\n"
            + "  public final com.velocitypowered.api.proxy.Player p; public PlayerAuthenticatedEvent(com.velocitypowered.api.proxy.Player p) { this.p = p; }\n"
            + "  public com.velocitypowered.api.proxy.Player getPlayer() { return p; }\n"
            + "  public String getMethod() { return \"session\"; }\n"
            + "  public String getServerName() { return \"lobby\"; }\n}");
      Integration.Context good = new Integration.Context(new Object(), proxy(Map.of("veloauth", container(goodPlugin, "1.2.3")), registered), logger);
      found = integration.discover(good);
      check(found.state() == IntegrationState.ACTIVE && found.version().equals("1.2.3"), "the right event: ACTIVE with the VeloAuth version");
      check(registered.isEmpty(), "discovery registers nothing");

      List<String> got = new ArrayList<>();
      IntegrationManager manager = new IntegrationManager(good, List.of(new VeloAuthIntegration()), Set.of());
      manager.discover();
      check(manager.isActive("veloauth"), "through the manager: ACTIVE");
      manager.start(new Integration.Services((player, method, server) -> got.add(player.getUsername() + "|" + method + "|" + server)));
      check(registered.size() == 1, "start registers exactly one event handler");

      Class<?> eventType = goodPlugin.getClass().getClassLoader().loadClass("net.rafalohaki.veloauth.api.event.PlayerAuthenticatedEvent");
      check(registered.get(0)[1] == eventType, "the handler is registered for VeloAuth's own event class");
      Player steve = (Player)Proxy.newProxyInstance(M16aCheck.class.getClassLoader(), new Class<?>[] {Player.class},
         (p, m, a) -> m.getName().equals("getUsername") ? "Steve" : null);
      @SuppressWarnings("unchecked")
      EventHandler<Object> handler = (EventHandler<Object>)registered.get(0)[2];
      handler.execute(eventType.getConstructor(Player.class).newInstance(steve));
      check(got.equals(List.of("Steve|session|lobby")), "an event reaches the listener with player, method and server " + got);

      handler.execute("not an event");
      check(got.size() == 1 && manager.report("veloauth").orElseThrow().errors() == 0, "anything else is ignored without an error");
   }

   /** Compiles the given class into net.rafalohaki.veloauth.api.event and a plugin class, loads both from a new child-first loader. */
   private static Object loadPlugin(Path out, String eventSource) throws Exception {
      Files.createDirectories(out);
      Path src = out.resolve("src");
      Path eventFile = src.resolve("net/rafalohaki/veloauth/api/event/PlayerAuthenticatedEvent.java");
      Path pluginFile = src.resolve("net/rafalohaki/veloauth/VeloAuth.java");
      Files.createDirectories(eventFile.getParent());
      Files.writeString(eventFile, "package net.rafalohaki.veloauth.api.event;\n" + eventSource);
      Files.writeString(pluginFile, "package net.rafalohaki.veloauth;\npublic class VeloAuth {}\n");
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      int result = compiler.run(null, null, null, "-proc:none", "-nowarn", "-cp", System.getProperty("java.class.path"), "-d", out.toString(), eventFile.toString(), pluginFile.toString());
      check(result == 0, "the fake VeloAuth compiles");
      URLClassLoader loader = new URLClassLoader(new URL[] {out.toUri().toURL()}, M16aCheck.class.getClassLoader());
      return loader.loadClass("net.rafalohaki.veloauth.VeloAuth").getConstructor().newInstance();
   }
}
