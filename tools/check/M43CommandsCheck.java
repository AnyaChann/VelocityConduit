import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.PlayerVars;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.types.ArgumentType;
import com.bachcter.velocityconduit.types.BaseCommand;
import com.bachcter.velocityconduit.types.CommandCooldowns;
import com.bachcter.velocityconduit.types.CommandWays;
import com.bachcter.velocityconduit.util.BlockedCommands;
import com.bachcter.velocityconduit.util.CommandRegisterer;
import com.bachcter.velocityconduit.util.Confirmations;
import com.bachcter.velocityconduit.util.HiddenPlayers;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.util.ProxyFacts;
import com.bachcter.velocityconduit.util.Usefuls;
import com.bachcter.velocityconduit.util.Warmups;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.event.command.PlayerAvailableCommandsEvent;
import com.velocitypowered.api.event.player.TabCompleteEvent;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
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
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.event.ClickEvent;

/**
 * M43c, the commands: what an argument takes, several ways to type one command, subcommands of subcommands, what a command
 * asks before it runs, the five short forms for players, and commands that are kept from players. Every line is typed into
 * the very tree the proxy registers, by fake players. Prints one line per check, exit code 1 on failure.
 */
public class M43CommandsCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static final Map<String, RegisteredServer> SERVERS = new LinkedHashMap<>();
   private static final List<One> ONLINE = new ArrayList<>();
   private static Path directory;
   private static StateStore store;
   private static One steve;
   private static One alex;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      M1Runtime.setField(VelocityConduit.instance, "proxy", proxy());
      directory = Files.createTempDirectory("vc-commands-");
      store = JsonStateStore.open(directory.resolve("state.json"), (delay, task) -> {
      }, (message, error) -> System.out.println("   state: " + message), () -> 1_000_000L + M1Runtime.now);
      PlayerVars.install(store);
      for (String name : List.of("lobby", "arena")) {
         SERVERS.put(name, server(name));
      }

      steve = new One("Steve", 1);
      alex = new One("Alex", 2);
      ONLINE.addAll(List.of(steve, alex));
      CommandRegisterer.connect(null, ProxyFacts.of(VelocityConduit.instance.getProxy(), store));
      try {
         section("what an argument takes", M43CommandsCheck::types);
         section("what loading says", M43CommandsCheck::loading);
         section("several ways to type one command", M43CommandsCheck::ways);
         section("a line that is no way to type it", M43CommandsCheck::missing);
         section("subcommands of subcommands", M43CommandsCheck::levels);
         section("what is asked before it runs", M43CommandsCheck::rules);
         section("a yes, and a wait", M43CommandsCheck::waits);
         section("lists, finding, answering, on and off", M43CommandsCheck::players);
         section("commands kept from players", M43CommandsCheck::blocked);
         section("1,000 commands with ten ways each", M43CommandsCheck::many);
      } finally {
         PlayerVars.install(null);
         try (Stream<Path> files = Files.walk(directory)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
         }
      }

      System.out.println("\nM43 commands check: " + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- types

   private static void types() {
      for (String written : List.of("word", "number", "number(1-60)", "number(-5-5)", "number(1-)", "number(..60)", "decimal(0.5-2.5)", "choice(day,night)", "yes_no", "duration", "server", "known_player")) {
         ArgumentType.Read read = ArgumentType.read(written);
         check(read.type() != null && read.type().written().equals(written), written + " is read and written alike" + (read.type() == null ? ": " + read.wrong() : ": " + read.type().written()));
      }

      check(ArgumentType.read("number(1..60)").type().written().equals("number(1-60)"), "a range may be written with two dots");
      check(ArgumentType.read("choice( day , night )").type().choices().equals(List.of("day", "night")), "spaces around the words do no harm");
      for (String wrong : List.of("choice", "choice()", "choice(a,A)", "choice(a b)", "number(60-1)", "number(1.5-2)", "number(x)", "word(3)")) {
         ArgumentType.Read read = ArgumentType.read(wrong);
         check(read.type() == null && read.wrong() != null && !read.wrong().english().contains("diag."), wrong + " is refused: " + (read.wrong() == null ? null : read.wrong().english()));
      }

      check(ArgumentType.read("nothing").type() == null && ArgumentType.read("nothing").wrong() == null, "an unknown type is left to the message there always was");
      Map<String, String> fits = Map.of("number(1-60)", "60", "decimal", "2.50", "yes_no", "Yes", "duration", "1.5h", "choice(day,night)", "NIGHT");
      Map<String, String> not = Map.of("number(1-60)", "61", "decimal", "two", "yes_no", "maybe", "duration", "10", "choice(day,night)", "noon");
      fits.forEach((type, text) -> check(ArgumentType.read(type).type().fits(text) && !ArgumentType.read(type).type().fits(not.get(type)), type + " takes " + text + ", not " + not.get(type)));
   }

   // ---------------------------------------------------------------- loading

   private static void loading() throws Exception {
      check(load("warp:\n  command: /warp\n  actions: [{type: message, message: hi}]").entries().isEmpty(), "a command with actions needs no type");
      check(load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:word]\", actions: [{type: message, message: hi}]}").entries().isEmpty(), "one with usages needs neither type nor actions");
      check(load("warp:\n  command: /warp\n  subcommands:\n    set: {command: /set, type: message_self, message: a}").entries().isEmpty(), "nor does one that only has subcommands");
      check(first(load("warp:\n  command: /warp")).contains("type"), "one with nothing in it is still told to have a type: " + first(load("warp:\n  command: /warp")));
      String alike = first(load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:word]\", actions: [{type: message, message: a}]}\n    - {arguments: \"[b:player]\", actions: [{type: message, message: b}]}"));
      check(alike.contains("/warp <a>") && alike.contains("/warp <b>"), "two ways nobody can tell apart: both are named: " + alike);
      Problems place = load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:number]\", actions: [{type: message, message: a}]}\n    - {arguments: \"[b:number]\", actions: [{type: message, message: b}]}");
      check(place.entries().get(0).diagnostic() != null && place.entries().get(0).diagnostic().fieldPath().equals("usages.2.arguments"), "and the page can lead to the second: " + place.entries().get(0).diagnostic());
      check(first(load("warp:\n  command: /warp [n:number=x]\n  type: message_self\n  message: a")).contains("'x'"), "a default that does not fit its type");
      check(load("warp:\n  command: /warp [who:player] [page:number=1] [more:word?]\n  type: message_self\n  message: a").entries().isEmpty(), "several arguments at the end may be left out");
      check(first(load("warp:\n  command: /warp [page:number=1] [who:player]\n  type: message_self\n  message: a")).contains("must stand at the end"), "but none in the middle");
      check(first(load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"set [a:word]\", actions: [{type: message, message: a}]}")).contains("subcommand or a choice"), "a fixed word in 'arguments' says what to do instead");
      check(first(load("warp:\n  command: /warp [a:choice(set,go)]\n  type: message_self\n  message: a\n  subcommands:\n    set: {command: /set, type: message_self, message: b}")).contains("'set' is a subcommand"), "a choice that is also a subcommand");
      check(first(load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:word]\", action: []}")).contains("actions"), "a usage without actions");
      Problems unknown = load("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:word]\", permision: x, actions: [{type: message, message: a}]}");
      check(!unknown.hasErrors() && first(unknown).contains("permission"), "a field with a slip in it: " + first(unknown));
      check(first(load("warp:\n  command: /warp\n  confirm: soon\n  type: message_self\n  message: a")).contains("'confirm'"), "a time that is none");
      check(first(load("warp:\n  command: /warp\n  conditions: [{sever: lobby}]\n  type: message_self\n  message: a")).contains("server"), "a condition with a slip in it");
      check(first(load("warp:\n  command: /warp\n  type: block\n  usages: [{arguments: \"\"}]")).contains("no usages"), "a blocked command has no usages");
      StringBuilder deep = new StringBuilder("a:\n  command: /a\n  type: message_self\n  message: x\n");
      for (int i = 1; i <= 9; i++) {
         deep.append("  ".repeat(2 * i - 1)).append("subcommands:\n").append("  ".repeat(2 * i)).append("s:\n").append("  ".repeat(2 * i + 1)).append("{0}command: /s\n".replace("{0}", ""))
            .append("  ".repeat(2 * i + 1)).append("type: message_self\n").append("  ".repeat(2 * i + 1)).append("message: x\n");
      }
      check(first(load(deep.toString())).contains("8 levels"), "a ninth level: " + first(load(deep.toString())));
   }

   private static String first(Problems problems) {
      return problems.entries().isEmpty() ? "" : problems.entries().get(0).message();
   }

   private static Problems load(String yaml) throws Exception {
      Problems problems = new Problems();
      parse(yaml, problems);
      return problems;
   }

   // ---------------------------------------------------------------- several ways

   private static final String WARP = String.join("\n",
      "warp:",
      "  command: /warp",
      "  aliases: [w]",
      "  actions: [{type: message, message: menu}]",
      "  usages:",
      "    - arguments: \"[place:choice(shop,arena)]\"",
      "      actions: [{type: message, message: \"to %place%\"}]",
      "    - arguments: \"[place:choice(shop,arena)] [who:player]\"",
      "      permission: warp.others",
      "      actions: [{type: message, message: \"%who% to %place%\"}]",
      "    - arguments: \"[number:number(1-9)]\"",
      "      actions: [{type: message, message: \"number %number%\"}]",
      "    - arguments: \"[server:server] [time:duration=10m]\"",
      "      actions: [{type: message, message: \"%server% for %time%\"}]");

   private static void ways() throws Exception {
      Typing typing = typing(WARP);
      says(typing, steve, "warp", "menu");
      says(typing, steve, "w shop", "to shop");
      says(typing, steve, "warp ARENA", "to arena");
      says(typing, steve, "warp shop Alex", "You do not have permission to use this command.");
      steve.may("warp.others");
      says(typing, steve, "warp shop Alex", "Alex to shop");
      says(typing, steve, "warp 7", "number 7");
      says(typing, steve, "warp lobby", "lobby for 10m");
      says(typing, steve, "warp LOBBY 2h", "lobby for 2h");
      says(typing, steve, "warp nowhere", "“nowhere” does not fit here. This is how it is typed:\n/warp\n/warp <place>\n/warp <place> <who>\n/warp <number>\n/warp <server> [time]");
      says(typing, steve, "warp lobby soon", "“soon” is no length of time. Write 30s, 10m or 2h.");
      check(typing.suggested(steve, "warp ").containsAll(List.of("arena", "shop", "lobby")), "the words, the servers are offered: " + typing.suggested(steve, "warp "));
      check(typing.suggested(steve, "warp shop ").equals(List.of("Alex", "Steve")), "after a place the players: " + typing.suggested(steve, "warp shop "));
      check(typing.suggested(steve, "warp lobby ").contains("10m"), "a length of time has examples");
      BaseCommand warp = typing.commands.get(0);
      check(CommandWays.lines(warp, "/warp").equals(List.of("/warp", "/warp <place>", "/warp <place> <who>", "/warp <number>", "/warp <server> [time]")), "how it is typed: " + CommandWays.lines(warp, "/warp"));
      check(warp.usages().get(1).key().equals("warp <place> <who>"), "each way has a name of its own in the load view");
      steve.permissions.clear();
   }

   // ---------------------------------------------------------------- missing

   private static void missing() throws Exception {
      Typing plain = typing("give:\n  command: /give [who:player] [count:number(1-64)]\n  type: message_self\n  message: ok");
      check(plain.type(steve, "give") == Typing.UNKNOWN && plain.type(steve, "give Alex") == Typing.UNKNOWN && steve.read().isEmpty(), "without 'missing' the line goes on, as it always did");
      check(plain.type(steve, "give Alex 65") == Typing.UNKNOWN, "a number outside its range is refused by the game's own rules");
      Typing usage = typing("give:\n  command: /give [who:player] [count:number(1-64)]\n  missing: true\n  type: message_self\n  message: ok");
      says(usage, steve, "give Alex", "This is how it is typed:\n/give <who> <count>");
      Typing text = typing("give:\n  command: /give [who:player] [count:number(1-64)]\n  missing: \"Like this: %usage%\"\n  type: message_self\n  message: ok");
      says(text, steve, "give", "Like this: /give <who> <count>");
      Typing idle = typing("warp:\n  command: /warp\n  usages:\n    - {arguments: \"[a:number]\", actions: [{type: message, message: a}]}\n    - {arguments: \"[a:number] [b:number]\", missing: \"b?\", actions: [{type: message, message: b}]}");
      check(idle.type(steve, "warp") == BrigadierCommand.FORWARD || idle.type(steve, "warp") == Typing.UNKNOWN, "a command that does nothing by itself, typed alone");
      says(idle, steve, "warp 1", "a");
      says(idle, steve, "warp 1 2", "b");
   }

   // ---------------------------------------------------------------- levels

   private static void levels() throws Exception {
      Typing typing = typing(String.join("\n",
         "island:",
         "  command: /island",
         "  subcommands:",
         "    home:",
         "      command: /home",
         "      aliases: [h]",
         "      actions: [{type: message, message: home}]",
         "      subcommands:",
         "        set:",
         "          command: /island home set [name:word]",
         "          aliases: [s]",
         "          permission: island.set",
         "          actions: [{type: message, message: \"set %name%\"}]",
         "        list:",
         "          command: /list",
         "          usages:",
         "            - {arguments: \"[page:number]\", actions: [{type: message, message: \"page %page%\"}]}"));
      says(typing, steve, "island home", "home");
      says(typing, steve, "island h", "home");
      says(typing, steve, "island h s base", "You do not have permission to use this command.");
      steve.may("island.set");
      says(typing, steve, "island h s base", "set base");
      says(typing, steve, "island home list 3", "page 3");
      BaseCommand set = typing.commands.get(0).children().get(0).children().get(0);
      check(set.path().equals("island home set") && set.place().equals("home set") && set.key().equals("island home set"), "each knows the names that lead to it");
      check(typing.suggested(steve, "island home ").containsAll(List.of("set", "s", "list")), "the deeper names are offered: " + typing.suggested(steve, "island home "));
      Typing named = typing("a:\n  command: /a\n  subcommands:\n    b:\n      aliases: [c]\n      type: message_self\n      message: here\n");
      says(named, steve, "a b", "here");
      says(named, steve, "a c", "here");
      Typing telling = typing("a:\n  command: /a\n  missing: true\n  subcommands:\n    b: {command: /b, type: message_self, message: b}\n    c: {command: /c, permission: c, type: message_self, message: c}");
      says(telling, steve, "a", "This is how it is typed:\n/a b");
      steve.may("c");
      says(telling, steve, "a", "This is how it is typed:\n/a b\n/a c");
      check(typing.type(steve, "island") == Typing.UNKNOWN, "a command that only holds others goes on to the server behind");
      steve.permissions.clear();
   }

   // ---------------------------------------------------------------- rules

   private static void rules() throws Exception {
      Typing typing = typing(String.join("\n",
         "kit:",
         "  command: /kit",
         "  conditions: [{server: lobby}]",
         "  refused: \"Not on %server_name%\"",
         "  max_times: 2",
         "  cooldown: 10s",
         "  actions: [{type: message, message: kit}]",
         "daily:",
         "  command: /daily",
         "  once: true",
         "  actions: [{type: message, message: daily}]",
         "vip:",
         "  command: /vip",
         "  conditions: [{permission: vip}]",
         "  type: message_self",
         "  message: vip",
         "  usages:",
         "    - {arguments: \"[n:number]\", conditions: [{server: arena}], cooldown: 1m, actions: [{type: message, message: \"%n%\"}]}",
         "go:",
         "  command: /go",
         "  actions: [{type: connect, server: nowhere}]",
         "  on_failure: [{type: message, message: \"no: %failure_reason%\"}]"));
      steve.server = "arena";
      says(typing, steve, "kit", "Not on arena");
      steve.server = "lobby";
      says(typing, steve, "kit", "kit");
      says(typing, steve, "kit", "Please wait 10 seconds before you use /kit again.");
      typing.pass(10_000L);
      says(typing, steve, "kit", "kit");
      typing.pass(10_000L);
      says(typing, steve, "kit", "You have used /kit 2 times already, and that is as often as it goes.");
      says(typing, alex, "daily", "daily");
      says(typing, alex, "daily", "You have used /daily already; it can be used only once.");
      check(typing(typing.yaml).type(alex, "daily") == 1 && alex.read().get(0).contains("already"), "a reload does not give it back");
      says(typing, steve, "vip 3", "You cannot use this command now.");
      steve.may("vip");
      says(typing, steve, "vip 3", "You cannot use this command now.");
      steve.server = "arena";
      says(typing, steve, "vip 3", "3");
      says(typing, steve, "vip 3", "Please wait 1 minute before you use /vip again.");
      says(typing, steve, "vip", "vip");
      typing.type(steve, "go");
      M1Runtime.runClock();
      List<String> said = steve.read();
      check(said.size() == 1 && said.get(0).startsWith("no: ") && said.get(0).contains("nowhere"), "on_failure knows what went wrong: " + said);
      steve.permissions.clear();
   }

   // ---------------------------------------------------------------- waits

   private static void waits() throws Exception {
      Typing typing = typing(String.join("\n",
         "wipe:",
         "  command: /wipe [what:word]",
         "  confirm: 15s",
         "  cooldown: 1m",
         "  actions: [{type: message, message: \"wiped %what%\"}]",
         "home:",
         "  command: /home",
         "  warmup: 3s",
         "  conditions: [{server: lobby}]",
         "  actions: [{type: message, message: home}]"));
      typing.type(steve, "wipe a");
      Component asked = steve.last;
      check(steve.read().get(0).contains("Do you really want to use /wipe a? [Yes, do it]"), "it asks back");
      check(clicks(asked).equals(List.of("/wipe a")), "and the button types the same line: " + clicks(asked));
      typing.type(steve, "wipe b");
      check(steve.read().get(0).contains("/wipe b?"), "a yes to one line is no yes to another");
      says(typing, steve, "wipe b", "wiped b");
      says(typing, steve, "wipe b", "Please wait 1 minute before you use /wipe again.");
      typing.pass(60_000L);
      typing.type(steve, "wipe b");
      steve.read();
      typing.pass(15_000L);
      typing.type(steve, "wipe b");
      check(steve.read().get(0).contains("really"), "after the time it asks again");

      steve.server = "lobby";
      says(typing, steve, "home", "/home starts in 3 seconds. Stay on this server.");
      typing.pass(1_000L);
      says(typing, steve, "home", "/home starts in 2 seconds. Stay on this server.");
      typing.pass(2_000L);
      check(steve.read().equals(List.of("home")), "it runs once, after the wait");
      typing.type(steve, "home");
      steve.read();
      steve.server = "arena";
      typing.pass(3_000L);
      check(steve.read().equals(List.of("You went to another server, so nothing happened.")), "who goes away is told");
      steve.server = "lobby";
      typing.type(steve, "home");
      steve.read();
      steve.active = false;
      typing.pass(3_000L);
      check(steve.read().isEmpty() && typing.warmups.size() == 0, "nothing is kept of who has left");
      steve.active = true;
   }

   private static List<String> clicks(Component component) {
      List<String> out = new ArrayList<>();
      ClickEvent click = component.clickEvent();
      if (click != null) {
         out.add(Clicks.value(click));
      }

      component.children().forEach(child -> out.addAll(clicks(child)));
      return out;
   }

   // ---------------------------------------------------------------- the short forms

   private static void players() throws Exception {
      Typing typing = typing(String.join("\n",
         "online: {type: list, command: /online, header: \"%list_count% online\", line: \"%player_name% on %server_name%\", per_page: 2}",
         "staff: {type: list, command: /staff, with_permission: staff, line: \"%player_name%\", empty: nobody}",
         "there: {type: list, command: \"/there [where:server]\", server: \"%where%\", line: \"%player_name%\"}",
         "find: {type: find, command: \"/find [who:player]\", message: \"%found_player% is on %found_server%\"}",
         "msg: {type: message_other_player, command: \"/msg [otherPlayer:player] [text:greedy_string]\", message: \"%player_name%: %text%\", sent: \"to %otherPlayer%: %text%\"}",
         "r: {type: reply, command: \"/r [text:greedy_string]\", message: \"%player_name%: %text%\", sent: \"to %otherPlayer%: %text%\"}",
         "alerts: {type: toggle, command: /alerts, variable: alerts, message_on: \"on\", message_off: \"off\"}"));
      One zed = new One("Zed", 3);
      ONLINE.add(zed);
      try {
         steve.server = "lobby";
         alex.server = "arena";
         zed.server = "arena";
         typing.type(steve, "online");
         Component buttons = steve.last;
         List<String> page = steve.read();
         check(page.equals(List.of("3 online", "Alex on arena", "Steve on lobby", "« page 1 of 2 »")), "two on a page, by name: " + page);
         check(clicks(buttons).equals(List.of("/online 2")), "the button leads on: " + clicks(buttons));
         typing.type(steve, "online 2");
         check(steve.read().equals(List.of("3 online", "Zed on arena", "« page 2 of 2 »")), "the second page");
         says(typing, steve, "staff", "nobody");
         zed.may("staff");
         says(typing, steve, "staff", "Zed");
         typing.type(steve, "there arena");
         check(steve.read().equals(List.of("Alex", "Zed")), "those on one server");
         HiddenPlayers.install(id -> id.equals(zed.id));
         says(typing, steve, "staff", "nobody");
         says(typing, steve, "find Zed", "Zed is not online.");
         check(!typing.suggested(steve, "find ").contains("Zed"), "a hidden player is not offered either");
         HiddenPlayers.install(null);
         says(typing, steve, "find zed", "Zed is on arena");

         says(typing, steve, "r hello", "There is nobody to answer.");
         typing.type(steve, "msg Alex hello there");
         check(steve.read().equals(List.of("to Alex: hello there")) && alex.read().equals(List.of("Steve: hello there")), "a message, and what the sender reads");
         typing.type(alex, "r hi");
         check(alex.read().equals(List.of("to Steve: hi")) && steve.read().equals(List.of("Alex: hi")), "and the answer");
         CommandRegisterer.left(alex.player);
         says(typing, alex, "r again", "There is nobody to answer.");

         says(typing, steve, "alerts", "on");
         check("on".equals(store.var(steve.id, "alerts")), "the variable says so");
         says(typing, steve, "alerts", "off");
         check("off".equals(store.var(steve.id, "alerts")) && store.var(alex.id, "alerts") == null, "and nobody else's is touched");
      } finally {
         HiddenPlayers.install(null);
         ONLINE.remove(zed);
      }
   }

   // ---------------------------------------------------------------- blocked

   private static void blocked() throws Exception {
      Problems problems = new Problems();
      CommandsManager.ParsedCommands parsed = parse(String.join("\n",
         "hide-it: {type: block, command: /plugins, aliases: [pl, \"?\", \"bukkit:*\"], permission: see.plugins}",
         "seed: {type: block, command: /seed, message: \"No seed for %player_name%\"}",
         "me: {type: block, command: /me, conditions: [{server: arena}]}"), problems);
      check(problems.entries().isEmpty() && parsed.commands().size() == 3, "three blocked commands load " + problems.entries());
      BlockedCommands blocked = BlockedCommands.all();
      blocked.replace(parsed.commands());
      List<String> said = new ArrayList<>();
      console(blocked, said::add);
      try {
         steve.server = "lobby";
         for (String line : List.of("plugins", "PLUGINS", "/plugins", "bukkit:plugins", "minecraft:plugins x", "pl", "? 2", "bukkit:help", "me hi")) {
            check(!runs(blocked, steve, line, "UNSIGNED", "PLAYER") && (!SIGNED_STATE || steve.last instanceof TranslatableComponent unknown && unknown.key().equals("command.unknown.command")), "/" + line + " does not exist for them");
            steve.read();
         }

         check(runs(blocked, steve, "plug", "UNSIGNED", "PLAYER") && runs(blocked, steve, "help", "UNSIGNED", "PLAYER") && runs(blocked, steve, "velocityconduit", "UNSIGNED", "PLAYER"), "others run");
         check(!runs(blocked, steve, "seed", "UNSIGNED", "PLAYER") && steve.read().equals(SIGNED_STATE ? List.of("No seed for Steve") : List.of()), "words of one's own");
         check(!SIGNED_STATE || runs(blocked, steve, "plugins", "UNSIGNED", "API"), "what a trigger runs as the player is not typed");
         check(ran(blocked, steve, "me hi", "SIGNED_WITH_ARGS", "PLAYER") && ran(blocked, steve, "me again", "SIGNED_WITH_ARGS", "PLAYER"), "a signed line cannot be stopped without throwing the player out, so it runs");
         List<String> why = said.stream().filter(line -> line.contains("/me ")).toList();
         check(why.size() == 1 && why.get(0).contains(SIGNED_STATE ? "the game signed" : "3.4.0"), "the console says why, once: " + said);
         check(runs(blocked, null, "plugins", "UNSIGNED", "PLAYER"), "the console runs everything");
         steve.server = "arena";
         check(runs(blocked, steve, "me hi", "UNSIGNED", "PLAYER"), "who fulfils the conditions may");
         steve.may("see.plugins");
         check(runs(blocked, steve, "bukkit:pl", "UNSIGNED", "PLAYER") && !runs(blocked, steve, "seed", "UNSIGNED", "PLAYER"), "so may who has the permission; without one in the definition nobody may");
         steve.permissions.clear();
         steve.read();

         RootCommandNode<Object> root = new RootCommandNode<>();
         for (String name : List.of("plugins", "pl", "bukkit:help", "help", "seed", "lobby")) {
            root.addChild(LiteralArgumentBuilder.literal(name).build());
         }

         blocked.onAvailable(new PlayerAvailableCommandsEvent(steve.player, root));
         check(root.getChildren().stream().map(CommandNode::getName).collect(Collectors.toSet()).equals(Set.of("help", "lobby")), "the game is told of the others only: " + root.getChildren().stream().map(CommandNode::getName).toList());
         TabCompleteEvent names = new TabCompleteEvent(steve.player, "/", List.of("/plugins", "/help", "/seed"));
         blocked.onSuggestions(names);
         TabCompleteEvent after = new TabCompleteEvent(steve.player, "/bukkit:help ", List.of("Essentials"));
         blocked.onSuggestions(after);
         check(names.getSuggestions().equals(List.of("/help")) && after.getSuggestions().isEmpty(), "older games ask for the names, and nothing is said behind one");
      } finally {
         console(blocked, Usefuls::log);
         blocked.replace(List.of());
      }

      check(runs(blocked, steve, "plugins", "UNSIGNED", "PLAYER"), "without definitions everything runs");
      Problems several = new Problems();
      CommandsManager.ParsedCommands two = parse(String.join("\n",
         "warp: {type: message_self, command: /warp, message: a}",
         "not-in-the-arena: {type: block, command: /warp, aliases: [pl], conditions: [{server: lobby}]}",
         "staff-only: {type: block, command: /WARP, aliases: [pl], permission: see.warp}"), several);
      check(several.entries().isEmpty() && two.commands().size() == 3, "the key of such a definition is only its name, and several may keep back the same command: " + several.entries());
      try {
         blocked.replace(two.commands());
         check(!runs(blocked, steve, "warp", "UNSIGNED", "PLAYER") && runs(blocked, steve, "staff-only", "UNSIGNED", "PLAYER"), "what its line names is blocked, not its key");
         steve.read();
      } finally {
         blocked.replace(List.of());
      }
      Problems locked = new Problems();
      check(parse("out: {type: block, command: /vc}", locked).commands().isEmpty() && locked.hasErrors(), "the plugin's own command cannot be blocked: " + locked.entries());
   }

   /** Velocity 3.4.0 and newer say how a command was signed; 3.3.0 has no InvocationInfo. */
   private static final boolean SIGNED_STATE = hasClass("com.velocitypowered.api.event.command.CommandExecuteEvent$InvocationInfo");

   private static boolean hasClass(String name) {
      try {
         Class.forName(name, false, M43CommandsCheck.class.getClassLoader());
         return true;
      } catch (ClassNotFoundException missing) {
         return false;
      }
   }

   /**
    * Whether somebody may run a line. Velocity 3.3.0 does not say how a command was signed, so the plugin stops none there (it would
    * throw a player out whose line is signed): then this is what the definitions say, and that the line ran all the same.
    */
   private static boolean runs(BlockedCommands blocked, One who, String line, String signed, String source) {
      boolean ran = ran(blocked, who, line, signed, source);
      if (SIGNED_STATE) {
         return ran;
      }

      check(ran, "Velocity 3.3.0: /" + line + " is not stopped");
      return who == null || blocked.keepsFrom(who.player, line.replaceFirst("^/+", "").split(" ")[0]) == null;
   }

   private static boolean ran(BlockedCommands blocked, One who, String line, String signed, String source) {
      CommandExecuteEvent event = event(who == null ? fake(ConsoleCommandSource.class, (method, args) -> null) : who.player, line, signed, source);
      blocked.onCommand(event);
      return event.getResult().isAllowed();
   }

   private static CommandExecuteEvent event(CommandSource who, String line, String signed, String source) {
      if (!SIGNED_STATE) {
         return new CommandExecuteEvent(who, line);
      }

      CommandExecuteEvent.InvocationInfo info = new CommandExecuteEvent.InvocationInfo(CommandExecuteEvent.SignedState.valueOf(signed), CommandExecuteEvent.Source.valueOf(source));
      return new CommandExecuteEvent(who, line, info);
   }

   /** Reads what the blocked commands tell the console. */
   private static void console(BlockedCommands blocked, Consumer<String> reader) throws Exception {
      java.lang.reflect.Field console = BlockedCommands.class.getDeclaredField("console");
      console.setAccessible(true);
      console.set(blocked, reader);
   }

   // ---------------------------------------------------------------- many

   private static void many() throws Exception {
      StringBuilder yaml = new StringBuilder();
      for (int i = 0; i < 1_000; i++) {
         yaml.append("c").append(i).append(":\n  command: /c").append(i).append("\n  usages:\n");
         for (int k = 1; k <= 10; k++) {
            yaml.append("    - {arguments: \"[a:choice(w").append(k).append(",x").append(k).append(")] [n:number=1]\", actions: [{type: message, message: \"%a% %n%\"}]}\n");
         }
      }

      long began = System.nanoTime();
      Typing typing = typing(yaml.toString());
      long loaded = (System.nanoTime() - began) / 1_000_000L;
      says(typing, steve, "c999 x10 5", "x10 5");
      int times = 20_000;
      began = System.nanoTime();
      for (int i = 0; i < times; i++) {
         typing.type(steve, "c" + i % 1_000 + " x10 5");
      }
      double each = (System.nanoTime() - began) / 1_000.0 / times;
      check(steve.read().size() == times && loaded < 20_000L && each < 1_000.0, "loaded in " + loaded + " ms, " + Math.round(each * 10) / 10.0 + " µs to run a line");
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

   private static void says(Typing typing, One who, String line, String expected) throws Exception {
      typing.type(who, line);
      List<String> said = who.read();
      check(said.equals(List.of(expected)), "/" + line + " -> " + expected.replace("\n", " / ") + (said.equals(List.of(expected)) ? "" : ", but it was " + said));
   }

   private static CommandsManager.ParsedCommands parse(String yaml, Problems problems) throws Exception {
      String all = "commands:\n" + yaml.lines().map(line -> "  " + line).collect(Collectors.joining("\n"));
      return CommandsManager.parseCommands(List.of(new ConfigManager.Source("commands/test.yml",
         YamlDocument.create(new ByteArrayInputStream(all.getBytes(StandardCharsets.UTF_8))).getSection("commands"))), problems, REGISTRIES);
   }

   private static Typing typing(String yaml) throws Exception {
      return new Typing(yaml);
   }

   /** The commands of a file, registered, and players who type. */
   private static final class Typing {
      static final int UNKNOWN = Integer.MIN_VALUE;
      final String yaml;
      final CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      final List<BaseCommand> commands;
      final Warmups warmups = new Warmups(() -> M1Runtime.now * 1_000_000L, ActionSequence.proxyScheduler());

      Typing(String yaml) throws Exception {
         this.yaml = yaml;
         Problems problems = new Problems();
         CommandsManager.ParsedCommands parsed = parse(yaml, problems);
         if (!problems.entries().isEmpty()) {
            throw new IllegalStateException(problems.entries().stream().map(Problems.Entry::message).toList().toString());
         }

         this.commands = parsed.commands();
         CommandCooldowns cooldowns = new CommandCooldowns(() -> M1Runtime.now * 1_000_000L);
         Confirmations confirmations = new Confirmations(() -> M1Runtime.now * 1_000_000L);
         for (BaseCommand command : parsed.commands()) {
            for (String label : Stream.concat(Stream.of(command.name), command.aliases.stream()).toList()) {
               this.dispatcher.register(CommandRegisterer.tree(label, command, parsed.subcommands().getOrDefault(command.name, List.of()),
                  CommandRegisterer.proxyExecutor(command, cooldowns, confirmations, this.warmups), true));
            }
         }
      }

      /** @return what running it gave, or {@link #UNKNOWN} for a line the tree does not know */
      int type(One who, String line) {
         try {
            return this.dispatcher.execute(line, who.player);
         } catch (CommandSyntaxException e) {
            return UNKNOWN;
         }
      }

      List<String> suggested(One who, String line) {
         return this.dispatcher.getCompletionSuggestions(this.dispatcher.parse(line, who.player)).join().getList().stream().map(Suggestion::getText).toList();
      }

      void pass(long millis) {
         long to = M1Runtime.now + millis;
         M1Runtime.runUntil(to);
         M1Runtime.now = to;
      }
   }

   /** A player: where they are, what they may do, and what they have read. */
   private static final class One {
      final UUID id;
      final Set<String> permissions = new HashSet<>();
      private final List<String> lines = new ArrayList<>();
      final Player player;
      String server = "lobby";
      boolean active = true;
      Component last;
      private ServerConnection connection;
      private String connected;

      One(String name, long number) {
         this.id = new UUID(0L, number);
         this.player = fake(Player.class, (method, args) -> switch (method) {
            case "getUsername" -> name;
            case "getUniqueId" -> this.id;
            case "isActive" -> this.active;
            case "hasPermission" -> this.permissions.contains(String.valueOf(args[0]));
            case "getCurrentServer" -> Optional.of(this.connection());
            case "sendMessage" -> {
               this.last = M1Runtime.firstComponent(args);
               this.lines.add(plain(this.last));
               yield null;
            }
            default -> null;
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

      void may(String permission) {
         this.permissions.add(permission);
      }

      /** What they have read since the last time, without the plugin's name in front of it. */
      List<String> read() {
         List<String> read = List.copyOf(this.lines);
         this.lines.clear();
         return read;
      }
   }

   private static String plain(Component component) {
      String text = M1Runtime.text(component);
      String prefix = M1Runtime.text(com.bachcter.velocityconduit.util.Usefuls.PREFIX);
      return text.startsWith(prefix) ? text.substring(prefix.length()) : text;
   }

   private interface Answer {
      Object to(String method, Object[] args);
   }

   private static <T> T fake(Class<T> type, Answer answer) {
      return type.cast(Proxy.newProxyInstance(M43CommandsCheck.class.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> switch (method.getName()) {
         case "hashCode" -> System.identityHashCode(proxy);
         case "equals" -> proxy == args[0];
         case "toString" -> type.getSimpleName();
         default -> {
            Object said = answer.to(method.getName(), args);
            yield said != null ? said : M1Runtime.neutral(method.getReturnType());
         }
      }));
   }

   private static RegisteredServer server(String name) {
      ServerInfo info = new ServerInfo(name, new InetSocketAddress("localhost", 25565));
      return fake(RegisteredServer.class, (method, args) -> method.equals("getServerInfo") ? info : null);
   }

   private static ProxyServer proxy() {
      ProxyServer plain = M1Runtime.newProxy();
      return fake(ProxyServer.class, (method, args) -> switch (method) {
         case "getAllPlayers" -> online();
         case "getPlayerCount" -> ONLINE.size();
         case "getAllServers" -> List.copyOf(SERVERS.values());
         case "getServer" -> Optional.ofNullable(SERVERS.get(String.valueOf(args[0]).toLowerCase(java.util.Locale.ROOT)));
         case "getPlayer" -> online().stream().filter(one -> args[0] instanceof UUID id ? one.getUniqueId().equals(id) : one.getUsername().equalsIgnoreCase(String.valueOf(args[0]))).findFirst();
         case "getScheduler" -> plain.getScheduler();
         default -> null;
      });
   }

   private static Collection<Player> online() {
      return ONLINE.stream().map(one -> one.player).toList();
   }
}
