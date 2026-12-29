import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionOutcome;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ConnectAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.ServerChoice;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerListener;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.types.commands.ServerCommand;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.EventTask;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.proxy.ConnectionRequestBuilder;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M40e: everyday jobs. One of several lobbies (the first, the emptiest, any), and what becomes of the players of a server
 * that stops. A small network stands in for Velocity: its servers take, refuse or hang, and a player who is let go is asked
 * about through the plugin's real listener, again for every server that does not take them, the way Velocity asks.
 */
public final class M40JobsCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String what) {
      check(ok, what, "");
   }

   private static void check(boolean ok, String what, Object seen) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + what);
      } else {
         failed++;
         System.out.println("  FAIL  " + what + " -> " + seen);
      }
   }

   // ---- a small network ----

   private enum Mood { TAKES, REFUSES, DOWN }

   private static final class Backend {
      private final ServerInfo info;
      private final Set<Person> players = ConcurrentHashMap.newKeySet();
      private final AtomicInteger pings = new AtomicInteger();
      private final AtomicInteger tries = new AtomicInteger();
      private volatile Mood mood = Mood.TAKES;
      private volatile int extra; // players who are not of this check
      private final RegisteredServer api;

      private Backend(String name) {
         this.info = new ServerInfo(name, new InetSocketAddress("127.0.0.1", 25570));
         this.api = (RegisteredServer) Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {RegisteredServer.class}, (p, m, a) -> switch (m.getName()) {
            case "getServerInfo" -> this.info;
            case "getPlayersConnected" -> {
               List<Player> all = new ArrayList<>(this.players.stream().map(one -> one.api).toList());
               for (int i = 0; i < this.extra; i++) all.add(NOBODY);
               yield all;
            }
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            case "toString" -> this.info.getName();
            default -> null;
         });
      }
   }

   private static final Player NOBODY = (Player) Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (p, m, a) -> m.getName().equals("hashCode") ? 0 : null);

   private static final Map<String, Backend> NETWORK = new LinkedHashMap<>();
   private static volatile int slowness; // how long a connection takes, in ms

   private static Backend at(String name) {
      return NETWORK.get(name);
   }

   private static void network(String... names) {
      NETWORK.clear();
      for (String name : names) NETWORK.put(name, new Backend(name));
      slowness = 0;
   }

   private static final class Person {
      private final UUID id = UUID.randomUUID();
      private final String name;
      private final List<String> heard = new CopyOnWriteArrayList<>();
      private volatile Backend on;
      private volatile boolean active = true;
      private final Player api;

      private Person(String name, Backend on) {
         this.name = name;
         this.on = on;
         if (on != null) on.players.add(this);
         this.api = (Player) Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
            switch (method.getName()) {
               case "getUniqueId": return this.id;
               case "getUsername": return this.name;
               case "isActive": return this.active;
               case "hasPermission": return !String.valueOf(args[0]).equals("nobody");
               case "getCurrentServer": {
                  Backend now = this.on;
                  return now == null ? Optional.empty() : Optional.of(Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {ServerConnection.class},
                     (p, m, a) -> m.getName().equals("getServerInfo") ? now.info : m.getName().equals("getServer") ? now.api : null));
               }
               case "createConnectionRequest": {
                  RegisteredServer target = (RegisteredServer) args[0];
                  return Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {ConnectionRequestBuilder.class}, (p, m, a) -> m.getName().equals("connect") ? this.move(target) : target);
               }
               case "sendMessage":
                  if (args[0] instanceof Component component) this.heard.add(PlainTextComponentSerializer.plainText().serialize(component));
                  return null;
               case "hashCode": return System.identityHashCode(proxy);
               case "equals": return proxy == args[0];
               case "toString": return this.name;
               default:
                  Class<?> type = method.getReturnType();
                  if (type == boolean.class) return false;
                  if (type == int.class || type == long.class) return 0;
                  if (type == Optional.class) return Optional.empty();
                  return null;
            }
         });
      }

      private CompletableFuture<ConnectionRequestBuilder.Result> move(RegisteredServer target) {
         Backend to = at(target.getServerInfo().getName());
         to.tries.incrementAndGet();
         CompletableFuture<ConnectionRequestBuilder.Result> done = new CompletableFuture<>();
         Runnable arrive = () -> {
            if (to.mood == Mood.DOWN) {
               done.completeExceptionally(new java.net.ConnectException("refused"));
            } else if (to.mood == Mood.REFUSES) {
               done.complete(result("SERVER_DISCONNECTED", "full", target));
            } else {
               this.enter(to);
               done.complete(result("SUCCESS", null, target));
            }
         };
         if (slowness == 0) arrive.run(); else CompletableFuture.delayedExecutor(slowness, TimeUnit.MILLISECONDS).execute(arrive);
         return done;
      }

      private void enter(Backend to) {
         if (this.on != null) this.on.players.remove(this);
         this.on = to;
         to.players.add(this);
      }
   }

   private static ConnectionRequestBuilder.Result result(String status, String reason, RegisteredServer target) {
      return (ConnectionRequestBuilder.Result) Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {ConnectionRequestBuilder.Result.class}, (p, m, a) -> switch (m.getName()) {
         case "getStatus" -> ConnectionRequestBuilder.Status.valueOf(status);
         case "isSuccessful" -> status.equals("SUCCESS");
         case "getReasonComponent" -> reason == null ? Optional.empty() : Optional.of(Component.text(reason));
         case "getAttemptedConnection" -> target;
         default -> null;
      });
   }

   /**
    * What Velocity does when a backend lets go of a player: it fires the event, waits for its listeners, and sends the
    * player on or away. A server that does not take them is a new event. {@code fallback} is Velocity's own "try" list.
    */
   private static final class Velocity {
      private final TriggerListener listener;
      private final TriggerManager manager;
      private final List<String> fallback;

      private Velocity(TriggerManager manager, List<String> fallback) {
         this.manager = manager;
         this.listener = new TriggerListener(manager);
         this.fallback = fallback;
      }

      /** Completes when the player is on a server again or gone; the servers they were sent to. */
      private CompletableFuture<List<String>> letGo(Person person, Backend from, String reason) {
         List<String> way = new CopyOnWriteArrayList<>();
         return this.letGo(person, from, reason, false, from, way).thenApply(done -> way);
      }

      private CompletableFuture<Void> letGo(Person person, Backend from, String reason, boolean connecting, Backend home, List<String> way) {
         Optional<Backend> next = this.fallback.stream().map(M40JobsCheck::at).filter(one -> one != home && !way.contains(one.info.getName())).findFirst();
         KickedFromServerEvent event = new KickedFromServerEvent(person.api, from.api, Component.text(reason), connecting,
            next.isPresent() ? KickedFromServerEvent.RedirectPlayer.create(next.get().api) : KickedFromServerEvent.DisconnectPlayer.create(Component.text(reason)));
         return fire(this.listener.onKicked(event)).thenCompose(ignored -> {
            home.players.remove(person);
            person.on = null;
            if (!person.active) return CompletableFuture.completedFuture(null);
            if (!(event.getResult() instanceof KickedFromServerEvent.RedirectPlayer redirect)) {
               person.active = false;
               this.manager.disconnected(person.api);
               return CompletableFuture.completedFuture(null);
            }
            Backend to = at(redirect.getServer().getServerInfo().getName());
            way.add(to.info.getName());
            return person.move(to.api).handle((done, error) -> error == null && done.isSuccessful()).thenCompose(there -> {
               if (there) {
                  if (redirect.getMessageComponent() == null) person.heard.add("(Velocity) " + reason);
                  this.manager.connected(person.api, home.info.getName());
                  return CompletableFuture.<Void>completedFuture(null);
               }
               return this.letGo(person, to, "could not connect", true, home, way);
            });
         });
      }

      private static CompletableFuture<Void> fire(EventTask task) {
         CompletableFuture<Void> done = new CompletableFuture<>();
         if (task == null) {
            done.complete(null);
         } else {
            task.execute(new com.velocitypowered.api.event.Continuation() {
               @Override
               public void resume() {
                  done.complete(null);
               }

               @Override
               public void resumeWithException(Throwable error) {
                  done.completeExceptionally(error);
               }
            });
         }
         return done;
      }
   }

   private static final ActionSequence.Scheduler NOW = (delay, task) -> task.run();

   private static TriggerManager manager(Path dir, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors() || problems.warnings() > 0) throw new IllegalStateException("triggers did not load cleanly: " + problems.entries());
      JsonStateStore store = JsonStateStore.open(dir.resolve(UUID.randomUUID() + ".json"), NOW, (message, error) -> { });
      TriggerManager manager = new TriggerManager(store, (message, error) -> {
         throw new IllegalStateException(message, error);
      }, NOW, System::currentTimeMillis, RegistrySet.builtIns().build());
      manager.apply(set);
      manager.serversAnswer(server -> {
         Backend one = at(server.getServerInfo().getName());
         one.pings.incrementAndGet();
         return CompletableFuture.supplyAsync(() -> one.mood != Mood.DOWN, CompletableFuture.delayedExecutor(20, TimeUnit.MILLISECONDS));
      });
      return manager;
   }

   private static <T> T await(CompletableFuture<T> future) throws Exception {
      return future.get(20, TimeUnit.SECONDS);
   }

   public static void main(String[] args) throws Exception {
      Path dir = Files.createTempDirectory("m40jobs");
      VelocityConduit plugin = new VelocityConduit();
      Field proxy = VelocityConduit.class.getDeclaredField("proxy");
      proxy.setAccessible(true);
      proxy.set(plugin, Proxy.newProxyInstance(M40JobsCheck.class.getClassLoader(), new Class<?>[] {ProxyServer.class}, (p, m, a) ->
         m.getName().equals("getServer") ? NETWORK.values().stream().filter(one -> one.info.getName().equalsIgnoreCase(String.valueOf(a[0]))).map(one -> one.api).findFirst()
            : m.getReturnType() == Optional.class ? Optional.empty() : m.getReturnType() == int.class ? 0 : null));
      VelocityConduit.instance = plugin;
      reading();
      several();
      crowd();
      stopping(dir);
      kicks(dir);
      falling(dir);
      everybody(dir);
      System.out.println();
      System.out.println("M40JobsCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- one of several servers ----

   private static Object[] command(String fields) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("c:\n  type: server\n  command: /x\n" + fields).getBytes(StandardCharsets.UTF_8)));
      BaseCommand command = CommandFactory.create("c", document.getSection("c"), "commands/x.yml > c", problems);
      return new Object[] {command, problems};
   }

   private static ServerChoice choice(String fields) throws Exception {
      return command(fields)[0] instanceof ServerCommand command ? command.server() : null;
   }

   private static String said(String fields) throws Exception {
      return ((Problems) command(fields)[1]).entries().toString();
   }

   private static void reading() throws Exception {
      System.out.println("-- reading: a name, a list, and which one first");
      check(choice("  server: lobby\n").equals(ServerChoice.of("lobby")), "one name is what it always was");
      check(choice("  server: [a, b, A]\n").servers().equals(List.of("a", "b")) && choice("  server: [a, b]\n").pick() == ServerChoice.Pick.FIRST, "a list keeps its order; a name twice counts once; the first is tried first");
      check(choice("  server: [a, 7]\n  pick: Fewest\n").equals(new ServerChoice(List.of("a", "7"), ServerChoice.Pick.FEWEST)), "a number is a name too; pick: fewest");
      check(choice("  server: [a, b]\n  pick: random\n").pick() == ServerChoice.Pick.RANDOM && choice("  server: a\n  pick: \"\"\n").pick() == ServerChoice.Pick.FIRST, "pick: random; an empty pick is the first");
      check(choice("  server: [\"%target%\", a]\n") != null, "a placeholder may stand in the list");
      check(choice("  server: []\n") == null && choice("  server: [a, \"two words\"]\n") == null && choice("  server: [a, [b]]\n") == null && choice("  server: [a, \"\"]\n") == null, "an empty list, and a list with something that is no name, are refused");
      check(said("  server: [a, \"two words\"]\n").contains("'two words' is not a server name"), "and it says which", said("  server: [a, \"two words\"]\n"));
      check(said("  server: a\n  pick: best\n").contains("first, fewest, random"), "an unknown pick is refused with the three there are", said("  server: a\n  pick: best\n"));
      StringBuilder many = new StringBuilder("  server: [");
      for (int i = 0; i <= ServerChoice.MAX_SERVERS; i++) many.append(i == 0 ? "" : ", ").append("s").append(i);
      check(choice(many + "]\n") == null, "more than " + ServerChoice.MAX_SERVERS + " are refused");
   }

   private static ActionOutcome go(Person person, ServerChoice.Pick pick, String... names) throws Exception {
      return await(new ConnectAction(new ServerChoice(List.of(names), pick), List.of()).runWithOutcome(new ExecutionContext(person.api, name -> null)).toCompletableFuture());
   }

   private static void several() throws Exception {
      System.out.println("-- several: one after another until one takes the player");
      network("hub", "a", "b", "c");
      Person p = new Person("P", at("hub"));
      check(go(p, ServerChoice.Pick.FIRST, "a", "b").kind() == ActionOutcome.Kind.SUCCESS && p.on == at("a") && at("b").tries.get() == 0, "the first one takes them, the others are left alone");
      check(go(p, ServerChoice.Pick.FIRST, "b", "a").kind() == ActionOutcome.Kind.SUCCESS && p.on == at("a") && at("b").tries.get() == 0, "who is on any of them stays there");
      p.enter(at("hub"));
      at("a").mood = Mood.DOWN;
      at("b").mood = Mood.REFUSES;
      check(go(p, ServerChoice.Pick.FIRST, "a", "b", "c").kind() == ActionOutcome.Kind.SUCCESS && p.on == at("c"), "one that is down and one that is full are passed over");
      p.enter(at("hub"));
      ActionOutcome none = go(p, ServerChoice.Pick.FIRST, "a", "b", "nowhere");
      check(none.kind() == ActionOutcome.Kind.FAILURE && none.message().contains("none of these servers took the player: a, b") && p.on == at("hub"), "when none takes them it is a failure that names them, and they stay where they were", none.message());
      check(go(p, ServerChoice.Pick.FIRST, "nowhere", "neither").message().contains("no server named 'nowhere, neither'"), "names the proxy does not know are a failure");
      check(go(p, ServerChoice.Pick.FIRST, "b").message().contains("full"), "with one server the reason is the server's own");

      at("a").mood = Mood.TAKES;
      at("b").mood = Mood.TAKES;
      at("a").extra = 5;
      at("b").extra = 2;
      at("c").extra = 9;
      go(p, ServerChoice.Pick.FEWEST, "a", "b", "c");
      check(p.on == at("b"), "fewest: the emptiest first", p.on.info.getName());
      Set<String> seen = new HashSet<>();
      for (int i = 0; i < 200; i++) {
         p.enter(at("hub"));
         go(p, ServerChoice.Pick.RANDOM, "a", "b", "c");
         seen.add(p.on.info.getName());
      }
      check(seen.equals(Set.of("a", "b", "c")), "random: every one of them has its turn", seen);

      System.out.println("-- /lobby with several lobbies");
      p.enter(at("a"));
      p.heard.clear();
      ServerCommand lobby = (ServerCommand) command("  server: [a, b]\n  message: hello\n")[0];
      lobby.execute(new ExecutionContext(p.api, name -> null));
      check(p.on == at("a") && p.heard.size() == 1 && p.heard.get(0).contains("a") && !p.heard.get(0).contains("hello"), "in one of the lobbies: the player is told so", p.heard);
      p.enter(at("hub"));
      p.heard.clear();
      lobby.execute(new ExecutionContext(p.api, name -> null));
      check(p.on == at("a") && p.heard.equals(List.of("hello")), "from elsewhere: they go, and get the message", p.heard);
   }

   private static void crowd() throws Exception {
      System.out.println("-- a crowd: 300 players at once, the emptiest of three");
      network("hub", "a", "b", "c");
      at("c").extra = 40;
      slowness = 60;
      List<Person> people = new ArrayList<>();
      for (int i = 0; i < 300; i++) people.add(new Person("P" + i, at("hub")));
      ConnectAction action = new ConnectAction(new ServerChoice(List.of("a", "b", "c"), ServerChoice.Pick.FEWEST), List.of());
      List<CompletableFuture<ActionOutcome>> moves = people.stream().map(one -> action.runWithOutcome(new ExecutionContext(one.api, name -> null)).toCompletableFuture()).toList();
      for (CompletableFuture<ActionOutcome> move : moves) await(move);
      List<Integer> now = NETWORK.values().stream().map(one -> one.players.size() + one.extra).toList();
      check(now.stream().skip(1).allMatch(count -> count >= 112 && count <= 114), "they spread out evenly, although nobody had arrived when all of them chose", now);
      check(ServerChoice.underWay() == 0, "and nobody is counted as on the way afterwards", ServerChoice.underWay());
   }

   // ---- a server that stops ----

   private static final String BACK = String.join("\n",
      "triggers:",
      "  back:",
      "    on: server_stopped",
      "    conditions:",
      "      - server: game",
      "    actions:",
      "      - type: message",
      "        message: \"%stopped_server% stopped, %player_name%\"",
      "      - type: connect",
      "        server: [a, b]",
      "        pick: first");

   private static void stopping(Path dir) throws Exception {
      System.out.println("-- a server stops");
      network("game", "other", "a", "b", "try");
      TriggerManager manager = manager(dir, BACK);
      Velocity velocity = new Velocity(manager, List.of("try"));
      at("game").mood = Mood.DOWN;
      Person p = new Person("P", at("game"));
      List<String> way = await(velocity.letGo(p, at("game"), "bye"));
      check(way.equals(List.of("a")) && p.on == at("a"), "the player goes where the trigger says, not where Velocity would send them", way);
      check(p.heard.equals(List.of("game stopped, P")), "its actions run once they are there, and Velocity adds nothing", p.heard);
      check(at("a").tries.get() == 1, "the connect action does not move them a second time", at("a").tries.get());
      check(manager.history().count(entry -> entry.trigger().equals("back") && entry.outcome() == RunHistory.Outcome.RAN) == 1, "the history has one run");

      at("other").mood = Mood.DOWN;
      Person q = new Person("Q", at("other"));
      check(await(velocity.letGo(q, at("other"), "bye")).equals(List.of("try")) && q.heard.equals(List.of("(Velocity) bye")), "a server the condition does not name: Velocity decides, as ever", q.heard);
      check(manager.history().count(entry -> entry.player().equals("Q") && entry.outcome() == RunHistory.Outcome.SKIPPED) == 1, "and the history says why the trigger did not run");
   }

   private static void kicks(Path dir) throws Exception {
      System.out.println("-- a kick is not a stop");
      network("game", "a", "b", "try");
      TriggerManager manager = manager(dir, BACK);
      Velocity velocity = new Velocity(manager, List.of("try"));
      Person p = new Person("P", at("game"));
      check(await(velocity.letGo(p, at("game"), "You are banned")).equals(List.of("try")) && at("a").tries.get() == 0, "the server still answers: the ban is Velocity's to handle");
      check(manager.history().count(RunHistory.all()) == 0, "and nothing is in the history");

      at("game").mood = Mood.DOWN;
      Thread.sleep(300); // the answer "it is up" holds for a quarter of a second
      Person q = new Person("Q", at("game"));
      check(await(velocity.letGo(q, at("game"), "bye")).equals(List.of("a")), "a moment later the same server stops, and that is seen");

      network("game", "a", "b", "try");
      Person r = new Person("R", at("game"));
      check(await(velocity.letGo(r, at("game"), "Server closed")).equals(List.of("a")) && at("game").pings.get() == 0, "a server that says it is closing is believed at once, although it still answers");

      TriggerManager without = manager(dir, "triggers:\n  k:\n    on: kicked\n    actions:\n      - type: message\n        message: \"kicked\"");
      network("game", "a", "try");
      at("game").mood = Mood.DOWN;
      Person s = new Person("S", at("game"));
      await(new Velocity(without, List.of("try")).letGo(s, at("game"), "bye"));
      check(at("game").pings.get() == 0 && s.on == at("try"), "without a server_stopped trigger nothing is asked and nothing waits");
   }

   private static void falling(Path dir) throws Exception {
      System.out.println("-- where to, when things go wrong as well");
      network("game", "a", "b", "try");
      TriggerManager manager = manager(dir, BACK);
      Velocity velocity = new Velocity(manager, List.of("try"));
      at("game").mood = Mood.DOWN;
      at("a").mood = Mood.DOWN;
      Person p = new Person("P", at("game"));
      check(await(velocity.letGo(p, at("game"), "bye")).equals(List.of("b")) && at("a").tries.get() == 0, "a lobby that does not answer is not even tried");

      at("a").mood = Mood.REFUSES;
      Thread.sleep(2100); // "it is down" holds for two seconds
      Person q = new Person("Q", at("game"));
      check(await(velocity.letGo(q, at("game"), "bye")).equals(List.of("a", "b")) && q.on == at("b"), "a lobby that is full: the next one");
      check(q.heard.equals(List.of("game stopped, Q")), "with one message", q.heard);

      at("b").mood = Mood.REFUSES;
      Person r = new Person("R", at("game"));
      List<String> way = await(velocity.letGo(r, at("game"), "bye"));
      check(way.equals(List.of("a", "b", "try")) && r.on == at("try"), "no lobby takes them: Velocity's own list has its turn", way);
      check(r.heard.contains("game stopped, R"), "and the actions still tell them", r.heard);

      Person s = new Person("S", at("game"));
      Velocity alone = new Velocity(manager, List.of());
      check(await(alone.letGo(s, at("game"), "bye")).equals(List.of("a", "b")) && !s.active && s.heard.isEmpty(), "nowhere at all: they are disconnected, as they would have been", s.heard);
      check(manager.history().newest(entry -> entry.player().equals("S"), 5).stream().anyMatch(entry -> entry.detail() != null && entry.detail().english().contains("no other server took them")), "and the history says so");
      check(ServerChoice.underWay() == 0, "nobody is counted as on the way afterwards", ServerChoice.underWay());

      network("game", "a", "try");
      at("game").mood = Mood.DOWN;
      TriggerManager told = manager(dir, "triggers:\n  tell:\n    on: server_stopped\n    once: true\n    actions:\n      - type: message\n        message: \"told %player_name%\"");
      Velocity telling = new Velocity(told, List.of("try"));
      Person t = new Person("T", at("game"));
      check(await(telling.letGo(t, at("game"), "bye")).equals(List.of("try")) && t.heard.contains("told T"), "without a connect action Velocity decides, and the actions run there", t.heard);
      t.enter(at("game"));
      t.heard.clear();
      await(telling.letGo(t, at("game"), "bye"));
      check(!t.heard.contains("told T"), "once is once", t.heard);
   }

   private static void everybody(Path dir) throws Exception {
      System.out.println("-- 1,000 players on a server that stops, three lobbies");
      network("game", "a", "b", "c", "try");
      TriggerManager manager = manager(dir, BACK.replace("[a, b]", "[a, b, c]").replace("pick: first", "pick: fewest"));
      Velocity velocity = new Velocity(manager, List.of("try"));
      at("game").mood = Mood.DOWN;
      at("c").mood = Mood.REFUSES;
      slowness = 100;
      List<Person> people = new ArrayList<>();
      for (int i = 0; i < 1000; i++) people.add(new Person("P" + i, at("game")));
      long began = System.nanoTime();
      List<CompletableFuture<List<String>>> all = people.stream().map(one -> velocity.letGo(one, at("game"), "bye")).toList();
      long asked = (System.nanoTime() - began) / 1_000_000;
      for (CompletableFuture<List<String>> one : all) await(one);
      long took = (System.nanoTime() - began) / 1_000_000;
      int a = at("a").players.size(), b = at("b").players.size();
      check(a + b == 1000 && Math.abs(a - b) <= 20, "all of them are in a lobby, evenly, although a third was sent to one that is full first", a + " " + b);
      check(people.stream().allMatch(one -> one.heard.size() == 1), "each has their message, once");
      check(at("game").pings.get() == 1 && at("a").pings.get() <= 12, "the stopped server was asked once for all of them", at("game").pings + " " + at("a").pings);
      check(asked < 5000 && took < 20_000, "and it took no time", asked + " ms, " + took + " ms");
      check(ServerChoice.underWay() == 0, "nobody is counted as on the way afterwards", ServerChoice.underWay());
   }
}
