import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.addon.AddonExamples;
import com.bachcter.velocityconduit.addon.AddonIntegration;
import com.bachcter.velocityconduit.addon.ApiService;
import com.bachcter.velocityconduit.api.ConditionValue;
import com.bachcter.velocityconduit.api.ConduitEvent;
import com.bachcter.velocityconduit.api.RunResult;
import com.bachcter.velocityconduit.api.ConduitRegistrar;
import com.bachcter.velocityconduit.api.IntegrationInfo;
import com.bachcter.velocityconduit.api.TriggerInfo;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.integration.Integration;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationReport;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.IntegrationState;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.triggers.ConditionRegistry;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerEventRegistry;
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
import java.util.concurrent.CompletableFuture;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.slf4j.Logger;

/**
 * M32c: other plugins contribute events, placeholders and conditions. The registrar's builders and their refusals; each
 * plugin as an ADDON integration in the real Integration Manager (report, version, trial build, breaker, off); the
 * vocabulary in the registries (source, needs, values, examples, spare event tags); a bad example dropped and the
 * registries rebuilt; triggers parsed by the real parser and run by the real runtime when a plugin fires its event, with
 * its values and placeholders as plain text and its conditions guarded; the limits; the dry run's fact.
 */
public final class M32cCheck {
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

   private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
   private static final ActionSequence.Scheduler QUEUED = (delay, task) -> QUEUE.add(task);

   private static void drain() {
      for (int guard = 0; !QUEUE.isEmpty() && guard < 100_000; guard++) {
         QUEUE.poll().run();
      }
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M32cCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, AtomicBoolean online, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M32cCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "isActive": return online.get();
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
      return (Logger) Proxy.newProxyInstance(M32cCheck.class.getClassLoader(), new Class<?>[] {Logger.class}, (p, m, a) -> {
         if (a != null && a.length > 0 && a[0] instanceof String text && (m.getName().equals("warn") || m.getName().equals("info"))) {
            lines.add(text);
         }

         return m.getReturnType() == boolean.class ? Boolean.FALSE : null;
      });
   }

   private static TriggerSet triggers(Problems problems, RegistrySet registries, String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS, registries);
   }

   private static RunHistory.Entry latest(TriggerManager manager, String trigger) {
      List<RunHistory.Entry> found = manager.history().newest(RunHistory.forTrigger(trigger), 1);
      return found.isEmpty() ? null : found.get(0);
   }

   public static void main(String[] args) throws Exception {
      AtomicLong now = new AtomicLong(1_800_000_000_000L);
      AtomicLong nanos = new AtomicLong(0L);
      List<Object> posted = new CopyOnWriteArrayList<>();
      Object questsPlus = new Object();
      Object clash = new Object();
      Object limits = new Object();
      Object reserved = new Object();
      Map<Object, String> plugins = new IdentityHashMap<>();
      plugins.put(questsPlus, "quests-plus");
      plugins.put(clash, "quests");
      plugins.put(limits, "limits");
      plugins.put(reserved, "proxy");
      ApiService service = new ApiService(VelocityConduit.VERSION, VelocityConduit.ID, plugin -> Optional.ofNullable(plugins.get(plugin)), posted::add,
         now::get, nanos::get);
      service.describePlugins(id -> new ApiService.PluginInfo(id.equals("quests-plus") ? "QuestsPlus" : id, "2.1.0"));

      section("the registrar's builders refuse mistakes at once");
      ConduitRegistrar quests = service.registrar(questsPlus);
      check(throwsWith(() -> quests.event("Quest Done"), IllegalArgumentException.class, "is not a name"), "a name must be lower case letters, digits and _");
      check(throwsWith(() -> quests.event("x".repeat(60)), IllegalArgumentException.class, "longer than 64"), "the full name is at most 64 characters");
      check(throwsWith(() -> quests.event("half").shown("A", "B").register(), IllegalArgumentException.class, "example"),
         "an event needs its example");
      check(throwsWith(() -> quests.event("half").example("x").register(), IllegalArgumentException.class, "needs its text"),
         "an event needs its label and sentence");
      check(throwsWith(() -> quests.event("many").values(java.util.stream.IntStream.rangeClosed(0, 32).mapToObj(index -> "v" + index).toArray(String[]::new)), IllegalArgumentException.class, "at most 32"),
         "an event fills at most 32 values");
      check(throwsWith(() -> quests.event("odd").values("Bad"), IllegalArgumentException.class, "not a value name"), "a value name is checked too");
      check(throwsWith(() -> service.registrar(reserved), IllegalArgumentException.class, "belongs to one of VelocityConduit's own integrations"),
         "a plugin whose namespace is a built-in integration's cannot use the API");

      String questExample = String.join("\n",
         "quest-done:",
         "  on: quests_plus_quest_done",
         "  actions:",
         "    - type: message",
         "      message: \"Done %quests_plus_quest%\"");
      ConduitEvent questDone = quests.event("quest_done")
         .shown("A quest is finished", "When a player hands in a quest. %quests_plus_quest% is the quest.")
         .values("quest", "reward")
         .example(questExample)
         .register();
      check("quests_plus_quest_done".equals(questDone.id()) && !questDone.forProxy()
         && List.of("quests_plus_quest", "quests_plus_reward").equals(questDone.placeholders()), "an event gets its full id and its values' names");
      check(throwsWith(() -> quests.placeholder("quest", (context, argument) -> "x").shown("x").example("message: \"%quests_plus_quest%\"").register(),
         IllegalArgumentException.class, "already used"), "a placeholder cannot take the name of an event's value");
      ConduitEvent season = quests.event("season_start")
         .forProxy()
         .shown("A season starts", "When a new quest season begins.")
         .values("season")
         .example("season:\n  on: quests_plus_season_start\n  actions:\n    - type: broadcast\n      message: \"Season %quests_plus_season%\"")
         .register();
      ConduitEvent broken = quests.event("broken")
         .shown("Broken", "An event whose example does not load.")
         .example("broken:\n  on: quests_plus_broken\n  actions: not-a-list")
         .register();
      Map<UUID, Integer> levels = new ConcurrentHashMap<>();
      Set<String> questsOf = ConcurrentHashMap.newKeySet();
      AtomicBoolean inParty = new AtomicBoolean(false);
      AtomicBoolean boom = new AtomicBoolean(false);
      quests.placeholder("level", (context, argument) -> String.valueOf(levels.getOrDefault(context.playerId().orElse(null), 0)))
         .shown("The player's quest level.").example("message: \"Level %quests_plus_level%\"").register();
      quests.placeholder("tag", (context, argument) -> "<red>" + argument + "&c" + "x".repeat(1_100))
         .withArgument().shown("A tag.").example("message: \"%quests_plus_tag:gold%\"").register();
      quests.placeholder("slow", (context, argument) -> {
         nanos.addAndGet(60_000_000L);
         return "slow";
      }).shown("A slow one.").example("message: \"%quests_plus_slow%\"").register();
      quests.placeholder("boom", (context, argument) -> {
         if (boom.get()) {
            throw new IllegalStateException("kaboom");
         }

         return "fine";
      }).shown("One that throws when asked to.").example("message: \"%quests_plus_boom%\"").register();
      quests.condition("has_quest", ConditionValue.TEXT_OR_LIST, (context, quest) -> questsOf.contains(quest))
         .labels("has the quest", "does not have the quest").shown("a quest the player has (one or a list)")
         .example("conditions:\n  - quests_plus_has_quest: [dragon, goblin]").register();
      quests.condition("in_party", ConditionValue.BOOLEAN, (context, value) -> inParty.get())
         .labels("is in a party", "is not in a party").shown("whether the player is in a party")
         .example("conditions:\n  - quests_plus_in_party: true").register();
      check(throwsWith(() -> quests.condition("x", ConditionValue.TEXT, (context, value) -> true).shown("x").example("x").register(),
         IllegalArgumentException.class, "needs its text"), "a condition needs its labels");

      ConduitRegistrar bulk = service.registrar(limits);
      for (int index = 0; index < ConduitRegistrar.MAX_PLACEHOLDERS; index++) {
         bulk.placeholder("p" + index, (context, argument) -> "").shown("x").example("message: \"%limits_p" + index + "%\"").register();
      }

      check(throwsWith(() -> bulk.placeholder("one_more", (context, argument) -> "").shown("x").example("x").register(), IllegalArgumentException.class, "at most 500"),
         "a plugin declares at most 500 placeholders");
      for (int index = 0; index < ConduitRegistrar.MAX_CONDITIONS; index++) {
         bulk.condition("c" + index, ConditionValue.TEXT, (context, value) -> true).labels("is", "is not").shown("x").example("conditions:\n  - limits_c" + index + ": x").register();
      }

      check(throwsWith(() -> bulk.condition("one_more", ConditionValue.TEXT, (context, value) -> true).labels("a", "b").shown("x").example("x").register(),
         IllegalArgumentException.class, "at most 100"), "a plugin declares at most 100 conditions");
      for (int index = 0; index < ConduitRegistrar.MAX_EVENTS; index++) {
         bulk.event("e" + index).shown("E", "An event.").example("e:\n  on: limits_e" + index + "\n  actions:\n    - type: message\n      message: x").register();
      }

      check(throwsWith(() -> bulk.event("one_more").shown("E", "x").example("x").register(), IllegalArgumentException.class, "at most 100"),
         "a plugin declares at most 100 events");

      // a second plugin whose namespace is a prefix of the first's: its placeholder plus_level is quests_plus_level too
      ConduitRegistrar clashing = service.registrar(clash);
      clashing.placeholder("plus_level", (context, argument) -> "clash").shown("x").example("message: \"%quests_plus_level%\"").register();

      section("the registration window closes before the vocabulary is built");
      service.closeRegistrations();
      check(throwsWith(() -> quests.placeholder("late", (context, argument) -> "").shown("x").example("x").register(), IllegalStateException.class, "window has closed"),
         "a registration after the window is refused");
      List<AddonIntegration> addons = service.addons();
      check(addons.size() == 3 && "quests_plus".equals(addons.get(0).id()) && "QuestsPlus".equals(addons.get(0).displayName())
         && addons.get(0).kind() == Integration.Kind.ADDON, "each plugin that registered is an ADDON integration, id = its namespace");
      IntegrationManager.acceptAddonIds(addons.stream().map(AddonIntegration::id).toList());
      Problems configProblems = new Problems();
      YamlDocument config = YamlDocument.create(new ByteArrayInputStream("integrations:\n  quests_plus: off\n  veloauth: auto\n".getBytes(StandardCharsets.UTF_8)));
      IntegrationSettings parsed = IntegrationSettings.parse(config, configProblems, IntegrationManager.configurableIds());
      check(configProblems.entries().isEmpty() && parsed.off().contains("quests_plus"), "config.yaml accepts integrations.<namespace>: off for a plugin that registered");

      List<String> console = new CopyOnWriteArrayList<>();
      AtomicReference<IntegrationSettings> settings = new AtomicReference<>(new IntegrationSettings(Set.of(), 1000L, 3));
      IntegrationManager manager = new IntegrationManager(new Integration.Context(new Object(), null, logger(console)), new ArrayList<>(addons), settings::get, now::get);
      manager.discover();
      RegistrySet.Builder vocabulary = RegistrySet.coreBuilder();
      manager.contribute(vocabulary);
      RegistrySet registries = vocabulary.build();
      IntegrationReport questsReport = manager.report("quests_plus").orElseThrow();
      check(questsReport.state() == IntegrationState.ACTIVE && "2.1.0".equals(questsReport.version()) && questsReport.kind() == Integration.Kind.ADDON,
         "it is ACTIVE with its plugin's version");
      check(manager.report("quests").orElseThrow().state() == IntegrationState.INCOMPATIBLE && !registries.placeholders().find("quests_plus_level").value(null).equals("clash"),
         "a plugin whose names clash with another's is INCOMPATIBLE, and the first keeps its own");

      List<String> dropped = new ArrayList<>();
      boolean rebuilt = AddonExamples.dropInvalid(addons, registries,
         addon -> manager.report(addon.id()).map(report -> report.state() != IntegrationState.INCOMPATIBLE).orElse(false),
         (addon, text) -> dropped.add(addon.displayName() + ": " + text));
      check(rebuilt && dropped.size() == 1 && dropped.get(0).startsWith("QuestsPlus: quests_plus_broken was not added"),
         "an entry whose example does not load is dropped, with one line naming the plugin and the entry " + dropped);
      check(registries.events().find("quests_plus_broken") != null, "(it was in the first build)");
      RegistrySet.Builder again = RegistrySet.coreBuilder();
      manager.contribute(again);
      registries = again.build();
      check(registries.events().find("quests_plus_broken") == null && registries.events().find("quests_plus_quest_done") != null,
         "the registries are built again without it, the rest kept");
      addons.forEach(addon -> addon.activeWhen(() -> manager.isActive(addon.id())));
      manager.start(new Integration.Services((player, method, server) -> { }));

      section("the vocabulary in the registries, as the editors and the Wiki read it");
      TriggerEventRegistry.Event event = registries.events().find("quests_plus_quest_done");
      check("QuestsPlus".equals(event.presentation().source()) && "quests_plus".equals(event.requires())
         && event.provides().equals(List.of("quests_plus_quest", "quests_plus_reward")) && event.example().contains("on: quests_plus_quest_done")
         && event.capabilities().contains(TriggerEventRegistry.Capability.EVENT_SOURCE), "an event: listed under the plugin, needs it, fills its values, has its example");
      TriggerType tag = event.runtime();
      check(tag.isPluginEvent() && "quests_plus_quest_done".equals(tag.id) && TriggerType.parse("quests_plus_quest_done") == tag
         && TriggerType.validValues().contains("quests_plus_quest_done") && !TriggerType.validValues().contains("plugin_event_6"),
         "it runs under a spare tag that took its id; unbound tags are never listed");
      check(registries.events().find("quests_plus_season_start").context() == TriggerEventRegistry.ExecutionContext.PROXY, "a proxy event runs for the proxy");
      ConditionRegistry.Leaf leaf = registries.conditions().find(ConditionRegistry.Scope.PLAYER, "quests_plus_has_quest");
      check(leaf != null && leaf.fact() == ConditionRegistry.Fact.PLUGIN && "quests_plus".equals(leaf.requires())
         && !DryRunContext.empty().knows(ConditionRegistry.Fact.PLUGIN), "a condition reads the PLUGIN fact, which a dry run never assumes");
      check(registries.placeholders().isKnown("quests_plus_level") && registries.placeholders().isKnown("limits_p31"), "the placeholders are known");

      section("triggers on a plugin's event, run by the real runtime");
      // messages and the parser read the running plugin's placeholders (Usefuls.placeholders()), as on a proxy
      VelocityConduit early = new VelocityConduit();
      java.lang.reflect.Field earlyField = VelocityConduit.class.getDeclaredField("registries");
      earlyField.setAccessible(true);
      earlyField.set(early, registries);
      VelocityConduit.instance = early;
      Path dir = Files.createTempDirectory("m32c");
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), QUEUED, (message, error) -> { });
      PlayerVars.install(store);
      Problems problems = new Problems();
      TriggerSet set = triggers(problems, registries,
         "triggers:",
         "  quest-done:",
         "    on: quests_plus_quest_done",
         "    conditions:",
         "      - quests_plus_has_quest: [dragon, goblin]",
         "    actions:",
         "      - type: message",
         "        message: \"Done %quests_plus_quest% for %quests_plus_reward% at level %quests_plus_level%\"",
         "      - type: message",
         "        message: \"Tag %quests_plus_tag:gold%\"",
         "  party:",
         "    on: quests_plus_quest_done",
         "    conditions:",
         "      - quests_plus_in_party: true",
         "    actions:",
         "      - type: message",
         "        message: Party",
         "  solo:",
         "    on: quests_plus_quest_done",
         "    conditions:",
         "      - quests_plus_in_party: false",
         "    actions:",
         "      - type: message",
         "        message: Solo",
         "  join-party:",
         "    on: join",
         "    conditions:",
         "      - quests_plus_in_party: true",
         "    actions:",
         "      - type: message",
         "        message: JoinParty",
         "  season:",
         "    on: quests_plus_season_start",
         "    actions:",
         "      - type: broadcast",
         "        message: \"Season %quests_plus_season%\"",
         "  callable:",
         "    on: chain",
         "    external: true",
         "    actions:",
         "      - type: message",
         "        message: Callable");
      check(!problems.hasErrors() && problems.entries().stream().noneMatch(entry -> String.valueOf(entry).contains("quests_plus")),
         "they load without a problem: the event, its values, the placeholders and the conditions are known " + problems.entries());
      Problems wrongValue = new Problems();
      triggers(wrongValue, registries, "triggers:", "  odd:", "    on: join", "    conditions:", "      - quests_plus_in_party: maybe", "    actions:",
         "      - type: message", "        message: x");
      check(wrongValue.hasErrors(), "a BOOLEAN condition takes true or false");
      TriggerManager runtime = new TriggerManager(store, (message, error) -> { }, QUEUED, now::get, registries);
      runtime.apply(set, ChainSettings.DEFAULTS);
      List<String> heard = new ArrayList<>();
      AtomicBoolean online = new AtomicBoolean(true);
      Player alex = player("Alex", online, heard);

      check(throwsWith(() -> questDone.fire(alex, Map.of("quest", "dragon")), IllegalStateException.class, "ConduitReadyEvent"),
         "a plugin cannot fire before the API is ready");
      service.ready(new ApiService.Live(List::of, Map::of, () -> runtime.current().all(), manager::reports, runtime.history(), runtime, store, () -> 7));
      levels.put(alex.getUniqueId(), 3);
      questsOf.add("goblin");
      check(questDone.fire(alex, Map.of("quest", "<b>dragon</b>", "reward", "100 &6coins")) && heard.isEmpty() && !QUEUE.isEmpty(),
         "firing hands the event to the scheduler");
      drain();
      check(heard.contains("Done <b>dragon</b> for 100 &6coins at level 3"), "its triggers run with its values and the plugin's placeholder, as plain text " + heard);
      check(heard.stream().anyMatch(line -> line.startsWith("Tag <red>gold&cxxx") && line.length() == "Tag ".length() + 1_000),
         "a placeholder with an argument; its value is plain text cut to 1,000 characters");
      RunHistory.Entry ran = latest(runtime, "quest-done");
      check(ran != null && ran.outcome() == RunHistory.Outcome.RAN && "quests_plus_quest_done".equals(ran.event()), "the history names the event by its id");
      RunHistory.Entry party = latest(runtime, "party");
      check(party != null && party.outcome() == RunHistory.Outcome.SKIPPED && !heard.contains("Party"), "a BOOLEAN condition that does not hold skips");
      check(heard.contains("Solo"), "false needs the fact not to hold");
      inParty.set(true);
      heard.clear();
      questDone.fire(alex, Map.of("quest", "dragon"));
      drain();
      check(heard.contains("Party") && heard.contains("Done dragon for  at level 3"), "once it holds the trigger runs; a value left out is empty");
      check(!heard.contains("Solo"), "and the trigger that needs it not to hold does not");
      heard.clear();
      runtime.connected(alex, null);
      drain();
      check(heard.contains("JoinParty"), "a plugin's condition works on a built-in event too");
      questsOf.clear();
      heard.clear();
      questDone.fire(alex, Map.of());
      drain();
      check(heard.stream().noneMatch(line -> line.startsWith("Done")), "a TEXT_OR_LIST condition: none of the listed quests, no run");
      TriggerInfo info = service.definitions().trigger("quest-done").orElseThrow();
      check(info.events().equals(List.of("quests_plus_quest_done")), "the API lists the trigger's event by its id");

      check(throwsWith(() -> questDone.fire(alex, Map.of("level", "1")), IllegalArgumentException.class, "is not a value of")
         && throwsWith(() -> questDone.fire(alex, Map.of("quest", "x".repeat(1_001))), IllegalArgumentException.class, "longer than 1000")
         && throwsWith(() -> questDone.fire(Map.of()), IllegalArgumentException.class, "runs for a player")
         && throwsWith(() -> season.fire(alex, Map.of()), IllegalArgumentException.class, "runs for the proxy"),
         "an undeclared value, one too long and the wrong kind of firing are refused");
      online.set(false);
      check(!questDone.fire(alex, Map.of()), "an offline player: nothing is fired");
      online.set(true);
      check(!broken.fire(alex, Map.of()), "a dropped event fires nothing");
      check(season.fire(Map.of("season", "3")), "a proxy event fires");
      drain();
      RunHistory.Entry seasonRun = latest(runtime, "season");
      check(seasonRun != null && "quests_plus_season_start".equals(seasonRun.event()) && seasonRun.playerId() == null, "its triggers run once for the proxy");

      section("limits and guards");
      now.addAndGet(1000);
      int accepted = 0;
      for (int index = 0; index < ConduitEvent.MAX_FIRES_PER_SECOND + 5; index++) {
         accepted += questDone.fire(alex, Map.of()) ? 1 : 0;
      }

      drain();
      check(accepted == ConduitEvent.MAX_FIRES_PER_SECOND, "a plugin fires at most 5,000 events a second (" + accepted + ")");
      now.addAndGet(1000);
      check(questDone.fire(alex, Map.of()), "and again the next second");
      drain();
      long errorsBefore = manager.report("quests_plus").orElseThrow().errors();
      String slow = registries.placeholders().find("quests_plus_slow").value(alex);
      check("slow".equals(slow) && manager.report("quests_plus").orElseThrow().errors() == errorsBefore + 1
         && console.stream().anyMatch(line -> line.contains("took 60 ms")), "a call slower than 50 ms still answers, and counts as an error");
      boom.set(true);
      String failedValue = registries.placeholders().find("quests_plus_boom").value(alex);
      check(failedValue.isEmpty() && manager.isActive("quests_plus"), "a call that throws gives an empty value");
      registries.placeholders().find("quests_plus_boom").value(alex);
      check(!manager.isActive("quests_plus") && manager.report("quests_plus").orElseThrow().state() == IntegrationState.FAILED,
         "too many errors in a minute (failure-threshold) switch the plugin to FAILED");
      check(registries.placeholders().find("quests_plus_level").value(alex).isEmpty() && !questDone.fire(alex, Map.of()),
         "then its placeholders are empty and its events are not fired");
      inParty.set(true);
      heard.clear();
      runtime.connected(alex, null);
      drain();
      check(!heard.contains("JoinParty"), "and its conditions are not met (the plugin is not asked)");
      boom.set(false);
      check(manager.check().rearmed().contains("quests_plus") && manager.isActive("quests_plus")
         && "3".equals(registries.placeholders().find("quests_plus_level").value(alex)), "/velocityconduit integrations check re-admits it");

      section("off in config.yaml");
      IntegrationManager offManager = new IntegrationManager(new Integration.Context(new Object(), null, logger(console)), new ArrayList<>(addons),
         () -> parsed, now::get);
      offManager.discover();
      RegistrySet.Builder offVocabulary = RegistrySet.coreBuilder();
      offManager.contribute(offVocabulary);
      RegistrySet offRegistries = offVocabulary.build();
      check(offManager.report("quests_plus").orElseThrow().state() == IntegrationState.DISABLED && offRegistries.events().find("quests_plus_quest_done") != null,
         "switched off: DISABLED, its vocabulary still declared so definitions stay valid");
      addons.get(0).activeWhen(() -> offManager.isActive("quests_plus"));
      check(!questDone.fire(alex, Map.of()) && offRegistries.placeholders().find("quests_plus_level").value(alex).isEmpty(),
         "nothing fires and its placeholders are empty");
      // the scope's "off": nothing runs or is written either (a run, a counter reset, a variable)
      CompletableFuture<RunResult> offRun = service.triggers(questsPlus).run("callable", alex);
      drain();
      RunResult offResult = offRun.getNow(null);
      check(offResult != null && offResult.status() == RunResult.Status.REFUSED && offResult.reasonCode().equals(Optional.of("runtime.addon.inactive")),
         "switched off: it starts no trigger " + offResult);
      check(!service.triggers(questsPlus).resetCounters(alex.getUniqueId(), "callable"), "nor clears counters");
      check(throwsWith(() -> service.variables(questsPlus).set(alex.getUniqueId(), "quests_plus_stage", "3"), IllegalStateException.class, "switched off")
         && throwsWith(() -> service.variables(questsPlus).remove(alex.getUniqueId(), "quests_plus_stage"), IllegalStateException.class, "switched off"),
         "nor writes a variable");
      check(service.variables(questsPlus).get(alex.getUniqueId(), "quests_plus_stage").isEmpty(), "reading stays allowed");
      addons.get(0).activeWhen(() -> manager.isActive("quests_plus"));
      heard.clear();
      CompletableFuture<RunResult> onRun = service.triggers(questsPlus).run("callable", alex);
      drain();
      RunResult onResult = onRun.getNow(null);
      service.variables(questsPlus).set(alex.getUniqueId(), "quests_plus_stage", "3");
      check(onResult != null && onResult.status() == RunResult.Status.RAN && heard.contains("Callable")
         && service.variables(questsPlus).get(alex.getUniqueId(), "quests_plus_stage").equals(Optional.of("3")), "switched on again: it runs and writes " + onResult);
      // found on a real proxy: integrations are discovered before the first full load, so config.yaml's integrations
      // section must already be read when ConfigManager is built, or off never applies at start-up
      Path startupConfig = Files.createTempFile("m32c-config", ".yaml");
      Files.writeString(startupConfig, "integrations:\n  quests_plus: off\n  veloauth: off\n  call-timeout: 2s\n");
      IntegrationManager.acceptAddonIds(List.of("quests_plus"));
      IntegrationSettings atStartup = ConfigManager.readIntegrationSettings(startupConfig.toFile());
      check(atStartup.off().contains("quests_plus") && atStartup.off().contains("veloauth"),
         "start-up reads integrations.<id>: off before discovery " + atStartup.off());
      check(ConfigManager.readIntegrationSettings(startupConfig.resolveSibling("m32c-missing.yaml").toFile()) == IntegrationSettings.DEFAULTS,
         "a missing config.yaml reads as the defaults");
      Files.deleteIfExists(startupConfig);
      String managerSource = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/configs/ConfigManager.java")).replace("\r\n", "\n");
      String pluginSource = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java")).replace("\r\n", "\n");
      int constructor = managerSource.indexOf("public ConfigManager(VelocityConduit plugin)");
      check(constructor >= 0 && managerSource.indexOf("this.integrationSettings = readIntegrationSettings(", constructor) > constructor
         && managerSource.indexOf("this.integrationSettings = readIntegrationSettings(", constructor) < managerSource.indexOf("\n   }\n", constructor),
         "the ConfigManager constructor reads the integrations section");
      check(pluginSource.indexOf("acceptAddonIds(") < pluginSource.indexOf("new ConfigManager(this)")
         && pluginSource.indexOf("new ConfigManager(this)") < pluginSource.indexOf("this.integrations.discover()"),
         "start-up order: plugin ids, then config.yaml, then discovery");

      section("a plugin's values in a console command");
      // a console line refuses a value with whitespace from anything outside: the client, a variable, another plugin
      check(registries.placeholders().outsideText("quests_plus_level") && registries.placeholders().outsideText("quests_plus_tag")
         && registries.placeholders().find("quests_plus_level").outside(), "another plugin's placeholders count as outside text");
      check(registries.placeholders().outsideText("var") && registries.placeholders().outsideText("player_locale")
         && !registries.placeholders().outsideText("player_name") && !registries.placeholders().outsideText("proxy_total_players"),
         "as the client's and the variables do; the proxy's own values do not");

      section("the API's view");
      IntegrationInfo seen = service.integrations().stream().filter(one -> one.id().equals("quests_plus")).findFirst().orElseThrow();
      check(seen.kind() == IntegrationInfo.Kind.ADDON && "QuestsPlus".equals(seen.displayName()), "integrations() lists the plugin as an ADDON");

      store.close();
      System.out.println();
      System.out.println("M32cCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
