import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.MotdAction;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.ComingInListener;
import com.bachcter.velocityconduit.triggers.CommandDoneListener;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.Trigger;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerListener;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSchedule;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.triggers.TriggerType;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.event.connection.LoginEvent;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.KickedFromServerEvent;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.event.proxy.ProxyPingEvent;
import com.velocitypowered.api.network.HandshakeIntent;
import com.velocitypowered.api.proxy.InboundConnection;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import com.velocitypowered.api.proxy.server.ServerPing;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** M43e: login, first_server, transferred, cookie, chat, command_done, plugin_message, server_list, dates, and conditions_met for the proxy. */
public final class M43EventsCheck {
   private static int passed;
   private static int failed;

   private static void check(boolean ok, String name) {
      check(ok, name, "");
   }

   private static void check(boolean ok, String name, Object detail) {
      if (ok) {
         passed++;
      } else {
         failed++;
         System.out.println("FAIL " + name + "  -> " + detail);
      }
   }

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, java.lang.reflect.InvocationHandler handler) {
      return (T)Proxy.newProxyInstance(M43EventsCheck.class.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> switch (method.getName()) {
         case "hashCode" -> System.identityHashCode(self);
         case "equals" -> self == args[0];
         case "toString" -> type.getSimpleName();
         default -> {
            Object answer = handler.invoke(self, method, args);
            Class<?> wanted = method.getReturnType();
            yield answer != null ? answer : wanted == boolean.class ? false : wanted == int.class ? (Object)0 : wanted == long.class ? (Object)0L : wanted == Optional.class ? Optional.empty() : null;
         }
      });
   }

   private static final Map<String, RegisteredServer> SERVERS = new LinkedHashMap<>();
   private static final Set<String> DOWN = java.util.concurrent.ConcurrentHashMap.newKeySet();

   private static void server(String name) {
      ServerInfo info = new ServerInfo(name, new InetSocketAddress("127.0.0.1", 25570));
      SERVERS.put(name, fake(RegisteredServer.class, (self, method, args) -> method.getName().equals("getServerInfo") ? info : method.getName().equals("getPlayersConnected") ? List.of() : null));
   }

   private static final class Person {
      private final UUID id = UUID.randomUUID();
      private final String name;
      private final Set<String> permissions;
      private final List<String> heard = new CopyOnWriteArrayList<>();
      private final List<String> asked = new CopyOnWriteArrayList<>();
      private volatile String on;
      private volatile String kicked;
      private volatile HandshakeIntent intent = HandshakeIntent.LOGIN;
      private volatile boolean knowsCookies = true;
      private final Player api;

      private Person(String name, String on, String... permissions) {
         this.name = name;
         this.on = on;
         this.permissions = Set.of(permissions);
         this.api = fake(Player.class, (self, method, args) -> switch (method.getName()) {
            case "getUniqueId" -> this.id;
            case "getUsername" -> this.name;
            case "isActive" -> this.kicked == null;
            case "hasPermission" -> this.permissions.contains(String.valueOf(args[0]));
            case "getHandshakeIntent" -> this.intent;
            case "disconnect" -> this.kicked = PlainTextComponentSerializer.plainText().serialize((Component)args[0]);
            case "getCurrentServer" -> this.on == null ? Optional.empty() : Optional.of(this.connection());
            case "requestCookie" -> {
               if (!this.knowsCookies) {
                  throw new IllegalArgumentException("Player version must be at least 1.20.5 to be able to request cookies");
               }

               this.asked.add(((Key)args[0]).asString());
               yield null;
            }
            case "sendMessage" -> {
               if (args[0] instanceof Component component) {
                  this.heard.add(PlainTextComponentSerializer.plainText().serialize(component));
               }
               yield null;
            }
            default -> null;
         });
      }

      private ServerConnection connection() {
         RegisteredServer there = SERVERS.get(this.on);
         return fake(ServerConnection.class, (self, method, args) -> switch (method.getName()) {
            case "getServerInfo" -> there.getServerInfo();
            case "getServer" -> there;
            case "getPlayer" -> this.api;
            default -> null;
         });
      }
   }

   private static Path dir;
   private static final AtomicLong CLOCK = new AtomicLong(1_800_000_000_000L);
   private static Problems problems;

   private static TriggerSet load(String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(("triggers:\n" + yaml.indent(2)).getBytes(StandardCharsets.UTF_8)));
      problems = new Problems();
      return TriggerFactory.parse(List.of(new ConfigManager.Source("t.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
   }

   private static String said() {
      return problems.entries().stream().map(entry -> entry.level() + " " + entry.message()).toList().toString();
   }

   private static TriggerManager manager(String yaml) throws Exception {
      TriggerSet set = load(yaml);
      if (problems.hasErrors() || problems.warnings() > 0) {
         throw new IllegalStateException(said());
      }

      ActionSequence.Scheduler now = (delay, task) -> task.run();
      TriggerManager manager = new TriggerManager(JsonStateStore.open(dir.resolve(UUID.randomUUID() + ".json"), now, (message, error) -> {
      }), (message, error) -> {
         throw new IllegalStateException(message, error);
      }, now, CLOCK::get, RegistrySet.builtIns().build());
      manager.apply(set);
      manager.serversAnswer(server -> CompletableFuture.completedFuture(!DOWN.contains(server.getServerInfo().getName())));
      return manager;
   }

   private static long ran(TriggerManager manager, String trigger) {
      // the history joins equal runs in one row that counts
      return manager.history().newest(entry -> entry.trigger().equals(trigger) && entry.outcome() == RunHistory.Outcome.RAN, 1_000)
         .stream().mapToLong(RunHistory.Entry::count).sum();
   }

   // ---- coming in ----

   private static void login() throws Exception {
      TriggerManager manager = manager("""
         members-only:
           on: login
           conditions:
             - not:
                 - permission: network.member
           actions:
             - type: kick
               message: "<red>Closed for %player_name%, first %first_join%"
         noted:
           on: login
           actions:
             - type: set_var
               name: tries
               op: add
               value: 1
         """);
      ComingInListener listener = new ComingInListener(manager);
      Person stranger = new Person("Stranger", null), member = new Person("Member", null, "network.member");
      listener.onLogin(new LoginEvent(stranger.api));
      listener.onLogin(new LoginEvent(member.api));
      check("Closed for Stranger, first true".equals(stranger.kicked), "a kick on login turns somebody away with its words, before they are in", stranger.kicked);
      check(member.kicked == null, "and lets the others in");
      check(manager.history().count(entry -> entry.trigger().equals("members-only") && entry.outcome() == RunHistory.Outcome.SKIPPED) == 1, "the history says for whom it did not hold");
      check(ran(manager, "noted") == 2, "an action that needs no game runs");

      LoginEvent banned = new LoginEvent(new Person("Banned", null).api);
      banned.setResult(com.velocitypowered.api.event.ResultedEvent.ComponentResult.denied(Component.text("banned")));
      listener.onLogin(banned);
      check(ran(manager, "noted") == 2, "whoever another plugin has turned away does not come up");

      TriggerSet early = load("""
         hello:
           on: [login, join]
           actions:
             - type: message
               message: "in"
             - type: choose
               branches:
                 - if: [{first_join: true}]
                   actions: [{type: title, title: "x"}]
             - type: kick
             - delay: 3s
             - type: sound
               sound: entity.player.levelup
         """);
      check(!problems.hasErrors() && problems.warnings() == 1 && said().contains("message, title.") , "what cannot be shown yet is said when it loads; what follows a pause is not among it", said());
      ActionSequence.Scheduler now = (delay, task) -> task.run();
      TriggerManager both = manager("x:\n  on: join\n  actions: [{type: message, message: x}]");
      both.apply(early);
      Person p = new Person("P", null);
      both.login(p.api);
      check(p.heard.isEmpty() && p.kicked != null, "and it is left out, the rest runs", p.heard + " " + p.kicked);
      Person q = new Person("Q", "lobby");
      both.connected(q.api, null);
      check(q.heard.equals(List.of("in")), "the same trigger on join shows it", q.heard);
   }

   private static RegisteredServer choose(ComingInListener listener, Person person, String own) throws Exception {
      PlayerChooseInitialServerEvent event = new PlayerChooseInitialServerEvent(person.api, SERVERS.get(own));
      com.velocitypowered.api.event.EventTask task = listener.onFirstServer(event);
      if (task != null) {
         CompletableFuture<Void> done = new CompletableFuture<>();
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
         done.get(10, TimeUnit.SECONDS);
      }

      return event.getInitialServer().orElse(null);
   }

   private static void firstServer() throws Exception {
      TriggerManager manager = manager("""
         new-ones:
           on: first_server
           conditions:
             - first_join: true
           actions:
             - type: message
               message: "Welcome to %server_name%"
             - type: connect
               server: [tutorial-1, tutorial-2]
         came:
           on: [join, server_switch]
           actions:
             - type: message
               message: "%trigger% from '%previous_server%'"
         """);
      ComingInListener listener = new ComingInListener(manager);
      Person fresh = new Person("Fresh", null);
      check(choose(listener, fresh, "lobby") == SERVERS.get("tutorial-1"), "somebody new starts where the trigger says");
      check(fresh.heard.isEmpty(), "nothing is shown before they are there", fresh.heard);
      fresh.on = "tutorial-1";
      manager.connected(fresh.api, null);
      check(fresh.heard.size() == 2 && fresh.heard.get(0).equals("join from ''") && fresh.heard.get(1).startsWith("Welcome to"), "then join comes first, and after it the trigger's own actions", fresh.heard);

      Person again = new Person("Again", null);
      manager.store().markSeen(again.id);
      check(choose(listener, again, "lobby") == SERVERS.get("lobby"), "whoever was here before goes where Velocity says");

      DOWN.add("tutorial-1");
      CLOCK.addAndGet(5_000);
      Person second = new Person("Second", null);
      check(choose(listener, second, "lobby") == SERVERS.get("tutorial-2"), "a server that does not answer is left out");
      // it answers, but does not take them: Velocity asks where to now
      KickedFromServerEvent refused = new KickedFromServerEvent(second.api, SERVERS.get("tutorial-2"), Component.text("full"), true, KickedFromServerEvent.RedirectPlayer.create(SERVERS.get("lobby")));
      com.velocitypowered.api.event.EventTask task = new TriggerListener(manager).onKicked(refused);
      check(task != null && ((KickedFromServerEvent.RedirectPlayer)refused.getResult()).getServer() == SERVERS.get("lobby"), "when none is left, Velocity's own list has its turn");
      DOWN.clear();

      Person gone = new Person("Gone", null);
      choose(listener, gone, "lobby");
      manager.turnedAway(gone.api);
      check(manager.history().newest(entry -> gone.name.equals(entry.player()), 5).stream().anyMatch(entry -> entry.detail() != null && entry.detail().english().contains("before they were on a server")),
         "whoever leaves before they are anywhere is let go, and the history says so");
      gone.on = "lobby";
      manager.connected(gone.api, "x");
      check(gone.heard.size() == 1, "nothing is left of it", gone.heard);
      check(manager("j:\n  on: join\n  actions: [{type: message, message: x}]").firstServer(fresh.api) == null, "without such a trigger nothing is asked");
   }

   private static void transfersAndCookies() throws Exception {
      TriggerManager manager = manager("""
         from-afar:
           on: transferred
           actions: [{type: message, message: "from afar"}]
         here:
           on: join
           actions: [{type: message, message: "here"}]
         origin:
           on: cookie
           cookie: "mynetwork:origin"
           conditions:
             - compare: "%cookie_value% != "
           actions: [{type: message, message: "came from <%cookie_value%>"}]
         none:
           on: cookie
           cookie: "MyNetwork:Rank"
           actions: [{type: message, message: "rank '%cookie_value%'"}]
         """.replace("- compare: \"%cookie_value% != \"", "- not: [{compare: '%cookie_value% = \"\"'}]").replace("MyNetwork:Rank", "mynetwork:rank"));
      Person p = new Person("P", "lobby");
      p.intent = HandshakeIntent.TRANSFER;
      manager.connected(p.api, null);
      check(p.heard.equals(TriggerManager.tellsTransfers() ? List.of("here", "from afar") : List.of("here")), "a transfer is told of right after the join, where Velocity says so (3.3.0 does not)", p.heard);
      check(p.asked.equals(List.of("mynetwork:origin", "mynetwork:rank")), "each cookie is asked for once", p.asked);
      p.heard.clear();
      check(manager.cookie(p.api, "mynetwork:origin", "<red>survival\nx".getBytes(StandardCharsets.UTF_8)), "an answer to our question is ours");
      check(p.heard.equals(List.of("came from <<red>survival x>")), "its text is no formatting, and one line", p.heard);
      check(!manager.cookie(p.api, "mynetwork:origin", new byte[0]) && !manager.cookie(p.api, "other:key", new byte[0]), "one that others asked for goes on to them");
      p.heard.clear();
      manager.cookie(p.api, "mynetwork:rank", null);
      check(p.heard.equals(List.of("rank ''")), "no cookie: the value is empty", p.heard);

      Person old = new Person("Old", "lobby");
      old.knowsCookies = false;
      manager.connected(old.api, null);
      check(old.heard.contains("rank ''") && !old.heard.contains("from afar"), "an old game has none, and the trigger still runs", old.heard);
      check(manager.history().count(entry -> "Old".equals(entry.player()) && entry.trigger().equals("origin") && entry.outcome() == RunHistory.Outcome.SKIPPED) == 1, "its conditions decide");
      load("c:\n  on: cookie\n  actions: [{type: message, message: x}]");
      check(said().contains("needs 'cookie'"), "a cookie trigger without a cookie is an error", said());
      load("c:\n  on: cookie\n  cookie: nonsense\n  actions: [{type: message, message: x}]");
      check(problems.hasErrors(), "so is a name that is none", said());
   }

   // ---- while playing ----

   private static void say(ComingInListener listener, Person person, String message) {
      listener.onChat(new PlayerChatEvent(person.api, message));
   }

   private static void chat() throws Exception {
      TriggerManager manager = manager("""
         address:
           on: chat
           words: [ip, "How do I join", ":)", "disc*"]
           actions: [{type: message, message: "%chat_message%"}]
         all:
           on: chat
           conditions:
             - compare: "%chat_message% contains đá"
           actions: [{type: message, message: "stone"}]
         """);
      ComingInListener listener = new ComingInListener(manager);
      Person p = new Person("P", "lobby");
      for (String message : List.of("What's the IP?", "so how do i  join, please", "hi :)", "my Discord", "<red>ip")) {
         p.heard.clear();
         say(listener, p, message);
         check(p.heard.equals(List.of(message.replace("  ", "  "))), "found: " + message, p.heard);
      }

      p.heard.clear();
      for (String message : List.of("ship the tripod", "how do we join", "a zip", "", "dis")) {
         say(listener, p, message);
      }

      check(p.heard.isEmpty(), "not found inside other words, or with a word missing", p.heard);
      say(listener, p, "Cho xin ĐÁ với");
      check(p.heard.equals(List.of("stone")), "conditions can look at the message", p.heard);
      check(manager.history().count(entry -> entry.trigger().equals("address") && entry.outcome() == RunHistory.Outcome.SKIPPED) == 0, "a message without the words is not in the history");
      check(manager.history().newest(entry -> entry.trigger().equals("all"), 50).stream().noneMatch(entry -> entry.detail() != null && entry.detail().english().contains("tripod")), "and no message is repeated there");

      PlayerChatEvent stopped = new PlayerChatEvent(p.api, "ip");
      stopped.setResult(PlayerChatEvent.ChatResult.denied());
      p.heard.clear();
      listener.onChat(stopped);
      check(p.heard.isEmpty(), "a message that a chat plugin stopped was never said");

      StringBuilder many = new StringBuilder();
      for (int number = 0; number < 1_000; number++) {
         many.append("t").append(number).append(":\n  on: chat\n  words: [word").append(number).append(", \"a phrase ").append(number).append("\"]\n  actions: [{type: message, message: \"").append(number).append("\"}]\n");
      }

      TriggerManager busy = manager(many.toString());
      say(new ComingInListener(busy), p, "word999");
      long began = System.nanoTime();
      for (int number = 0; number < 20_000; number++) {
         busy.chat(p.api, "this is a phrase that somebody writes in a chat with many other words " + (number + 5_000));
      }

      double each = (System.nanoTime() - began) / 20_000 / 1000.0;
      check(p.heard.equals(List.of("999")) && each < 2_000, "1,000 triggers with words cost a message " + each + " microseconds", p.heard); // 40 on a computer at rest
   }

   private static void commands() throws Exception {
      TriggerManager manager = manager("""
         voted:
           on: command_done
           commands: [vote, "warp *"]
           conditions:
             - compare: "%command_result% != wrong"
           actions: [{type: message, message: "/%command%: %command_result% [%command_args%]"}]
         told:
           on: command_done
           commands: warp
           arguments: true
           actions: [{type: message, message: "warp to %command_args%"}]
         """);
      Person p = new Person("P", "lobby");
      manager.commandDone(p.api, "Vote", CommandDoneListener.result("EXECUTED"));
      manager.commandDone(p.api, "vote x", CommandDoneListener.result("SYNTAX_ERROR"));
      manager.commandDone(p.api, "warp  Home", CommandDoneListener.result("EXCEPTION"));
      manager.commandDone(p.api, "spawn", CommandDoneListener.result("EXECUTED"));
      check(p.heard.equals(List.of("/vote: done []", "/warp: failed []", "warp to Home")), "a command that is done, how it went, and its arguments where they are asked for", p.heard);
      check(CommandDoneListener.result("FORWARDED").equals("server"), "a server's command is told apart");

      // a trigger whose action runs the command it waits for
      List<String> typed = new CopyOnWriteArrayList<>();
      TriggerManager[] loop = new TriggerManager[1];
      run = line -> {
         typed.add(line);
         if (typed.size() < 50) {
            loop[0].command(p.api, line);
            loop[0].commandDone(p.api, line, "done");
         }
      };
      loop[0] = manager("""
         again:
           on: command_done
           commands: [spawn]
           actions: [{type: player_command, command: "spawn"}]
         other:
           on: command
           commands: [spawn]
           actions: [{type: message, message: "seen"}]
         """);
      p.heard.clear();
      loop[0].commandDone(p.api, "spawn", "done");
      check(typed.equals(List.of("spawn")) && p.heard.equals(List.of("seen")), "a trigger does not start itself with the command it runs; others hear of it", typed + " " + p.heard);
      typed.clear();
      p.heard.clear();
      Person other = new Person("Other", "lobby");
      loop[0].commandDone(other.api, "spawn", "done");
      check(typed.size() == 1, "for another player it runs", typed);
   }

   private static java.util.function.Consumer<String> run = line -> {
   };

   private static byte[] texts(String... texts) throws Exception {
      ByteArrayOutputStream bytes = new ByteArrayOutputStream();
      DataOutputStream out = new DataOutputStream(bytes);
      for (String text : texts) {
         out.writeUTF(text);
      }

      return bytes.toByteArray();
   }

   private static void pluginMessages() throws Exception {
      TriggerManager manager = manager("""
         won:
           on: plugin_message
           channel: "myplugin:events"
           conditions:
             - compare: "%plugin_data_1% = arena_won"
           actions: [{type: message, message: "%player_name% won %plugin_data_2%|%plugin_data_3%|%plugin_data%"}]
         """);
      List<Set<String>> heard = new ArrayList<>();
      manager.channels(heard::add);
      check(heard.equals(List.of(Set.of("myplugin:events"))), "the proxy is told which channel to listen to", heard);
      ComingInListener listener = new ComingInListener(manager);
      Person p = new Person("P", "lobby");
      MinecraftChannelIdentifier channel = MinecraftChannelIdentifier.from("myplugin:events");
      listener.onPluginMessage(new PluginMessageEvent(p.connection(), p.api, channel, texts("arena_won", "<b>castle")));
      check(p.heard.equals(List.of("P won <b>castle||arena_won <b>castle")), "what a server's plugin sends, text by text", p.heard);
      p.heard.clear();
      listener.onPluginMessage(new PluginMessageEvent(p.api, p.connection(), channel, texts("arena_won", "x")));
      listener.onPluginMessage(new PluginMessageEvent(p.connection(), p.api, MinecraftChannelIdentifier.from("other:x"), texts("arena_won", "x")));
      check(p.heard.isEmpty(), "never what a player's own game sends, nor another channel", p.heard);
      listener.onPluginMessage(new PluginMessageEvent(p.connection(), p.api, channel, "arena_won".getBytes(StandardCharsets.UTF_8)));
      check(p.heard.equals(List.of("P won ||arena_won")), "bytes that are plain text are one text", p.heard);
      load("c:\n  on: plugin_message\n  actions: [{type: message, message: x}]");
      check(said().contains("needs 'channel'"), "a trigger without a channel is an error", said());
      load("c:\n  on: join\n  words: x\n  channel: \"a:b\"\n  cookie: \"a:b\"\n  actions: [{type: message, message: x}]");
      check(!problems.hasErrors() && problems.warnings() == 3, "fields of other events are pointed out", said());
   }

   // ---- the server list ----

   private static ServerPing ping(ComingInListener listener, String host) {
      InboundConnection from = fake(InboundConnection.class, (self, method, args) -> method.getName().equals("getVirtualHost") && host != null ? Optional.of(InetSocketAddress.createUnresolved(host, 25565)) : null);
      ProxyPingEvent event = new ProxyPingEvent(from, ServerPing.builder().version(new ServerPing.Version(774, "Velocity")).description(Component.text("own")).onlinePlayers(12).maximumPlayers(500).build());
      listener.onPing(event);
      return event.getPing();
   }

   private static String line(ServerPing ping) {
      return PlainTextComponentSerializer.plainText().serialize(ping.getDescriptionComponent())
         + ping.getPlayers().map(players -> " " + players.getOnline() + "/" + players.getMax() + " " + players.getSample().stream().map(ServerPing.SamplePlayer::getName).toList()).orElse(" ???")
         + " " + ping.getVersion().getName();
   }

   private static void serverList() throws Exception {
      TriggerManager manager = manager("""
         closed:
           on: server_list
           proxy_conditions:
             - global: "event = closed"
           actions:
             - type: motd
               text: "Closed"
               players: hidden
               version: "<red>Closed"
         arena:
           on: server_list
           proxy_conditions:
             - hostname: arena.example.com
           actions:
             - type: motd
               text: "Arena at %hostname%"
               players: "+3"
               max: "+1"
         usual:
           on: server_list
           actions:
             - type: choose
               branches:
                 - if: [{online_players: {min: 101}}]
                   actions: [{type: motd, text: "full"}]
               else:
                 - type: motd
                   text: ["<gold>My Network", "second line"]
                   max: 99
                   hover: ["<#ff5555>one", "", "<b>two"]
         """);
      ComingInListener listener = new ComingInListener(manager);
      check(line(ping(listener, "play.example.com")).equals("My Network\nsecond line 12/99 [§cone, , §ltwo] Velocity"), "the first trigger whose conditions hold says it; what it leaves out stays", line(ping(listener, "play.example.com")));
      check(line(ping(listener, "Arena.Example.com.")).equals("Arena at arena.example.com 15/16 [] Velocity"), "each address can have its own", line(ping(listener, "arena.example.com")));
      check(line(ping(listener, null)).startsWith("My Network"), "a game that names no address gets the usual one");
      long told = ran(manager, "usual");
      ping(listener, "play.example.com");
      CLOCK.addAndGet(2_000);
      ping(listener, "play.example.com");
      check(told == 1 && ran(manager, "usual") == 1, "the history has it once a minute, not once a question", told);

      com.bachcter.velocityconduit.state.Globals globals = com.bachcter.velocityconduit.state.Globals.inMemory();
      com.bachcter.velocityconduit.state.Globals.install(globals);
      globals.change("event", com.bachcter.velocityconduit.state.PlayerVars.Op.SET, "closed");
      check(line(ping(listener, "play.example.com")).startsWith("My Network"), "within a second the answer is the one that is ready");
      CLOCK.addAndGet(1_100);
      check(line(ping(listener, "play.example.com")).equals("Closed ??? §cClosed"), "then it follows", line(ping(listener, "play.example.com")));
      globals.change("event", com.bachcter.velocityconduit.state.PlayerVars.Op.REMOVE, "");
      CLOCK.addAndGet(1_100);

      // a flood, also with made-up addresses
      ping(listener, "play.example.com");
      long began = System.nanoTime();
      for (int number = 0; number < 200_000; number++) {
         manager.serverList("play.example.com", 12);
      }

      double each = (System.nanoTime() - began) / 200_000 / 1000.0;
      began = System.nanoTime();
      for (int number = 0; number < 200_000; number++) {
         manager.serverList("x" + number + ".example.com", 12);
      }

      double madeUp = (System.nanoTime() - began) / 200_000 / 1000.0;
      check(each < 20 && madeUp < 50, "a question costs " + each + " microseconds, with a made-up address " + madeUp);
      MotdAction.Answer other = manager.serverList("x199999.example.com", 12);
      check(PlainTextComponentSerializer.plainText().serialize(other.text()).startsWith("My Network"), "whoever makes up addresses gets the usual one");
      Field kept = manager.getClass().getDeclaredField("serverList");
      kept.setAccessible(true);
      Field map = kept.get(manager).getClass().getDeclaredField("kept");
      map.setAccessible(true);
      check(((Map<?, ?>)map.get(kept.get(manager))).size() <= 257, "and fills no memory", ((Map<?, ?>)map.get(kept.get(manager))).size());

      manager.apply(load("x:\n  on: join\n  actions: [{type: message, message: x}]"));
      check(line(ping(listener, "play.example.com")).equals("own 12/500 [] Velocity"), "without a trigger the proxy's own stays");
      load("x:\n  on: server_list\n  actions: [{type: motd, text: \"%player_name%\"}]");
      check(problems.hasErrors(), "nobody is known yet: a player's placeholder is an error", said());
      load("x:\n  on: server_list\n  actions: [{type: motd, players: many}]");
      check(problems.hasErrors() && said().contains("+5"), "a number that is none", said());
      load("x:\n  on: server_list\n  actions: [{type: motd, text: \"a\\nb\\nc\"}, {type: log, message: x}]");
      check(!problems.hasErrors() && problems.warnings() == 2 && said().contains("two lines") && said().contains("not run: log"), "a third line and other actions are pointed out", said());
      load("x:\n  on: join\n  actions: [{type: motd, text: a}]");
      check(problems.hasErrors() && said().contains("server_list"), "motd elsewhere is an error that says where it belongs", said());
      load("x:\n  on: proxy_start\n  actions: [{type: motd, text: a}]");
      check(!problems.hasErrors() && problems.warnings() == 1, "and in another trigger of the proxy a warning", said());
   }

   // ---- timers ----

   private static void timers() throws Exception {
      Trigger yearly = load("x:\n  on: schedule\n  at: \"09:00\"\n  dates: [\"12-24 - 12-26\", \"02-29\"]\n  timezone: UTC\n  actions: [{type: broadcast, message: x}]").all().get(0);
      TriggerSchedule schedule = yearly.schedule();
      check(!problems.hasErrors() && problems.warnings() == 0, "dates load", said());
      check(schedule.matches(ZonedDateTime.parse("2027-12-25T09:00:30Z")) && !schedule.matches(ZonedDateTime.parse("2027-12-27T09:00:30Z")), "a schedule runs on its dates only");
      check(schedule.next(ZonedDateTime.parse("2027-12-26T10:00:00Z")).equals(ZonedDateTime.parse("2028-02-29T09:00:00Z[UTC]")), "and knows its next one, however far", schedule.next(ZonedDateTime.parse("2027-12-26T10:00:00Z")));
      TriggerSchedule both = load("x:\n  on: schedule\n  at: \"09:00\"\n  days: [fri]\n  dates: 13\n  timezone: UTC\n  actions: [{type: broadcast, message: x}]").all().get(0).schedule();
      check(both.next(ZonedDateTime.parse("2027-01-01T00:00:00Z")).getDayOfMonth() == 13 && both.next(ZonedDateTime.parse("2027-01-01T00:00:00Z")).getDayOfWeek() == java.time.DayOfWeek.FRIDAY, "with weekdays a day has to be both");
      load("x:\n  on: schedule\n  at: \"09:00\"\n  dates: 2020-01-01\n  actions: [{type: broadcast, message: x}]");
      check(!problems.hasErrors() && problems.warnings() == 1 && said().contains("past"), "a day that is over is pointed out", said());
      load("x:\n  on: schedule\n  at: \"09:00\"\n  dates: Christmas\n  actions: [{type: broadcast, message: x}]");
      check(problems.hasErrors(), "a word is no date", said());

      load("x:\n  on: conditions_met\n  scope: proxy\n  actions: [{type: broadcast, message: x}]");
      check(problems.hasErrors() && said().contains("proxy_conditions"), "conditions_met for the proxy needs proxy_conditions", said());
      TriggerManager manager = manager("""
         crowd:
           on: conditions_met
           scope: proxy
           proxy_conditions:
             - online_players: {min: 2}
           actions:
             - type: set_global
               name: crowd
               op: add
               value: 1
         alone:
           on: conditions_met
           conditions: [{server: lobby}]
           actions: [{type: message, message: "in the lobby"}]
         """);
      Person a = new Person("A", "lobby"), b = new Person("B", "lobby");
      manager.connected(a.api, null);
      manager.connected(b.api, null);
      List<List<Player>> looks = List.of(List.of(a.api), List.of(a.api, b.api), List.of(a.api, b.api), List.of(a.api), List.of(a.api, b.api));
      for (List<Player> look : looks) {
         CLOCK.addAndGet(1_000);
         manager.tick(look);
      }

      check(ran(manager, "crowd") == 2, "it runs each time the proxy's conditions become true", ran(manager, "crowd"));
      check(ran(manager, "alone") == 2 && a.heard.equals(List.of("in the lobby")), "and the players' ones go on as before", a.heard);
      manager.apply(load("crowd:\n  on: conditions_met\n  scope: proxy\n  proxy_conditions: [{online_players: {min: 2}}]\n  actions: [{type: set_global, name: crowd, op: add, value: 1}]"));
      CLOCK.addAndGet(1_000);
      manager.tick(List.of(a.api, b.api));
      check(ran(manager, "crowd") == 2, "a reload does not run it again");
   }

   private static void servers() throws Exception {
      Class<?> type = Class.forName("com.bachcter.velocityconduit.integration.ServerWatch");
      java.lang.reflect.Constructor<?> make = type.getDeclaredConstructor();
      make.setAccessible(true);
      Object watch = make.newInstance();
      java.lang.reflect.Method seen = type.getDeclaredMethod("seen", String.class, boolean.class);
      seen.setAccessible(true);
      List<Object> told = new ArrayList<>();
      for (boolean answers : new boolean[]{true, true, false, true, false, false, false, true, true}) {
         told.add(seen.invoke(watch, "survival", answers));
      }

      check(told.equals(java.util.Arrays.asList(null, null, null, null, null, TriggerType.SERVER_DOWN, null, TriggerType.SERVER_STARTED, null)), "one answer too late is nothing; two mean down, once; the next one means it is back", told);
      check(seen.invoke(watch, "fresh", false) == null && seen.invoke(watch, "fresh", false) == null && seen.invoke(watch, "fresh", true) == TriggerType.SERVER_STARTED, "a server that is down from the beginning is no news until it comes up");
      TriggerManager manager = manager("up:\n  on: server_started\n  proxy_conditions:\n    - compare: \"%server% = survival\"\n  actions:\n    - type: set_global\n      name: back\n      value: \"%server%\"");
      manager.pluginProxyEvent(TriggerType.SERVER_STARTED, 3, Map.of("server", "survival"));
      manager.pluginProxyEvent(TriggerType.SERVER_STARTED, 3, Map.of("server", "lobby"));
      check(ran(manager, "up") == 1, "the trigger can look at which server it is");
   }

   public static void main(String[] args) throws Exception {
      dir = Files.createTempDirectory("vc-events-");
      for (String name : List.of("lobby", "tutorial-1", "tutorial-2")) {
         server(name);
      }

      VelocityConduit plugin = new VelocityConduit();
      Field proxy = VelocityConduit.class.getDeclaredField("proxy");
      proxy.setAccessible(true);
      com.velocitypowered.api.command.CommandManager commands = fake(com.velocitypowered.api.command.CommandManager.class, (self, method, given) -> {
         if (method.getName().equals("executeAsync")) {
            run.accept(String.valueOf(given[1]));
            return CompletableFuture.completedFuture(true);
         }

         return null;
      });
      proxy.set(plugin, fake(ProxyServer.class, (self, method, given) -> switch (method.getName()) {
         case "getServer" -> SERVERS.entrySet().stream().filter(one -> one.getKey().equalsIgnoreCase(String.valueOf(given[0]))).map(Map.Entry::getValue).findFirst();
         case "getAllPlayers" -> List.of();
         case "getCommandManager" -> commands;
         default -> null;
      }));
      VelocityConduit.instance = plugin;
      login();
      firstServer();
      transfersAndCookies();
      chat();
      commands();
      pluginMessages();
      serverList();
      timers();
      servers();
      try (java.util.stream.Stream<Path> files = Files.walk(dir)) {
         files.sorted(java.util.Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
      }

      System.out.println("M43EventsCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }
}
