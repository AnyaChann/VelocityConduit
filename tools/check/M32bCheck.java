import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.addon.ApiService;
import com.bachcter.velocityconduit.api.PlayerVariables;
import com.bachcter.velocityconduit.api.RunRecord;
import com.bachcter.velocityconduit.api.RunResult;
import com.bachcter.velocityconduit.api.Triggers;
import com.bachcter.velocityconduit.api.event.ConduitCommandUseEvent;
import com.bachcter.velocityconduit.api.event.ConduitDefinitionsLoadEvent;
import com.bachcter.velocityconduit.api.event.ConduitTriggerRunEvent;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.Problems;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.tree.LiteralCommandNode;
import com.velocitypowered.api.command.CommandSource;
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
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M32b: acting and observing through the API, on the real trigger runtime and the real state store (as M20HistoryCheck
 * drives them). The {@code external} setting (parser, schema); triggers().run: a callable trigger runs, its conditions
 * and {@code once} skip it, the history names the plugin, a trigger that is not callable is refused and recorded, an
 * unknown one and an offline player are refused and not recorded, the work waits for the scheduler, the rate limit,
 * readiness; resetCounters re-arms only a callable trigger; variables (namespace, the pools beside set_var, literal
 * values, refusals); the three events, their contents, posted from the real hooks (the history listener, the executor
 * every registered command runs through, the reload listener).
 */
public final class M32bCheck {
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

   /** Scheduled work runs only when drained, so a check can see that nothing ran on the caller's thread. */
   private static final Deque<Runnable> QUEUE = new ArrayDeque<>();
   private static final ActionSequence.Scheduler QUEUED = (delay, task) -> QUEUE.add(task);

   private static void drain() {
      for (int guard = 0; !QUEUE.isEmpty() && guard < 100_000; guard++) {
         QUEUE.poll().run();
      }
   }

   private static ServerConnection on(String server) {
      return (ServerConnection) Proxy.newProxyInstance(M32bCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
         m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
   }

   private static Player player(String name, AtomicBoolean online, List<String> received) {
      UUID id = UUID.nameUUIDFromBytes(name.getBytes(StandardCharsets.UTF_8));
      return (Player) Proxy.newProxyInstance(M32bCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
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

   private static TriggerSet triggers(Problems problems, String... lines) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(String.join("\n", lines).getBytes(StandardCharsets.UTF_8)));
      return TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
   }

   private static RunResult result(CompletableFuture<RunResult> future) {
      drain();
      return future.getNow(null);
   }

   private static RunHistory.Entry latest(TriggerManager manager, String trigger) {
      List<RunHistory.Entry> found = manager.history().newest(RunHistory.forTrigger(trigger), 1);
      return found.isEmpty() ? null : found.get(0);
   }

   private static String detailKey(RunHistory.Entry entry) {
      return entry == null || entry.detail() == null ? "" : String.valueOf(entry.detail().key());
   }

   public static void main(String[] args) throws Exception {
      section("external: the parser and the editor's schema");
      Problems problems = new Problems();
      TriggerSet set = triggers(problems,
         "triggers:",
         "  daily:",
         "    on: chain",
         "    external: true",
         "    once: true",
         "    actions:",
         "      - type: message",
         "        message: Reward",
         "  vip-only:",
         "    on: chain",
         "    external: true",
         "    conditions:",
         "      - permission: vip.reward",
         "    actions:",
         "      - type: message",
         "        message: VIP",
         "  show-tag:",
         "    on: [join, chain]",
         "    external: true",
         "    actions:",
         "      - type: message",
         "        message: \"Tag: %var:quests_plus_tag%\"",
         "  private:",
         "    on: chain",
         "    actions:",
         "      - type: message",
         "        message: Private",
         "  welcome-once:",
         "    on: [join, chain]",
         "    once: true",
         "    actions:",
         "      - type: message",
         "        message: Welcome once",
         "  joiner:",
         "    on: join",
         "    external: true",
         "    actions:",
         "      - type: message",
         "        message: Joined");
      check(!problems.hasErrors(), "the triggers load " + (problems.hasErrors() ? problems.entries() : ""));
      check(set.find("daily").external() && set.find("show-tag").external() && !set.find("private").external(),
         "external: true is read, and false by default");
      check(problems.entries().stream().anyMatch(entry -> entry.where().contains("joiner") && entry.text() != null
         && "diag.triggerFactory.externalOnlyChain".equals(entry.text().key())), "external on a trigger that does not listen to chain warns");
      Problems wrong = new Problems();
      triggers(wrong, "triggers:", "  odd:", "    on: chain", "    external: maybe", "    actions:", "      - type: message", "        message: x");
      check(wrong.hasErrors(), "external: maybe is an error (true or false)");
      TriggerSchema schema = new TriggerSchema(RegistrySet.builtIns().build());
      check(schema.rule(TriggerSchema.Field.EXTERNAL, Set.of("chain"), "player").shown()
         && schema.rule(TriggerSchema.Field.EXTERNAL, Set.of("join", "chain"), "player").shown()
         && !schema.rule(TriggerSchema.Field.EXTERNAL, Set.of("join"), "player").shown(), "the editors offer it only beside chain");

      Path dir = Files.createTempDirectory("m32b");
      AtomicLong now = new AtomicLong(1_800_000_000_000L);
      JsonStateStore store = JsonStateStore.open(dir.resolve("state.json"), QUEUED, (message, error) -> { });
      PlayerVars.install(store);
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, QUEUED, now::get, RegistrySet.builtIns().build());
      manager.apply(set, ChainSettings.DEFAULTS);

      List<Object> posted = new CopyOnWriteArrayList<>();
      Object questsPlus = new Object();
      Object other = new Object();
      Object quests = new Object();
      Map<Object, String> plugins = new IdentityHashMap<>();
      plugins.put(questsPlus, "quests-plus");
      plugins.put(other, "other-plugin");
      plugins.put(quests, "quests");
      ApiService service = new ApiService(VelocityConduit.VERSION, VelocityConduit.ID, plugin -> Optional.ofNullable(plugins.get(plugin)), posted::add, now::get);
      manager.history().setListener(service::triggerDecision);

      section("before the definitions are loaded");
      Triggers early = service.triggers(questsPlus);
      List<String> alexHeard = new ArrayList<>();
      AtomicBoolean alexOnline = new AtomicBoolean(true);
      Player alex = player("Alex", alexOnline, alexHeard);
      check(throwsWith(() -> early.run("daily", alex), IllegalStateException.class, "ConduitReadyEvent"), "run() throws until the API is ready");
      check(!early.resetCounters(alex.getUniqueId(), "daily"), "resetCounters() does nothing until then");
      PlayerVariables earlyVars = service.variables(questsPlus);
      check(earlyVars.get(alex.getUniqueId(), "x").isEmpty() && earlyVars.all(alex.getUniqueId()).isEmpty(), "variables read empty until then");
      check(throwsWith(() -> earlyVars.set(alex.getUniqueId(), "quests_plus_a", "1"), IllegalStateException.class, null), "and refuse writes");
      check(throwsWith(() -> service.triggers(new Object()), IllegalArgumentException.class, "not a plugin instance"),
         "triggers() needs a plugin instance");

      service.ready(new ApiService.Live(List::of, Map::of, () -> manager.current().all(), List::of, manager.history(), manager, store));
      posted.clear();

      section("triggers().run");
      Triggers api = service.triggers(questsPlus);
      CompletableFuture<RunResult> first = api.run("DAILY", alex);
      check(!first.isDone() && QUEUE.size() == 1 && alexHeard.isEmpty(), "nothing runs on the caller's thread: the work waits for the scheduler");
      RunResult ran = result(first);
      check(ran != null && ran.status() == RunResult.Status.RAN && ran.reason().isEmpty(), "a callable trigger runs (its name ignoring case)");
      check(alexHeard.contains("Reward"), "its actions run for the player");
      RunHistory.Entry entry = latest(manager, "daily");
      check(entry != null && entry.outcome() == RunHistory.Outcome.RAN && "chain".equals(entry.event())
         && "runtime.history.ran.external".equals(detailKey(entry)) && entry.detail().english().contains("quests-plus"),
         "the history records it on chain, started by the plugin");
      ConduitTriggerRunEvent ranEvent = posted.stream().filter(ConduitTriggerRunEvent.class::isInstance).map(ConduitTriggerRunEvent.class::cast)
         .filter(event -> event.record().trigger().equals("daily")).findFirst().orElse(null);
      check(ranEvent != null && ranEvent.record().outcome() == RunRecord.Outcome.RAN && ranEvent.record().count() == 1
         && ranEvent.record().playerId().equals(Optional.of(alex.getUniqueId())) && ranEvent.plugin().equals(Optional.of("quests-plus"))
         && ranEvent.record().first().toEpochMilli() == now.get(), "ConduitTriggerRunEvent carries the decision and the plugin");

      RunResult again = result(api.run("daily", alex));
      check(again.status() == RunResult.Status.SKIPPED && again.reasonCode().equals(Optional.of("runtime.history.skipped.maxTimes")),
         "once: the second run is skipped, with the limit as the reason");
      entry = latest(manager, "daily");
      check(entry.outcome() == RunHistory.Outcome.SKIPPED && "runtime.history.skipped.external".equals(detailKey(entry))
         && entry.detail().english().contains("quests-plus"), "the skip is recorded with the plugin's name");
      check(api.resetCounters(alex.getUniqueId(), "daily"), "resetCounters forgets a callable trigger's counters");
      check(result(api.run("daily", alex)).status() == RunResult.Status.RAN, "after which it runs again");
      manager.connected(alex, null);
      drain();
      check(alexHeard.contains("Welcome once") && store.runCount(alex.getUniqueId(), "welcome-once") == 1, "(a trigger that is not callable ran on join)");
      alexHeard.clear();
      check(!api.resetCounters(alex.getUniqueId(), "welcome-once") && store.runCount(alex.getUniqueId(), "welcome-once") == 1
         && !api.resetCounters(alex.getUniqueId(), "nope"), "resetCounters leaves a trigger that is not callable alone, and refuses one not loaded");

      RunResult vip = result(api.run("vip-only", alex));
      check(vip.status() == RunResult.Status.SKIPPED && vip.reasonCode().equals(Optional.of("runtime.history.skipped.conditions"))
         && !alexHeard.contains("VIP"), "its conditions apply");

      RunResult notCallable = result(api.run("private", alex));
      check(notCallable.status() == RunResult.Status.REFUSED && notCallable.reasonCode().equals(Optional.of("runtime.history.skipped.notExternal"))
         && !alexHeard.contains("Private"), "a chain target without external: true is refused");
      entry = latest(manager, "private");
      check(entry != null && entry.outcome() == RunHistory.Outcome.SKIPPED && entry.detail().english().contains("quests-plus"),
         "and recorded, so the admin sees a plugin wants it");
      check(result(api.run("joiner", alex)).status() == RunResult.Status.REFUSED && !alexHeard.contains("Joined"),
         "external on a trigger that does not listen to chain does not make it callable");
      int linesBefore = manager.history().count(RunHistory.all());
      RunResult unknown = result(api.run("nope", alex));
      check(unknown.status() == RunResult.Status.REFUSED && unknown.reasonCode().equals(Optional.of("runtime.api.unknownTrigger"))
         && manager.history().count(RunHistory.all()) == linesBefore, "an unknown trigger is refused and not recorded");
      alexOnline.set(false);
      RunResult offline = result(api.run("show-tag", alex));
      check(offline.status() == RunResult.Status.REFUSED && offline.reasonCode().equals(Optional.of("runtime.api.playerOffline")),
         "an offline player is refused");
      alexOnline.set(true);

      section("rate limit");
      Triggers busy = service.triggers(other);
      List<CompletableFuture<RunResult>> burst = new ArrayList<>();
      for (int index = 0; index < Triggers.MAX_RUNS_PER_SECOND; index++) {
         burst.add(busy.run("nope", alex));
      }

      CompletableFuture<RunResult> tooMany = busy.run("nope", alex);
      check(burst.stream().noneMatch(CompletableFuture::isDone) && tooMany.isDone()
         && tooMany.getNow(null).reasonCode().equals(Optional.of("runtime.api.rateLimit")), "one run more than 5,000 in one second is refused at once");
      check(!api.run("nope", alex).isDone(), "the limit is per plugin");
      now.addAndGet(1000);
      check(!busy.run("nope", alex).isDone(), "a second later it may run again");
      drain();

      section("variables");
      // the pools, through the pure rule first (namespaces claimed so far: quests_plus, from variables() above)
      Map<String, String> full = new HashMap<>();
      for (int index = 0; index < PlayerVars.MAX_PER_PLUGIN; index++) {
         full.put("quests_plus_v" + index, "1");
      }

      for (int index = 0; index < PlayerVars.MAX_PER_PLAYER - 1; index++) {
         full.put("shared_v" + index, "1");
      }

      check(PlayerVars.apply(full, "shared_last", PlayerVars.Op.SET, "1").ok(), "a plugin's variables do not use the 200 shared ones");
      Map<String, String> sharedFull = PlayerVars.apply(full, "shared_last", PlayerVars.Op.SET, "1").vars();
      check(!PlayerVars.apply(sharedFull, "shared_more", PlayerVars.Op.SET, "1").ok(), "the shared pool holds 200 (set_var)");
      check(!PlayerVars.apply(sharedFull, "quests_plus_more", PlayerVars.Op.SET, "1").ok(), "a plugin's pool holds 200, whoever writes");
      check(PlayerVars.apply(sharedFull, "quests_plus_v0", PlayerVars.Op.SET, "2").ok(), "changing an existing variable needs no room");
      service.variables(quests);
      check("quests_plus".equals(PlayerVars.poolOf("quests_plus_a")) && "quests".equals(PlayerVars.poolOf("quests_a"))
         && PlayerVars.poolOf("other_a") == null, "a variable belongs to the longest namespace it starts with");

      PlayerVariables vars = service.variables(questsPlus);
      UUID id = alex.getUniqueId();
      check("quests_plus".equals(vars.namespace()), "the namespace is the plugin id with - turned into _");
      vars.set(id, "quests_plus_stage", "3");
      check(vars.get(id, "quests_plus_stage").equals(Optional.of("3")) && "3".equals(PlayerVars.get(id, "quests_plus_stage")),
         "a variable set through the API is the one triggers read");
      store.changeVar(id, "rank", PlayerVars.Op.SET, "gold");
      check(vars.get(id, "rank").equals(Optional.of("gold")) && vars.all(id).equals(Map.of("quests_plus_stage", "3", "rank", "gold")),
         "a plugin reads every variable");
      check(throwsWith(() -> vars.all(id).put("x", "y"), UnsupportedOperationException.class, null), "all() is immutable");
      check(throwsWith(() -> vars.set(id, "rank", "x"), IllegalArgumentException.class, "not one of this plugin's variables")
         && "gold".equals(PlayerVars.get(id, "rank")), "it writes only its own");
      check(throwsWith(() -> vars.set(id, "quests_plus_Bad", "x"), IllegalArgumentException.class, "not a variable name")
         && throwsWith(() -> vars.set(id, "quests_plus_" + "x".repeat(30), "x"), IllegalArgumentException.class, "not a variable name"),
         "an invalid name is refused");
      check(throwsWith(() -> vars.set(id, "quests_plus_long", "x".repeat(1_001)), IllegalArgumentException.class, "at most 1000"),
         "a value over 1,000 characters is refused");
      vars.set(id, "quests_plus_tag", "<red>x &c");
      alexHeard.clear();
      result(api.run("show-tag", alex));
      check(alexHeard.contains("Tag: <red>x &c"), "a value stays plain text when a trigger shows it");
      for (int index = vars.all(id).keySet().stream().filter(name -> name.startsWith("quests_plus_")).mapToInt(name -> 1).sum();
           index < PlayerVariables.MAX_PER_PLUGIN; index++) {
         vars.set(id, "quests_plus_fill" + index, "1");
      }

      check(throwsWith(() -> vars.set(id, "quests_plus_one_more", "1"), IllegalStateException.class, null), "the 17th variable of a plugin is refused");
      vars.set(id, "quests_plus_stage", "4");
      check("4".equals(PlayerVars.get(id, "quests_plus_stage")), "an existing one can still change");
      check(store.changeVar(id, "rank2", PlayerVars.Op.SET, "x").ok(), "set_var's shared pool is not affected");
      check(vars.remove(id, "quests_plus_stage") && !vars.remove(id, "quests_plus_stage") && vars.get(id, "quests_plus_stage").isEmpty(),
         "remove() says whether it was set");
      check(throwsWith(() -> vars.remove(id, "rank"), IllegalArgumentException.class, null), "it removes only its own");

      section("ConduitCommandUseEvent, from the executor every registered command runs through");
      YamlDocument commandsYaml = YamlDocument.create(new ByteArrayInputStream(String.join("\n",
         "commands:",
         "  greet:",
         "    type: message_self",
         "    command: /greet",
         "    message: Hello",
         "    aliases:",
         "    - hi",
         "    subcommands:",
         "      loud:",
         "        type: message_self",
         "        command: /loud",
         "        message: HELLO",
         "  secret:",
         "    type: message_self",
         "    command: /secret",
         "    message: shh",
         "    permission: example.secret").getBytes(StandardCharsets.UTF_8)));
      Problems commandProblems = new Problems();
      CommandsManager.ParsedCommands parsed = CommandsManager.parseCommands(
         List.of(new ConfigManager.Source("commands/test.yml", commandsYaml.getSection("commands"))), commandProblems, RegistrySet.builtIns().build());
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      for (BaseCommand command : parsed.commands()) {
         List<BaseCommand> children = parsed.subcommands().getOrDefault(command.name, List.of());
         for (String label : java.util.stream.Stream.concat(java.util.stream.Stream.of(command.name), command.aliases.stream()).toList()) {
            LiteralCommandNode<CommandSource> node = CommandRegisterer.tree(label, command, children, CommandRegisterer.proxyExecutor(command), false).build();
            dispatcher.getRoot().addChild(node);
         }
      }

      CommandRegisterer.onUse((command, reached, player, line) -> service.commandUsed(command.name, reached == command ? null : reached.name, player, line));
      posted.clear();
      alexHeard.clear();
      dispatcher.execute("hi loud", alex);
      ConduitCommandUseEvent used = posted.stream().filter(ConduitCommandUseEvent.class::isInstance).map(ConduitCommandUseEvent.class::cast).findFirst().orElse(null);
      check(alexHeard.contains("HELLO"), "the command runs");
      check(used != null && "greet".equals(used.command()) && used.subcommand().equals(Optional.of("loud")) && used.player() == alex
         && "hi".equals(used.label()) && "hi loud".equals(used.line()), "the event names the command, the subcommand, the player, the alias typed and the line");
      posted.clear();
      dispatcher.execute("greet", alex);
      used = posted.stream().filter(ConduitCommandUseEvent.class::isInstance).map(ConduitCommandUseEvent.class::cast).findFirst().orElse(null);
      check(used != null && used.subcommand().isEmpty() && "greet".equals(used.label()), "without a subcommand it has none");
      posted.clear();
      alexHeard.clear();
      dispatcher.execute("secret", alex);
      check(posted.stream().noneMatch(ConduitCommandUseEvent.class::isInstance) && !alexHeard.contains("shh"),
         "a player without the permission posts nothing");
      CommandRegisterer.onUse((command, reached, player, line) -> {
         throw new IllegalStateException("a broken listener");
      });
      alexHeard.clear();
      dispatcher.execute("greet", alex);
      check(alexHeard.contains("Hello"), "a listener that throws does not stop the command");
      CommandRegisterer.onUse(null);

      section("ConduitDefinitionsLoadEvent");
      posted.clear();
      service.definitionsLoaded(ApiService.LoadCause.EDITOR, false, 3, 4, 1, 2);
      ConduitDefinitionsLoadEvent load = (ConduitDefinitionsLoadEvent) posted.get(0);
      check(load.cause() == ConduitDefinitionsLoadEvent.Cause.EDITOR && !load.applied() && load.commands() == 3 && load.triggers() == 4
         && load.errors() == 1 && load.warnings() == 2, "it carries the cause, whether it went live, the counts and the problems");
      check(ConduitDefinitionsLoadEvent.Cause.values().length == ApiService.LoadCause.values().length, "every internal cause has an API counterpart");
      String plugin = Files.readString(Path.of("src/main/java/com/bachcter/velocityconduit/VelocityConduit.java"), StandardCharsets.UTF_8);
      check(plugin.contains("this.commandsManager::reloadForEditor") && plugin.contains("this.commandsManager.onReload(")
         && plugin.contains("LoadCause.STARTUP"), "the plugin posts it for the start, the reload command and the editors' reloads");
      check(plugin.contains("this.api.triggerDecision(") && plugin.contains("CommandRegisterer.onUse("), "and wires the other two hooks");

      store.close();
      System.out.println();
      System.out.println("M32bCheck: " + passed + " passed, " + failed + " failed");
      if (failed > 0) {
         System.exit(1);
      }
   }
}
