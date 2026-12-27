import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.addon.AddonExamples;
import com.bachcter.velocityconduit.addon.AddonIntegration;
import com.bachcter.velocityconduit.addon.ApiService;
import com.bachcter.velocityconduit.api.ActionContext;
import com.bachcter.velocityconduit.api.ActionResult;
import com.bachcter.velocityconduit.api.ConduitEvent;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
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
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.slf4j.Logger;

/**
 * M32d: actions from other plugins. The builder's refusals and limits; the type in the registries (scopes, fields, needs,
 * a preview that is never simulated, the example) and in the Integrations view; privileged in DraftInspector whatever
 * the plugin says; parsed by the real parser in a trigger and a sequence command; run by the real runtime through a
 * plugin event: fields filled as plain text, success, a failure into on_failure with its reason, an exception into
 * on_error, a slow call counted, a plugin that is not active gives a failure; a proxy trigger only with withoutPlayer;
 * an example that does not load is dropped.
 */
public final class M32dCheck {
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

   private static boolean throwsWith(Runnable action, Class<? extends Throwable> type, String part) {
      try {
         action.run();
         return false;
      } catch (Throwable error) {
         return type.isInstance(error) && (part == null || String.valueOf(error.getMessage()).contains(part));
      }
   }

   private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
   private static final ActionSequence.Scheduler QUEUED = (delay, task) -> QUEUE.add(task);

   private static void drain() {
      for (int guard = 0; !QUEUE.isEmpty() && guard < 1000; guard++) {
         QUEUE.poll().run();
      }
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M32dCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M32dCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "isActive": return Boolean.TRUE;
            case "hasPermission": return Boolean.FALSE;
            case "getCurrentServer": return Optional.of(on("lobby"));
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

   private static Logger logger(List<String> lines) {
      return (Logger) Proxy.newProxyInstance(M32dCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, (p, m, a) -> {
         if (a != null && a.length > 0 && a[0] instanceof String text) {
            lines.add(text);
         }

         return m.getReturnType() == boolean.class ? Boolean.FALSE : null;
      });
   }

   private static YamlDocument yaml(String... lines) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
   }

   private static TriggerSet triggers(Problems problems, RegistrySet registries, String... lines) throws Exception {
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", yaml(lines).getSection("triggers"))), problems, ChainSettings.DEFAULTS, registries);
   }

   private static boolean mentions(Problems problems, String part) {
      return problems.entries().stream().anyMatch(entry -> entry.level() == Problems.Level.ERROR && String.valueOf(entry).contains(part));
   }

   public static void main(String[] args) throws Exception {
      AtomicLong now = new AtomicLong(1_800_000_000_000L);
      AtomicLong nanos = new AtomicLong(0L);
      Object questsPlus = new Object();
      Object limits = new Object();
      Map<Object, String> plugins = new IdentityHashMap<>();
      plugins.put(questsPlus, "quests-plus");
      plugins.put(limits, "limits");
      ApiService service = new ApiService(VelocityConduit.VERSION, VelocityConduit.ID, plugin -> Optional.ofNullable(plugins.get(plugin)), event -> { },
         now::get, nanos::get);
      service.describePlugins(id -> new ApiService.PluginInfo(id.equals("quests-plus") ? "QuestsPlus" : id, "2.1.0"));
      List<ActionContext> calls = new CopyOnWriteArrayList<>();

      section("the action builder refuses mistakes at once");
      ConduitRegistrar quests = service.registrar(questsPlus);
      check(throwsWith(() -> quests.action("give", context -> null).field("type", "x"), IllegalArgumentException.class, "not type or delay")
         && throwsWith(() -> quests.action("give", context -> null).field("delay", "x"), IllegalArgumentException.class, "not type or delay"),
         "a field cannot be called type or delay (an action entry reads those itself)");
      check(throwsWith(() -> quests.action("give", context -> null).field("amount", "x").optionalField("amount", "y"), IllegalArgumentException.class, "declared twice"),
         "a field is declared once");
      check(throwsWith(() -> {
         var builder = quests.action("wide", context -> null);
         for (int index = 0; index <= ConduitRegistrar.MAX_FIELDS_PER_ACTION; index++) {
            builder.field("f" + index, "x");
         }
      }, IllegalArgumentException.class, "at most 32 fields"), "an action has at most 32 fields");
      check(throwsWith(() -> quests.action("give", context -> null).field("amount", "x").example("x").register(), IllegalArgumentException.class, "needs its text"),
         "an action needs its label and sentence");

      ConduitEvent go = quests.event("go")
         .shown("Go", "A test event; %quests_plus_amount% chooses what the action does.")
         .values("amount")
         .example("go:\n  on: quests_plus_go\n  actions:\n    - type: message\n      message: \"%quests_plus_amount%\"")
         .register();
      quests.action("give_points", context -> {
            calls.add(context);
            return switch (context.field("amount")) {
               case "0" -> ActionResult.failure("nothing to give <b>here</b>");
               case "boom" -> throw new IllegalStateException("kaboom");
               case "slow" -> {
                  nanos.addAndGet(60_000_000L);
                  yield ActionResult.success();
               }
               case "null" -> null;
               default -> ActionResult.success();
            };
         })
         .field("amount", "how many points")
         .optionalField("note", "a note for the log")
         .shown("Give quest points", "Adds quest points to the player's account.")
         .example("- type: quests_plus_give_points\n  amount: \"10\"")
         .register();
      quests.action("announce", context -> {
            calls.add(context);
            return ActionResult.success();
         })
         .field("text", "what to announce")
         .withoutPlayer()
         .shown("Announce", "Announces something on the plugin's channel.")
         .example("- type: quests_plus_announce\n  text: hello")
         .register();
      quests.action("broken", context -> null)
         .field("amount", "x")
         .shown("Broken", "An action whose example does not load.")
         .example("- type: quests_plus_broken")
         .register();
      ConduitRegistrar bulk = service.registrar(limits);
      for (int index = 0; index < ConduitRegistrar.MAX_ACTIONS; index++) {
         bulk.action("a" + index, context -> null).shown("A", "An action.").example("- type: limits_a" + index).register();
      }

      check(throwsWith(() -> bulk.action("one_more", context -> null).shown("A", "x").example("x").register(), IllegalArgumentException.class, "at most 100"),
         "a plugin declares at most 100 actions");

      service.closeRegistrations();
      check(throwsWith(() -> quests.action("late", context -> null).shown("A", "x").example("x").register(), IllegalStateException.class, "window has closed"),
         "an action after the window is refused");
      List<AddonIntegration> addons = service.addons();
      List<String> console = new CopyOnWriteArrayList<>();
      IntegrationManager manager = new IntegrationManager(new Integration.Context(new Object(), null, logger(console)), new ArrayList<>(addons),
         () -> new IntegrationSettings(Set.of(), 1000L, 20), now::get);
      manager.discover();
      RegistrySet.Builder vocabulary = RegistrySet.coreBuilder();
      manager.contribute(vocabulary);
      RegistrySet registries = vocabulary.build();
      check(manager.report("quests_plus").orElseThrow().state() == IntegrationState.ACTIVE && registries.actions().find("quests_plus_broken") != null,
         "(the first build holds every action)");
      List<String> dropped = new ArrayList<>();
      boolean rebuilt = AddonExamples.dropInvalid(addons, registries, addon -> true, (addon, text) -> dropped.add(text));
      check(rebuilt && dropped.size() == 1 && dropped.get(0).startsWith("quests_plus_broken was not added"),
         "an action whose example does not load is dropped " + dropped);
      RegistrySet.Builder again = RegistrySet.coreBuilder();
      manager.contribute(again);
      registries = again.build();
      addons.forEach(addon -> addon.activeWhen(() -> manager.isActive(addon.id())));
      manager.start(new Integration.Services((player, method, server) -> { }));
      DraftInspector.pluginActions(IntegrationView.pluginActionTypes(registries, ""));

      section("the action in the registries and the Integrations view");
      ActionTypeRegistry.Type give = registries.actions().find("quests_plus_give_points");
      check(registries.actions().find("quests_plus_broken") == null && give != null, "the registries are built again without the dropped one");
      check(give.scopes().equals(Set.of(ActionTypeRegistry.Scope.COMMAND, ActionTypeRegistry.Scope.TRIGGER))
         && registries.actions().find("quests_plus_announce").scopes().contains(ActionTypeRegistry.Scope.PROXY_TRIGGER),
         "it is offered in commands and player triggers; withoutPlayer adds proxy triggers");
      check(give.fields().size() == 2 && give.fields().get(0).key().equals("amount") && give.fields().get(0).required()
         && give.fields().get(1).key().equals("note") && !give.fields().get(1).required(), "its fields, in order, required or not");
      check("quests_plus".equals(give.requires()) && "Give quest points".equals(give.label()) && give.example().contains("quests_plus_give_points")
         && !give.preview().renderable(), "it needs the plugin, has its label and example, and is never simulated");
      check(IntegrationView.provides(registries, "quests_plus").contains("type: quests_plus_give_points")
         && IntegrationView.pluginActionTypes(registries, "").containsAll(List.of("quests_plus_give_points", "limits_a0")),
         "the Integrations view lists it under the plugin");

      section("always privileged");
      check(DraftInspector.privilegeOf("quests_plus_give_points") == DraftInspector.Privilege.ALWAYS
         && DraftInspector.privilegeOf("quests_plus_announce") == DraftInspector.Privilege.ALWAYS, "the Wiki and the save both call it privileged");
      check(DraftInspector.privilegeOf("message") == DraftInspector.Privilege.NEVER && DraftInspector.privilegeOf("console_command") == DraftInspector.Privilege.ALWAYS,
         "the built-in rule is unchanged");
      check(DraftInspector.hasPrivilegedActions(yaml("triggers:", "  r:", "    on: join", "    actions:", "      - type: QUESTS_PLUS_GIVE_POINTS", "        amount: \"1\""))
         && !DraftInspector.hasPrivilegedActions(yaml("triggers:", "  r:", "    on: join", "    actions:", "      - type: message", "        message: hi")),
         "a draft that uses it needs the privileged confirmation; one that does not, does not");

      section("parsed by the real parser");
      Problems missing = new Problems();
      triggers(missing, registries, "triggers:", "  r:", "    on: join", "    actions:", "      - type: quests_plus_give_points", "        note: x");
      check(mentions(missing, "amount"), "a required field left out is an error naming it");
      Problems listed = new Problems();
      triggers(listed, registries, "triggers:", "  r:", "    on: join", "    actions:", "      - type: quests_plus_give_points", "        amount: [1, 2]");
      check(listed.hasErrors(), "a list where a text is due is an error");
      Problems unknownKey = new Problems();
      triggers(unknownKey, registries, "triggers:", "  r:", "    on: join", "    actions:", "      - type: quests_plus_give_points", "        amount: \"1\"", "        colour: red");
      check(unknownKey.entries().stream().anyMatch(entry -> String.valueOf(entry).contains("colour")), "a key it does not declare is reported");
      Problems proxyWide = new Problems();
      triggers(proxyWide, registries, "triggers:", "  r:", "    on: proxy_start", "    actions:", "      - type: quests_plus_give_points", "        amount: \"1\"");
      check(proxyWide.hasErrors(), "an action that needs a player is refused in a trigger that runs for the proxy");
      Problems sequence = new Problems();
      CommandsManager.parseCommands(List.of(new ConfigManager.Source("commands/test.yml", yaml("commands:", "  reward:", "    type: sequence", "    command: /reward",
         "    actions:", "      - type: quests_plus_give_points", "        amount: \"5\"").getSection("commands"))), sequence, registries);
      check(!sequence.hasErrors(), "it works in a sequence command " + sequence.entries());

      section("run by the real runtime");
      VelocityConduit plugin = new VelocityConduit();
      java.lang.reflect.Field registriesField = VelocityConduit.class.getDeclaredField("registries");
      registriesField.setAccessible(true);
      registriesField.set(plugin, registries);
      VelocityConduit.instance = plugin;
      Problems problems = new Problems();
      TriggerSet set = triggers(problems, registries,
         "triggers:",
         "  reward:",
         "    on: quests_plus_go",
         "    actions:",
         "      - type: quests_plus_give_points",
         "        amount: \"%quests_plus_amount%\"",
         "        note: \"<red>for %player_name%\"",
         "      - type: message",
         "        message: After",
         "    on_failure:",
         "      - type: message",
         "        message: \"Failed: %failure_reason% (%failed_action%)\"",
         "    on_error:",
         "      - type: message",
         "        message: \"Error in %failed_action%\"",
         "  started:",
         "    on: proxy_start",
         "    actions:",
         "      - type: quests_plus_announce",
         "        text: hello");
      check(!problems.hasErrors(), "the triggers load " + problems.entries());
      Path dir = Files.createTempDirectory("m32d");
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), QUEUED, (message, error) -> { });
      PlayerVars.install(store);
      TriggerManager runtime = new TriggerManager(store, (message, error) -> { }, QUEUED, now::get, registries);
      runtime.apply(set, ChainSettings.DEFAULTS);
      service.ready(new ApiService.Live(List::of, Map::of, () -> runtime.current().all(), manager::reports, runtime.history(), runtime, store, () -> 3));
      List<String> heard = new ArrayList<>();
      Player alex = player("Alex", heard);

      go.fire(alex, Map.of("amount", "5"));
      drain();
      ActionContext call = calls.isEmpty() ? null : calls.get(calls.size() - 1);
      check(call != null && call.player().orElse(null) == alex && "5".equals(call.field("amount")) && "<red>for Alex".equals(call.field("note"))
         && call.fields().equals(Map.of("amount", "5", "note", "<red>for Alex")), "it gets the player and its fields, filled as plain text");
      check(heard.equals(List.of("After")), "a success lets the list go on, with no handler");
      check(throwsWith(() -> calls.get(calls.size() - 1).fields().put("x", "y"), UnsupportedOperationException.class, null) && "".equals(call.field("nope")),
         "its fields are immutable; an absent one is empty text");

      heard.clear();
      go.fire(alex, Map.of("amount", "0"));
      drain();
      check(heard.contains("Failed: nothing to give <b>here</b> (quests_plus_give_points)"),
         "a failure runs on_failure with the plugin's reason as plain text and the action named by its type " + heard);
      RunHistory.Entry failedEntry = runtime.history().newest(RunHistory.forTrigger("reward"), 1).get(0);
      check(failedEntry.outcome() == RunHistory.Outcome.FAILED && failedEntry.detail().english().contains("nothing to give"), "the history says why");

      long errorsBefore = manager.report("quests_plus").orElseThrow().errors();
      heard.clear();
      go.fire(alex, Map.of("amount", "boom"));
      drain();
      check(heard.contains("Error in quests_plus_give_points") && manager.report("quests_plus").orElseThrow().errors() == errorsBefore + 1,
         "an exception runs on_error and counts against the plugin " + heard);
      heard.clear();
      go.fire(alex, Map.of("amount", "slow"));
      drain();
      check(heard.equals(List.of("After")) && manager.report("quests_plus").orElseThrow().errors() == errorsBefore + 2
         && manager.report("quests_plus").orElseThrow().lastError().contains("took 60 ms"),
         "a slow call still succeeds, and counts as an error (the console says so at most once a minute; the report keeps the last one)");
      heard.clear();
      go.fire(alex, Map.of("amount", "null"));
      drain();
      check(heard.equals(List.of("After")), "a null result is a success");

      int callsBefore = calls.size();
      addons.get(0).activeWhen(() -> false);
      heard.clear();
      // the event is not fired while the plugin is inactive, so the action is reached through a plain chain-free path:
      // the same trigger, started by the runtime as a plugin event would
      runtime.pluginEvent(TriggerType.parse("quests_plus_go"), alex, Map.of("quests_plus_amount", "5"));
      drain();
      check(calls.size() == callsBefore && heard.contains("Failed: QuestsPlus is not active (see /velocityconduit integrations) (quests_plus_give_points)"),
         "while the plugin is not active the action is not called and is a failure saying so " + heard);
      addons.get(0).activeWhen(() -> manager.isActive("quests_plus"));

      runtime.proxyEvent(TriggerType.PROXY_START, 3, Map.of());
      call = calls.get(calls.size() - 1);
      check(call.player().isEmpty() && "hello".equals(call.field("text")), "in a proxy trigger it runs without a player");

      store.close();
      System.out.println();
      System.out.println("M32dCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
