import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.addon.ApiService;
import com.bachcter.velocityconduit.api.CommandInfo;
import com.bachcter.velocityconduit.api.ConduitApi;
import com.bachcter.velocityconduit.api.ConduitProvider;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.HistoryQuery;
import com.bachcter.velocityconduit.api.IntegrationInfo;
import com.bachcter.velocityconduit.api.RunRecord;
import com.bachcter.velocityconduit.api.TriggerInfo;
import com.bachcter.velocityconduit.api.event.ConduitReadyEvent;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * M32a: the public API's foundation. The provider (before, during and after a run; its class-loader guard), the API
 * before it is ready, the registration window (plugin lookup, namespace, refusals, closing), the read-only snapshots
 * against definitions parsed by the real parsers (and a reload seen by the next read), the history queries,
 * ConduitReadyEvent, and the two-phase start: the effective order of VelocityConduit's two ProxyInitializeEvent handlers
 * computed the way Velocity computes it, with the Velocity API on the classpath (so step 7 checks 3.3.0 and 4.3.1).
 */
public final class M32ApiCheck {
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

   /** Runs {@code action} and returns what it threw, or null. */
   private static Throwable thrown(Runnable action) {
      try {
         action.run();
         return null;
      } catch (Throwable error) {
         return error;
      }
   }

   private static boolean throwsWith(Runnable action, Class<? extends Throwable> type, String part) {
      Throwable error = thrown(action);
      return type.isInstance(error) && (part == null || String.valueOf(error.getMessage()).contains(part));
   }

   private static List<BaseCommand> commandsOf(Map<String, List<BaseCommand>> subcommands, String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(
         List.of(new ConfigManager.Source("commands/test.yml", document.getSection("commands"))), problems, RegistrySet.builtIns().build());
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries().toString());
      }

      subcommands.clear();
      subcommands.putAll(parsed.subcommands());
      return parsed.commands();
   }

   private static List<Trigger> triggersOf(String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      List<Trigger> all = TriggerFactory.parse(
         List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS).all();
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries().toString());
      }

      return all;
   }

   /** Velocity's PostOrder numbers (VelocityEventManager, the same in 3.x and 4.x): higher runs first. */
   private static int number(PostOrder order) {
      return switch (order.name()) {
         case "FIRST" -> Short.MAX_VALUE - 1;
         case "EARLY" -> Short.MAX_VALUE / 2;
         case "LATE" -> Short.MIN_VALUE / 2;
         case "LAST" -> Short.MIN_VALUE + 1;
         default -> 0;
      };
   }

   public static void main(String[] args) throws Exception {
      section("provider: nothing published yet");
      check(ConduitProvider.find().isEmpty(), "find() is empty before VelocityConduit starts");
      check(throwsWith(ConduitProvider::get, IllegalStateException.class, "not available"), "get() throws IllegalStateException and says why");

      List<Object> posted = new CopyOnWriteArrayList<>();
      List<Boolean> readyWhenPosted = new CopyOnWriteArrayList<>();
      AtomicReference<ApiService> serviceRef = new AtomicReference<>();
      Object questsPlus = new Object();
      Object vote = new Object();
      Object self = new Object();
      Map<Object, String> plugins = new IdentityHashMap<>();
      plugins.put(questsPlus, "quests-plus");
      plugins.put(vote, "vote");
      plugins.put(self, VelocityConduit.ID);
      ApiService service = new ApiService(VelocityConduit.VERSION, VelocityConduit.ID, plugin -> Optional.ofNullable(plugins.get(plugin)), event -> {
         posted.add(event);
         readyWhenPosted.add(serviceRef.get() != null && serviceRef.get().isReady());
      });
      serviceRef.set(service);

      section("provider: VelocityConduit's own implementation only");
      URLClassLoader foreign = new URLClassLoader(new URL[0], M32ApiCheck.class.getClassLoader());
      ConduitApi impostor = (ConduitApi) Proxy.newProxyInstance(foreign, new Class<?>[] {ConduitApi.class}, (p, m, a) -> null);
      check(throwsWith(() -> ConduitProvider.register(impostor), IllegalArgumentException.class, "only VelocityConduit"),
         "an implementation from another class loader (another plugin) is refused");
      check(ConduitProvider.find().isEmpty(), "and nothing is published");
      ConduitProvider.register(service);
      check(ConduitProvider.get() == service && ConduitProvider.find().orElse(null) == service, "VelocityConduit's implementation is published");
      ConduitProvider.register(service);
      check(ConduitProvider.get() == service, "publishing the same one again changes nothing");
      ApiService other = new ApiService("0", VelocityConduit.ID, plugin -> Optional.empty(), event -> { });
      check(throwsWith(() -> ConduitProvider.register(other), IllegalStateException.class, "already published"),
         "a second implementation is refused while one is published");
      ConduitProvider.unregister(other);
      check(ConduitProvider.get() == service, "withdrawing an implementation that is not published does nothing");

      section("before the definitions are loaded");
      check(service.apiVersion() == 1, "apiVersion() is 1");
      check(VelocityConduit.VERSION.equals(service.pluginVersion()), "pluginVersion() is the plugin's version");
      check(!service.isReady(), "isReady() is false");
      check(service.definitions().commands().isEmpty() && service.definitions().triggers().isEmpty(), "the definitions are empty");
      check(service.definitions().command("greet").isEmpty() && service.definitions().trigger("welcome").isEmpty(), "a lookup finds nothing");
      check(service.integrations().isEmpty(), "the integrations are empty");
      check(service.history().recent(HistoryQuery.all()).isEmpty(), "the history is empty");
      check(posted.isEmpty(), "no ConduitReadyEvent yet");

      section("registration window");
      ConduitRegistrar quests = service.registrar(questsPlus);
      check("quests-plus".equals(quests.pluginId()), "the registrar knows the plugin's Velocity id");
      check("quests_plus".equals(quests.namespace()), "its namespace turns - into _ (quests-plus -> quests_plus)");
      check(quests.isOpen(), "it is open during the window");
      check(service.registrar(questsPlus) == quests, "asking again gives the same registrar");
      check(throwsWith(() -> service.registrar(new Object()), IllegalArgumentException.class, "not a plugin instance"),
         "an object Velocity does not know as a plugin is refused");
      check(throwsWith(() -> service.registrar(self), IllegalArgumentException.class, "does not use its own API"),
         "VelocityConduit itself is refused");
      check(throwsWith(() -> service.registrar(null), NullPointerException.class, null), "null is refused");
      service.registrar(vote);
      check(List.of("quests-plus", "vote").equals(service.registeredPlugins()), "the plugins are remembered in the order they asked");
      service.closeRegistrations();
      check(!quests.isOpen(), "a registrar knows the window has closed");
      check(throwsWith(() -> service.registrar(vote), IllegalStateException.class, "PostOrder.LAST"),
         "after the window, registrar() throws and names the window");
      check(!service.isReady(), "closing the window does not make the API ready");

      section("ready: snapshots of the live definitions");
      Map<String, List<BaseCommand>> subcommands = new java.util.HashMap<>();
      List<BaseCommand> firstCommands = commandsOf(subcommands,
         "commands:",
         "  greet:",
         "    type: message_self",
         "    command: /greet",
         "    message: Hello",
         "    aliases:",
         "    - hi",
         "    - hello",
         "    permission: example.greet",
         "    subcommands:",
         "      loud:",
         "        type: message_self",
         "        command: /loud",
         "        message: HELLO",
         "  alert:",
         "    type: broadcast",
         "    command: /alert [message:greedy_string]",
         "    message: \"%message%\"",
         "  hidden:",
         "    type: message_self",
         "    command: /hidden",
         "    message: x",
         "    enabled: false");
      Map<String, List<BaseCommand>> firstSubcommands = Map.copyOf(subcommands);
      List<Trigger> firstTriggers = triggersOf(
         "triggers:",
         "  welcome:",
         "    on: [join, server_switch]",
         "    actions:",
         "      - type: message",
         "        message: Welcome",
         "  started:",
         "    on: proxy_start",
         "    actions:",
         "      - type: broadcast",
         "        message: Up");
      AtomicReference<List<BaseCommand>> liveCommands = new AtomicReference<>(firstCommands);
      AtomicReference<Map<String, List<BaseCommand>>> liveSubcommands = new AtomicReference<>(firstSubcommands);
      AtomicReference<List<Trigger>> liveTriggers = new AtomicReference<>(firstTriggers);
      List<IntegrationReport> reports = List.of(
         new IntegrationReport("proxy", "Velocity", Integration.Kind.PROXY, IntegrationState.ACTIVE, "3.4.0", "", 0, null),
         new IntegrationReport("veloauth", "VeloAuth", Integration.Kind.PLUGIN, IntegrationState.ABSENT, "", "VeloAuth is not installed", 2, "x"));
      AtomicLong clock = new AtomicLong(1_800_000_000_000L);
      RunHistory history = new RunHistory(clock::get);
      service.ready(new ApiService.Live(liveCommands::get, liveSubcommands::get, liveTriggers::get, () -> reports, history));

      check(service.isReady(), "isReady() is true");
      check(posted.size() == 1 && posted.get(0) instanceof ConduitReadyEvent event && event.api() == service,
         "one ConduitReadyEvent is posted, carrying the API");
      check(readyWhenPosted.size() == 1 && readyWhenPosted.get(0), "the API is already ready when the event is posted");
      service.ready(new ApiService.Live(liveCommands::get, liveSubcommands::get, liveTriggers::get, () -> reports, history));
      check(posted.size() == 1, "ready twice posts the event once");

      List<CommandInfo> commands = service.definitions().commands();
      check(commands.size() == 2 && "greet".equals(commands.get(0).name()) && "alert".equals(commands.get(1).name()),
         "the loaded commands are listed in load order; a disabled one is not");
      CommandInfo greet = commands.get(0);
      check(List.of("hi", "hello").equals(greet.aliases()), "a command's aliases");
      check("message_self".equals(greet.type()) && "broadcast".equals(commands.get(1).type()), "a command's type is its registry id");
      check(Optional.of("example.greet").equals(greet.permission()) && commands.get(1).permission().isEmpty(), "its permission, or empty");
      check(List.of("loud").equals(greet.subcommands()) && commands.get(1).subcommands().isEmpty(), "its subcommands' names");
      check("commands/test.yml".equals(greet.file()), "the file it was loaded from");
      check(service.definitions().command("GREET").map(CommandInfo::name).orElse("").equals("greet"), "command(name) ignores case");
      check(service.definitions().command("hi").isEmpty(), "an alias is not a name");

      List<TriggerInfo> triggers = service.definitions().triggers();
      check(triggers.size() == 2 && "welcome".equals(triggers.get(0).name()), "the loaded triggers are listed in load order");
      check(List.of("join", "server_switch").equals(triggers.get(0).events()), "a trigger's events, as written after on:");
      check(!triggers.get(0).proxyWide() && triggers.get(1).proxyWide() == firstTriggers.get(1).proxyWide() && triggers.get(1).proxyWide(),
         "proxyWide is false for a player trigger and true for proxy_start");
      check("triggers/test.yml".equals(triggers.get(0).file()), "the file it was loaded from");
      check(service.definitions().trigger("WELCOME").isPresent(), "trigger(name) ignores case");

      check(thrown(() -> service.definitions().commands().add(greet)) instanceof UnsupportedOperationException
         && thrown(() -> greet.aliases().add("x")) instanceof UnsupportedOperationException
         && thrown(() -> triggers.get(0).events().add("x")) instanceof UnsupportedOperationException
         && thrown(() -> service.integrations().clear()) instanceof UnsupportedOperationException,
         "every list the API returns is immutable");

      liveCommands.set(commandsOf(subcommands,
         "commands:",
         "  rules:",
         "    type: message_self",
         "    command: /rules",
         "    message: Be kind"));
      liveSubcommands.set(Map.copyOf(subcommands));
      liveTriggers.set(List.of());
      check(service.definitions().commands().size() == 1 && "rules".equals(service.definitions().commands().get(0).name())
         && service.definitions().triggers().isEmpty(), "a reload is seen by the next read");
      check(commands.size() == 2 && "greet".equals(greet.name()), "an earlier snapshot does not change");

      section("integrations");
      List<IntegrationInfo> integrations = service.integrations();
      check(integrations.size() == 2, "every integration is listed");
      IntegrationInfo proxy = integrations.get(0);
      IntegrationInfo veloauth = integrations.get(1);
      check("proxy".equals(proxy.id()) && proxy.kind() == IntegrationInfo.Kind.PROXY && proxy.state() == IntegrationInfo.State.ACTIVE
         && "3.4.0".equals(proxy.version()) && proxy.reason().isEmpty(), "the proxy: kind, state, version");
      check("VeloAuth".equals(veloauth.displayName()) && veloauth.kind() == IntegrationInfo.Kind.PLUGIN
         && veloauth.state() == IntegrationInfo.State.ABSENT && "VeloAuth is not installed".equals(veloauth.reason()) && veloauth.errors() == 2,
         "a plugin integration: state, reason, errors");
      check(IntegrationInfo.State.values().length == IntegrationState.values().length
         && IntegrationInfo.Kind.values().length == Integration.Kind.values().length, "every internal state and kind has an API counterpart");

      section("history");
      UUID alex = UUID.nameUUIDFromBytes("Alex".getBytes(StandardCharsets.UTF_8));
      UUID sam = UUID.nameUUIDFromBytes("Sam".getBytes(StandardCharsets.UTF_8));
      history.record("welcome", alex, "Alex", "join", RunHistory.Outcome.RAN, null);
      clock.addAndGet(1000);
      history.record("welcome", sam, "Sam", "server_switch", RunHistory.Outcome.SKIPPED,
         Text.of("runtime.history.skipped.servers", "from", "lobby", "to", "survival"));
      clock.addAndGet(1000);
      history.record("started", null, null, "proxy_start", RunHistory.Outcome.RAN, null);
      clock.addAndGet(1000);
      history.record("welcome", alex, "Alex", "join", RunHistory.Outcome.RAN, null);
      List<RunRecord> all = service.history().recent(HistoryQuery.all());
      check(all.size() == 3 && "welcome".equals(all.get(0).trigger()) && all.get(0).count() == 2, "identical decisions are one line, newest first");
      RunRecord merged = all.get(0);
      check(merged.first().equals(Instant.ofEpochMilli(1_800_000_000_000L)) && merged.last().equals(Instant.ofEpochMilli(1_800_000_003_000L)),
         "first and last are the times it was first and last recorded");
      check(merged.playerId().equals(Optional.of(alex)) && merged.playerName().equals(Optional.of("Alex")) && "join".equals(merged.event())
         && merged.outcome() == RunRecord.Outcome.RAN && merged.reasonCode().isEmpty() && merged.reason().isEmpty(), "an ordinary run has no reason");
      RunRecord skipped = service.history().recent(HistoryQuery.player(sam)).get(0);
      check(skipped.outcome() == RunRecord.Outcome.SKIPPED && Optional.of("runtime.history.skipped.servers").equals(skipped.reasonCode())
         && skipped.reason().map(text -> text.contains("lobby") && text.contains("survival")).orElse(false),
         "a skipped run has a stable reason code and its English text");
      RunRecord proxyRun = all.get(1);
      check("started".equals(proxyRun.trigger()) && proxyRun.playerId().isEmpty() && proxyRun.playerName().isEmpty(), "a proxy run has no player");
      check(service.history().recent(HistoryQuery.trigger("WELCOME")).size() == 2, "a trigger's lines, ignoring case");
      check(service.history().recent(HistoryQuery.trigger("welcome").withPlayer(sam)).size() == 1, "a trigger and a player together");
      check(service.history().recent(HistoryQuery.all().limit(1)).size() == 1, "limit caps the lines");
      check(throwsWith(() -> HistoryQuery.all().limit(0), IllegalArgumentException.class, "between 1 and 500")
         && throwsWith(() -> HistoryQuery.all().limit(501), IllegalArgumentException.class, "between 1 and 500")
         && HistoryQuery.all().limit(500).limit() == 500 && HistoryQuery.all().limit() == HistoryQuery.DEFAULT_LIMIT, "limit is 1 to 500, 50 by default");
      check(throwsWith(() -> HistoryQuery.trigger(null), NullPointerException.class, null)
         && throwsWith(() -> service.history().recent(null), NullPointerException.class, null), "null is refused");
      check(HistoryQuery.trigger("a").withPlayer(alex).equals(HistoryQuery.player(alex).withTrigger("a"))
         && HistoryQuery.trigger("a").hashCode() == HistoryQuery.trigger("a").hashCode(), "queries compare by value");

      section("stopping");
      service.stop();
      check(!service.isReady() && service.definitions().commands().isEmpty() && service.integrations().isEmpty()
         && service.history().recent(HistoryQuery.all()).isEmpty(), "once stopped the reads answer empty again");
      ConduitProvider.unregister(service);
      check(ConduitProvider.find().isEmpty() && throwsWith(ConduitProvider::get, IllegalStateException.class, "has stopped"),
         "and the provider no longer hands it out");

      section("two-phase start (as Velocity orders the handlers)");
      List<Method> handlers = new ArrayList<>();
      for (Method method : VelocityConduit.class.getDeclaredMethods()) {
         if (method.isAnnotationPresent(Subscribe.class) && method.getParameterCount() == 1 && method.getParameterTypes()[0] == ProxyInitializeEvent.class) {
            handlers.add(method);
         }
      }

      check(handlers.size() == 2, "VelocityConduit has exactly two ProxyInitializeEvent handlers");
      short priorityDefault = (Short) Subscribe.class.getMethod("priority").getDefaultValue();
      // Velocity 3.3.0 (priority defaults to Short.MIN_VALUE) reads priority only with order = CUSTOM; 3.4 and later
      // (default 0) read it when it is not 0, and the order otherwise.
      boolean customRule = priorityDefault == Short.MIN_VALUE;
      System.out.println("  note  this Velocity API's priority default is " + priorityDefault
         + (customRule ? ": priority is read with order = CUSTOM only (3.3.0)" : ": priority is read when it is not 0 (3.4 and later)"));
      int open = Integer.MIN_VALUE;
      int start = Integer.MIN_VALUE;
      for (Method handler : handlers) {
         @SuppressWarnings("deprecation")
         PostOrder order = handler.getAnnotation(Subscribe.class).order();
         short priority = handler.getAnnotation(Subscribe.class).priority();
         @SuppressWarnings("deprecation")
         boolean custom = order == PostOrder.CUSTOM;
         int effective = customRule ? (custom ? priority : number(order)) : (priority != 0 ? priority : number(order));
         if (handler.getName().equals("openApi")) {
            open = effective;
         } else if (handler.getName().equals("onProxyInitialization")) {
            start = effective;
         }
      }

      check(open == number(PostOrder.FIRST), "openApi runs at PostOrder.FIRST, before any other plugin's ordinary handler");
      check(start == number(PostOrder.LAST), "onProxyInitialization runs at PostOrder.LAST, after every other plugin's EARLY, NORMAL and LATE handler");

      // line ends as the repository stores them: a Windows checkout (core.autocrlf) turns them into CRLF
      String source = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java"), StandardCharsets.UTF_8).replace("\r\n", "\n");
      int openAt = source.indexOf("public void openApi(");
      String openBody = openAt < 0 ? "" : source.substring(source.indexOf('{', openAt) + 1, source.indexOf("\n   }\n", openAt)).strip();
      check(openBody.equals("instance = this;\n      this.publishApi();"), "the first phase only publishes the API (no file read, nothing printed)");
      int startAt = source.indexOf("public void onProxyInitialization(");
      int close = source.indexOf("this.api.closeRegistrations();", startAt);
      check(startAt > 0 && close > startAt && close < source.indexOf("RegistrySet.coreBuilder()", startAt)
         && close < source.indexOf("this.integrations.discover();", startAt), "the second phase closes the window before the vocabulary is built");
      int ready = source.indexOf("this.api.ready(", startAt);
      check(ready > source.indexOf("StartupConsole.finish();", startAt) && ready > source.indexOf("new CommandsManager(", startAt),
         "the API becomes ready only once the definitions are loaded");

      System.out.println();
      System.out.println("M32ApiCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
