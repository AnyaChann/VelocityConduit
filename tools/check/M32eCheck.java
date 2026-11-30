import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.addon.AddonExamples;
import com.bachcter.velocityconduit.addon.AddonIntegration;
import com.bachcter.velocityconduit.addon.ApiService;
import com.bachcter.velocityconduit.api.ConduitProvider;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.integration.IntegrationView;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.plugin.PluginManager;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.slf4j.Logger;

/**
 * M32e: the example plugin in tools/example-addon, as another plugin's developer would build and run it.
 * <ul>
 *   <li>It compiles against the {@code -api} jar and the Velocity API alone (no class of the plugin itself on the
 *       class path), with Velocity's annotation processor writing its velocity-plugin.json.</li>
 *   <li>Without VelocityConduit, its main class loads and starts and says so; the class that names the API is never
 *       loaded (and could not be).</li>
 *   <li>With VelocityConduit (the real API service, registries, parser, runtime and Integration Manager), it registers
 *       while the proxy starts, every example it gives loads, and an admin's triggers use its action, event,
 *       placeholder and condition.</li>
 * </ul>
 * Run in step 4 and again in step 7, so it is compiled and run against the oldest and the newest supported Velocity.
 */
public final class M32eCheck {
   private static final Path SOURCES = Path.of("tools/example-addon/src/main/java");
   private static final String MAIN = "com.example.conduitexample.ConduitExample";
   private static final String HOOK = "com.example.conduitexample.ConduitHook";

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

   private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
   private static final ActionSequence.Scheduler QUEUED = (delay, task) -> QUEUE.add(task);

   private static void drain() {
      for (int guard = 0; !QUEUE.isEmpty() && guard < 1000; guard++) {
         QUEUE.poll().run();
      }
   }

   /** The API jar the build made: target/velocity-conduit-<version>-api.jar. */
   private static Path apiJar() throws Exception {
      try (Stream<Path> list = Files.list(Path.of("target"))) {
         return list.filter(path -> path.getFileName().toString().startsWith("velocity-conduit-") && path.getFileName().toString().endsWith("-api.jar"))
            .findFirst().orElseThrow(() -> new IllegalStateException("target/velocity-conduit-<version>-api.jar is missing: run mvn package first"));
      }
   }

   /** The class path of this check without VelocityConduit's own classes and without the checks: the Velocity API and what it brings. */
   private static List<String> velocityClassPath() {
      List<String> entries = new ArrayList<>();
      for (String entry : System.getProperty("java.class.path").split(File.pathSeparator)) {
         if (entry.isBlank()) {
            continue;
         }

         Path path = Path.of(entry);
         if (Files.isDirectory(path) && (Files.exists(path.resolve("com/bachcter/velocityconduit/VelocityConduit.class"))
            || Files.exists(path.resolve("M32eCheck.class")))) {
            continue;
         }

         entries.add(entry);
      }

      return entries;
   }

   private static URL[] urls(List<String> entries) throws Exception {
      List<URL> urls = new ArrayList<>();
      for (String entry : entries) {
         urls.add(Path.of(entry).toUri().toURL());
      }

      return urls.toArray(URL[]::new);
   }

   private static Object fake(ClassLoader loader, String type, java.lang.reflect.InvocationHandler handler) throws Exception {
      return Proxy.newProxyInstance(loader, new Class<?>[] {loader.loadClass(type)}, handler);
   }

   private static Object defaultValue(Method method) {
      Class<?> type = method.getReturnType();
      if (type == boolean.class) return false;
      if (type == int.class || type == long.class) return 0;
      if (type == Optional.class) return Optional.empty();
      return null;
   }

   /** A logger that keeps what it is asked to say, with {} filled. */
   private static java.lang.reflect.InvocationHandler logging(List<String> lines) {
      return (proxy, method, args) -> {
         if (args != null && args.length > 0 && args[0] instanceof String format && (method.getName().equals("info") || method.getName().equals("warn"))) {
            String line = format;
            for (int index = 1; index < args.length; index++) {
               Object[] values = args[index] instanceof Object[] array ? array : new Object[] {args[index]};
               for (Object value : values) {
                  line = line.replaceFirst("\\{\\}", java.util.regex.Matcher.quoteReplacement(String.valueOf(value)));
               }
            }

            lines.add(line);
            return null;
         }

         return defaultValue(method);
      };
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M32eCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M32eCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> switch (method.getName()) {
         case "getUniqueId" -> id;
         case "getUsername" -> name;
         case "isActive" -> Boolean.TRUE;
         case "hasPermission" -> Boolean.FALSE;
         case "getCurrentServer" -> Optional.of(on("lobby"));
         case "sendMessage" -> {
            if (args != null && args.length > 0 && args[0] instanceof Component component) {
               received.add(PlainTextComponentSerializer.plainText().serialize(component));
            }

            yield null;
         }
         case "hashCode" -> System.identityHashCode(proxy);
         case "equals" -> proxy == args[0];
         case "toString" -> "FakePlayer[" + name + "]";
         default -> defaultValue(method);
      });
   }

   /** Calls the {@code @Subscribe} methods of the listeners that take this event, as Velocity's event manager would. */
   private static void post(List<Object> listeners, Object event) {
      for (Object listener : listeners) {
         for (Method method : listener.getClass().getMethods()) {
            if (method.isAnnotationPresent(Subscribe.class) && method.getParameterCount() == 1 && method.getParameterTypes()[0].isInstance(event)) {
               try {
                  method.invoke(listener, event);
               } catch (Exception e) {
                  throw new IllegalStateException(e);
               }
            }
         }
      }
   }

   public static void main(String[] args) throws Exception {
      section("it compiles against the -api jar and the Velocity API alone");
      Path apiJar = apiJar();
      List<String> velocity = velocityClassPath();
      List<String> compileClassPath = new ArrayList<>(velocity);
      compileClassPath.add(apiJar.toString());
      List<Path> sources;
      try (Stream<Path> walk = Files.walk(SOURCES)) {
         sources = walk.filter(path -> path.toString().endsWith(".java")).sorted().toList();
      }

      Path out = Files.createTempDirectory("conduit-example");
      JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
      DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
      boolean compiled;
      try (StandardJavaFileManager files = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
         // -proc:full: Velocity's annotation processor (in the Velocity API jar) writes velocity-plugin.json; JDK 23 and
         // later no longer run processors found on the class path unless asked to
         compiled = compiler.getTask(null, files, diagnostics,
            List.of("-d", out.toString(), "-cp", String.join(File.pathSeparator, compileClassPath), "-encoding", "UTF-8", "-proc:full"),
            null, files.getJavaFileObjectsFromPaths(sources)).call();
      }

      check(compiled, "the example compiles without any class of the plugin itself on the class path" + (compiled ? "" : " " + diagnostics.getDiagnostics()));
      check(sources.size() == 2 && Files.exists(out.resolve("com/example/conduitexample/ConduitHook.class")), "both of its classes are built");
      Path descriptor = out.resolve("velocity-plugin.json");
      String json = Files.exists(descriptor) ? Files.readString(descriptor, StandardCharsets.UTF_8) : "";
      check(json.contains("\"id\":\"conduit-example\"") && json.contains("\"id\":\"velocityconduit\",\"optional\":true"),
         "Velocity's annotation processor writes its velocity-plugin.json, with an optional dependency on velocityconduit " + json);
      for (String source : List.of("ConduitExample.java")) {
         String text = Files.readString(SOURCES.resolve("com/example/conduitexample/" + source), StandardCharsets.UTF_8);
         check(!text.contains("com.bachcter.velocityconduit"), source + " never names the API: only ConduitHook does");
      }

      section("without VelocityConduit");
      List<String> absentLog = new CopyOnWriteArrayList<>();
      try (URLClassLoader absent = new URLClassLoader(urls(List.of(out.toString())), new URLClassLoader(urls(velocity), ClassLoader.getPlatformClassLoader()))) {
         Class<?> main = Class.forName(MAIN, true, absent);
         Object pluginManager = fake(absent, "com.velocitypowered.api.plugin.PluginManager", (p, m, a) -> m.getName().equals("isLoaded") ? Boolean.FALSE : defaultValue(m));
         Object proxyServer = fake(absent, "com.velocitypowered.api.proxy.ProxyServer", (p, m, a) -> m.getName().equals("getPluginManager") ? pluginManager : defaultValue(m));
         Object logger = fake(absent, "org.slf4j.Logger", logging(absentLog));
         Object plugin = main.getConstructor(absent.loadClass("com.velocitypowered.api.proxy.ProxyServer"), absent.loadClass("org.slf4j.Logger"))
            .newInstance(proxyServer, logger);
         Object event = absent.loadClass("com.velocitypowered.api.event.proxy.ProxyInitializeEvent").getConstructor().newInstance();
         main.getMethod("onProxyInitialization", event.getClass()).invoke(plugin, event);
         check(absentLog.contains("VelocityConduit is not installed; ConduitExample has nothing to add"), "its main class loads and starts, and says it has nothing to add");
         // what the main class avoids by checking isLoaded first: using the hook without VelocityConduit
         boolean hookFails;
         try {
            Class<?> hook = Class.forName(HOOK, true, absent);
            Method install = hook.getDeclaredMethod("install", Object.class, absent.loadClass("com.velocitypowered.api.proxy.ProxyServer"),
               absent.loadClass("org.slf4j.Logger"));
            install.setAccessible(true);
            install.invoke(null, plugin, proxyServer, logger);
            hookFails = false;
         } catch (NoClassDefFoundError expected) {
            hookFails = true;
         } catch (java.lang.reflect.InvocationTargetException wrapped) {
            hookFails = wrapped.getCause() instanceof NoClassDefFoundError;
         }

         check(hookFails, "(calling the class that names the API would fail without VelocityConduit: keeping it apart and checking isLoaded is what lets the plugin run alone)");
      }

      section("with VelocityConduit");
      AtomicLong now = new AtomicLong(1_800_000_000_000L);
      List<Object> listeners = new CopyOnWriteArrayList<>();
      List<Object> registeredBy = new CopyOnWriteArrayList<>();
      Object[] addonInstance = new Object[1];
      ApiService service = new ApiService(VelocityConduit.VERSION, VelocityConduit.ID,
         plugin -> plugin == addonInstance[0] ? Optional.of("conduit-example") : Optional.empty(), event -> post(listeners, event), now::get);
      service.describePlugins(id -> new ApiService.PluginInfo("ConduitExample", "1.0.0"));
      ConduitProvider.register(service);
      List<String> log = new CopyOnWriteArrayList<>();
      try (URLClassLoader present = new URLClassLoader(urls(List.of(out.toString())), M32eCheck.class.getClassLoader())) {
         Class<?> main = Class.forName(MAIN, true, present);
         PluginManager pluginManager = (PluginManager) Proxy.newProxyInstance(M32eCheck.class.getClassLoader(), new Class<?>[] {PluginManager.class},
            (p, m, a) -> m.getName().equals("isLoaded") ? "velocityconduit".equals(a[0]) : defaultValue(m));
         com.velocitypowered.api.event.EventManager eventManager = (com.velocitypowered.api.event.EventManager) Proxy.newProxyInstance(
            M32eCheck.class.getClassLoader(), new Class<?>[] {com.velocitypowered.api.event.EventManager.class}, (p, m, a) -> {
               if (m.getName().equals("register") && a != null && a.length == 2) {
                  registeredBy.add(a[0]);
                  listeners.add(a[1]);
               }

               return defaultValue(m);
            });
         ProxyServer proxyServer = (ProxyServer) Proxy.newProxyInstance(M32eCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class},
            (p, m, a) -> switch (m.getName()) {
               case "getPluginManager" -> pluginManager;
               case "getEventManager" -> eventManager;
               default -> defaultValue(m);
            });
         Logger logger = (Logger) Proxy.newProxyInstance(M32eCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, logging(log));
         Object plugin = main.getConstructor(ProxyServer.class, Logger.class).newInstance(proxyServer, logger);
         addonInstance[0] = plugin;
         main.getMethod("onProxyInitialization", ProxyInitializeEvent.class).invoke(plugin, new ProxyInitializeEvent());
         check(registeredBy.size() == 1 && registeredBy.get(0) == plugin && listeners.size() == 1, "it registers while the proxy starts, and listens for ConduitReadyEvent");

         service.closeRegistrations();
         List<AddonIntegration> addons = service.addons();
         IntegrationManager manager = new IntegrationManager(new Integration.Context(new Object(), null, logger), new ArrayList<>(addons),
            () -> new IntegrationSettings(Set.of(), 1000L, 20), now::get);
         manager.discover();
         RegistrySet.Builder vocabulary = RegistrySet.coreBuilder();
         manager.contribute(vocabulary);
         RegistrySet registries = vocabulary.build();
         IntegrationReport report = manager.report("conduit_example").orElseThrow();
         check(report.state() == IntegrationState.ACTIVE && report.kind() == Integration.Kind.ADDON && "1.0.0".equals(report.version()),
            "it is an ACTIVE integration of kind ADDON, as /velocityconduit integrations lists it");
         List<String> dropped = new ArrayList<>();
         check(!AddonExamples.dropInvalid(addons, registries, addon -> true, (addon, text) -> dropped.add(text)) && dropped.isEmpty(),
            "every example it gives loads " + dropped);
         check(IntegrationView.provides(registries, "conduit_example").containsAll(List.of("on: conduit_example_greeted", "conduit_example_greeted_before",
            "%conduit_example_greetings%", "type: conduit_example_greet")), "it provides an event, a condition, a placeholder and an action");
         addons.forEach(addon -> addon.activeWhen(() -> manager.isActive(addon.id())));
         manager.start(new Integration.Services((who, method, server) -> { }));
         DraftInspector.pluginActions(IntegrationView.pluginActionTypes(registries, ""));
         check(DraftInspector.privilegeOf("conduit_example_greet") == DraftInspector.Privilege.ALWAYS, "its action is privileged");

         VelocityConduit host = new VelocityConduit();
         java.lang.reflect.Field registriesField = VelocityConduit.class.getDeclaredField("registries");
         registriesField.setAccessible(true);
         registriesField.set(host, registries);
         VelocityConduit.instance = host;
         Path dir = Files.createTempDirectory("m32e");
         JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), QUEUED, (message, error) -> { });
         PlayerVars.install(store);
         YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n",
            "triggers:",
            "  welcome:",
            "    on: join",
            "    conditions:",
            "      - conduit_example_greeted_before: false",
            "    actions:",
            "      - type: conduit_example_greet",
            "        text: \"Hello %player_name%\"",
            "  thank-them:",
            "    on: conduit_example_greeted",
            "    actions:",
            "      - type: message",
            "        message: \"%conduit_example_greeting% (greeted %conduit_example_greetings% times)\"").getBytes(StandardCharsets.UTF_8)));
         Problems problems = new Problems();
         TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/example.yml", document.getSection("triggers"))), problems,
            ChainSettings.DEFAULTS, registries);
         check(!problems.hasErrors() && problems.entries().isEmpty(), "the triggers of its README load without a problem " + problems.entries());
         TriggerManager runtime = new TriggerManager(store, (message, error) -> { }, QUEUED, now::get, registries);
         runtime.apply(set, ChainSettings.DEFAULTS);
         service.ready(new ApiService.Live(List::of, Map::of, () -> runtime.current().all(), manager::reports, runtime.history(), runtime, store, () -> 1));
         check(log.contains("VelocityConduit " + VelocityConduit.VERSION + " is ready with 2 triggers"), "it hears ConduitReadyEvent and reads the definitions " + log);

         List<String> heard = new ArrayList<>();
         Player alex = player("Alex", heard);
         runtime.connected(alex, null);
         drain();
         check(heard.equals(List.of("Hello Alex", "Hello Alex (greeted 1 times)")),
            "a join runs its action, which fires its event, whose trigger reads its value and its placeholder " + heard);
         check("1".equals(PlayerVars.get(alex.getUniqueId(), "conduit_example_greetings")), "it keeps its count in a player variable of its own");
         heard.clear();
         runtime.connected(alex, null);
         drain();
         RunHistory.Entry skipped = runtime.history().newest(RunHistory.forTrigger("welcome"), 1).get(0);
         check(heard.isEmpty() && skipped.outcome() == RunHistory.Outcome.SKIPPED && skipped.detail().english().contains("conduit_example_greeted_before"),
            "its condition skips the second greeting, and the history names it");
         store.close();
      } finally {
         ConduitProvider.unregister(service);
      }

      System.out.println();
      System.out.println("M32eCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
