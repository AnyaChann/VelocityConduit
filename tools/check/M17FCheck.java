import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.SetVarAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.integration.IntegrationManager;
import com.bachcter.velocityconduit.integration.IntegrationSettings;
import com.bachcter.velocityconduit.integration.ProxyIntegration;
import com.bachcter.velocityconduit.integration.ServerStatus;
import com.bachcter.velocityconduit.registry.PlaceholderRegistry;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.triggers.Condition;
import com.bachcter.velocityconduit.triggers.ConditionContext;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.ProxyConditionContext;
import com.bachcter.velocityconduit.triggers.ProxyConditionParser;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerListener;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.Locale;
import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.LocalTime;
import java.time.ZoneId;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.bachcter.velocityconduit.actions.ActionParser;
import com.bachcter.velocityconduit.actions.ClearTitleAction;
import com.bachcter.velocityconduit.actions.ConnectAction;
import com.bachcter.velocityconduit.actions.KickAction;
import com.bachcter.velocityconduit.actions.TablistAction;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.registry.Clocks;
import com.bachcter.velocityconduit.triggers.ExtraConditions;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.CommandType;
import net.kyori.adventure.text.Component;
import com.velocitypowered.api.event.player.PlayerResourcePackStatusEvent;
import com.velocitypowered.api.event.proxy.server.ServerRegisteredEvent;
import com.velocitypowered.api.event.proxy.server.ServerUnregisteredEvent;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.player.ResourcePackInfo;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.AliasAction;
import com.bachcter.velocityconduit.actions.ResourcePackAction;
import com.bachcter.velocityconduit.actions.TransferAction;
import com.bachcter.velocityconduit.triggers.ServerEventsListener;
import com.velocitypowered.api.event.player.PlayerSettingsChangedEvent;
import com.velocitypowered.api.proxy.player.PlayerSettings;
import com.bachcter.velocityconduit.actions.RunRandomAction;
import com.bachcter.velocityconduit.state.Visits;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M17F.1: per-player variables (set_var, var, %var:%), the command event with cancel, the cached backend status
 * (%proxy_server_status:%, %proxy_server_players:%, %proxy_server_max:%, server_up), the actions connect, tablist,
 * clear_title and kick, the conditions time, chance, client_version and run_count, the clock, random and locale
 * placeholders, the kicked event and the server command type; and M17F.2: command arguments, the resource_pack,
 * server_registered and server_unregistered events, the resource_pack and transfer actions, the locale, client_brand
 * and server_online conditions, %run_count:% and %proxy_uptime%, and the alias command type; and M17F.3: run_random,
 * last_seen and locale_change. Real store on disk, real parsers,
 * a real TriggerManager and TriggerListener, real Velocity CommandExecuteEvents in every signed state; only the player
 * is a recording fake.
 */
public final class M17FCheck {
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

   /** A player that records what it is sent; enough of the Velocity Player for actions, conditions and placeholders. */
   private static Player player(UUID id, String name, List<String> received) {
      return (Player) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "getCurrentServer": return Optional.empty();
            case "hasPermission": return Boolean.TRUE;
            case "getPing": return 7L;
            case "sendMessage":
               if (args != null && args.length > 0 && args[0] instanceof net.kyori.adventure.text.Component component) {
                  received.add(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(component));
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

   private static final ActionSequence.Scheduler NOW = (delay, task) -> task.run();

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m17f");
      try {
         variables(dir);
         commands(dir);
         serverStatus();
         actions();
         conditions(dir);
         placeholders();
         kickedAndServer(dir);
         wave2Events(dir);
         wave2Actions();
         wave2Conditions(dir);
         wave2Alias();
         wave3(dir);
      } finally {
         PlayerVars.install(null);
         ServerStatus.setEnabled(false);
      }

      System.out.println();
      System.out.println("M17FCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- per-player variables ----

   private static void variables(Path dir) throws Exception {
      section("variables: the rules");
      PlayerVars.Change set = PlayerVars.apply(Map.of(), "rank", PlayerVars.Op.SET, "vip");
      check(set.ok() && "vip".equals(set.vars().get("rank")), "set stores the text");
      PlayerVars.Change add = PlayerVars.apply(Map.of("coins", "5"), "coins", PlayerVars.Op.ADD, "2.5");
      check(add.ok() && "7.5".equals(add.value()), "add adds numbers (5 + 2.5 = 7.5)");
      check("1".equals(PlayerVars.apply(Map.of(), "visits", PlayerVars.Op.ADD, null).value()), "add on a missing variable starts at 0 and adds 1 by default");
      check(!PlayerVars.apply(Map.of("rank", "vip"), "rank", PlayerVars.Op.ADD, "1").ok(), "nothing is added to a text");
      check(!PlayerVars.apply(Map.of(), "coins", PlayerVars.Op.ADD, "lots").ok(), "only a number is added");
      check(PlayerVars.apply(Map.of("rank", "vip"), "rank", PlayerVars.Op.REMOVE, null).vars().isEmpty(), "remove deletes it");
      check(!PlayerVars.apply(Map.of(), "Rank", PlayerVars.Op.SET, "x").ok() && !PlayerVars.apply(Map.of(), "a-b", PlayerVars.Op.SET, "x").ok(), "names are lower case letters, digits and _");
      check(!PlayerVars.apply(Map.of(), "note", PlayerVars.Op.SET, "x".repeat(1_001)).ok(), "a value longer than 1,000 characters is refused");
      Map<String, String> full = new java.util.HashMap<>();
      for (int i = 0; i < PlayerVars.MAX_PER_PLAYER; i++) full.put("v" + i, "1");
      check(!PlayerVars.apply(full, "one_more", PlayerVars.Op.SET, "x").ok() && PlayerVars.apply(full, "v3", PlayerVars.Op.SET, "2").ok(),
         "a 33rd variable is refused, changing one of the 32 is not");

      section("variables: the state file keeps them");
      Path file = dir.resolve("state.json");
      JsonStateStore store = JsonStateStore.open(file, NOW, (message, error) -> { });
      UUID steve = UUID.randomUUID();
      store.markSeen(steve);
      check(store.changeVar(steve, "visits", PlayerVars.Op.ADD, "3").ok(), "a change is accepted");
      store.rememberName(steve, "Steve");
      store.tryClaim(steve, "welcome", 0, 0);
      store.touch(steve);
      store.resetTriggers(steve, null);
      check("3".equals(store.var(steve, "visits")), "remembering a name, a trigger run, a touch and a trigger reset keep the variables");
      store.flush();
      String json = Files.readString(file, StandardCharsets.UTF_8);
      check(json.contains("\"vars\"") && json.contains("\"visits\": \"3\"") && json.contains("\"version\": 2"), "the file gains an optional \"vars\" object and stays version 2");
      store.close();
      JsonStateStore reopened = JsonStateStore.open(file, NOW, (message, error) -> { });
      check("3".equals(reopened.var(steve, "visits")) && "Steve".equals(reopened.findByName("Steve").isEmpty() ? null : "Steve"), "they come back after a restart");
      reopened.forget(steve);
      check(reopened.var(steve, "visits") == null, "forgetting a player forgets the variables too");
      reopened.close();

      section("variables: set_var, var and %var:%");
      JsonStateStore live = JsonStateStore.open(dir.resolve("live.json"), NOW, (message, error) -> { });
      PlayerVars.install(live);
      List<String> received = new CopyOnWriteArrayList<>();
      UUID alex = UUID.randomUUID();
      Player player = player(alex, "Alex", received);
      ExecutionContext context = new ExecutionContext(player, name -> null);
      ActionOutcome first = new SetVarAction("visits", PlayerVars.Op.ADD, "1", List.of()).runWithOutcome(context).toCompletableFuture().get();
      new SetVarAction("visits", PlayerVars.Op.ADD, "1", List.of()).runWithOutcome(context).toCompletableFuture().get();
      new SetVarAction("greeting", PlayerVars.Op.SET, "hi %player_name%", List.of()).runWithOutcome(context).toCompletableFuture().get();
      check(first.kind() == ActionOutcome.Kind.SUCCESS && "2".equals(live.var(alex, "visits")), "set_var add runs twice: visits = 2");
      check("hi Alex".equals(live.var(alex, "greeting")), "a value's placeholders are filled when the action runs");
      ActionOutcome bad = new SetVarAction("greeting", PlayerVars.Op.ADD, "1", List.of()).runWithOutcome(context).toCompletableFuture().get();
      check(bad.kind() == ActionOutcome.Kind.FAILURE, "adding to a text is a failure outcome, so on_failure can react");
      ActionOutcome noPlayer = new SetVarAction("x", PlayerVars.Op.SET, "1", List.of()).runWithOutcome(ExecutionContext.forProxy(name -> null)).toCompletableFuture().get();
      check(noPlayer.kind() == ActionOutcome.Kind.FAILURE, "without a player it is a failure, never an error");

      RegistrySet registries = RegistrySet.builtIns().build();
      ConditionContext who = new ConditionContext("Alex", "lobby", null, false, node -> true, "", alex);
      check(condition(registries, "visits").test(who) && !condition(registries, "missing").test(who), "var: name is true when the variable is set");
      check(condition(registries, "visits >= 2").test(who) && !condition(registries, "visits > 2").test(who) && condition(registries, "visits = 2.0").test(who),
         "numbers compare as numbers");
      check(condition(registries, "greeting = \"HI ALEX\"").test(who) && condition(registries, "greeting != bye").test(who), "texts compare ignoring case");
      check(condition(registries, "missing != 1").test(who) && !condition(registries, "missing = 1").test(who), "a missing variable is never equal to a value");
      check(!condition(registries, "visits >= 2").test(new ConditionContext("Alex", "lobby", null, false, node -> true, "")), "with no player id (dry run) a var condition does not pass");
      Problems problems = new Problems();
      ConditionParser.parse(List.of(Map.of("var", "visits >= lots")), "test", problems, registries.conditions());
      check(problems.hasErrors(), "an order comparison with a non-number is refused when loading");
      check("You visited 2 times".equals(PlaceholderRegistry.builtIn().replace("You visited %var:visits% times", player))
            && "[]".equals(PlaceholderRegistry.builtIn().replace("[%var:missing%]", player)), "%var:<name>% shows the value, empty when unset");
      live.close();
      PlayerVars.install(null);
   }

   private static Condition condition(RegistrySet set, String text) {
      Problems problems = new Problems();
      Condition parsed = ConditionParser.parse(List.of(Map.of("var", text)), "test", problems, set.conditions());
      if (parsed == null || problems.hasErrors()) {
         throw new IllegalStateException("did not parse: " + text + " " + problems.entries());
      }

      return parsed;
   }

   // ---- the command event ----

   private static void commands(Path dir) throws Exception {
      section("command event: loading");
      String yaml = String.join("\n",
         "triggers:",
         "  no-spawn:",
         "    on: command",
         "    commands: [spawn, \"warp *\"]",
         "    cancel: true",
         "    actions:",
         "      - type: message",
         "        message: \"blocked /%command%\"",
         "  count-commands:",
         "    on: command",
         "    actions:",
         "      - type: set_var",
         "        name: commands",
         "        op: add",
         "  stop-own:",
         "    on: command",
         "    commands: [vc, msg]",
         "    cancel: true",
         "    actions:",
         "      - type: message",
         "        message: \"tried\"");
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      check(!problems.hasErrors() && set.all().size() == 3, "command triggers load " + problems.entries());
      var noSpawn = set.all().stream().filter(t -> t.name().equals("no-spawn")).findFirst().orElseThrow();
      check(noSpawn.matchesCommand("spawn") && noSpawn.matchesCommand("/SPAWN extra") && noSpawn.matchesCommand("warp nether")
            && !noSpawn.matchesCommand("spawnpoint") && !noSpawn.matchesCommand("warp"), "a name matches with any arguments, a pattern with a space matches the line, * anything");

      for (String[] warn : new String[][] {
         {"triggers:\n  t:\n    on: join\n    commands: [spawn]\n    actions:\n      - type: message\n        message: hi\n", "only applies to a trigger with on: command"},
         {"triggers:\n  t:\n    on: command\n    cancel: true\n    actions:\n      - type: message\n        message: hi\n", "stops every command"}}) {
         DraftValidator.Context context = new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, RegistrySet.builtIns().build());
         YamlDocument draft = YamlDocument.create(new ByteArrayInputStream(warn[0].getBytes(StandardCharsets.UTF_8)));
         var result = DraftValidator.validateAll(context, List.of(new DraftValidator.SourceChange(DraftTarget.Kind.TRIGGER, "triggers/t.yml", draft)));
         check(result.ok() && result.problems().entries().stream().anyMatch(e -> e.toString().contains(warn[1])), "a warning: " + warn[1]);
      }

      section("command event: running and stopping");
      JsonStateStore store = JsonStateStore.open(dir.resolve("commands.json"), NOW, (message, error) -> { });
      PlayerVars.install(store);
      List<String> console = new CopyOnWriteArrayList<>();
      TriggerManager manager = new TriggerManager(store, (message, error) -> console.add(message), NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(set);
      TriggerListener listener = new TriggerListener(manager);
      List<String> received = new CopyOnWriteArrayList<>();
      UUID id = UUID.randomUUID();
      Player player = player(id, "Steve", received);

      if (!SIGNED_STATE) {
         // Velocity 3.3.0: no InvocationInfo, so the plugin cannot tell a signed command from an unsigned one. Stopping
         // a signed one would disconnect the player, so it stops none; the trigger itself still runs.
         CommandExecuteEvent spawn = event(player, "spawn", "UNSIGNED");
         listener.onCommand(spawn);
         check(spawn.getResult().isAllowed() && received.contains("blocked /spawn"), "without InvocationInfo (Velocity 3.3.0) a command is never stopped, but its trigger still runs");
         listener.onCommand(event(player, "spawn", "UNSIGNED"));
         check(console.stream().filter(line -> line.contains("does not say whether the command is signed")).count() == 1, "the console says why, once per trigger");
         PlayerVars.install(null);
         store.close();
         return;
      }
      CommandExecuteEvent spawn = event(player, "spawn", "UNSIGNED");
      listener.onCommand(spawn);
      check(!spawn.getResult().isAllowed() && received.contains("blocked /spawn"), "an unsigned /spawn is stopped, and the trigger's message says /spawn (name only)");
      CommandExecuteEvent warp = event(player, "warp nether secret", "SIGNED_WITHOUT_ARGS");
      listener.onCommand(warp);
      check(!warp.getResult().isAllowed() && received.contains("blocked /warp"), "a command signed without arguments is stopped too; its arguments never reach the message");
      CommandExecuteEvent other = event(player, "home", "UNSIGNED");
      listener.onCommand(other);
      check(other.getResult().isAllowed(), "a command no cancelling trigger matches runs");
      check("3".equals(store.var(id, "commands")), "a trigger without commands runs for every command (3 so far)");

      CommandExecuteEvent msg = event(player, "msg Alex hello", "SIGNED_WITH_ARGS");
      listener.onCommand(msg);
      check(msg.getResult().isAllowed() && received.contains("tried"), "a command with signed arguments is not stopped (Velocity would disconnect the player), but the trigger still runs");
      listener.onCommand(event(player, "msg Alex again", "SIGNED_WITH_ARGS"));
      check(console.stream().filter(line -> line.contains("signed")).count() == 1, "the console says so once per trigger, not per command");
      CommandExecuteEvent own = event(player, "vc editor", "UNSIGNED");
      listener.onCommand(own);
      check(own.getResult().isAllowed() && console.stream().anyMatch(line -> line.contains("plugin's own command")), "the plugin's own command is never stopped");

      CommandExecuteEvent denied = event(player, "spawn", "UNSIGNED");
      denied.setResult(CommandExecuteEvent.CommandResult.denied());
      int before = received.size();
      listener.onCommand(denied);
      check(received.size() == before, "a command another plugin already stopped starts nothing");
      PlayerVars.install(null);
      store.close();
   }

   /** Velocity 3.4.0 and newer say whether a command is signed; 3.3.0 has no InvocationInfo. */
   private static final boolean SIGNED_STATE = hasClass("com.velocitypowered.api.event.command.CommandExecuteEvent$InvocationInfo");

   private static boolean hasClass(String name) {
      try {
         Class.forName(name, false, M17FCheck.class.getClassLoader());
         return true;
      } catch (ClassNotFoundException missing) {
         return false;
      }
   }

   private static CommandExecuteEvent event(Player player, String command, String signed) {
      if (!SIGNED_STATE) {
         return new CommandExecuteEvent(player, command);
      }
      CommandExecuteEvent.InvocationInfo info = new CommandExecuteEvent.InvocationInfo(
         CommandExecuteEvent.SignedState.valueOf(signed), CommandExecuteEvent.Source.PLAYER);
      return new CommandExecuteEvent(player, command, info);
   }

   // ---- cached backend status ----

   // ---- the rest of M17F.1: connect, tablist, clear_title, kick; time, chance, client_version, run_count;
   //      %time% %date% %datetime% %random% %player_locale%; on: kicked; type: server ----

   /** A player that records every call as "method(arg, ...)" with components as plain text. */
   private static Player recording(UUID id, String name, String server, int protocol, List<String> calls, java.util.function.Function<RegisteredServer, CompletableFuture<ConnectionRequestBuilder.Result>> connect) {
      return (Player) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
         switch (method.getName()) {
            case "getUniqueId": return id;
            case "getUsername": return name;
            case "isActive": return Boolean.TRUE;
            case "hasPermission": return Boolean.TRUE;
            case "getEffectiveLocale": return Locale.forLanguageTag("vi-VN");
            case "getClientBrand": return "Fabric";
            case "getProtocolVersion": return ProtocolVersion.getProtocolVersion(protocol);
            case "getPlayerListHeader": return Component.text("old header");
            case "getPlayerListFooter": return Component.text("old footer");
            case "getCurrentServer":
               if (server == null) return Optional.empty();
               ServerConnection connection = (ServerConnection) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class}, (p, m, a) ->
                  m.getName().equals("getServerInfo") ? new ServerInfo(server, new InetSocketAddress("127.0.0.1", 25566)) : null);
               return Optional.of(connection);
            case "createConnectionRequest":
               RegisteredServer target = (RegisteredServer) args[0];
               return Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {ConnectionRequestBuilder.class}, (p, m, a) -> switch (m.getName()) {
                  case "connect" -> connect.apply(target);
                  case "getServer" -> target;
                  default -> null;
               });
            case "hashCode": return System.identityHashCode(proxy);
            case "equals": return proxy == args[0];
            case "toString": return "FakePlayer[" + name + "]";
            default:
               StringBuilder call = new StringBuilder(method.getName()).append('(');
               for (int i = 0; args != null && i < args.length; i++) {
                  call.append(i == 0 ? "" : ", ").append(args[i] instanceof Component c ? PlainTextComponentSerializer.plainText().serialize(c) : String.valueOf(args[i]));
               }
               calls.add(call.append(')').toString());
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
      return (RegisteredServer) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {RegisteredServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getServerInfo" -> info;
         case "hashCode" -> System.identityHashCode(p);
         case "equals" -> p == a[0];
         default -> null;
      });
   }

   private static ConnectionRequestBuilder.Result result(String status, String reason, RegisteredServer target) {
      return (ConnectionRequestBuilder.Result) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {ConnectionRequestBuilder.Result.class}, (p, m, a) -> switch (m.getName()) {
         case "getStatus" -> ConnectionRequestBuilder.Status.valueOf(status);
         case "isSuccessful" -> status.equals("SUCCESS");
         case "getReasonComponent" -> reason == null ? Optional.empty() : Optional.of(Component.text(reason));
         case "getAttemptedConnection" -> target;
         default -> null;
      });
   }

   private static Problems actionProblems(String entry) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("a:\n" + entry).getBytes(StandardCharsets.UTF_8)));
      ActionParser.parse("t", (List<?>) document.get("a"), List.of(), "t", problems, true, List.of());
      return problems;
   }

   private static ActionOutcome await(java.util.concurrent.CompletionStage<ActionOutcome> stage) throws Exception {
      return stage.toCompletableFuture().get();
   }

   private static void actions() throws Exception {
      section("actions: connect");
      RegisteredServer lobby = server("lobby");
      Map<String, RegisteredServer> servers = Map.of("lobby", lobby);
      java.util.function.Function<String, Optional<RegisteredServer>> lookup = name -> Optional.ofNullable(servers.get(name.toLowerCase(Locale.ROOT)));
      List<String> calls = new CopyOnWriteArrayList<>();
      Player onHub = recording(UUID.randomUUID(), "Alex", "hub", 766, calls, target -> CompletableFuture.completedFuture(result("SUCCESS", null, target)));
      ExecutionContext alex = new ExecutionContext(onHub, name -> null);
      check(await(new ConnectAction("lobby", List.of(), lookup).runWithOutcome(alex)).kind() == ActionOutcome.Kind.SUCCESS, "a move that succeeds is a success");
      ActionOutcome unknown = await(new ConnectAction("nowhere", List.of(), lookup).runWithOutcome(alex));
      check(unknown.kind() == ActionOutcome.Kind.FAILURE && unknown.message().contains("no server named 'nowhere'"), "an unknown server is a failure that names it");
      Player onLobby = recording(UUID.randomUUID(), "Bea", "lobby", 766, calls, target -> { throw new AssertionError("must not connect"); });
      check(await(new ConnectAction("LOBBY", List.of(), lookup).runWithOutcome(new ExecutionContext(onLobby, name -> null))).kind() == ActionOutcome.Kind.SUCCESS,
         "a player already on the server is a success, with no connection attempt");
      Player refused = recording(UUID.randomUUID(), "Cy", "hub", 766, calls, target -> CompletableFuture.completedFuture(result("SERVER_DISCONNECTED", "Whitelist only", target)));
      ActionOutcome no = await(new ConnectAction("lobby", List.of(), lookup).runWithOutcome(new ExecutionContext(refused, name -> null)));
      check(no.kind() == ActionOutcome.Kind.FAILURE && no.message().contains("refused the player: Whitelist only"), "a refusal is a failure carrying the server's reason as plain text");
      Player down = recording(UUID.randomUUID(), "Di", "hub", 766, calls, target -> CompletableFuture.failedFuture(new java.net.ConnectException("refused")));
      ActionOutcome unreachable = await(new ConnectAction("lobby", List.of(), lookup).runWithOutcome(new ExecutionContext(down, name -> null)));
      check(unreachable.kind() == ActionOutcome.Kind.FAILURE && unreachable.message().contains("could not be reached"), "a server that is down is a failure, not an error");
      check(ConnectAction.outcome("lobby", result("CONNECTION_CANCELLED", null, lobby), null).message().contains("another plugin")
            && ConnectAction.outcome("lobby", result("ALREADY_CONNECTED", null, lobby), null).kind() == ActionOutcome.Kind.SUCCESS,
         "a move another plugin cancels is a failure; already connected is a success");
      check(await(new ConnectAction("%target%", List.of(new com.bachcter.velocityconduit.types.CommandParameter("target", "string")), lookup)
            .runWithOutcome(new ExecutionContext(onHub, name -> name.equals("target") ? "lobby" : null))).kind() == ActionOutcome.Kind.SUCCESS,
         "the server name's placeholders are filled when it runs");
      check(await(new ConnectAction("lobby", List.of(), lookup).runWithOutcome(ExecutionContext.forProxy(name -> null))).kind() == ActionOutcome.Kind.FAILURE, "without a player it is a failure");
      check(actionProblems("  - type: connect\n    server: \"my server\"\n").hasErrors() && !actionProblems("  - type: connect\n    server: survival-2\n").hasErrors(),
         "a server name with a space is refused when loading; letters, digits, - _ . are fine");

      section("actions: tablist, clear_title, kick");
      calls.clear();
      new TablistAction("<gold>Top %player_name%", null, false, List.of()).run(alex);
      check(calls.contains("sendPlayerListHeaderAndFooter(Top Alex, old footer)"), "tablist sets the header and keeps the footer the player has");
      new TablistAction(null, null, true, List.of()).run(alex);
      check(calls.contains("clearPlayerListHeaderAndFooter()"), "clear: true removes both");
      check(actionProblems("  - type: tablist\n").hasErrors() && actionProblems("  - type: tablist\n    clear: true\n    header: x\n").hasErrors()
            && actionProblems("  - type: tablist\n    clear: maybe\n").hasErrors() && !actionProblems("  - type: tablist\n    footer: [a, b]\n").hasErrors(),
         "tablist needs some text or clear: true, not both; clear is true or false; text may be a list of lines");
      new ClearTitleAction(false).run(alex);
      new ClearTitleAction(true).run(alex);
      check(calls.contains("clearTitle()") && calls.contains("resetTitle()"), "clear_title clears; reset: true resets");
      ActionOutcome kicked = await(new KickAction("<red>Bye %player_name%", List.of()).runWithOutcome(alex));
      check(kicked.kind() == ActionOutcome.Kind.SUCCESS && calls.contains("disconnect(Bye Alex)"), "kick disconnects the player with the message");
      new KickAction(null, List.of()).runWithOutcome(alex);
      check(calls.stream().anyMatch(call -> call.startsWith("disconnect(") && !call.equals("disconnect(Bye Alex)")), "without a message the client shows its own kick text");
      check(DraftInspector.privilegeOf("kick") == DraftInspector.Privilege.ALWAYS && DraftInspector.privilegeOf("connect") == DraftInspector.Privilege.FOR_OTHERS
            && DraftInspector.privilegeOf("tablist") == DraftInspector.Privilege.NEVER, "kick is privileged; connect only for others, tablist never (decision 3)");
      check(actionProblems("  - type: kick\n").entries().isEmpty(), "kick needs no field");
      Problems proxyKick = new Problems();
      ActionParser.parse("t", List.of(Map.of("type", "kick")), List.of(), "t", proxyKick, true, List.of(), true);
      check(proxyKick.hasErrors(), "a proxy-wide trigger refuses the player-only actions");
   }

   private static Condition playerCondition(String id, Object value, Problems problems) {
      return ConditionParser.parse(List.of(Map.of(id, value)), "test", problems, RegistrySet.builtIns().build().conditions());
   }

   private static void conditions(Path dir) throws Exception {
      section("conditions: time and chance");
      ZoneId zone = ZoneId.of("Asia/Ho_Chi_Minh");
      // Tuesday 2026-11-10
      java.util.function.Function<String, Clock> at = time -> Clock.fixed(java.time.ZonedDateTime.of(java.time.LocalDate.of(2026, 11, 10), LocalTime.parse(time), zone).toInstant(), zone);
      ConditionContext anyone = new ConditionContext("Alex", "lobby", null, false, node -> true, "", UUID.randomUUID(), 766);
      Problems problems = new Problems();
      Condition day = playerCondition("time", "08:00-22:00", problems);
      ExtraConditions.useClock(at.apply("21:59"));
      boolean late = day.test(anyone);
      ExtraConditions.useClock(at.apply("22:00"));
      check(late && !day.test(anyone), "08:00-22:00 holds at 21:59 and not at 22:00 (the end is excluded)");
      Condition night = playerCondition("time", "22:00-06:00", problems);
      ExtraConditions.useClock(at.apply("01:30"));
      check(night.test(anyone), "a range past midnight holds after midnight");
      Condition weekend = playerCondition("time", "00:00-24:00 sat,sun", problems);
      Condition weekdays = playerCondition("time", "00:00-24:00 weekdays " + zone.getId(), problems);
      check(!weekend.test(anyone) && weekdays.test(anyone), "days and a time zone narrow it (a Tuesday is a weekday, not the weekend)");
      Condition berlin = playerCondition("time", "18:00-19:00 Europe/Berlin", problems);
      ExtraConditions.useClock(at.apply("00:30"));
      check(berlin.test(anyone), "the time zone is the condition's own: 00:30 in Ho Chi Minh City is 18:30 in Berlin");
      check(!problems.hasErrors(), "these time conditions load " + problems.entries());
      for (String bad : List.of("8-22", "25:00-26:00", "10:00-10:00", "08:00-22:00 someday", "08:00-22:00 Mars/Base")) {
         Problems wrong = new Problems();
         playerCondition("time", bad, wrong);
         check(wrong.hasErrors(), "time '" + bad + "' is refused when loading");
      }

      Problems chanceProblems = new Problems();
      Condition quarter = playerCondition("chance", "25%", chanceProblems);
      Condition quarterNumber = playerCondition("chance", 25, chanceProblems);
      ExtraConditions.useRandom(() -> 0.2);
      boolean low = quarter.test(anyone) && quarterNumber.test(anyone);
      ExtraConditions.useRandom(() -> 0.3);
      check(low && !quarter.test(anyone) && !chanceProblems.hasErrors(), "chance 25% passes when the draw is under 0.25");
      Problems hundred = new Problems();
      playerCondition("chance", 100, hundred);
      Problems tooMuch = new Problems();
      playerCondition("chance", "150%", tooMuch);
      check(!hundred.hasErrors() && hundred.warnings() == 1 && tooMuch.hasErrors(), "chance 100 warns that it is always true; 150% is refused");

      Problems proxyProblems = new Problems();
      var proxyTime = ProxyConditionParser.parse(List.of(Map.of("time", "08:00-22:00 weekdays"), Map.of("chance", 50)), "test", proxyProblems, RegistrySet.builtIns().build().conditions());
      ExtraConditions.useClock(at.apply("12:00"));
      ExtraConditions.useRandom(() -> 0.1);
      check(!proxyProblems.hasErrors() && proxyTime.test(new ProxyConditionContext(0)), "time and chance work for proxy-wide triggers too");
      ExtraConditions.useClock(null);
      ExtraConditions.useRandom(null);

      section("conditions: client_version and run_count");
      int v1205 = ProtocolVersion.MINECRAFT_1_20_5.getProtocol();
      int v1204 = ProtocolVersion.MINECRAFT_1_20_3.getProtocol();
      Problems versions = new Problems();
      Condition modern = playerCondition("client_version", ">= 1.20.5", versions);
      Condition range = playerCondition("client_version", "1.19 - 1.20.4", versions);
      ConditionContext newClient = new ConditionContext("A", "lobby", null, false, node -> true, "", null, v1205);
      ConditionContext oldClient = new ConditionContext("A", "lobby", null, false, node -> true, "", null, v1204);
      ConditionContext unknownClient = new ConditionContext("A", "lobby", null, false, node -> true, "", null);
      check(!versions.hasErrors() && modern.test(newClient) && !modern.test(oldClient) && range.test(oldClient) && !range.test(newClient),
         ">= 1.20.5 and the range 1.19 - 1.20.4 split a 1.20.5 and a 1.20.4 client (1.20.3 and 1.20.4 share a protocol)");
      check(!modern.test(unknownClient), "an unknown client version passes no version condition");
      for (String bad : List.of("1.20.5", ">= 1.99", "1.21 - 1.19", "new")) {
         Problems wrong = new Problems();
         playerCondition("client_version", bad, wrong);
         check(wrong.hasErrors(), "client_version '" + bad + "' is refused when loading");
      }

      JsonStateStore store = JsonStateStore.open(dir.resolve("runs.json"), NOW, (message, error) -> { });
      PlayerVars.install(store);
      UUID id = UUID.randomUUID();
      store.tryClaim(id, "daily-reward", 0, 0);
      store.tryClaim(id, "daily-reward", 0, 0);
      ConditionContext player = new ConditionContext("A", "lobby", null, false, node -> true, "", id, v1205);
      Problems runs = new Problems();
      check(playerCondition("run_count", "daily-reward", runs).test(player) && playerCondition("run_count", "Daily-Reward >= 2", runs).test(player)
            && !playerCondition("run_count", "daily-reward < 2", runs).test(player) && !playerCondition("run_count", "welcome", runs).test(player) && !runs.hasErrors(),
         "run_count reads the runs the state file counts (twice here; never for another trigger)");
      Problems badRuns = new Problems();
      playerCondition("run_count", "daily reward >= x", badRuns);
      check(badRuns.hasErrors(), "run_count with a broken comparison is refused");
      PlayerVars.install(null);
      store.close();
   }

   private static void placeholders() {
      section("placeholders: time, date, datetime, random, player_locale");
      ZoneId zone = ZoneId.of("UTC");
      Clocks.useClock(Clock.fixed(java.time.Instant.parse("2026-11-10T21:05:09Z"), zone));
      Clocks.useRandom((min, max) -> max);
      PlaceholderRegistry registry = PlaceholderRegistry.builtIn();
      check(registry.replace("%time% %date%", null).equals("21:05 2026-11-10"), "%time% and %date% need no player");
      check(registry.replace("%datetime:12h%|%datetime:seconds%|%datetime:dmy%|%datetime:full%", null).equals("9:05 PM|21:05:09|10/11/2026|2026-11-10 21:05"), "%datetime:<style>% in each style");
      check(registry.replace("[%datetime:yyyy%]", null).equals("[]"), "an unknown style gives an empty value, never a pattern");
      check(registry.replace("%random:1-6% [%random:6-1%] [%random:0-99999999999%]", null).equals("6 [] []"), "%random:1-6% draws in the range; a backwards or too wide range is empty");
      List<String> calls = new ArrayList<>();
      Player player = recording(UUID.randomUUID(), "Alex", "lobby", 766, calls, target -> null);
      check(registry.replace("%player_locale%", player).equals("vi_vn"), "%player_locale% is the client's language, lower case");
      Clocks.useClock(null);
      Clocks.useRandom(null);
   }

   private static void kickedAndServer(Path dir) throws Exception {
      section("the kicked event");
      String yaml = String.join("\n",
         "triggers:",
         "  kicked-notice:",
         "    on: kicked",
         "    actions:",
         "      - type: message",
         "        message: \"%kicked_from%: %kick_reason%\"");
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      check(!problems.hasErrors() && problems.warnings() == 0, "a kicked trigger using %kicked_from% and %kick_reason% loads without a warning " + problems.entries());
      JsonStateStore store = JsonStateStore.open(dir.resolve("kicked.json"), NOW, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(set);
      List<String> received = new CopyOnWriteArrayList<>();
      Player player = player(UUID.randomUUID(), "Steve", received);
      KickedFromServerEvent event = new KickedFromServerEvent(player, server("survival"), Component.text("Server closed\nfor the night"), false,
         KickedFromServerEvent.Notify.create(Component.text("x")));
      new TriggerListener(manager).onKicked(event);
      check(received.contains("survival: Server closed for the night"), "a real KickedFromServerEvent runs it with the server and its reason on one line");
      check(event.getResult() instanceof KickedFromServerEvent.Notify, "what Velocity does next is not changed");
      store.close();

      section("the server command type");
      String commands = String.join("\n",
         "commands:",
         "  lobby:",
         "    type: server",
         "    command: /lobby",
         "    aliases: [hub]",
         "    server: lobby",
         "    message: \"<green>Welcome back\"");
      YamlDocument commandDocument = YamlDocument.create(new ByteArrayInputStream(commands.getBytes(StandardCharsets.UTF_8)));
      Problems loading = new Problems();
      BaseCommand lobby = CommandFactory.create("lobby", commandDocument.getSection("commands.lobby"), "commands/x.yml > lobby", loading);
      check(lobby != null && lobby.type == CommandType.SERVER && !loading.hasErrors(), "a server shortcut loads " + loading.entries());
      List<String> calls = new ArrayList<>();
      List<String> told = new CopyOnWriteArrayList<>();
      Player there = recording(UUID.randomUUID(), "Bea", "lobby", 766, calls, target -> { throw new AssertionError("must not connect"); });
      Player listening = (Player) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (p, m, a) -> {
         if (m.getName().equals("sendMessage") && a[0] instanceof Component c) {
            told.add(PlainTextComponentSerializer.plainText().serialize(c));
            return null;
         }
         return m.invoke(there, a);
      });
      lobby.execute(new ExecutionContext(listening, name -> null));
      // the fake client speaks Vietnamese (getEffectiveLocale vi-VN)
      check(told.stream().anyMatch(line -> line.contains("B\u1ea1n \u0111ang \u1edf lobby r\u1ed3i.")), "a player already there is told so, in their language (Vietnamese here)");
      Problems bad = new Problems();
      YamlDocument badDocument = YamlDocument.create(new ByteArrayInputStream("c:\n  type: server\n  command: /x\n  server: \"two words\"\n".getBytes(StandardCharsets.UTF_8)));
      CommandFactory.create("c", badDocument.getSection("c"), "commands/x.yml > c", bad);
      Problems missing = new Problems();
      YamlDocument missingDocument = YamlDocument.create(new ByteArrayInputStream("c:\n  type: server\n  command: /x\n".getBytes(StandardCharsets.UTF_8)));
      CommandFactory.create("c", missingDocument.getSection("c"), "commands/x.yml > c", missing);
      check(bad.hasErrors() && missing.hasErrors(), "a server name with a space, or none, is refused");
   }

   // ---- M17F.2: command arguments, resource packs, server events, transfer, locale/brand/server_online,
   //      %run_count:% and %proxy_uptime%, alias ----

   private static TriggerSet triggers(String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors() || problems.warnings() > 0) {
         throw new IllegalStateException("triggers did not load cleanly: " + problems.entries());
      }

      return set;
   }

   private static void wave2Events(Path dir) throws Exception {
      section("M17F.2 command arguments (decision 4)");
      TriggerSet set = triggers(String.join("\n",
         "triggers:",
         "  with-args:",
         "    on: command",
         "    commands: [warp]",
         "    arguments: true",
         "    actions:",
         "      - type: message",
         "        message: \"A[%command_args%]\"",
         "  without-args:",
         "    on: command",
         "    commands: [warp]",
         "    actions:",
         "      - type: message",
         "        message: \"B[%command_args%]\"",
         "  pack-declined:",
         "    on: resource_pack",
         "    pack_status: [declined, failed]",
         "    actions:",
         "      - type: message",
         "        message: \"pack %pack_status%\"",
         "  pack-any:",
         "    on: resource_pack",
         "    actions:",
         "      - type: message",
         "        message: \"any %pack_status%\"",
         "  added:",
         "    on: server_registered",
         "    proxy_conditions:",
         "      - server_online: \"lobby < 3\"",
         "    actions:",
         "      - type: broadcast",
         "        message: \"added %server%\"",
         "  removed:",
         "    on: server_unregistered",
         "    actions:",
         "      - type: broadcast",
         "        message: \"removed %server%\""));
      JsonStateStore store = JsonStateStore.open(dir.resolve("wave2.json"), NOW, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(set);
      TriggerListener listener = new TriggerListener(manager);
      List<String> received = new CopyOnWriteArrayList<>();
      Player player = player(UUID.randomUUID(), "Steve", received);
      listener.onCommand(event(player, "warp Nether Fortress", "UNSIGNED"));
      check(received.contains("A[Nether Fortress]") && received.contains("B[]"), "with arguments: true the arguments reach %command_args%; without it they never do");

      section("M17F.2 the resource_pack event");
      received.clear();
      listener.onResourcePack(new PlayerResourcePackStatusEvent(player, PlayerResourcePackStatusEvent.Status.ACCEPTED));
      check(received.isEmpty(), "accepting is a step on the way and runs nothing");
      listener.onResourcePack(new PlayerResourcePackStatusEvent(player, PlayerResourcePackStatusEvent.Status.DECLINED));
      check(received.contains("pack declined") && received.contains("any declined"), "declining runs the triggers that react to it, with %pack_status%");
      received.clear();
      listener.onResourcePack(new PlayerResourcePackStatusEvent(player, PlayerResourcePackStatusEvent.Status.SUCCESSFUL));
      check(received.equals(List.of("any loaded")), "pack_status filters: a loaded pack runs only the trigger without a filter");
      check("failed".equals(TriggerListener.packStatus("INVALID_URL")) && "failed".equals(TriggerListener.packStatus("FAILED_RELOAD"))
            && "discarded".equals(TriggerListener.packStatus("DISCARDED")) && TriggerListener.packStatus("DOWNLOADED") == null, "Velocity's statuses map to loaded, declined, failed, discarded");

      section("M17F.2 server_registered / server_unregistered");
      List<String> everyone = new CopyOnWriteArrayList<>();
      Player watcher = player(UUID.randomUUID(), "Alex", everyone);
      ProxyServer proxy = (ProxyServer) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (p, m, a) -> switch (m.getName()) {
         case "getAllPlayers" -> List.of(watcher);
         case "getPlayerCount" -> 1;
         default -> null;
      });
      VelocityConduit plugin = new VelocityConduit();
      java.lang.reflect.Field field = VelocityConduit.class.getDeclaredField("proxy");
      field.setAccessible(true);
      field.set(plugin, proxy);
      VelocityConduit previous = VelocityConduit.instance;
      VelocityConduit.instance = plugin;
      try {
         ServerEventsListener servers = new ServerEventsListener(manager, () -> 1);
         ExtraConditions.useServerPlayers(name -> name.equals("lobby") ? 2 : -1);
         servers.onRegistered(new ServerRegisteredEvent(server("minigames")));
         servers.onUnregistered(new ServerUnregisteredEvent(server("old-hub")));
         check(everyone.contains("added minigames") && everyone.contains("removed old-hub"), "real ServerRegisteredEvent / ServerUnregisteredEvent run their proxy-wide triggers with %server%");
         ExtraConditions.useServerPlayers(name -> name.equals("lobby") ? 7 : -1);
         everyone.clear();
         servers.onRegistered(new ServerRegisteredEvent(server("creative")));
         check(everyone.isEmpty(), "their proxy_conditions apply (lobby has 7 players, not fewer than 3)");
         manager.tick(List.of(), System.currentTimeMillis() + 3_600_000L);
         check(everyone.isEmpty(), "the proxy clock never runs an event trigger by itself");
      } finally {
         VelocityConduit.instance = previous;
         ExtraConditions.useServerPlayers(null);
      }
      store.close();
   }

   private static void wave2Actions() throws Exception {
      section("M17F.2 resource_pack and transfer");
      List<String> built = new CopyOnWriteArrayList<>();
      ResourcePackInfo info = (ResourcePackInfo) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {ResourcePackInfo.class}, (p, m, a) -> null);
      java.util.function.Function<String, ResourcePackInfo.Builder> builders = url -> (ResourcePackInfo.Builder) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(),
         new Class<?>[] {ResourcePackInfo.Builder.class}, (p, m, a) -> {
            if (m.getName().equals("build")) {
               built.add("build " + url);
               return info;
            }

            built.add(m.getName() + "(" + (a[0] instanceof byte[] bytes ? java.util.HexFormat.of().formatHex(bytes) : a[0] instanceof Component c ? PlainTextComponentSerializer.plainText().serialize(c) : String.valueOf(a[0])) + ")");
            return p;
         });
      List<String> calls = new CopyOnWriteArrayList<>();
      Player modern = recording(UUID.randomUUID(), "Alex", "lobby", ProtocolVersion.MINECRAFT_1_20_5.getProtocol(), calls, target -> null);
      ExecutionContext alex = new ExecutionContext(modern, name -> null);
      String url = "https://example.com/pack.zip";
      ActionOutcome offered = await(new ResourcePackAction(url, java.util.HexFormat.of().parseHex("2fd4e1c67a2d28fced849ee1bb76e7391b93eb12"), true, "<gold>Hi %player_name%", List.of(), builders).runWithOutcome(alex));
      check(offered.kind() == ActionOutcome.Kind.SUCCESS && built.contains("setShouldForce(true)") && built.contains("setHash(2fd4e1c67a2d28fced849ee1bb76e7391b93eb12)")
            && built.contains("setPrompt(Hi Alex)") && built.contains("build " + url) && calls.stream().anyMatch(call -> call.startsWith("sendResourcePackOffer(")),
         "resource_pack builds the offer (required, hash, prompt with placeholders) and sends it");
      check(ResourcePackAction.packId(url).equals(ResourcePackAction.packId(url)) && !ResourcePackAction.packId(url).equals(ResourcePackAction.packId(url + "?v=2")),
         "the same URL is offered under the same id, so offering it again replaces it");
      check(actionProblems("  - type: resource_pack\n    url: ftp://example.com/p.zip\n").hasErrors()
            && actionProblems("  - type: resource_pack\n    url: https://example.com/p.zip\n    hash: abc\n").hasErrors()
            && actionProblems("  - type: resource_pack\n    url: https://example.com/p.zip\n").warnings() == 1,
         "a non-http URL and a short hash are refused; no hash is a warning (the client downloads it every time)");

      calls.clear();
      ActionOutcome moved = await(new TransferAction("play.%player_name%.net", 25570, List.of()).runWithOutcome(alex));
      check(moved.kind() == ActionOutcome.Kind.SUCCESS && calls.stream().anyMatch(call -> call.startsWith("transferToHost(") && call.contains("play.Alex.net") && call.contains("25570")),
         "transfer sends a 1.20.5 client to the host and port, placeholders filled, without a DNS lookup on the proxy");
      Player old = recording(UUID.randomUUID(), "Bea", "lobby", ProtocolVersion.MINECRAFT_1_20_3.getProtocol(), calls, target -> null);
      calls.clear();
      ActionOutcome tooOld = await(new TransferAction("play.example.net", 25565, List.of()).runWithOutcome(new ExecutionContext(old, name -> null)));
      check(tooOld.kind() == ActionOutcome.Kind.FAILURE && tooOld.message().contains("older than 1.20.5") && calls.isEmpty(), "an older client is a failure and nothing is sent");
      check(actionProblems("  - type: transfer\n    host: play.example.net\n    port: 70000\n").hasErrors()
            && actionProblems("  - type: transfer\n    host: \"bad host\"\n").hasErrors() && !actionProblems("  - type: transfer\n    host: \"[2001:db8::1]\"\n").hasErrors(),
         "a port over 65535 and a host with a space are refused; an IPv6 address in brackets is fine");

      check(DraftInspector.privilegeOf("transfer") == DraftInspector.Privilege.ALWAYS && DraftInspector.privilegeOf("resource_pack") == DraftInspector.Privilege.WHEN_REQUIRED,
         "transfer is always privileged, resource_pack when required (decision 3)");
      YamlDocument optional = YamlDocument.create(new ByteArrayInputStream("t:\n  on: join\n  actions:\n    - type: resource_pack\n      url: https://e.com/p.zip\n      required: false\n".getBytes(StandardCharsets.UTF_8)));
      YamlDocument forced = YamlDocument.create(new ByteArrayInputStream("t:\n  on: join\n  actions:\n    - type: resource_pack\n      url: https://e.com/p.zip\n      required: true\n".getBytes(StandardCharsets.UTF_8)));
      check(!DraftInspector.hasPrivilegedActions(optional) && DraftInspector.hasPrivilegedActions(forced), "a draft with a required pack needs the privileged confirmation; an optional pack does not");
   }

   private static void wave2Conditions(Path dir) throws Exception {
      section("M17F.2 locale, client_brand, server_online");
      ConditionContext vietnamese = new ConditionContext("A", "lobby", null, false, node -> true, "", null, 766, "vi_vn", "fabric");
      ConditionContext english = new ConditionContext("B", "lobby", null, false, node -> true, "", null, 766, "en_us", "lunarclient:v2.18.3");
      ConditionContext unknown = new ConditionContext("C", "lobby", null, false, node -> true, "", null, 766);
      Problems problems = new Problems();
      Condition vi = playerCondition("locale", "vi", problems);
      Condition exact = playerCondition("locale", List.of("en-US", "de_de"), problems);
      check(vi.test(vietnamese) && !vi.test(english) && exact.test(english) && !exact.test(vietnamese) && !vi.test(unknown),
         "locale: a language matches all its countries, a full code matches exactly (case and -/_ ignored), unknown matches none");
      Condition modded = playerCondition("client_brand", List.of("fabric", "forge"), problems);
      Condition lunar = playerCondition("client_brand", "LunarClient", problems);
      check(modded.test(vietnamese) && !modded.test(english) && lunar.test(english) && !lunar.test(unknown), "client_brand matches the start of the brand, ignoring case; no brand matches none");
      ExtraConditions.useServerPlayers(name -> switch (name) { case "lobby" -> 6; case "empty" -> 0; default -> -1; });
      Condition busy = playerCondition("server_online", "lobby >= 5", problems);
      Condition someone = playerCondition("server_online", "empty", problems);
      Condition ghost = playerCondition("server_online", "nowhere < 1", problems);
      check(busy.test(unknown) && !someone.test(unknown) && !ghost.test(unknown) && !problems.hasErrors(), "server_online counts the players on a server now; a server the proxy does not know never matches");
      Problems proxyProblems = new Problems();
      var proxyBusy = ProxyConditionParser.parse(List.of(Map.of("server_online", "lobby > 5")), "test", proxyProblems, RegistrySet.builtIns().build().conditions());
      check(!proxyProblems.hasErrors() && proxyBusy.test(new ProxyConditionContext(0)), "server_online works in proxy-wide triggers too");
      ExtraConditions.useServerPlayers(null);
      for (Object[] bad : new Object[][] {{"locale", "vietnamese!"}, {"locale", List.of()}, {"client_brand", Map.of("a", 1)}, {"server_online", "lobby >= lots"}}) {
         Problems wrong = new Problems();
         playerCondition((String) bad[0], bad[1], wrong);
         check(wrong.hasErrors(), bad[0] + " '" + bad[1] + "' is refused when loading");
      }

      section("M17F.2 %run_count:% and %proxy_uptime%");
      JsonStateStore store = JsonStateStore.open(dir.resolve("placeholders2.json"), NOW, (message, error) -> { });
      PlayerVars.install(store);
      UUID id = UUID.randomUUID();
      store.tryClaim(id, "daily-reward", 0, 0);
      store.tryClaim(id, "daily-reward", 0, 0);
      Player player = recording(id, "Alex", "lobby", 766, new ArrayList<>(), target -> null);
      check(PlaceholderRegistry.builtIn().replace("%run_count:daily-reward% %run_count:other%", player).equals("2 0"), "%run_count:<trigger>% reads the state file");
      PlayerVars.install(null);
      store.close();
      java.time.Instant start = java.time.Instant.parse("2026-11-10T00:00:00Z");
      Clocks.useClock(Clock.fixed(start, ZoneId.of("UTC")));
      Clocks.markStarted();
      String[] expected = {"40s", "12m", "3h 12m", "2d 4h"};
      long[] after = {40, 12 * 60, 3 * 3600 + 12 * 60, 2 * 86_400 + 4 * 3600 + 59};
      boolean all = true;
      for (int i = 0; i < after.length; i++) {
         Clocks.useClock(Clock.fixed(start.plusSeconds(after[i]), ZoneId.of("UTC")));
         all &= PlaceholderRegistry.builtIn().replace("%proxy_uptime%", null).equals(expected[i]);
      }
      check(all, "%proxy_uptime% reads 40s, 12m, 3h 12m, 2d 4h");
      Clocks.useClock(null);
   }

   private static void wave2Alias() throws Exception {
      section("M17F.2 the alias command type (decision 5)");
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream("h:\n  type: alias\n  command: /h [home:word?]\n  runs: \"home %home%\"\n".getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      BaseCommand alias = CommandFactory.create("h", document.getSection("h"), "commands/x.yml > h", problems);
      check(alias != null && alias.type == CommandType.ALIAS && !problems.hasErrors(), "an alias loads " + problems.entries());
      List<String> calls = new CopyOnWriteArrayList<>();
      Player player = recording(UUID.randomUUID(), "Alex", "survival", 766, calls, target -> null);
      AliasAction backend = new AliasAction("home %home%", alias.parameters, name -> name.equals("server"));
      await(backend.runWithOutcome(new ExecutionContext(player, name -> name.equals("home") ? "Base" : null)));
      await(backend.runWithOutcome(new ExecutionContext(player, name -> null)));
      check(calls.contains("spoofChatInput(/home Base)") && calls.contains("spoofChatInput(/home)"),
         "a command the proxy does not know goes to the backend as the player typed it; a missing optional argument leaves no trailing space");
      AliasAction proxyCommand = new AliasAction("server %home%", alias.parameters, name -> name.equals("server"));
      check(proxyCommand.onProxy(proxyCommand.filled(new ExecutionContext(player, name -> "lobby"))), "a command the proxy knows runs on the proxy, as the player");
      for (String bad : List.of("h:\n  type: alias\n  command: /h\n  runs: \"h\"\n", "h:\n  type: alias\n  command: /h\n  aliases: [hh]\n  runs: \"/hh x\"\n", "h:\n  type: alias\n  command: /h\n")) {
         Problems wrong = new Problems();
         YamlDocument broken = YamlDocument.create(new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8)));
         CommandFactory.create("h", broken.getSection("h"), "commands/x.yml > h", wrong);
         check(wrong.hasErrors(), "an alias that runs itself or nothing is refused: " + bad.replace("\n", " | "));
      }
   }

   // ---- M17F.3: run_random, last_seen, locale_change ----

   private static PlayerSettingsChangedEvent settings(Player player, String languageTag) {
      PlayerSettings settings = (PlayerSettings) Proxy.newProxyInstance(M17FCheck.class.getClassLoader(), new Class<?>[] {PlayerSettings.class},
         (p, m, a) -> m.getName().equals("getLocale") ? Locale.forLanguageTag(languageTag) : null);
      return new PlayerSettingsChangedEvent(player, settings);
   }

   private static void wave3(Path dir) throws Exception {
      section("M17F.3 run_random");
      RunRandomAction weighted = new RunRandomAction(List.of("a", "b", "c"), List.of(6, 3, 1), "t");
      check(weighted.pick(0.0).target().equals("a") && weighted.pick(0.59).target().equals("a") && weighted.pick(0.6).target().equals("b")
            && weighted.pick(0.89).target().equals("b") && weighted.pick(0.9).target().equals("c") && weighted.pick(0.9999).target().equals("c"),
         "weights 6, 3, 1 give a 60%, b 30%, c 10% of the draws");
      check(new RunRandomAction(List.of("x", "y"), List.of(1, 1), "t").pick(0.5).target().equals("y"), "without weights every trigger is equally likely");
      check(actionProblems("  - type: run_random\n    triggers: [only-one]\n").hasErrors()
            && actionProblems("  - type: run_random\n    triggers: [a, b]\n    weights: [1]\n").hasErrors()
            && actionProblems("  - type: run_random\n    triggers: [a, b]\n    weights: [0, 2]\n").hasErrors()
            && actionProblems("  - type: run_random\n    triggers: [a, a]\n").warnings() == 1,
         "one trigger, a weight per trigger missing, or a weight of 0 is refused; a repeated trigger warns");

      Problems loading = new Problems();
      YamlDocument missing = YamlDocument.create(new ByteArrayInputStream(
         "triggers:\n  roll:\n    on: join\n    actions:\n      - type: run_random\n        triggers: [gift-a, nowhere]\n  gift-a:\n    on: chain\n    actions:\n      - type: message\n        message: a\n".getBytes(StandardCharsets.UTF_8)));
      TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", missing.getSection("triggers"))), loading, ChainSettings.DEFAULTS);
      check(loading.entries().stream().anyMatch(e -> e.toString().contains("nowhere")), "every possible target is checked like a run_trigger target (a missing one warns)");

      TriggerSet set = triggers(String.join("\n",
         "triggers:",
         "  roll:",
         "    on: command",
         "    commands: [roll]",
         "    actions:",
         "      - type: run_random",
         "        triggers: [gift-coins, gift-key]",
         "        weights: [9, 1]",
         "  gift-coins:",
         "    on: chain",
         "    actions:",
         "      - type: message",
         "        message: coins",
         "  gift-key:",
         "    on: chain",
         "    actions:",
         "      - type: message",
         "        message: key",
         "  language:",
         "    on: locale_change",
         "    actions:",
         "      - type: message",
         "        message: \"was %previous_locale%\"",
         "  welcome-back:",
         "    on: join",
         "    conditions:",
         "      - last_seen: \"> 7d\"",
         "    actions:",
         "      - type: message",
         "        message: \"long time no see\""));
      JsonStateStore store = JsonStateStore.open(dir.resolve("wave3.json"), NOW, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> { }, NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(set);
      TriggerListener listener = new TriggerListener(manager);
      List<String> received = new CopyOnWriteArrayList<>();
      UUID id = UUID.randomUUID();
      Player player = player(id, "Steve", received);
      try {
         RunRandomAction.useRandom(() -> 0.95);
         listener.onCommand(event(player, "roll", "UNSIGNED"));
         RunRandomAction.useRandom(() -> 0.1);
         listener.onCommand(event(player, "roll", "UNSIGNED"));
         check(received.equals(List.of("key", "coins")), "through a real TriggerManager the draw starts the picked chain trigger, and only that one");
      } finally {
         RunRandomAction.useRandom(null);
      }

      section("M17F.3 last_seen");
      received.clear();
      long now = System.currentTimeMillis();
      ExtraConditions.useClock(Clock.fixed(java.time.Instant.ofEpochMilli(now), ZoneId.of("UTC")));
      try {
         Problems problems = new Problems();
         Condition away = playerCondition("last_seen", "> 7d", problems);
         Condition recent = playerCondition("last_seen", "< 1h", problems);
         ConditionContext who = new ConditionContext("A", "lobby", null, false, node -> true, "", id);
         Visits.joined(id, now - 8L * 86_400_000L);
         boolean longAgo = away.test(who) && !recent.test(who);
         Visits.joined(id, now - 10L * 60_000L);
         boolean justNow = !away.test(who) && recent.test(who);
         Visits.joined(id, -1L);
         check(longAgo && justNow && !away.test(who) && !recent.test(who) && !problems.hasErrors(),
            "last_seen compares with the previous visit (8 days, 10 minutes); a first visit matches none");
         Problems wrong = new Problems();
         playerCondition("last_seen", "7d", wrong);
         Problems wrongUnit = new Problems();
         playerCondition("last_seen", "> 7 weeks", wrongUnit);
         check(wrong.hasErrors() && wrongUnit.hasErrors(), "a duration without a comparison, or with an unknown unit, is refused");

         store.markSeen(id);
         long before = store.lastSeen(id);
         manager.connected(player, null);
         check(Visits.previous(id) == before && store.lastSeen(id) >= before, "joining keeps the previous last-seen time for the visit before the state file moves on");
         manager.disconnected(player);
         check(Visits.previous(id) == -1L, "leaving forgets it");
      } finally {
         ExtraConditions.useClock(null);
         Visits.left(id, null);
      }

      section("M17F.3 locale_change");
      received.clear();
      listener.onSettings(settings(player, "vi-VN"));
      listener.onSettings(settings(player, "vi-VN"));
      check(received.isEmpty(), "the first settings of a visit, and settings with the same language, run nothing");
      listener.onSettings(settings(player, "en-US"));
      check(received.equals(List.of("was vi_vn")), "a real PlayerSettingsChangedEvent with a new language runs it, with %previous_locale%");
      manager.disconnected(player);
      received.clear();
      listener.onSettings(settings(player, "de-DE"));
      check(received.isEmpty(), "after leaving and coming back the first report is noted again, not taken as a change");
      store.close();
   }

   private static void serverStatus() {
      section("backend status: settings");
      Problems problems = new Problems();
      check(settings("server-status: 30s", problems).serverStatusMillis() == 30_000L && problems.warnings() == 0, "server-status: 30s");
      check(settings("server-status: off", problems).serverStatusMillis() == 0L && settings("", problems).serverStatusMillis() == 0L, "off, and off by default");
      Problems wrong = new Problems();
      check(settings("server-status: 1s", wrong).serverStatusMillis() == 0L && wrong.warnings() == 1, "a too short interval is refused with a warning and stays off");

      section("backend status: placeholders and server_up");
      Map<String, PlaceholderRegistry.Entry> entries = new java.util.HashMap<>();
      new ProxyIntegration().placeholders().forEach(entry -> entries.put(entry.name(), entry));
      ServerStatus.setEnabled(false);
      check("unknown".equals(entries.get("proxy_server_status").value(null, "survival")), "while the ping is off a server is unknown");
      ServerStatus.setEnabled(true);
      ServerStatus.update("Survival", new ServerStatus.Status(true, 12, 100, 1L));
      ServerStatus.update("creative", new ServerStatus.Status(false, 0, 0, 1L));
      check("online".equals(entries.get("proxy_server_status").value(null, "survival")) && "offline".equals(entries.get("proxy_server_status").value(null, "creative"))
            && "unknown".equals(entries.get("proxy_server_status").value(null, "minigames")), "online / offline / unknown, names ignore case");
      check("12".equals(entries.get("proxy_server_players").value(null, "survival")) && "100".equals(entries.get("proxy_server_max").value(null, "survival"))
            && "".equals(entries.get("proxy_server_players").value(null, "minigames")), "players and max come from the last answer, empty when unknown");

      RegistrySet set = IntegrationManager.documentedVocabulary();
      Problems parsing = new Problems();
      Condition up = ConditionParser.parse(List.of(Map.of("server_up", "survival")), "t", parsing, set.conditions());
      Condition both = ConditionParser.parse(List.of(Map.of("server_up", List.of("survival", "creative"))), "t", parsing, set.conditions());
      var proxyUp = ProxyConditionParser.parse(List.of(Map.of("server_up", "survival")), "t", parsing, set.conditions());
      ConditionContext anyone = new ConditionContext("Alex", "lobby", null, false, node -> true, "");
      check(!parsing.hasErrors() && up.test(anyone) && !both.test(anyone), "server_up is true when every listed server answered");
      check(proxyUp.test(new ProxyConditionContext(0)), "and works in proxy-wide triggers");
      ServerStatus.setEnabled(false);
      check(!up.test(anyone), "with the ping off server_up is false");
   }

   private static IntegrationSettings settings(String line, Problems problems) {
      try {
         YamlDocument config = YamlDocument.create(new ByteArrayInputStream(("integrations:\n  veloauth: auto\n" + (line.isEmpty() ? "" : "  " + line + "\n")).getBytes(StandardCharsets.UTF_8)));
         return IntegrationSettings.parse(config, problems, java.util.Set.of("veloauth"));
      } catch (Exception e) {
         throw new IllegalStateException(e);
      }
   }
}
