import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;


/**
 * M43c, the commands in the editor: the parts of a command (its usages, its subcommands and theirs) are read, edited and
 * tried like a command, in the core and over HTTP; a line is tried with everything a command asks before it runs.
 */
public class M43CommandPartsCheck {
   private static int passed;
   private static int failed;

   private static final String COMMANDS = """
      # the shops
      commands:
        warp:
          command: /warp
          actions:
            - type: message
              message: menu
          # how else it is typed
          usages:
            - arguments: "[place:choice(shop,arena)]"
              actions:
                - type: message
                  message: "to %place%"
            - arguments: "[place:choice(shop,arena)] [who:player]"
              permission: warp.others
              cooldown: 10s
              actions:
                - type: message
                  message: "%who% to %place%"
                - type: connect
                  server: lobby
        island:
          command: /island
          subcommands:
            home:
              command: /home
              aliases: [h]
              actions:
                - {type: message, message: home}
              subcommands:
                set:
                  command: "/set [name:word]"
                  permission: island.set
                  usages:
                    - arguments: "[name:word] [slot:number(1-3)]"
                      actions: [{type: message, message: "%name% %slot%"}]
                  actions: [{type: message, message: "set %name%"}]
        kit:
          command: "/kit [name:choice(food,tools)=food] [count:number(1-64)=1]"
          type: message_self
          message: "%name% x%count%"
          conditions: [{server: lobby}]
          refused: only in the lobby
          max_times: 2
          confirm: 15s
          warmup: 3s
          missing: true
        online: {type: list, command: /online, line: "%player_name%"}
        find: {type: find, command: "/find [who:player]", message: "%found_player% %found_server%"}
        msg: {type: message_other_player, command: "/msg [otherPlayer:player] [text:greedy_string]", message: "%text%"}
        r: {type: reply, command: "/r [text:greedy_string]", message: "%text%"}
        alerts: {type: toggle, command: /alerts, variable: alerts, message_on: "on", message_off: "off"}
        plugins: {type: block, command: /plugins, permission: see.plugins}
      """;

   public static void main(String[] args) throws Exception {
      section("the parts of a command", M43CommandPartsCheck::parts);
      section("a way to type it: added, changed, copied, moved, taken out", M43CommandPartsCheck::usages);
      section("a subcommand of a subcommand", M43CommandPartsCheck::nested);
      section("what is refused", M43CommandPartsCheck::refusals);
      section("a line, tried", M43CommandPartsCheck::tried);
      section("the previews in words", M43CommandPartsCheck::previews);
      section("a short form as a list of actions", M43CommandPartsCheck::fullForm);
      section("what commands start", M43CommandPartsCheck::calls);
      section("over HTTP", M43CommandPartsCheck::web);
      System.out.println("\nM43 command parts check: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static EditorBrowser.PartList list(Env env, String name) {
      return (EditorBrowser.PartList)env.browser.partList(admin(), name);
   }

   private static EditorBrowser.PartRow row(Env env, String name, String part) {
      return list(env, name).parts().stream().filter(one -> one.part().equals(part)).findFirst().orElseThrow(() -> new IllegalStateException("no part " + part));
   }

   private static String yaml(Env env, String name) throws Exception {
      return env.browser.source(admin(), DraftTarget.Kind.COMMAND, name).yaml();
   }

   private static void parts() throws Exception {
      Env env = env();
      EditorBrowser.PartList warp = list(env, "warp");
      check(warp.line().equals("/warp") && warp.acts() && warp.parts().stream().map(EditorBrowser.PartRow::part).toList().equals(List.of("#1", "#2")), "a command and its two other ways", warp.parts());
      EditorBrowser.PartRow second = row(env, "warp", "#2");
      check(second.line().equals("/warp <place> <who>") && second.permission().equals("warp.others") && second.actions().size() == 2 && second.arguments().equals("[place:choice(shop,arena)] [who:player]"), "with how it is typed, who may and what happens", second);
      EditorBrowser.PartList island = list(env, "island");
      check(!island.acts() && island.parts().stream().map(EditorBrowser.PartRow::part).toList().equals(List.of("home", "home/set", "home/set#1")), "names lead to deeper ones", island.parts());
      check(row(env, "island", "home/set#1").line().equals("/island home set <name> <slot>") && row(env, "island", "home").aliases().equals(List.of("h")), "each with its whole line and its aliases");
      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)env.browser.commandForm(admin(), "warp", "#2");
      check(form.fields().stream().anyMatch(field -> field.toString().contains("cooldown") && field.toString().contains("10s")) && form.extraFields().isEmpty() && form.inactiveFields().isEmpty(), "the form of a usage knows its fields", form);
      check(form.parameters().size() == 2 && form.fields().stream().noneMatch(field -> field.toString().contains("key=command")), "it has arguments in place of a command line", form.fields());
      check(env.browser.commandForm(admin(), "warp", "#3") instanceof EditorBrowser.Failure && env.browser.commandForm(admin(), "island", "home/none") instanceof EditorBrowser.Failure, "a part that is not there is said to be gone");
   }

   private static void usages() throws Exception {
      Env env = env();
      EditorBrowser.Operation added = env.browser.addUsage(admin(), "warp", "", "[number:number(1-9)]");
      check(!added.validation().ok(), "a new way without actions is not finished yet", added.validation());
      EditorBrowser.Operation done = env.browser.addAction(admin(), DraftTarget.Kind.COMMAND, "warp", "#3", "actions", "message", Map.of("message", "number %number%"));
      check(done.validation().ok() && row(env, "warp", "#3").line().equals("/warp <number>"), "with one it is", done.validation());
      env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "warp", "#1", "cooldown", "5s");
      env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "warp", "#1", "arguments", "[place:choice(shop,arena,mine)]");
      check(row(env, "warp", "#1").arguments().contains("mine") && yaml(env, "warp").contains("cooldown: 5s"), "a field of one way is changed", yaml(env, "warp"));
      env.browser.moveAction(admin(), DraftTarget.Kind.COMMAND, "warp", "#2", "actions", 0, 1);
      check(row(env, "warp", "#2").actions().get(0).type().equals("connect") && row(env, "warp", "#1").actions().size() == 1, "its actions are its own", row(env, "warp", "#2").actions());
      env.browser.copyUsage(admin(), "warp", "#1");
      check(row(env, "warp", "#2").line().equals("/warp <place>") && list(env, "warp").parts().size() == 4, "a copy stands right after it");
      env.browser.deleteUsage(admin(), "warp", "#2");
      EditorBrowser.Operation moved = env.browser.moveUsage(admin(), "warp", "#3", -2);
      check(moved.validation().ok() && list(env, "warp").parts().stream().map(EditorBrowser.PartRow::line).toList().equals(List.of("/warp <number>", "/warp <place>", "/warp <place> <who>")), "and they can be moved", list(env, "warp").parts());
      check(yaml(env, "warp").contains("# how else it is typed"), "the comment above them stays", yaml(env, "warp"));
      env.browser.addUsage(admin(), "warp", "", "[place:choice(shop)]");
      EditorBrowser.Operation clash = env.browser.addAction(admin(), DraftTarget.Kind.COMMAND, "warp", "#4", "actions", "message", Map.of("message", "x"));
      check(!clash.validation().ok(), "two ways that cannot be told apart are a fault of the draft");
      for (int i = 0; i < 4; i++) {
         env.browser.deleteUsage(admin(), "warp", "#1");
      }

      check(list(env, "warp").parts().isEmpty() && !yaml(env, "warp").contains("usages"), "the last one takes the field with it", yaml(env, "warp"));
   }

   private static void nested() throws Exception {
      Env env = env();
      env.browser.addSubcommand(admin(), DraftTarget.Kind.COMMAND, "island", "home", "list", "message_self", Map.of("command", "/list", "message", "all"));
      env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "island", "home/list", "aliases", List.of("ls"));
      check(row(env, "island", "home/list").line().equals("/island home list") && row(env, "island", "home/list").aliases().equals(List.of("ls")), "a subcommand below a subcommand, with an alias", yaml(env, "island"));
      env.browser.addUsage(admin(), "island", "home/list", "[page:number]");
      EditorBrowser.Operation page = env.browser.addAction(admin(), DraftTarget.Kind.COMMAND, "island", "home/list#1", "actions", "message", Map.of("message", "page %page%"));
      check(page.validation().ok() && row(env, "island", "home/list#1").line().equals("/island home list <page>"), "and a way to type it", page.validation());
      env.browser.moveSubcommand(admin(), DraftTarget.Kind.COMMAND, "island", "home", "list", -1);
      env.browser.renameSubcommand(admin(), DraftTarget.Kind.COMMAND, "island", "home", "set", "put");
      check(list(env, "island").parts().stream().map(EditorBrowser.PartRow::part).toList().equals(List.of("home", "home/list", "home/list#1", "home/put", "home/put#1")), "moved and renamed", list(env, "island").parts());
      EditorBrowser.Operation gone = env.browser.deleteSubcommand(admin(), DraftTarget.Kind.COMMAND, "island", "home", "put");
      check(gone.validation().ok() && !yaml(env, "island").contains("island.set"), "and taken out with all that is below it", yaml(env, "island"));
   }

   private static void refusals() throws Exception {
      Env env = env();
      for (Runnable one : List.<Runnable>of(
         () -> env.browser.deleteUsage(admin(), "warp", "#9"),
         () -> env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "warp", "#0", "cooldown", "5s"),
         () -> env.browser.addUsage(admin(), "island", "nowhere", ""),
         () -> env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "warp", "#1", "aliases", List.of("x")))) {
         String said = "";
         try {
            one.run();
         } catch (RuntimeException e) {
            said = String.valueOf(e.getMessage());
         }

         check(!said.isEmpty() && !said.contains("diag."), "refused: " + said);
      }
   }

   private static void tried() throws Exception {
      Env env = env();
      check(tries(env, "warp", "/warp shop", DryRun.State.PASS, "/warp <place>"), "the way that takes the line is the one that runs", text(trace(env, "warp", "line /warp shop")));
      check(tries(env, "warp", "/warp shop Alex", DryRun.State.UNKNOWN, "warp.others"), "with its own permission", text(trace(env, "warp", "line /warp shop Alex")));
      DryRun.Trace others = trace(env, "warp", "permission warp.others line /warp shop Alex");
      check(others.match() == DryRun.State.PASS && text(others).contains("2. connect") && text(others).contains("/warp <place> <who>"), "and says which one it is", text(others));
      check(tries(env, "warp", "/warp mine", DryRun.State.FAIL, "mine"), "a word that is none of them", text(trace(env, "warp", "line /warp mine")));
      check(tries(env, "island", "/island h", DryRun.State.PASS, "home"), "an alias of a subcommand", text(trace(env, "island", "line /island h")));
      DryRun.Trace deep = trace(env, "island", "permission island.set line /island home set base 2");
      check(deep.match() == DryRun.State.PASS && text(deep).contains("base 2"), "a way to type a subcommand of a subcommand", text(deep));
      check(tries(env, "island", "/island home set base 4", DryRun.State.FAIL, "4"), "a number outside its range");
      DryRun.Trace kit = trace(env, "kit", "server lobby line /kit");
      check(kit.match() == DryRun.State.PASS && text(kit).contains("food x1") && text(kit).contains("15") && text(kit).contains("3"), "values nobody typed, the question before and the wait", text(kit));
      DryRun.Trace refused = trace(env, "kit", "server arena line /kit tools 3");
      check(refused.match() == DryRun.State.FAIL && text(refused).contains("only in the lobby"), "a condition that is not met, and what is said then", text(refused));
      check(trace(env, "kit", "line /kit").match() == DryRun.State.UNKNOWN, "without a server it cannot tell", text(trace(env, "kit", "line /kit")));
      check(text(trace(env, "kit", "server lobby line /kit food 99")).contains("99"), "what does not fit is named");
      for (String line : List.of("online", "find Alex", "msg Alex hello there", "r hello", "alerts")) {
         DryRun.Trace trace = trace(env, line.split(" ")[0], "player Steve server lobby line /" + line);
         check(trace.match() == DryRun.State.PASS && trace.lines().size() > 1 && !text(trace).contains("preview."), "/" + line + ": " + trace.lines().get(trace.lines().size() - 1).text(), text(trace));
      }

      check(trace(env, "plugins", "permission see.plugins line /plugins").match() == DryRun.State.PASS && trace(env, "plugins", "line /plugins").match() == DryRun.State.UNKNOWN, "a blocked command: who may use it");
      DryRun.Trace hidden = trace(env, "plugins", "permission none line /plugins");
      check(hidden.match() == DryRun.State.FAIL && text(hidden).contains("does not exist"), "and who may not", text(hidden));
   }

   private static void previews() throws Exception {
      Env env = env();
      EditorBrowser.FlowMapView map = (EditorBrowser.FlowMapView)env.browser.flowMap(admin(), DraftTarget.Kind.COMMAND, "warp");
      List<String> stages = map.flow().stages().stream().map(stage -> stage.kind() + " " + stage.items()).toList();
      check(stages.size() == 7 && stages.get(0).equals("PLAYER [/warp]") && stages.get(2).equals("PLAYER [/warp [place:choice(shop,arena)]]") && stages.get(5).equals("CHECK [cooldown 10s]"), "the map of a command has each way with what it does", stages);
      List<String> below = ((EditorBrowser.FlowMapView)env.browser.flowMap(admin(), DraftTarget.Kind.COMMAND, "island")).flow().stages().stream().map(stage -> stage.kind() + " " + stage.items()).toList();
      check(below.size() == 6 && below.get(2).equals("PLAYER [/island home set [name:word]]"), "and what is below it; what does nothing itself is left out", below);
      env.browser.setCommandField(admin(), DraftTarget.Kind.COMMAND, "island", "home", "cooldown", "5s");
      List<String> lines = ((EditorBrowser.FlowView)env.browser.flow(admin())).preview().render();
      check(lines.stream().anyMatch(line -> line.contains("Typed as /island home set <name> <slot>")) && lines.stream().noneMatch(line -> line.contains("no action")), "the preview of a draft as well", lines);
   }

   private static boolean tries(Env env, String name, String line, DryRun.State state, String says) {
      DryRun.Trace trace = trace(env, name, "line " + line);
      return trace.match() == state && text(trace).contains(says);
   }

   private static final String SHORT = """
      # what players use most
      commands:
        # to the lobby
        lobby:
          type: server
          command: /lobby
          server: [lobby-1, lobby-2] # both of them
          pick: fewest
          # said there
          message: |
            <green>Welcome back.
            Have fun!
          aliases: [hub, l]
          cooldown: 5s
        shop: {type: server, command: /shop, server: shop}
        goto:
          command: "/goto [place:word]"
          type: server
          server: "%place%"
          message: there
        rules:
          type: message_self
          message: "<gray>Be nice, %player_name%"
          command: /rules
          subcommands:
            all:
              type: broadcast
              command: /all
              view_permission: see.rules
              message: everybody
        msg:
          type: message_other_player
          command: "/msg [otherPlayer:player] [text:greedy_string]"
          message: "%text%"
          sent: "you: %text%"
        h:
          type: alias
          command: "/h [home:word?]"
          runs: /home %home%
        v:
          type: alias
          command: /v
          runs: velocity info
        restart:
          type: console_command
          command: /restart
          to-run:
            1:
              executes-on: console
              runs-on: velocity
              command: alert Restart
            2:
              executes-on: player
              runs-on: backend
              command: /stop
            3: {executes-on: player, runs-on: velocity, command: server lobby}
        alerts:
          type: toggle
          command: /alerts
          variable: alerts
          starts_on: true
          message_on: "yes: you will"
          message_off: "no"
        actions:
          type: sequence
          command: /actions
          actions: [{type: message, message: x}]
        find: {type: find, command: "/find [who:player]", message: "%found_server%"}
      """;

   private static EditorBrowser.FullFormView full(Env env, String name, String part) throws Exception {
      return env.browser.fullForm(admin(), name, part, one -> one.equals("velocity"));
   }

   /** Turned, put into the draft and read again. */
   private static Section turned(Env env, String name, String part, String... notes) throws Exception {
      EditorBrowser.FullFormView view = full(env, name, part);
      if (view.turned() == null) {
         check(false, "/" + name + " " + part + " can be turned");
         return null;
      }

      String before = view.source().yaml(), after = view.turned().yaml();
      String shownBefore = String.join("\n", view.turned().lines().stream().filter(line -> line.sign() != '+').map(line -> line.text()).toList());
      check(shownBefore.equals(before) && view.turned().lines().stream().filter(line -> line.sign() == ' ').allMatch(line -> before.contains(line.text())), "the lines that are shown are those of the file", view.turned().lines());
      check(view.turned().notes().stream().map(note -> note.key().replace("diag.fullForm.", "")).toList().equals(List.of(notes)), "what is different is said", view.turned().notes());
      EditorBrowser.Operation put = env.browser.editSource(admin(), DraftTarget.Kind.COMMAND, name, after, view.source().stamp());
      Section command = DraftDocuments.load(yaml(env, name)).getSection("commands." + name);
      for (String child : part.isEmpty() ? List.<String>of() : List.of(part.split("/"))) command = command.getSection("subcommands." + child);
      check(put.validation().ok() && put.validation().warnings() == 0 && !command.contains("type") && command.get("actions") instanceof List<?>, "/" + name + " " + part + " as actions is accepted without a word", put.validation() + "\n" + after);
      env.service.sessions().find(admin().id()).ifPresent(draft -> env.browser.discard(admin(), draft));
      return command;
   }

   private static String flat(Object value) {
      return String.valueOf(value).replace("\n", "|");
   }

   private static void fullForm() throws Exception {
      Env env = env(SHORT, "triggers: {}\n");
      Section lobby = turned(env, "lobby", "", "alreadyThere");
      check(flat(lobby.get("actions")).equals("[{type=connect, server=[lobby-1, lobby-2], pick=fewest}, {type=message, message=<green>Welcome back.|Have fun!|, if=[{server=[lobby-1, lobby-2]}]}]"), "a server shortcut", lobby.get("actions"));
      check(flat(lobby.get("on_failure")).equals("[{type=message, message=<red>%failure_reason%}]") && !lobby.contains("server") && !lobby.contains("pick") && !lobby.contains("message") && lobby.get("cooldown").equals("5s") && lobby.get("aliases").equals(List.of("hub", "l")), "why it failed is still said, and the rest stays", lobby);
      String text = full(env, "lobby", "").turned().yaml();
      check(text.contains("  # to the lobby\n") && text.contains("    # said there\n") && text.indexOf("actions:") > text.indexOf("command: /lobby") && text.indexOf("actions:") < text.indexOf("aliases:"), "comments stay, and the actions stand where its own fields stood", text);
      check(full(env, "shop", "").turned() == null, "one that is written on a single line is left to a text editor");
      Section there = turned(env, "goto", "", "saidAnyway", "alreadyThere");
      check(flat(there.get("actions")).equals("[{type=connect, server=%place%}, {type=message, message=there}]"), "a server that is typed", there.get("actions"));
      Section rules = turned(env, "rules", "");
      check(flat(rules.get("actions")).equals("[{type=message, message=<gray>Be nice, %player_name%}]") && "broadcast".equals(rules.get("subcommands.all.type")), "a reply; its subcommand stays as it is", rules);
      Section all = turned(env, "rules", "all");
      check(flat(all.get("actions")).equals("[{type=broadcast, message=everybody, view_permission=see.rules}]"), "the subcommand alone", all.get("actions"));
      Section msg = turned(env, "msg", "", "sentAnyway", "noReply");
      check(flat(msg.get("actions")).equals("[{type=message, message=%text%, to=%otherPlayer%}, {type=message, message=you: %text%}]"), "a private message", msg.get("actions"));
      check(flat(turned(env, "h", "", "runsOnServer").get("actions")).equals("[{type=player_command, command=/home %home%, runs-on=backend}]"), "an alias of a command of the server");
      check(flat(turned(env, "v", "", "runsOnProxy").get("actions")).equals("[{type=player_command, command=velocity info}]"), "and of one of the proxy");
      Section restart = turned(env, "restart", "", "oneAfterAnother");
      check(flat(restart.get("actions")).equals("[{type=console_command, command=alert Restart}, {type=player_command, command=/stop, runs-on=backend}, {type=player_command, command=server lobby}]") && !restart.contains("to-run"), "console steps", restart.get("actions"));
      Section alerts = turned(env, "alerts", "");
      check(flat(alerts.get("actions")).equals("[{type=choose, branches=[{if=[{var=alerts = off}], actions=[{type=set_var, name=alerts, value=on}, {type=message, message=yes: you will}]}], else=[{type=set_var, name=alerts, value=off}, {type=message, message=no}]}]"), "on and off, with a branch for each", alerts.get("actions"));
      check(full(env, "actions", "").turned() == null && full(env, "find", "").turned() == null, "what is a list already, or more than one, is not turned");
      java.util.function.BiPredicate<String, String> offered = (name, part) -> ((EditorBrowser.CommandForm)env.browser.commandForm(admin(), name, part)).capabilities().contains("full_form");
      check(offered.test("lobby", "") && offered.test("rules", "all") && !offered.test("actions", "") && !offered.test("find", ""), "and it is offered only where it can be done");
      check(yaml(env, "lobby").contains("type: server"), "nothing of this is in a file");
   }

   private static void calls() throws Exception {
      Problems problems = new Problems();
      java.util.function.BiFunction<String, String, List<String>> warned = (commands, triggers) -> {
         try {
            Env env = env("commands:\n" + commands, "triggers:\n" + triggers);
            return DraftValidator.parseLoaded(env.context.get()).problems().entries().stream().filter(one -> one.level() == Problems.Level.WARN).map(one -> one.toString()).toList();
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      String gift = "  gift:\n    command: /gift\n    actions:\n      - type: random\n        branches:\n          - actions: [{type: run_trigger, trigger: %s}]\n";
      String here = "  there:\n    on: %s\n    enabled: %s\n    actions: [{type: message, message: x}]\n";
      check(warned.apply(gift.formatted("there"), here.formatted("chain", "true")).isEmpty(), "a trigger that only a command starts is fine", warned.apply(gift.formatted("there"), here.formatted("chain", "true")));
      List<String> none = warned.apply(gift.formatted("nowhere"), here.formatted("join", "true"));
      check(none.size() == 1 && none.get(0).contains("nowhere") && none.get(0).contains("does not exist"), "one that does not exist is said, also from inside a branch", none);
      List<String> off = warned.apply(gift.formatted("there"), here.formatted("chain", "false")), deaf = warned.apply(gift.formatted("there"), here.formatted("join", "true"));
      check(off.size() == 1 && off.get(0).contains("is disabled") && deaf.size() == 1 && deaf.get(0).contains("does not listen"), "so is one that is off, and one that does not listen", off + " " + deaf);
      String inside = "  a:\n    command: /a\n    actions: [{type: message, message: x}]\n    subcommands:\n      b:\n        command: /b\n        actions: [{type: run_random, triggers: [there, nowhere]}]\n";
      check(warned.apply(inside, here.formatted("chain", "true")).size() == 1, "and what a subcommand starts");
   }

   private static void web() throws Exception {
      Env env = env();
      EditorActor actor = admin();
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      actors.put(actor.id(), actor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(env.browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      try {
         HttpClient client = HttpClient.newHttpClient();
         HttpResponse<String> redeem = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/api/session/redeem"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(actor.id()) + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
         String csrf = json(redeem.body()).getAsJsonObject().get("csrfToken").getAsString();
         String cookie = redeem.headers().firstValue("set-cookie").orElse("").split(";")[0];
         java.util.function.BiFunction<String, String, HttpResponse<String>> ask = (path, body) -> {
            try {
               HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path)).header("X-CSRF-Token", csrf).header("Cookie", cookie);
               request = body == null ? request.GET() : request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
               return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         };
         JsonObject parts = json(ask.apply("/api/commands/warp/parts", null).body()).getAsJsonObject().getAsJsonObject("parts");
         check(parts.getAsJsonArray("parts").size() == 2 && parts.getAsJsonArray("argumentTypes").size() > 10, "GET parts", parts);
         check(parts.get("ways").getAsBoolean() && parts.getAsJsonObject("own").get("list").getAsBoolean() && parts.getAsJsonArray("parts").get(0).getAsJsonObject().get("list").getAsBoolean(), "what has a list of actions says so", parts);
         JsonObject hidden = json(ask.apply("/api/commands/plugins/parts", null).body()).getAsJsonObject().getAsJsonObject("parts");
         check(!hidden.get("ways").getAsBoolean() && !hidden.getAsJsonObject("own").get("list").getAsBoolean(), "a blocked command has neither ways nor actions", hidden);
         JsonObject turned = json(ask.apply("/api/commands/kit/full", null).body()).getAsJsonObject();
         check(turned.get("yaml").getAsString().contains("actions:") && turned.getAsJsonArray("lines").size() > 5 && turned.getAsJsonArray("notes").isEmpty(), "GET full", turned);
         check(ask.apply("/api/commands/kit/yaml", new com.google.gson.Gson().toJson(Map.of("yaml", turned.get("yaml").getAsString(), "stamp", turned.get("stamp").getAsString()))).statusCode() == 200 && yaml(env, "kit").contains("- type: message"), "and it is taken as typed YAML is");
         env.service.sessions().find(admin().id()).ifPresent(draft -> env.browser.discard(admin(), draft));
         check(ask.apply("/api/commands/plugins/full", null).statusCode() == 422 && ask.apply("/api/commands/none/full", null).statusCode() == 404 && ask.apply("/api/triggers/none/full", null).statusCode() == 404, "what cannot be turned, and what is not there");
         check(ask.apply("/api/commands/none/parts", null).statusCode() == 404, "of a command that is not there");
         check(ask.apply("/api/commands/warp/form?part=%232", null).body().contains("warp.others"), "GET form of one part");
         check(ask.apply("/api/commands/warp/form?part=%239", null).statusCode() == 404, "of a part that is not there");
         HttpResponse<String> added = ask.apply("/api/commands/warp/usages", "{\"op\":\"add\",\"arguments\":\"[n:number]\"}");
         check(added.statusCode() == 200, "POST usages: add", added.body());
         HttpResponse<String> action = ask.apply("/api/commands/warp/actions", "{\"op\":\"add\",\"part\":\"#3\",\"type\":\"message\",\"fields\":{\"message\":\"n\"}}");
         check(action.statusCode() == 200, "an action of that way", action.body());
         check(ask.apply("/api/commands/warp/actions?part=%233", null).body().contains("\"message\""), "read again");
         HttpResponse<String> field = ask.apply("/api/commands/warp/field", "{\"part\":\"#3\",\"field\":\"permission\",\"value\":\"warp.number\"}");
         check(field.statusCode() == 200 && yaml(env, "warp").contains("warp.number"), "a field of it", field.body());
         check(ask.apply("/api/commands/warp/usages", "{\"op\":\"move\",\"part\":\"#3\",\"delta\":-2}").statusCode() == 200 && row(env, "warp", "#1").line().equals("/warp <n>"), "move");
         check(ask.apply("/api/commands/warp/usages", "{\"op\":\"copy\",\"part\":\"#1\"}").statusCode() == 200 && list(env, "warp").parts().size() == 4, "copy");
         check(ask.apply("/api/commands/warp/usages", "{\"op\":\"remove\",\"part\":\"#1\"}").statusCode() == 200 && list(env, "warp").parts().size() == 3, "remove");
         check(ask.apply("/api/commands/warp/usages", "{\"op\":\"remove\",\"part\":\"#7\"}").statusCode() / 100 == 4 && ask.apply("/api/commands/warp/usages", "{\"op\":\"what\"}").statusCode() == 400 && ask.apply("/api/commands/warp/usages", null).statusCode() == 405, "and what is refused");
      } finally {
         server.stop();
      }
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private record Env(EditorService service, EditorBrowser browser, java.util.function.Supplier<DraftValidator.Context> context) {
   }

   private static Env env() throws Exception {
      return env(COMMANDS, "triggers: {}\n");
   }

   private static Env env(String commands, String triggers) throws Exception {
      Path dir = Files.createTempDirectory("vc-parts-");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/shop.yml"), commands, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/none.yml"), triggers, StandardCharsets.UTF_8);
      EditorService service = new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      Runtime.getRuntime().addShutdownHook(new Thread(() -> {
         try (Stream<Path> files = Files.walk(dir)) {
            files.sorted(Comparator.reverseOrder()).forEach(file -> file.toFile().delete());
         } catch (Exception ignored) {
            // a folder of the system's own
         }
      }));
      return new Env(service, new EditorBrowser(service, () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }), () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      });
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile)
            .filter(path -> path.getFileName().toString().endsWith(".yml"))
            .sorted(Comparator.comparing(path -> path.getFileName().toString()))
            .toList()) {
            result.add(source(dir, file));
         }
      }
      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   /** The trace of a saved command for the facts typed as in chat. */
   private static DryRun.Trace trace(Env env, String name, String facts) {
      DryRunInput.Result input = DryRunInput.parse(facts);
      if (!input.ok()) {
         throw new IllegalArgumentException(input.problems().toString());
      }
      EditorBrowser.View view = env.browser.dryRunSaved(admin(), DraftTarget.Kind.COMMAND, name, input.context());
      if (!(view instanceof EditorBrowser.DryRunView dry)) {
         throw new IllegalStateException("no trace for " + name + ": " + view);
      }
      return dry.trace();
   }

   private static String text(DryRun.Trace trace) {
      return String.join("\n", trace.render()) + "\n" + String.join("\n", trace.notes());
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static EditorActor admin() {
      return new Actor(new UUID(0L, 0L), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   }


   private static JsonElement json(String text) {
      return JsonParser.parseString(text);
   }

   private interface Body {
      void run() throws Exception;
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         failed++;
      }
   }

   private static void check(boolean ok, String name) {
      check(ok, name, null);
   }

   private static void check(boolean ok, String name, Object found) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name + (ok || found == null ? "" : "\n          found: " + found));
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }
}
