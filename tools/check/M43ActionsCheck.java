import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.Later;
import com.bachcter.velocityconduit.actions.LiveDefinitions;
import com.bachcter.velocityconduit.actions.RunRandomAction;
import com.bachcter.velocityconduit.actions.WaitingRuns;
import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.util.Confirmations;
import com.bachcter.velocityconduit.util.Warmups;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.Diagnostic;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.ProxyFacts;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M43d, the actions: lists inside actions ({@code choose}, {@code random}, {@code repeat}, {@code for_each}, {@code wait_for},
 * {@code stop}), and what every action can say: {@code if}, {@code to} and {@code wait}. Each story is a file that is loaded
 * as the proxy loads it, run by a command or a trigger, with fake players and a clock of its own. Prints one line per check,
 * exit code 1 on failure.
 */
public class M43ActionsCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   static final Map<String, RegisteredServer> SERVERS = new LinkedHashMap<>();
   static final List<One> ONLINE = new ArrayList<>();
   private static final List<String> SAID = new ArrayList<>();
   static Path directory;
   private static StateStore store;
   private static TriggerManager manager;
   private static One steve;
   private static One alex;
   private static One jeb;

   public static void main(String[] args) throws Exception {
      begin();
      steve = new One("Steve", 1);
      alex = new One("Alex", 2);
      jeb = new One("Jeb", 3);
      jeb.server = "arena";
      jeb.permissions.add("network.staff");
      ONLINE.addAll(List.of(steve, alex, jeb));
      ready();
      try {
         section("if", M43ActionsCheck::checks);
         section("choose", M43ActionsCheck::choose);
         section("random", M43ActionsCheck::random);
         section("repeat", M43ActionsCheck::repeat);
         section("repeat for good", M43ActionsCheck::forGood);
         section("stop", M43ActionsCheck::stop);
         section("wait_for", M43ActionsCheck::waitFor);
         section("to", M43ActionsCheck::to);
         section("wait", M43ActionsCheck::waits);
         section("for_each", M43ActionsCheck::forEach);
         section("starting triggers", M43ActionsCheck::triggers);
         section("a trigger without a player", M43ActionsCheck::withoutPlayer);
         section("what loading says", M43ActionsCheck::loading);
         section("1,000 players", M43ActionsCheck::many);
      } finally {
         end();
      }

      System.out.println("\nM43 actions check: " + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   /** The fake proxy with its servers; players may be added to ONLINE after it. */
   static void begin() throws Exception {
      M1Runtime.installFakePlugin();
      M1Runtime.setField(VelocityConduit.instance, "proxy", proxy());
      directory = Files.createTempDirectory("vc-actions-");
      store = JsonStateStore.open(directory.resolve("state.json"), (delay, task) -> {
      }, (message, error) -> System.out.println("   state: " + message), () -> 1_000_000L + M1Runtime.now);
      PlayerVars.install(store);
      for (String name : List.of("lobby", "arena")) {
         SERVERS.put(name, server(name));
      }
   }

   static void ready() {
      manager = new TriggerManager(store, (message, error) -> SAID.add(message + (error == null ? "" : " | " + error)), Later::run, () -> M1Runtime.now, REGISTRIES);
      CommandRegisterer.connect(manager::standing, ProxyFacts.of(VelocityConduit.instance.getProxy(), store));
      CommandRegisterer.chains(manager::chainOf);
   }

   static void end() throws Exception {
      PlayerVars.install(null);
      try (Stream<Path> files = Files.walk(directory)) {
         files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
      }
   }

   // ---------------------------------------------------------------- if

   private static void checks() throws Exception {
      String list = "- {type: message, message: a, if: [{server: arena}]}\n- {type: message, message: b, if: {server: lobby}}\n- {delay: 2s, if: [{permission: slow}]}\n- {type: message, message: c}";
      run(steve, list);
      check(steve.read().equals(List.of("0 b", "0 c")), "an action whose conditions do not hold is left out, a pause as well");
      steve.permissions.add("slow");
      run(steve, list);
      check(steve.read().equals(List.of("0 b", "2000 c")), "with the permission the pause is there");
      steve.permissions.clear();
      run(steve, "- {type: message, message: a}\n- {delay: 1s}\n- {type: message, message: b, if: [{server: arena}]}", () -> steve.server = "arena");
      check(steve.read().equals(List.of("0 a", "1000 b")), "the conditions are asked when it is its turn, not at the start: " + steve.lines);
      steve.server = "lobby";
      trigger("on: join\nactions:\n  - {type: message, message: new, if: [{first_join: true}]}\n  - {type: message, message: old, if: [{first_join: false}]}");
      manager.connected(steve.player, null);
      pass(60_000L);
      check(steve.read().size() == 1, "in a trigger they know what the event said: " + steve.lines);
   }

   // ---------------------------------------------------------------- choose

   private static void choose() throws Exception {
      String list = "- type: choose\n  branches:\n    - if: [{permission: vip}]\n      actions: [{type: message, message: vip}, {delay: 1s}, {type: message, message: more}]\n"
         + "    - if: [{server: lobby}]\n      actions: [{type: message, message: lobby}]\n  else: [{type: message, message: else}]\n- {type: message, message: end}";
      run(steve, list);
      check(steve.read().equals(List.of("0 lobby", "0 end")), "the first branch that holds runs");
      steve.permissions.add("vip");
      run(steve, list);
      check(steve.read().equals(List.of("0 vip", "1000 more", "1000 end")), "only the first, and the list goes on when it is over");
      steve.permissions.clear();
      steve.server = "arena";
      run(steve, list);
      check(steve.read().equals(List.of("0 else", "0 end")), "none of them: else");
      steve.server = "lobby";
      run(steve, "- type: choose\n  branches: [{if: [{permission: vip}], actions: [{type: message, message: vip}]}]\n- {type: message, message: end}");
      check(steve.read().equals(List.of("0 end")), "without else nothing happens");
      StringBuilder deep = new StringBuilder("- type: message\n  message: deep");
      for (int i = 0; i < 8; i++) {
         deep = new StringBuilder("- type: choose\n  branches:\n    - if: [{server: lobby}]\n      actions:\n" + deep.toString().indent(8).stripTrailing());
      }
      run(steve, deep.toString());
      check(steve.read().equals(List.of("0 deep")), "eight inside one another");
      String nine = first(load("- type: choose\n  branches:\n    - if: [{server: lobby}]\n      actions:\n" + deep.toString().indent(8)));
      check(nine.contains("8 lists"), "a ninth is told what to do instead: " + nine);
   }

   // ---------------------------------------------------------------- random

   private static void random() throws Exception {
      String list = "- type: random\n  branches:\n    - {weight: 3, actions: [{type: message, message: a}]}\n    - {actions: [{type: message, message: b}]}\n    - {weight: 4, actions: []}\n- {type: message, message: end}";
      try {
         Map<Double, List<String>> draws = Map.of(0.0, List.of("0 a", "0 end"), 0.374, List.of("0 a", "0 end"), 0.376, List.of("0 b", "0 end"), 0.51, List.of("0 end"), 0.9999, List.of("0 end"));
         for (Map.Entry<Double, List<String>> draw : draws.entrySet()) {
            RunRandomAction.useRandom(draw::getKey);
            run(steve, list);
            List<String> read = steve.read();
            check(read.equals(draw.getValue()), "a draw of " + draw.getKey() + ": " + read);
         }
      } finally {
         RunRandomAction.useRandom(null);
      }
   }

   // ---------------------------------------------------------------- repeat

   private static void repeat() throws Exception {
      run(steve, "- type: repeat\n  times: 3\n  every: 1s\n  actions: [{type: message, message: \"%turn% %turns_left%\"}]\n- {type: message, message: end}");
      check(steve.read().equals(List.of("0 1 2", "1000 2 1", "2000 3 0", "2000 end")), "three turns with a pause between them, and none after the last");
      run(steve, "- type: repeat\n  times: 5000\n  actions: [{type: message, message: x}]");
      List<String> many = steve.read();
      check(many.size() == 5_000 && many.get(4_999).equals("0 x"), "5,000 turns without a pause are over at once");
      say("[n:word]", "- type: repeat\n  times: \"%n%\"\n  actions: [{type: message, message: x}]\n- {type: message, message: end}");
      go(steve, "go 2");
      check(steve.read().equals(List.of("0 x", "0 x", "0 end")), "how often may be typed");
      SAID.clear();
      go(steve, "go two");
      check(steve.read().equals(List.of("0 end")) && M1Runtime.warnings.toString().contains("'two' is not a number"), "a word is a failure, and the list goes on: " + M1Runtime.warnings);
      steve.permissions.add("on");
      run(steve, "- type: repeat\n  while: [{permission: on}]\n  every: 1s\n  actions: [{type: message, message: \"%turn%\"}]\n- {type: message, message: end}", () -> {
      }, () -> {
      }, () -> steve.permissions.clear());
      check(steve.read().equals(List.of("0 1", "1000 2", "2000 3", "3000 end")), "as long as something holds: " + steve.lines);
      run(steve, "- type: repeat\n  times: 2\n  actions:\n    - type: repeat\n      times: 2\n      actions: [{type: message, message: \"%turn%/%turns_left%\"}]\n    - {type: message, message: \"outer %turn%\"}");
      check(steve.read().equals(List.of("0 1/1", "0 2/0", "0 outer 1", "0 1/1", "0 2/0", "0 outer 2")), "one in another counts for itself");
   }

   private static void forGood() throws Exception {
      say("", "- type: repeat\n  every: 1s\n  actions: [{type: message, message: \"%turn%\"}]");
      type(steve, "go");
      pass(3_600_000L);
      check(steve.read().size() == 3_601, "a loop turns for an hour, once a second");
      say("", "- type: repeat\n  every: 1s\n  actions: [{type: message, message: \"other %turn%\"}]");
      pass(10_000L);
      check(steve.read().isEmpty(), "it ends when the command is written anew");
      check(M1Runtime.queue.isEmpty() && waiting() == 0, "and nothing of it is left: " + M1Runtime.queue.size() + " " + waiting());
      type(steve, "go");
      pass(2_000L);
      steve.active = false;
      steve.read();
      pass(10_000L);
      steve.active = true;
      check(steve.read().isEmpty() && waiting() == 0, "and when the player leaves");
      say("", "- type: repeat\n  actions: [{type: message, message: x}]");
      type(steve, "go");
      pass(10_000L);
      int turns = steve.read().size();
      check(turns == 201, "without any pause it makes a turn in every tick: " + turns);
      say("", "- {type: message, message: x}");
      pass(1_000L);
      check(waiting() == 0, "and ends like the others");
      steve.read();
   }

   // ---------------------------------------------------------------- stop

   private static void stop() throws Exception {
      String loop = "- type: repeat\n  times: 3\n  actions:\n    - {type: message, message: \"%turn%\"}\n    - type: choose\n      branches:\n        - if: [{server: lobby}]\n          actions: [{type: stop, what: WHAT}]\n    - {type: message, message: after}\n- {type: message, message: end}";
      run(steve, loop.replace("WHAT", "all"));
      check(steve.read().equals(List.of("0 1")), "stop: nothing after it, in no list");
      run(steve, loop.replace("WHAT", "repeat"));
      check(steve.read().equals(List.of("0 1", "0 end")), "of the repeat: on after it");
      run(steve, loop.replace("WHAT", "turn"));
      check(steve.read().equals(List.of("0 1", "0 2", "0 3", "0 end")), "of the turn: on with the next one");
      run(steve, "- {type: message, message: a}\n- {type: stop, if: [{server: lobby}]}\n- {type: message, message: b}");
      check(steve.read().equals(List.of("0 a")), "with if it is a way out of a list");
      check(first(load("- {type: stop, what: turn}")).contains("'repeat'"), "outside a repeat there is no turn: " + first(load("- {type: stop, what: turn}")));
      check(first(load("- type: repeat\n  times: 2\n  actions:\n    - type: for_each\n      players: everyone\n      actions: [{type: stop, what: repeat}]")).contains("'repeat'"), "nor in the list of another player");
   }

   // ---------------------------------------------------------------- wait_for

   private static void waitFor() throws Exception {
      String list = "- type: wait_for\n  until: [{server: arena}]\n  within: 5s\n  otherwise: [{type: message, message: late}, {delay: 1s}, {type: message, message: gone}]\n- {type: message, message: there}";
      run(steve, list, () -> steve.server = "arena");
      check(steve.read().equals(List.of("1000 there")), "it goes on when the conditions hold");
      run(steve, list);
      check(steve.read().equals(List.of("0 there")), "at once when they hold already");
      steve.server = "lobby";
      run(steve, list);
      check(steve.read().equals(List.of("5000 late", "6000 gone")), "when the time is over it says so, and the list ends");
      run(steve, "- {type: wait_for, until: [{server: arena}], within: 5s}\n- {type: message, message: there}");
      check(steve.read().isEmpty(), "without otherwise it just ends");
      say("", "- {type: wait_for, until: [{server: arena}]}\n- {type: message, message: there}");
      long began = M1Runtime.now;
      type(steve, "go");
      pass(3_600_000L);
      check(steve.read().isEmpty() && waiting() == 1, "without within it waits as long as it takes");
      steve.server = "arena";
      pass(2_000L);
      List<String> read = steve.read();
      check(read.size() == 1 && Long.parseLong(read.get(0).split(" ")[0]) - (M1Runtime.now - began) <= 0L, "and is there within a second: " + read);
      steve.server = "lobby";
   }

   // ---------------------------------------------------------------- to

   private static void to() throws Exception {
      Map<String, String> who = new LinkedHashMap<>();
      who.put("player", "Steve");
      who.put("server", "Steve Alex");
      who.put("everyone", "Steve Alex Jeb");
      who.put("server:arena", "Jeb");
      who.put("permission:network.staff", "Jeb");
      who.put("player:alex", "Alex");
      who.forEach((to, names) -> {
         run(steve, "- {type: message, message: \"from %player_name%\", to: \"" + to + "\"}");
         String got = ONLINE.stream().filter(one -> one.read().equals(List.of("0 from Steve"))).map(one -> one.name).collect(Collectors.joining(" "));
         check(got.equals(names), "to: " + to + " reaches " + got + ", and what it says is about the one who started it");
      });
      say("[who:word]", "- {type: message, message: hi, to: \"%who%\"}");
      go(steve, "go Alex");
      check(alex.read().equals(List.of("0 hi")) && steve.read().isEmpty(), "to an argument that holds a name");
      M1Runtime.warnings.clear();
      go(steve, "go Notch");
      check(M1Runtime.warnings.toString().contains("'Notch' is not online"), "someone who is not there is a failure: " + M1Runtime.warnings);
      for (String type : List.of("{type: actionbar, message: a", "{type: title, title: a", "{type: bossbar, message: a", "{type: sound, sound: ui.toast.in", "{type: tablist, header: a", "{type: clear_title", "{type: kick, message: bye",
         "{type: transfer, host: example.net", "{type: player_command, command: /spawn, runs-on: backend", "{type: set_var, name: seen, value: \"%player_name%\"")) {
         ONLINE.forEach(One::forget);
         run(steve, "- " + type + ", to: \"player:Alex\"}");
         boolean set = type.contains("set_var");
         check(set ? "Steve".equals(store.vars(alex.id).get("seen")) && store.vars(steve.id).get("seen") == null : !alex.did.isEmpty() && steve.did.isEmpty(), type.substring(1) + ": only to Alex: " + (set ? store.vars(alex.id) : alex.did));
      }
      ONLINE.forEach(One::forget);
      run(steve, "- {type: message, message: a, to: \"server:nowhere\"}");
      check(M1Runtime.warnings.toString().contains("nowhere"), "a server that is not there is a failure");
      alex.refuses = true;
      M1Runtime.warnings.clear();
      run(steve, "- {type: transfer, host: example.net, to: everyone}");
      check(M1Runtime.warnings.toString().contains("1 of 3 players"), "when it fails for some, it says for how many, once: " + M1Runtime.warnings);
      alex.refuses = false;
      ONLINE.forEach(One::forget);
      Runnable[] tick = new Runnable[1];
      Animations.use(new Animations(() -> M1Runtime.now, run -> {
         tick[0] = run;
         return () -> tick[0] = null;
      }, Runnable::run, M43ActionsCheck::online, error -> SAID.add(String.valueOf(error))));
      say("", "- {type: animation, text: hello, in: none, stay: 1s, to: \"server:arena\"}");
      type(steve, "go");
      for (int i = 0; i < 5 && tick[0] != null; i++) {
         pass(50L);
         tick[0].run();
      }
      check(jeb.did.contains("sendActionBar") && steve.did.isEmpty(), "an animation knows them as well: " + jeb.did);
      pass(5_000L);
      Animations.use(null);
      ONLINE.forEach(One::forget);
   }

   // ---------------------------------------------------------------- wait

   private static void waits() throws Exception {
      steve.answers = new CompletableFuture<>();
      String list = "- {type: connect, server: arenaWAIT}\n- {type: message, message: next}";
      run(steve, list.replace("WAIT", ""));
      check(steve.read().equals(List.of("0 next")), "without wait the list goes on while they are still on their way");
      say("", list.replace("WAIT", ", wait: true"));
      type(steve, "go");
      pass(5_000L);
      check(steve.read().isEmpty(), "with it the next one waits");
      steve.answers.complete(true);
      pass(100L);
      check(steve.read().equals(List.of("5000 next")), "until they are there: " + steve.lines);
      steve.answers = new CompletableFuture<>();
      say("", "- type: repeat\n  times: 2\n  actions: [{type: connect, server: arena, wait: true}]\n- {type: message, message: next}");
      type(steve, "go");
      steve.answers.completeExceptionally(new IllegalStateException("down"));
      M1Runtime.warnings.clear();
      pass(1_000L);
      check(steve.read().equals(List.of("0 next")), "one that fails is over as well");
      steve.answers = null;
   }

   // ---------------------------------------------------------------- for_each

   private static void forEach() throws Exception {
      run(steve, "- type: for_each\n  players: everyone\n  actions:\n    - {type: message, message: \"%player_name% on %server_name% by %started_by%\"}\n    - {delay: 1s, if: [{server: arena}]}\n    - {type: message, message: b}\n- {type: message, message: end}");
      check(alex.read().equals(List.of("0 Alex on lobby by Steve", "0 b")) && jeb.read().equals(List.of("0 Jeb on arena by Steve", "1000 b")), "each player runs the list for themselves: " + alex.lines + jeb.lines);
      check(steve.read().equals(List.of("0 Steve on lobby by Steve", "0 b", "1000 end")), "and the next action waits until the last one is done");
      run(steve, "- type: for_each\n  players: everyone\n  matching: [{server: arena}]\n  actions: [{type: message, message: a}]");
      check(jeb.read().equals(List.of("0 a")) && alex.read().isEmpty() && steve.read().isEmpty(), "only those for whom something holds");
      run(steve, "- type: for_each\n  players: everyone\n  every: 2s\n  actions: [{type: message, message: a}]\n- {type: message, message: end}");
      check(steve.read().equals(List.of("0 a", "4000 end")) && alex.read().equals(List.of("2000 a")) && jeb.read().equals(List.of("4000 a")), "one after another with a pause between them");
      run(steve, "- type: for_each\n  players: \"server:arena\"\n  actions: [{type: stop}]\n- {type: message, message: end}");
      check(steve.read().equals(List.of("0 end")), "stop ends it for one player, not for whoever started it");
      say("", "- type: for_each\n  players: everyone\n  actions: [{delay: 1s}, {type: message, message: a}]\n- {type: message, message: end}");
      type(steve, "go");
      steve.active = false;
      pass(5_000L);
      check(alex.read().equals(List.of("1000 a")) && steve.read().isEmpty(), "when the one who started it leaves, the others go on");
      steve.active = true;
      say("", "- type: for_each\n  players: everyone\n  actions: [{delay: 1s}, {type: message, message: \"a %started_by%\"}]\n- {type: message, message: end}", "\n  while-running: restart");
      type(steve, "go");
      pass(500L);
      type(steve, "go");
      pass(5_000L);
      check(alex.read().size() == 1, "begun anew (while-running: restart), the lists of the first time end: " + alex.lines);
      check(waiting() == 0, "and nothing is left waiting");
      ONLINE.forEach(One::forget);
   }

   // ---------------------------------------------------------------- run_trigger

   private static void triggers() throws Exception {
      trigger("on: chain\nconditions: [{server: arena}]\nactions:\n  - {type: message, message: \"called %player_name%\"}");
      say("", "- {type: run_trigger, trigger: t}\n- {type: message, message: end}");
      type(jeb, "go");
      pass(100L);
      check(jeb.read().equals(List.of("0 called Jeb", "0 end")), "a command can start a trigger: " + SAID);
      say("", "- type: for_each\n  players: everyone\n  actions: [{type: run_trigger, trigger: t}]");
      SAID.clear();
      type(jeb, "go");
      pass(100L);
      check(jeb.read().equals(List.of("0 called Jeb")), "for each player it is asked for that player: " + SAID);
      check(steve.read().isEmpty(), "who is elsewhere does not get it");
      trigger("on: chain\nactions:\n  - {type: message, message: a}\n  - {type: choose, branches: [{if: [{server: arena}], actions: [{type: run_trigger, trigger: t}]}]}");
      check(manager.current().all().size() == 1, "a trigger may call itself inside a branch");
   }

   private static void withoutPlayer() throws Exception {
      trigger("on: interval\nevery: 10s\nscope: proxy\nactions:\n  - {type: message, message: a, to: everyone}\n  - type: for_each\n    players: \"permission:network.staff\"\n    actions: [{type: message, message: \"%player_name% [%started_by%]\"}]\n"
         + "  - {type: message, message: many, to: everyone, if: [{online_players: {min: 100}}]}");
      long began = M1Runtime.now;
      for (int second = 0; second <= 11; second++) {
         manager.tick(online(), began + second * 1_000L);
         pass(1L);
      }
      check(steve.read().stream().map(line -> line.substring(line.indexOf(' ') + 1)).toList().equals(List.of("a")), "it can reach players with 'to'");
      check(jeb.read().stream().map(line -> line.substring(line.indexOf(' ') + 1)).toList().equals(List.of("a", "Jeb []")), "and runs a list for each of them; there is nobody who started it");
      String none = firstOfTrigger("on: interval\nevery: 10s\nscope: proxy\nactions: [{type: message, message: a}]");
      check(none.contains("'to: everyone'"), "without 'to' it says what is missing: " + none);
      String self = firstOfTrigger("on: interval\nevery: 10s\nscope: proxy\nactions: [{type: message, message: a, to: server}]");
      check(self.contains("reach nobody"), "'their server' is nobody's: " + self);
      String name = firstOfTrigger("on: interval\nevery: 10s\nscope: proxy\nactions: [{type: title, title: \"%player_name%\", to: everyone}]");
      check(name.contains("%player_name%"), "a placeholder of a player has nobody to be about: " + name);
   }

   // ---------------------------------------------------------------- loading

   private static void loading() throws Exception {
      Map<String, String> wrong = new LinkedHashMap<>();
      wrong.put("- {type: message, message: a, to: evryone}", "actions.1.to");
      wrong.put("- {type: message, message: a, if: [{sever: lobby}]}", "");
      wrong.put("- {type: choose}", "actions.1.branches");
      wrong.put("- {type: choose, branches: [{actions: [{type: message, message: a}]}]}", "actions.1.branches.1.if");
      wrong.put("- {type: message, message: a}\n- type: choose\n  branches:\n    - if: [{server: lobby}]\n      actions: [{type: message, message: a}, {type: title}]", "actions.2.branches.1.actions.2.title");
      wrong.put("- {type: random, branches: [{weight: 0, actions: []}]}", "actions.1.branches.1.weight");
      wrong.put("- {type: repeat, times: 0, actions: [{type: message, message: a}]}", "actions.1.times");
      wrong.put("- {type: repeat, times: 3}", "actions.1.actions");
      wrong.put("- {type: repeat, times: 3, actions: 5}", "actions.1.actions");
      wrong.put("- {type: for_each, actions: [{type: message, message: a}]}", "actions.1.players");
      wrong.put("- {type: wait_for}", "actions.1.until");
      wrong.put("- {type: stop, what: evrything}", "actions.1.what");
      wrong.put("- {type: connect, server: a, wait: maybe}", "actions.1.wait");
      for (Map.Entry<String, String> one : wrong.entrySet()) {
         Problems problems = load(one.getKey());
         Problems.Entry entry = problems.entries().isEmpty() ? null : problems.entries().get(0);
         Diagnostic place = entry == null ? null : entry.diagnostic();
         check(problems.hasErrors() && !entry.message().contains("diag.") && (one.getValue().isEmpty() || place != null && one.getValue().equals(place.fieldPath())),
            one.getKey().replace('\n', ' ') + " -> " + (place == null ? "" : place.fieldPath() + ": ") + (entry == null ? "nothing" : entry.where() + ": " + entry.message()));
      }

      Problems inside = load("- {type: message, message: a}\n- {type: repeat, times: 2, actions: [{type: sound, sound: \"A B\"}]}");
      check(Integer.valueOf(2).equals(inside.entries().get(0).diagnostic().actionIndex()), "a fault inside points at the action around it: " + inside.entries().get(0).diagnostic());
      check(load("- {type: repeat, times: 2, actions: [{type: message, message: \"%turn% %turns_left%\"}]}").entries().isEmpty(), "the values of a turn are known in it");
      check(first(load("- {type: message, message: \"%turn%\"}")).contains("%turn%"), "and nowhere else");
      check(first(load("- {type: broadcast, message: a, to: server}")).contains("'to'"), "a type without 'to' says that it does not know it");
      check(first(load("- {type: wait_for, until: [{server: a}], otherwise: [{type: message, message: a}]}")).contains("'within'"), "otherwise without within never runs");
      for (ActionTypeRegistry.Scope scope : ActionTypeRegistry.Scope.values()) {
         check(REGISTRIES.actions().types(scope).containsAll(List.of("choose", "random", "repeat", "for_each", "wait_for", "stop")), "the six stand everywhere: " + scope);
      }
      for (ActionTypeRegistry.Type type : List.of("choose", "random", "repeat", "for_each", "wait_for", "stop").stream().map(REGISTRIES.actions()::find).toList()) {
         Problems problems = load(type.example());
         check(problems.entries().isEmpty(), "the example of " + type.id() + " loads" + problems.entries());
      }
   }

   // ---------------------------------------------------------------- many

   private static void many() throws Exception {
      List<One> before = List.copyOf(ONLINE);
      for (int i = 0; i < 997; i++) {
         ONLINE.add(new One("P" + i, 100 + i));
      }

      long began = System.nanoTime();
      run(steve, "- {type: message, message: \"<gradient:red:blue>hello from %player_name%</gradient>\", to: everyone}");
      long message = (System.nanoTime() - began) / 1_000_000L;
      check(ONLINE.stream().allMatch(one -> one.read().size() == 1) && message < 3_000L, "a message to 1,000 players: " + message + " ms");
      began = System.nanoTime();
      run(steve, "- type: for_each\n  players: everyone\n  actions: [{type: message, message: \"%player_name%\"}, {delay: 5s}, {type: message, message: b}]\n- {type: message, message: end}");
      long each = (System.nanoTime() - began) / 1_000_000L;
      List<String> own = steve.read();
      check(own.get(own.size() - 1).equals("5950 end"), "a list for each of 1,000, 50 in every tick: " + own);
      check(ONLINE.stream().skip(1).allMatch(one -> one.read().size() == 2) && each < 5_000L && waiting() == 0, "and all of them read both lines: " + each + " ms");
      began = System.nanoTime();
      run(steve, "- {type: connect, server: arena, to: \"server:lobby\", wait: true}\n- {type: message, message: end}");
      check(steve.read().equals(List.of("950 end")), "moving 1,000 players is spread, 50 in every tick, and can be waited for: " + steve.lines);
      ONLINE.clear();
      ONLINE.addAll(before);
      ONLINE.forEach(One::forget);
      StringBuilder large = new StringBuilder("- type: choose\n  branches:\n");
      for (int i = 0; i < 1_000; i++) {
         large.append("    - if: [{permission: p").append(i).append("}]\n      actions: [{type: message, message: a}, {type: message, message: b}]\n");
      }
      began = System.nanoTime();
      Problems problems = load(large.toString());
      long read = (System.nanoTime() - began) / 1_000_000L;
      check(problems.entries().isEmpty() && read < 5_000L, "1,000 branches are read in " + read + " ms");
   }

   // ---------------------------------------------------------------- helpers

   private interface Section {
      void run() throws Exception;
   }

   private static void section(String name, Section section) {
      System.out.println("-- " + name);
      long began = System.nanoTime();
      try {
         section.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         check(false, name + ": " + error);
      }

      System.out.println("   " + (System.nanoTime() - began) / 1_000_000L + " ms");
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   static String first(Problems problems) {
      return problems.entries().isEmpty() ? "" : problems.entries().get(0).message();
   }

   private static String command(String arguments, String actions, String more) {
      return "go:\n  command: \"/go" + (arguments.isEmpty() ? "" : " " + arguments) + "\"" + more + "\n  actions:\n" + actions.indent(4).stripTrailing();
   }

   static Problems load(String actions) throws Exception {
      Problems problems = new Problems();
      parse(command("", actions, ""), problems);
      return problems;
   }

   private static YamlDocument document(String yaml) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
   }

   private static List<ConfigManager.Source> sources(String key, String yaml) throws Exception {
      dev.dejvokep.boostedyaml.block.implementation.Section root = document(key + ":\n" + yaml.indent(2)).getSection(key);
      return List.of(new ConfigManager.Source(key + "/test.yml", root));
   }

   private static CommandsManager.ParsedCommands parse(String yaml, Problems problems) throws Exception {
      return CommandsManager.parseCommands(sources("commands", yaml), problems, REGISTRIES);
   }

   private static CommandDispatcher<CommandSource> dispatcher;
   private static long began;

   /** /go is this from now on, as after a reload. */
   static void say(String arguments, String actions, String... more) throws Exception {
      Problems problems = new Problems();
      String yaml = command(arguments, actions, String.join("", more));
      CommandsManager.ParsedCommands parsed = parse(yaml, problems);
      if (!problems.entries().isEmpty()) {
         throw new IllegalStateException(problems.entries() + "\n" + yaml);
      }

      LiveDefinitions.are(CommandsManager.signatures(sources("commands", yaml), List.of()));
      dispatcher = new CommandDispatcher<>();
      for (BaseCommand command : parsed.commands()) {
         dispatcher.register(CommandRegisterer.tree(command.name, command, List.of(), CommandRegisterer.proxyExecutor(command, new CommandCooldowns(() -> M1Runtime.now * 1_000_000L),
            new Confirmations(() -> M1Runtime.now * 1_000_000L), new Warmups(() -> M1Runtime.now * 1_000_000L, ActionSequence.proxyScheduler())), true));
      }
   }

   private static void type(One who, String line) {
      began = M1Runtime.now;
      ONLINE.forEach(One::forget);
      M1Runtime.warnings.clear();
      try {
         dispatcher.execute(line, who.player);
      } catch (CommandSyntaxException e) {
         throw new IllegalStateException(e);
      }
   }

   static void go(One who, String line) {
      type(who, line);
      pass(100L);
   }

   static void run(One who, String actions, Runnable... seconds) {
      try {
         say("", actions);
      } catch (Exception e) {
         throw new IllegalStateException(e);
      }

      type(who, "go");
      for (int second = 1; second <= seconds.length; second++) {
         pass(999L);
         seconds[second - 1].run();
         pass(1L);
      }

      pass(60_000L);
   }

   static void pass(long millis) {
      long to = M1Runtime.now + millis;
      M1Runtime.runUntil(to);
      M1Runtime.now = to;
   }

   static void trigger(String body) throws Exception {
      Problems problems = new Problems();
      TriggerSet set = manager.parse(sources("triggers", "t:\n" + body.indent(2)), problems, ChainSettings.DEFAULTS);
      if (problems.hasErrors()) {
         throw new IllegalStateException(problems.entries() + "\n" + body);
      }

      manager.apply(set, ChainSettings.DEFAULTS);
      SAID.clear();
      began = M1Runtime.now;
      ONLINE.forEach(One::forget);
   }

   static String firstOfTrigger(String body) throws Exception {
      Problems problems = new Problems();
      manager.parse(sources("triggers", "t:\n" + body.indent(2)), problems, ChainSettings.DEFAULTS);
      return problems.hasErrors() ? first(problems) : "";
   }

   private static int waiting() {
      return WaitingRuns.all().size();
   }

   /** A player: where they are, what they may do, what they have read and when, and what else was done to them. */
   static final class One {
      final String name;
      final UUID id;
      final Set<String> permissions = new HashSet<>();
      final List<String> lines = new ArrayList<>();
      final List<String> did = new ArrayList<>();
      final Player player;
      String server = "lobby";
      boolean active = true;
      boolean refuses;
      CompletableFuture<Boolean> answers;
      private ServerConnection connection;
      private String connected;

      One(String name, long number) {
         this.name = name;
         this.id = new UUID(0L, number);
         this.player = fake(Player.class, (method, args) -> switch (method) {
            case "getUsername" -> name;
            case "getUniqueId" -> this.id;
            case "isActive" -> this.active;
            case "hasPermission" -> this.permissions.contains(String.valueOf(args[0]));
            case "getCurrentServer" -> Optional.of(this.connection());
            case "getProtocolVersion" -> com.velocitypowered.api.network.ProtocolVersion.MAXIMUM_VERSION;
            case "sendMessage" -> {
               this.lines.add(M1Runtime.now - began + " " + M1Runtime.text(M1Runtime.firstComponent(args)));
               yield null;
            }
            case "transferToHost" -> {
               if (this.refuses) {
                  throw new IllegalStateException("no");
               }
               this.did.add(method);
               yield null;
            }
            case "createConnectionRequest" -> fake(com.velocitypowered.api.proxy.ConnectionRequestBuilder.class, (asked, none) -> asked.equals("connect")
               ? (this.answers == null ? CompletableFuture.completedFuture(true) : this.answers).thenApply(there -> fake(com.velocitypowered.api.proxy.ConnectionRequestBuilder.Result.class, (what, nothing) -> switch (what) {
                  case "getStatus" -> com.velocitypowered.api.proxy.ConnectionRequestBuilder.Status.SUCCESS;
                  case "isSuccessful" -> true;
                  case "getReasonComponent" -> Optional.empty();
                  default -> null;
               })) : null);
            case "getEffectiveLocale", "getClientBrand", "getVirtualHost", "getPing", "getPlayerSettings", "getGameProfile" -> null;
            default -> {
               if (method.matches("send.*|show.*|hide.*|play.*|clear.*|reset.*|disconnect|spoof.*|stopSound|addCustom.*|setServerLinks|storeCookie")) {
                  this.did.add(method);
               }
               yield null;
            }
         });
      }

      private ServerConnection connection() {
         if (!this.server.equals(this.connected)) {
            this.connected = this.server;
            RegisteredServer on = SERVERS.get(this.server);
            this.connection = fake(ServerConnection.class, (method, args) -> method.equals("getServerInfo") ? on.getServerInfo() : method.equals("getServer") ? on : null);
         }

         return this.connection;
      }

      /** What they have read since the last time, each line with when, in milliseconds. */
      List<String> read() {
         List<String> read = List.copyOf(this.lines);
         this.lines.clear();
         return read;
      }

      void forget() {
         this.lines.clear();
         this.did.clear();
      }
   }

   interface Answer {
      Object to(String method, Object[] args);
   }

   static <T> T fake(Class<T> type, Answer answer) {
      return type.cast(Proxy.newProxyInstance(M43ActionsCheck.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> switch (method.getName()) {
         case "hashCode" -> System.identityHashCode(proxy);
         case "equals" -> proxy == args[0];
         case "toString" -> type.getSimpleName();
         default -> {
            Object said = answer.to(method.getName(), args);
            yield said != null ? said : M1Runtime.neutral(method.getReturnType());
         }
      }));
   }

   static RegisteredServer server(String name) {
      ServerInfo info = new ServerInfo(name, new InetSocketAddress("localhost", 25565));
      return fake(RegisteredServer.class, (method, args) -> method.equals("getServerInfo") ? info : null);
   }

   static ProxyServer proxy() {
      ProxyServer plain = M1Runtime.newProxy();
      return fake(ProxyServer.class, (method, args) -> switch (method) {
         case "getAllPlayers" -> online();
         case "getPlayerCount" -> ONLINE.size();
         case "getAllServers" -> List.copyOf(SERVERS.values());
         case "getServer" -> Optional.ofNullable(SERVERS.get(String.valueOf(args[0]).toLowerCase(java.util.Locale.ROOT)));
         case "registerServer" -> SERVERS.compute(((ServerInfo)args[0]).getName(), (name, before) -> {
            ServerInfo info = (ServerInfo)args[0];
            return fake(RegisteredServer.class, (asked, none) -> asked.equals("getServerInfo") ? info : null);
         });
         case "unregisterServer" -> SERVERS.remove(((ServerInfo)args[0]).getName());
         case "getPlayer" -> online().stream().filter(one -> args[0] instanceof UUID id ? one.getUniqueId().equals(id) : one.getUsername().equalsIgnoreCase(String.valueOf(args[0]))).findFirst();
         case "getScheduler" -> plain.getScheduler();
         default -> null;
      });
   }

   private static Collection<Player> online() {
      return ONLINE.stream().map(one -> one.player).toList();
   }
}
