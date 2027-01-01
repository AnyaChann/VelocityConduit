import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.DialogAction;
import com.bachcter.velocityconduit.actions.ExecutionContext;
import com.bachcter.velocityconduit.actions.LiveDefinitions;
import com.bachcter.velocityconduit.actions.LiveScreens;
import com.bachcter.velocityconduit.actions.MenuAction;
import com.bachcter.velocityconduit.actions.SidebarAction;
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
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.game.GameTable;
import com.bachcter.velocityconduit.game.ItemLook;
import com.bachcter.velocityconduit.game.MenuLook;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.server.ServerInfo;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import io.netty.channel.ChannelHandler;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M43f, what VelocityConduit puts on the screen itself: menus, dialogs, sidebars and books. How they are read, edited, tried and
 * shown, who is away, and what a pretend game is told by them.
 */
public class M43ScreensCheck {
   private static int passed;
   private static int failed;
   private static final DraftTarget.Kind COMMAND = DraftTarget.Kind.COMMAND;

   private static final String COMMANDS = """
      commands:
        servers:
          command: /servers
          actions:
            - type: menu
              title: "Where to?"
              items:
                - slot: 12
                  item: diamond_sword
                  name: Survival
                  actions:
                    - {type: connect, server: survival}
                - slot: 14
                  item: [copper_golem_statue, stone]
                  if: [{permission: network.vip}]
                  close: false
                  actions:
                    - {type: message, message: "you clicked %click%"}
                - {slot: border, item: black_stained_glass_pane, name: " "}
              on_close:
                - {type: message, message: "until next time"}
        report:
          command: /report
          actions:
            - type: dialog
              title: Report
              parts:
                - text: What happened?
                - field: what
                - button: Send
                  actions:
                    - {type: message, message: "got %what%"}
                    - {type: book, text: ["one", "---", "two"]}
        side:
          command: /side
          actions:
            - {type: sidebar, title: NET, lines: ["a", "b"]}
            - {type: clear_sidebar}
            - {type: close_menu}
      """;
   private static final String TRIGGERS = """
      triggers:
        gone:
          on: afk
          after: 10m
          actions:
            - {type: message, message: "away for %afk_for%"}
      """;

   public static void main(String[] args) throws Exception {
      section("the table of the game's versions", M43ScreensCheck::table);
      section("a menu as it is written", M43ScreensCheck::menus);
      section("dialogs, sidebars and books as they are written", M43ScreensCheck::others);
      section("what costs nothing where it is not used", M43ScreensCheck::costs);
      section("in the editor", M43ScreensCheck::edited);
      section("the actions of an item that is only being made", M43ScreensCheck::loose);
      section("the examples of the creator", M43ScreensCheck::examples);
      section("a dry run and show me", M43ScreensCheck::tried);
      section("away and back", M43ScreensCheck::away);
      for (int protocol : new int[] {47, 340, 404, 765, 772}) {
         section("a pretend game, protocol " + protocol, () -> game(protocol));
      }
      section("a screen that waits for the arrival", M43ScreensCheck::waiting);
      section("a sidebar whose file was read again", M43ScreensCheck::rewritten);
      section("a thousand sidebars", M43ScreensCheck::many);
      System.out.println("\nM43 screens check: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- the table

   private static void table() {
      check(GameTable.versions().first() <= 47 && GameTable.versions().last() >= 772, "from 1.8 to the newest", GameTable.versions());
      List<String> missing = new ArrayList<>();
      for (int version : GameTable.versions()) {
         GameTable table = GameTable.of(version);
         for (GameTable.Packet packet : List.of(GameTable.Packet.OPEN_WINDOW, GameTable.Packet.SET_SLOT, GameTable.Packet.CLOSE_WINDOW, GameTable.Packet.CLICK, GameTable.Packet.CLOSED,
            GameTable.Packet.OBJECTIVE, GameTable.Packet.SCORE, GameTable.Packet.DISPLAY, GameTable.Packet.MOVE, GameTable.Packet.LOOK, GameTable.Packet.HEALTH)) {
            if (!table.has(packet)) {
               missing.add(version + " " + packet);
            }
         }
         for (String item : List.of("stone", "diamond_sword", "chest", "compass", "written_book")) {
            if (table.item(item) == null) {
               missing.add(version + " " + item);
            }
         }
      }
      check(missing.isEmpty(), "every version has what a menu and a sidebar need", missing);
      check(GameTable.of(1) == null, "a version nobody knows has no table");
      check(GameTable.everyItem().size() > 1_300 && GameTable.everyItem().contains("copper_golem_statue"), "every item of every version", GameTable.everyItem().size());
      check(GameTable.of(47).item("copper_golem_statue") == null && GameTable.of(773) != null && GameTable.of(773).item("copper_golem_statue") != null, "an item is known from its version on");
      check(GameTable.versionNames().keySet().equals(GameTable.versions()), "each version has a name", GameTable.versionNames());
      Map<String, GameTable.Span> spans = GameTable.itemSpans();
      check(spans.get("stone").equals(new GameTable.Span(47, 0)) && spans.get("copper_golem_statue").from() == 773 && spans.get("short_grass").equals(new GameTable.Span(47, 0)) && !spans.containsKey("grass"),
         "since when there is an item, by its newest name", spans.get("short_grass"));
      List<String> gone = spans.entrySet().stream().filter(one -> one.getValue().until() > 0).map(one -> one.getKey() + " " + one.getValue()).toList();
      check(spans.size() > 1_400 && gone.size() < 10, "nearly nothing is ever taken out", gone);
      check(fixture("game-items.json", com.bachcter.velocityconduit.web.GameItems.page()), "tools/check/fixtures/game-items.json has the same items (rerun with VC_UPDATE_FIXTURES=1 to refresh it)");
      check(GameTable.of(47).item("light_blue_stained_glass_pane").damage() == 3, "an old game gets the old number with it", GameTable.of(47).item("light_blue_stained_glass_pane"));
   }

   /** What the mock server of the page gives out. */
   private static boolean fixture(String name, Object now) {
      try {
         Path file = Path.of("tools/check/fixtures", name);
         String text = new com.google.gson.GsonBuilder().disableHtmlEscaping().create().toJson(now) + "\n";
         if ("1".equals(System.getenv("VC_UPDATE_FIXTURES"))) {
            Files.writeString(file, text, StandardCharsets.UTF_8);
         }
         return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n").equals(text);
      } catch (java.io.IOException e) {
         return false;
      }
   }

   // ---- as written

   private static Problems problems;

   private static ActionSequence read(String action) throws Exception {
      return triggers("t:\n  on: server_switch\n  actions:\n" + action.indent(4)).all().iterator().next().lists().get(0);
   }

   private static TriggerSet triggers(String yaml) throws Exception {
      YamlDocument document = DraftDocuments.load("triggers:\n" + yaml.indent(2));
      problems = new Problems();
      return TriggerFactory.parse(List.of(new ConfigManager.Source("t.yml", document.getSection("triggers"))), problems, ChainSettings.DEFAULTS);
   }

   private static String said() {
      return problems.entries().stream().map(entry -> entry.level() + " " + entry.message()).toList().toString();
   }

   private static void says(String name, String action, String level, String words) throws Exception {
      try {
         triggers("t:\n  on: server_switch\n  actions:\n" + action.indent(4));
      } catch (RuntimeException e) {
         check(false, name, e);
         return;
      }
      check(said().contains(words) && problems.entries().stream().anyMatch(entry -> entry.level().toString().equals(level) && entry.message().contains(words)), name, said());
   }

   private static void menus() throws Exception {
      MenuAction menu = (MenuAction)read("""
         - type: menu
           title: Where to?
           items:
             - {slot: 1, item: stone}
             - {slot: "10-12, 14", item: "minecraft:Diamond Sword, stone", amount: "%player_ping%", glint: true, click: right, close: false, model: 7, head: Notch}
             - {slot: border, item: glass}
             - {slot: rest, item: air}
         """).steps().get(0).action();
      check(problems.entries().isEmpty(), "nothing to say about it", said());
      List<MenuAction.Item> items = menu.items();
      check(items.get(0).slots().equals(List.of(0)) && items.get(1).slots().equals(List.of(9, 10, 11, 13)), "places count from 1 at the top left", items.get(1).slots());
      check(items.get(2).slots().size() == 20 && items.get(2).fills() && items.get(3).slots().size() == 27, "the border of three rows, and the rest", items.get(2).slots());
      check(items.get(1).names().equals(List.of("diamond_sword", "stone")) && items.get(1).click() == MenuLook.Click.RIGHT && !items.get(1).close() && items.get(0).close(), "what else an item says", items.get(1));

      String menuWith = "- type: menu\n  title: a\n  items:\n    - ";
      says("no such place", menuWith + "{slot: 0, item: stone}", "ERROR", "is not a place in a menu");
      says("a place below the last row", menuWith + "{slot: 30, item: stone}", "WARN", "slot 30 is outside this menu");
      says("no place at all", menuWith + "{item: stone}", "ERROR", "slot");
      says("no item", menuWith + "{slot: 1}", "ERROR", "item");
      says("an item of no version", menuWith + "{slot: 1, item: diamond_swrd}", "WARN", "diamond_sword");
      says("too many of it", menuWith + "{slot: 1, item: stone, amount: 100}", "ERROR", "from 1 to 99");
      says("a click there is not", menuWith + "{slot: 1, item: stone, click: middle}", "ERROR", "any, left, right, shift");
      says("a key it does not know", menuWith + "{slot: 1, item: stone, lore: x}", "WARN", "lore");
      says("no items", "- {type: menu, title: a}", "ERROR", "items");
      says("too many rows", "- {type: menu, title: a, rows: 7, items: [{slot: 1, item: stone}]}", "ERROR", "rows");
      says("read again too often", "- {type: menu, title: a, refresh: 1ms, items: [{slot: 1, item: stone}]}", "ERROR", "refresh");
      triggers("t:\n  on: schedule\n  every: 1h\n  scope: proxy\n  actions:\n    - {type: menu, title: a, items: [{slot: 1, item: stone}]}\n");
      check(problems.hasErrors(), "nobody is there to click when nobody started it", said());
   }

   private static void others() throws Exception {
      DialogAction dialog = (DialogAction)read("""
         - type: dialog
           title: Tell us
           parts:
             - {field: what, label: What?, long: 40, lines: 3}
             - {switch: loud, on: true}
             - {range: stars, from: 1, to: 5}
             - {choice: where, options: {a: Lobby, b: Survival}, start: b}
             - {choice: colour, options: ["<red>Red", Blue]}
             - {button: Send, tip: now, actions: [{type: message, message: "%what% %loud% %stars% %where% %colour%"}]}
         """).steps().get(0).action();
      check(problems.entries().isEmpty(), "a button's actions know every field", said());
      check(dialog.pieces().get(1).start().equals("true") && dialog.pieces().get(3).start().equals("b") && dialog.pieces().get(4).options().keySet().equals(new java.util.LinkedHashSet<>(List.of("Red", "Blue"))),
         "what the fields begin with", dialog.pieces());

      String with = "- type: dialog\n  title: a\n  parts:\n    - {button: b}\n    - ";
      says("a name with a space", with + "{field: a b}", "ERROR", "cannot be a field's name");
      says("a name that is taken", with + "{field: trigger}", "ERROR", "fills itself");
      says("the same name twice", with + "{field: x}\n    - {switch: X}", "ERROR", "two fields");
      says("none of the kinds", with + "{buton: x}", "ERROR", "button");
      says("a range that goes down", with + "{range: x, from: 5, to: 1}", "ERROR", "from a smaller to a larger");
      says("nothing to choose", with + "{choice: x}", "ERROR", "options");
      says("a start that is no option", with + "{choice: x, options: [a, b], start: c}", "WARN", "not one of the options");
      says("fields without a button", "- {type: dialog, title: a, parts: [{field: x}]}", "WARN", "no button");
      says("too many lines", "- {type: sidebar, title: a, lines: [1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16]}", "WARN", "at most 15 lines");
      says("a sidebar without lines", "- {type: sidebar, title: a}", "ERROR", "lines");
      read("- {type: book, text: [a, '---', b]}");
      check(problems.entries().isEmpty(), "a book of two pages", said());
      triggers("t:\n  on: afk\n  after: 100ms\n  actions: [{type: message, message: a}]\n");
      check(problems.hasErrors() && said().contains("at least 1s"), "away after less than a second", said());
      for (String good : List.of("afk: \"> 10m\"", "afk: true", "world: nether", "world: [the_end, my_world]", "game_mode: creative", "game_mode: [survival, adventure]", "health: \"< 6\"")) {
         triggers("t:\n  on: server_switch\n  conditions: [{" + good + "}]\n  actions: [{type: message, message: a}]\n");
         check(problems.entries().isEmpty() && problems.readsGame(), "condition " + good, said());
      }
      for (String bad : List.of("game_mode: creatve", "health: full", "afk: sometimes")) {
         triggers("t:\n  on: server_switch\n  conditions: [{" + bad + "}]\n  actions: [{type: message, message: a}]\n");
         check(problems.hasErrors(), "refused: " + bad, said());
      }
   }

   private static void costs() throws Exception {
      for (String[] one : new String[][] {
         {"no", "- {type: message, message: a}"}, {"no", "- {type: menu, title: a, items: [{slot: 1, item: stone}]}"}, {"yes", "- {type: sidebar, title: a, lines: [b]}"},
         {"yes", "- {type: menu, title: a, if-busy: skip, items: [{slot: 1, item: stone}]}"}, {"yes", "- {type: sidebar, title: a, lines: [b], if-busy: skip}"}, {"no", "- {type: book, text: a}"}
      }) {
         read(one[1]);
         check(problems.readsGame() == one[0].equals("yes"), "reads along from the start: " + one[0] + ", " + one[1], said());
      }
      triggers("t:\n  on: afk\n  actions: [{type: message, message: a}]\n");
      check(problems.readsGame(), "and for the event 'afk'");
      for (boolean on : new boolean[] {true, false}) {
         YamlDocument document = DraftDocuments.load("commands:\n  a:\n    enabled: " + on + "\n    command: /a\n    actions: [{type: sidebar, title: a, lines: [b]}]\n");
         Problems found = new Problems();
         int loaded = CommandsManager.parseCommands(List.of(new ConfigManager.Source("c.yml", document.getSection("commands"))), found).commands().size();
         check(loaded == (on ? 1 : 0) && !found.hasErrors() && found.readsGame() == on && found.usesGame() == on, "a command that is " + (on ? "on" : "off") + " decides that " + on);
      }
   }

   // ---- the editor

   private static EditorBrowser.ActionRow row(Env env, String name) {
      return ((EditorBrowser.ActionList)env.browser.actionList(admin(), COMMAND, name)).entries().get(0);
   }

   private static String yaml(Env env, String name) throws Exception {
      return env.browser.source(admin(), COMMAND, name).yaml();
   }

   private static void edited() throws Exception {
      Env env = env();
      EditorBrowser.ActionRow menu = row(env, "servers");
      List<String> paths = menu.parts().stream().map(EditorBrowser.RowPart::path).toList();
      check(paths.containsAll(List.of("items.1.actions", "items.2.actions", "on_close")), "the lists of a menu", paths);
      check(menu.pieces().get("items") instanceof List<?> items && items.size() == 3, "its items go to the page as they are", menu.pieces());
      EditorBrowser.Operation added = env.browser.addAction(admin(), COMMAND, "servers", "actions.1.items.2.actions", "message", Map.of("message", "more"));
      check(!added.validation().problems().hasErrors() && yaml(env, "servers").contains("more"), "an action is added to an item", added.validation().problems().entries());
      env.browser.addAction(admin(), COMMAND, "servers", "actions.1.items.3.actions", "message", Map.of("message", "of the border"));
      check(yaml(env, "servers").contains("of the border"), "also to one that had none", yaml(env, "servers"));
      env.browser.editAction(admin(), COMMAND, "servers", "actions", 0, null, Map.of("items", List.of(Map.of("slot", 5, "item", "stone", "name", "only one"))));
      check(((List<?>)row(env, "servers").pieces().get("items")).size() == 1 && yaml(env, "servers").contains("only one") && yaml(env, "servers").contains("until next time"), "all items at once", yaml(env, "servers"));
      env = env();
      env.browser.addAction(admin(), COMMAND, "report", "actions.1.parts.3.actions", "message", Map.of("message", "thanks"));
      check(row(env, "report").parts().get(0).rows().size() == 3, "an action is added to a button", row(env, "report").parts());
   }

   /** POST /api/actions/loose: nothing is in a draft yet, the list comes with the question and goes back changed. */
   private static void loose() throws Exception {
      Env env = env();
      EditorActor actor = admin();
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>(Map.of(actor.id(), actor));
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
         String csrf = JsonParser.parseString(redeem.body()).getAsJsonObject().get("csrfToken").getAsString();
         String cookie = redeem.headers().firstValue("set-cookie").orElse("").split(";")[0];
         java.util.function.Function<String, HttpResponse<String>> ask = body -> {
            try {
               return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/api/actions/loose")).header("X-CSRF-Token", csrf).header("Cookie", cookie)
                  .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         };
         JsonObject none = JsonParser.parseString(ask.apply("{\"kind\":\"commands\",\"list\":[]}").body()).getAsJsonObject();
         JsonObject actions = none.getAsJsonObject("actions");
         check(none.getAsJsonArray("list").isEmpty() && actions.getAsJsonArray("items").isEmpty() && actions.getAsJsonObject("schemas").has("menu") && actions.getAsJsonArray("types").toString().contains("\"message\""),
            "a list that is still empty says what may stand in it", none.keySet());
         JsonArray list = new JsonArray();
         for (String one : new String[]{"{\"op\":\"add\",\"slot\":\"actions\",\"type\":\"message\",\"fields\":{\"message\":\"one\"}", "{\"op\":\"add\",\"slot\":\"actions\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}",
            "{\"op\":\"add\",\"slot\":\"actions\",\"type\":\"choose\",\"fields\":{}", "{\"op\":\"branch\",\"slot\":\"actions\",\"index\":2,\"change\":\"set\",\"branch\":0,\"values\":{\"if\":[{\"server\":\"x\"}]}",
            "{\"op\":\"add\",\"slot\":\"actions.3.branches.1.actions\",\"type\":\"message\",\"fields\":{\"message\":\"in it\"}", "{\"op\":\"move\",\"slot\":\"actions\",\"index\":0,\"delta\":1",
            "{\"op\":\"copy\",\"slot\":\"actions\",\"index\":1", "{\"op\":\"edit\",\"slot\":\"actions\",\"index\":2,\"fields\":{\"message\":\"two\"}", "{\"op\":\"remove\",\"slot\":\"actions\",\"index\":0"}) {
            HttpResponse<String> answer = ask.apply(one + ",\"kind\":\"commands\",\"list\":" + list + "}");
            if (answer.statusCode() != 200) {
               check(false, one, answer.body());
               return;
            }
            list = JsonParser.parseString(answer.body()).getAsJsonObject().getAsJsonArray("list");
         }
         check(list.toString().equals("[{\"type\":\"message\",\"message\":\"one\"},{\"type\":\"message\",\"message\":\"two\"},{\"type\":\"choose\",\"branches\":[{\"if\":[{\"server\":\"x\"}],\"actions\":[{\"type\":\"message\",\"message\":\"in it\"}]}]}]"),
            "added, set, moved, copied, changed and taken away, also inside a branch", list);
         JsonArray rows = JsonParser.parseString(ask.apply("{\"kind\":\"triggers\",\"list\":" + list + "}").body()).getAsJsonObject().getAsJsonObject("actions").getAsJsonArray("items");
         check(rows.size() == 3 && rows.get(2).getAsJsonObject().getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonArray("items").size() == 1, "rows as those of a definition", rows);
         JsonObject menu = JsonParser.parseString(ask.apply("{\"kind\":\"commands\",\"list\":[{\"type\":\"menu\",\"title\":\"x\",\"items\":[{\"slot\":1,\"item\":\"stone\",\"actions\":[{\"type\":\"close_menu\"}]}]}]}").body())
            .getAsJsonObject().getAsJsonObject("actions").getAsJsonArray("items").get(0).getAsJsonObject();
         check(menu.getAsJsonObject("pieces").getAsJsonArray("items").size() == 1 && menu.getAsJsonArray("parts").toString().contains("items.1.actions"), "a menu inside goes to the page with its items", menu);
         check(ask.apply("{\"kind\":\"commands\",\"list\":[],\"op\":\"add\",\"slot\":\"actions\",\"type\":\"nonsense\",\"fields\":{}}").statusCode() / 100 == 4
            && ask.apply("{\"kind\":\"commands\",\"list\":[],\"op\":\"add\",\"slot\":\"actions.4.else\",\"type\":\"message\",\"fields\":{\"message\":\"n\"}}").statusCode() / 100 == 4
            && ask.apply("{\"kind\":\"commands\",\"list\":[],\"op\":\"burn\"}").statusCode() == 400, "what cannot be is refused");
         check(env.browser.currentDraft(actor).isEmpty(), "no draft came of it");
      } finally {
         server.stop();
      }
   }

   /** Every example of the creator (js/screen-starts.js), as web-screens-acceptance.cjs writes them down, is read without a mistake. */
   private static void examples() throws Exception {
      JsonArray all = JsonParser.parseString(Files.readString(Path.of("tools/check/fixtures/screen-examples.json"))).getAsJsonArray();
      check(all.size() == 16, "the examples", all.size());
      Env env = env();
      for (JsonElement one : all) {
         JsonObject fields = one.getAsJsonObject().getAsJsonObject("fields");
         Map<String, Object> given = new com.google.gson.GsonBuilder().setObjectToNumberStrategy(com.google.gson.ToNumberPolicy.LONG_OR_DOUBLE).create().fromJson(fields, new com.google.gson.reflect.TypeToken<LinkedHashMap<String, Object>>() { }.getType());
         EditorBrowser.Operation added = env.browser.addAction(admin(), COMMAND, "side", "actions", one.getAsJsonObject().get("type").getAsString(), given);
         check(added.validation().problems().entries().isEmpty(), one.getAsJsonObject().get("name").getAsString(), added.validation().problems().entries());
      }
   }

   private static void tried() throws Exception {
      Env env = env();
      String servers = text(trace(env, COMMAND, "servers", "permission network.vip line /servers"));
      check(servers.contains("on a click on item 1: Survival") && servers.contains("[PASS] on a click on item 2") && servers.contains("without a click"), "a dry run goes into every item", servers);
      String none = text(trace(env, COMMAND, "servers", "permission none line /servers"));
      check(none.contains("[FAIL] on a click on item 2") && none.contains("on a click on item 1"), "but not into one that is not there", none);
      String report = text(trace(env, COMMAND, "report", "line /report"));
      check(report.contains("on pressing the button 3: Send") && report.contains("2. book"), "and into a button", report);
      ShowPlan plan = env.browser.showing(admin(), COMMAND, "servers", "").plan();
      check(plan.steps().stream().map(ShowPlan.Step::type).toList().equals(List.of("menu")), "show me shows the menu", plan.steps());
      check(plan.leftOut().stream().anyMatch(ShowPlan.LeftOut::pressed), "and says that clicks do nothing there", plan.leftOut());
      check(env.browser.showing(admin(), COMMAND, "side", "").plan().steps().stream().map(ShowPlan.Step::type).toList().contains("sidebar"), "a sidebar as well");
   }

   // ---- away

   @SuppressWarnings("unchecked")
   private static <T> T fake(Class<T> type, java.util.function.BiFunction<String, Object[], Object> answers) {
      return (T)Proxy.newProxyInstance(M43ScreensCheck.class.getClassLoader(), new Class<?>[] {type}, (self, method, args) -> switch (method.getName()) {
         case "hashCode" -> System.identityHashCode(self);
         case "equals" -> self == args[0];
         case "toString" -> type.getSimpleName();
         default -> {
            Object answer = answers.apply(method.getName(), args);
            Class<?> wanted = method.getReturnType();
            yield answer != null ? answer : wanted == boolean.class ? (Object)false : wanted == int.class ? (Object)0 : wanted == long.class ? (Object)0L : wanted == Optional.class ? Optional.empty() : null;
         }
      });
   }

   private static Player player(String name) {
      ServerInfo lobby = new ServerInfo("lobby", new InetSocketAddress("127.0.0.1", 25570));
      ServerConnection there = fake(ServerConnection.class, (method, args) -> method.equals("getServerInfo") ? lobby : null);
      UUID id = UUID.randomUUID();
      return fake(Player.class, (method, args) -> switch (method) {
         case "getUniqueId" -> id;
         case "getUsername" -> name;
         case "isActive" -> true;
         case "getCurrentServer" -> Optional.of(there);
         default -> null;
      });
   }

   private static long ran(TriggerManager manager, String trigger) {
      return manager.history().newest(entry -> entry.trigger().equals(trigger) && entry.outcome() == RunHistory.Outcome.RAN, 1_000).stream().mapToLong(RunHistory.Entry::count).sum();
   }

   private static void away() throws Exception {
      String yaml = """
         gone: {on: afk, after: 10m, actions: [{type: message, message: "%afk_for%"}]}
         long-gone: {on: afk, after: 1h, actions: [{type: message, message: x}]}
         here: {on: back, after: 10m, actions: [{type: message, message: "%afk_for%"}]}
         """;
      TriggerSet set = triggers(yaml);
      check(problems.entries().isEmpty(), "nothing to say about it", said());
      Path file = Files.createTempFile("vc-screens-", ".json");
      Files.delete(file);
      ActionSequence.Scheduler now = (delay, task) -> task.run();
      TriggerManager manager = new TriggerManager(JsonStateStore.open(file, now, (message, error) -> { }), (message, error) -> {
         throw new IllegalStateException(message, error);
      }, now, new AtomicLong(1_800_000_000_000L)::get, RegistrySet.builtIns().build());
      manager.apply(set);
      Player one = player("One");
      Map<Player, Long> idle = new LinkedHashMap<>();
      long minute = 60_000L;
      java.util.function.LongConsumer look = millis -> {
         idle.put(one, millis);
         manager.away(List.of(one), idle::get);
      };
      look.accept(9 * minute);
      check(ran(manager, "gone") == 0, "not yet");
      look.accept(10 * minute);
      look.accept(11 * minute);
      check(ran(manager, "gone") == 1 && ran(manager, "long-gone") == 0, "once, when the time is over", ran(manager, "gone"));
      manager.apply(triggers(yaml));
      look.accept(12 * minute);
      check(ran(manager, "gone") == 1, "a reload does not send them away again", ran(manager, "gone"));
      look.accept(61 * minute);
      check(ran(manager, "long-gone") == 1, "each trigger has a time of its own");
      look.accept(500L);
      look.accept(1_500L);
      check(ran(manager, "here") == 1, "back once", ran(manager, "here"));
      look.accept(5 * minute);
      look.accept(0L);
      check(ran(manager, "here") == 1, "who was not away is not back");
      look.accept(-1L);
      look.accept(20 * minute);
      check(ran(manager, "gone") == 1, "somebody of whom nothing was known does not count as just gone", ran(manager, "gone"));
      Files.deleteIfExists(file);
   }

   // ---- a pretend game

   /** Named like Velocity's own packet, by which the line knows that the player has arrived. */
   public static final class JoinGame {
      public static final class World {
         public String getLevelName() {
            return "minecraft:the_nether";
         }
      }

      private final World dimensionInfo = new World();

      public short getGamemode() {
         return 1;
      }

      public int getDimension() {
         return -1;
      }
   }

   private static final class Game {
      private final GameTable table;
      private final Object line;
      private final EmbeddedChannel channel;

      private Game(int protocol) throws Exception {
         this.table = GameTable.of(protocol);
         Class<?> type = Class.forName("com.bachcter.velocityconduit.game.Line");
         Constructor<?> make = type.getDeclaredConstructor(Player.class, GameTable.class);
         make.setAccessible(true);
         this.line = make.newInstance(player("Pretend"), this.table);
         this.channel = new EmbeddedChannel((ChannelHandler)this.line);
      }

      private Object ask(String name, Object... given) throws Exception {
         for (Method method : this.line.getClass().getDeclaredMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == given.length && !java.lang.reflect.Modifier.isPrivate(method.getModifiers())) {
               method.setAccessible(true);
               return method.invoke(this.line, given);
            }
         }
         throw new IllegalArgumentException(name);
      }

      /** Does it where the plugin would, and sends it off. */
      private void run(String name, Object... given) throws Exception {
         this.ask("run", (Runnable)() -> {
            try {
               this.ask(name, given);
            } catch (Exception e) {
               throw new IllegalStateException(e);
            }
         });
         this.channel.runPendingTasks();
      }

      /** What the game was told since the last time, by the names of the packets. */
      private List<String> told() {
         return this.names(this.channel::readOutbound, true);
      }

      /** What came through to Velocity and the server. */
      private List<String> heard() {
         return this.names(this.channel::readInbound, false);
      }

      private List<String> names(java.util.function.Supplier<Object> next, boolean toGame) {
         List<String> all = new ArrayList<>();
         for (Object one = next.get(); one != null; one = next.get()) {
            if (one instanceof ByteBuf bytes) {
               int id = number(bytes);
               String name = String.valueOf(id);
               for (GameTable.Packet packet : GameTable.Packet.values()) {
                  if (this.table.has(packet) && this.table.id(packet) == id && packet.ordinal() < GameTable.Packet.CLICK.ordinal() == toGame) {
                     name = packet.name();
                  }
               }
               all.add(name);
               bytes.release();
            } else {
               all.add(one.getClass().getSimpleName());
            }
         }
         return all;
      }

      private ByteBuf packet(GameTable.Packet packet) {
         return write(Unpooled.buffer(), this.table.id(packet));
      }

      private void click(int window, int slot, int button, int mode) {
         ByteBuf click = this.packet(GameTable.Packet.CLICK).writeByte(window);
         int protocol = this.table.protocol();
         if (protocol >= 756) {
            click.writeByte(0);
         }
         click.writeShort(slot).writeByte(button);
         if (protocol < 755) {
            click.writeShort(1);
         }
         this.says(click.writeByte(mode).writeByte(0).writeByte(0));
      }

      private void says(ByteBuf packet) {
         this.channel.writeInbound(packet);
         this.channel.runPendingTasks();
      }
   }

   private static MenuLook look(String title, String... names) {
      Map<Integer, ItemLook> items = new LinkedHashMap<>();
      for (int slot = 0; slot < names.length; slot++) {
         items.put(slot, new ItemLook(List.of("stone"), 1, Component.text(names[slot]), List.of(), false, null, 0));
      }
      return new MenuLook(Component.text(title), 3, items);
   }

   private static void game(int protocol) throws Exception {
      Game game = new Game(protocol);
      List<String> clicks = new ArrayList<>();
      class Ears implements MenuLook.Ears {
         @Override
         public void clicked(int slot, MenuLook.Click how) {
            clicks.add(slot + " " + how);
         }

         @Override
         public void closed(boolean byHand) {
            clicks.add("closed " + byHand);
         }
      }

      Ears first = new Ears(), second = new Ears();
      game.run("menu", look("a", "x", "y"), first);
      check(game.told().isEmpty(), "nothing is sent to a game that is still on its way in");
      game.run("sidebar", Component.text("NET"), List.of(Component.text("one"), Component.text("two")));
      game.channel.writeOutbound(new JoinGame());
      List<String> arrival = game.told();
      check(arrival.get(0).equals("JoinGame") && arrival.contains("OBJECTIVE") && arrival.contains("DISPLAY") && !arrival.contains("OPEN_WINDOW"), "the sidebar comes right after the arrival", arrival);
      check(game.ask("gameMode").equals(1) && game.ask("world").equals("minecraft:the_nether"), "the mode and the world are read along", game.ask("world"));
      Thread.sleep(650L);
      game.channel.runPendingTasks();
      check(game.told().equals(List.of("OPEN_WINDOW", "SET_SLOT", "SET_SLOT")), "the menu a moment later");
      check(game.heard().equals(List.of("CLOSED")), "the server hears that what was open is closed");

      game.click(101, 1, 0, 0);
      game.click(101, 1, 1, 0);
      game.click(101, 5, 0, 0);
      check(clicks.equals(List.of("1 LEFT", "1 RIGHT")), "clicks on an item, none on an empty place", clicks);
      check(game.heard().isEmpty(), "and the server hears nothing of them");
      game.told();
      game.click(101, 0, 0, 1);
      check(clicks.get(2).equals("0 SHIFT") && game.heard().equals(List.of("CLICK")), "after a shift-click the server is asked for the player's own items", clicks);
      game.told();
      game.run("changeMenu", first, look("a", "x", "z"));
      check(game.told().equals(List.of("SET_SLOT")), "only what is different is sent");
      game.run("changeMenu", second, look("a", "q", "q"));
      check(game.told().isEmpty(), "a menu that is not open changes nothing");

      game.says(game.packet(GameTable.Packet.CLOSED).writeByte(101));
      check(clicks.get(clicks.size() - 1).equals("closed true") && !game.heard().contains("CLOSED"), "closed by hand", clicks);
      game.click(101, 1, 0, 0);
      check(game.heard().stream().noneMatch(one -> !one.equals("CLICK")) && clicks.size() == 4, "a late click runs nothing", clicks);
      game.run("menu", look("b", "x"), second);
      game.run("closeMenu", second);
      check(clicks.get(clicks.size() - 1).equals("closed false") && game.told().contains("CLOSE_WINDOW"), "closed by us", clicks);
      game.channel.runPendingTasks();
      game.heard();
      java.util.function.LongSupplier late = () -> {
         game.click(102, 0, 0, 0);
         return game.heard().stream().filter("CLICK"::equals).count();
      };
      check(late.getAsLong() == 0L, "a click that comes after that goes no further");
      game.channel.writeOutbound(game.packet(GameTable.Packet.OPEN_WINDOW).writeByte(102).writeZero(8));
      check(game.told().equals(List.of("OPEN_WINDOW")) && late.getAsLong() == 1L, "the same number in the hands of another plugin is theirs");

      // M44c: something of ours where the player's own items are, and in their hand
      Map<Integer, ItemLook> below = new LinkedHashMap<>(look("", "t", "u").items());
      ItemLook held = look("", "held").items().get(0);
      java.util.function.ToIntFunction<List<String>> slots = sent -> (int)sent.stream().filter("SET_SLOT"::equals).count();
      int cursor = game.table.has(GameTable.Packet.CURSOR) ? 0 : 1; // older games have it as a slot of no window
      game.run("menu", new MenuLook(Component.text("e"), 2, look("", "x").items(), below, null), first);
      List<String> tray = game.told();
      check(tray.get(0).equals("OPEN_WINDOW") && slots.applyAsInt(tray) == 1 + 36, "the whole tray is filled, also where nothing lies", slots.applyAsInt(tray));
      int window = 101 + 2, before = clicks.size();
      game.heard();
      game.click(window, 5, 0, 0);
      game.click(window, 18, 1, 0);
      game.click(window, 18 + 35, 0, 1);
      check(clicks.subList(before, clicks.size()).equals(List.of("5 LEFT", "18 RIGHT", "53 SHIFT")) && game.heard().isEmpty(), "every slot of it answers, and the server is not asked for what does not lie there", clicks.subList(before, clicks.size()));
      game.told();
      game.run("changeMenu", first, new MenuLook(Component.text("e"), 2, Map.of(), below, held));
      List<String> hand = game.told();
      check(slots.applyAsInt(hand) == 1 + cursor && hand.contains("CURSOR") == (cursor == 0), "what is picked up leaves its slot and hangs on the mouse", hand);
      game.click(window, 40, 0, 0);
      check(game.told().size() == 2, "and is there again after every click");
      game.run("menu", look("f", "x"), second);
      Thread.sleep(260L); // it is asked four times a second at most
      game.channel.runPendingTasks();
      check(game.heard().contains("CLICK"), "a menu without a tray gets the player's own items back: the server is asked for them");
      game.run("menu", new MenuLook(Component.text("e"), 2, Map.of(), below, null), first);
      game.told();
      Thread.sleep(320L);
      game.channel.runPendingTasks();
      check(slots.applyAsInt(game.told()) == 36, "its answer, which comes after the next tray, does not stay there");
      game.run("closeMenu", first);
      game.channel.runPendingTasks();
      Thread.sleep(260L);
      game.channel.runPendingTasks();
      check(game.heard().contains("CLICK"), "and they are there again when it closes");
      game.told();

      ByteBuf own = game.packet(GameTable.Packet.CLOSED).writeByte(3);
      game.says(own);
      check(game.heard().equals(List.of("CLOSED")), "a window of the server is none of ours");
      ByteBuf health = game.packet(GameTable.Packet.HEALTH).writeFloat(7.5F).writeByte(20).writeFloat(1F);
      game.channel.writeOutbound(health);
      check(game.ask("health").equals(7.5F) && game.told().equals(List.of("HEALTH")), "the health is read along and passes on", game.ask("health"));
      java.util.function.BiConsumer<Double, Float> walk = (x, yaw) -> game.says(game.packet(GameTable.Packet.MOVE_LOOK).writeDouble(x).writeDouble(64).writeDouble(0).writeFloat(yaw).writeFloat(0F).writeByte(1));
      java.util.function.Supplier<Long> idle = () -> {
         try {
            return (Long)game.ask("idleMillis");
         } catch (Exception e) {
            throw new IllegalStateException(e);
         }
      };
      Thread.sleep(60L);
      walk.accept(500.0, 90F);
      check(idle.get() >= 60L, "where the server puts them is nothing they did", idle.get());
      java.lang.reflect.Field arrived = game.line.getClass().getDeclaredField("arrived");
      arrived.setAccessible(true);
      walk.accept(500.3, 90F);
      check(idle.get() >= 60L, "nor the first steps after an arrival", idle.get());
      arrived.setLong(game.line, System.nanoTime() - 5_000_000_000L);
      walk.accept(500.3, 90F);
      check(idle.get() >= 60L, "standing still is nothing either", idle.get());
      walk.accept(500.6, 90F);
      check(idle.get() < 60L, "a step is", idle.get());
      List<String> walked = game.heard();
      check(walked.stream().filter("MOVE_LOOK"::equals).count() == 4, "and all of it passes on", walked); // on a slow computer the player's own items are asked for in between
      ByteBuf broken = game.packet(GameTable.Packet.MOVE);
      game.says(broken);
      List<String> odd = game.heard();
      check(odd.stream().filter("MOVE"::equals).count() == 1, "what is not as we know it passes on", odd); // as above
      game.told();
      ByteBuf theirs = game.packet(GameTable.Packet.DISPLAY).writeByte(1).writeByte(6);
      theirs.writeCharSequence("theirs", java.nio.charset.StandardCharsets.UTF_8);
      game.channel.writeOutbound(theirs);
      check(game.told().isEmpty(), "a sidebar of the server waits while ours is shown");
      game.run("clearSidebar");
      List<String> after = game.told();
      check(!after.isEmpty() && after.get(after.size() - 1).equals("DISPLAY"), "ours is taken away, and that one is shown", after);
      game.channel.finishAndReleaseAll();
   }

   /** Named like Velocity's own packet, with which the game leaves a server for the next one. */
   public static final class StartUpdatePacket {
   }

   /** What is opened while the player is between two servers is shown once, or whoever waits for its end hears that it never will be. */
   private static void waiting() throws Exception {
      List<String> ends = new ArrayList<>();
      class Ears implements MenuLook.Ears {
         private final String name;

         private Ears(String name) {
            this.name = name;
         }

         @Override
         public void clicked(int slot, MenuLook.Click how) {
         }

         @Override
         public void closed(boolean byHand) {
            ends.add(this.name + " " + byHand);
         }
      }

      Game game = new Game(772);
      Ears one = new Ears("one"), two = new Ears("two"), three = new Ears("three"), four = new Ears("four");
      game.run("menu", look("a", "x"), one);
      game.run("menu", look("b", "x"), two);
      check(ends.equals(List.of("one false")), "the second menu takes the place of the first, which is over", ends);
      game.run("closeMenu", one);
      check(ends.size() == 1, "closing the first does nothing to the second", ends);
      game.run("closeMenu", two);
      check(ends.equals(List.of("one false", "two false")), "a menu that waits can be closed", ends);
      game.channel.writeOutbound(new JoinGame());
      Thread.sleep(650L);
      game.channel.runPendingTasks();
      check(game.told().equals(List.of("JoinGame")), "and is not shown after the arrival");

      game.channel.writeOutbound(new StartUpdatePacket());
      game.run("menu", look("c", "x"), three);
      game.channel.writeOutbound(new JoinGame());
      game.channel.writeOutbound(new StartUpdatePacket());
      Thread.sleep(650L);
      game.channel.runPendingTasks();
      check(!game.told().contains("OPEN_WINDOW") && ends.size() == 2, "who is sent on at once does not see it on the way", ends);
      game.channel.writeOutbound(new JoinGame());
      Thread.sleep(650L);
      game.channel.runPendingTasks();
      List<String> arrived = game.told();
      check(arrived.contains("OPEN_WINDOW") && ends.size() == 2, "but on the server where they arrive", arrived);

      game.channel.writeOutbound(new StartUpdatePacket());
      game.run("menu", look("d", "x"), four);
      game.channel.finishAndReleaseAll();
      check(ends.equals(List.of("one false", "two false", "three false", "four false")), "a menu that waits is over when the player leaves", ends);
   }

   /** It goes on as it is written now, also when its values are never read again. */
   private static void rewritten() throws Exception {
      AtomicLong clock = new AtomicLong(1_000L);
      List<Throwable> errors = new ArrayList<>();
      LiveScreens screens = new LiveScreens(clock::get, tick -> () -> { }, errors::add);
      Player player = player("Reader");
      LiveDefinitions.are(Map.of("t:panel", "before"));
      ExecutionContext context = ExecutionContext.of(player).withOrigin(LiveDefinitions.trigger("panel"));
      Method show = LiveScreens.class.getDeclaredMethod("sidebar", SidebarAction.class, ExecutionContext.class, boolean.class);
      show.setAccessible(true);
      show.invoke(screens, new SidebarAction("old", List.of("a"), 0L, 0L, false, "panel", List.of()), context, false);
      java.lang.reflect.Field all = LiveScreens.class.getDeclaredField("bars");
      all.setAccessible(true);
      Map<?, ?> bars = (Map<?, ?>)all.get(screens);
      java.util.concurrent.Callable<Object> title = () -> {
         Object bar = bars.get(player);
         java.lang.reflect.Field live = bar.getClass().getDeclaredField("live");
         live.setAccessible(true);
         Object texts = live.get(bar);
         if (texts == null) {
            return null;
         }
         Method text = texts.getClass().getDeclaredMethod("text", int.class);
         text.setAccessible(true);
         return text.invoke(texts, 0);
      };
      check(Component.text("old").equals(title.call()), "it is shown", title.call());

      LiveDefinitions.are(Map.of("t:panel", "after"));
      SidebarAction now = new SidebarAction("new", List.of("b"), 0L, 10_000L, false, "panel", List.of());
      screens.reloaded(List.of(ActionSequence.create("panel", List.of(ActionSequence.Step.of(now)))));
      screens.tick();
      check(Component.text("new").equals(title.call()), "with 'refresh: never' it still becomes what is written now", title.call());
      clock.addAndGet(9_000L);
      screens.tick();
      check(bars.size() == 1, "its new duration is not over yet");
      clock.addAndGet(1_500L);
      screens.tick();
      check(bars.isEmpty() && errors.isEmpty(), "and ends it, counted from when it came", errors);
      LiveDefinitions.are(Map.of());
   }

   /** The values in it change once a second for everybody: that may not cost the proxy anything one feels. */
   private static void many() throws Exception {
      List<Game> games = new ArrayList<>();
      for (int number = 0; number < 1_000; number++) {
         Game game = new Game(765);
         game.channel.writeOutbound(new JoinGame());
         games.add(game);
      }
      long began = 0L;
      int rounds = 6, bytes = 0;
      for (int round = 0; round < rounds; round++) {
         if (round == 1) {
            began = System.nanoTime(); // the first one draws them
         }
         for (Game game : games) {
            List<Component> lines = new ArrayList<>();
            for (int line = 0; line < 15; line++) {
               lines.add(Component.text(line < 3 ? "value " + round : "always the same " + line));
            }
            game.run("sidebar", Component.text("NET"), lines);
         }
      }
      double each = (System.nanoTime() - began) / 1e6 / (rounds - 1);
      Game one = games.get(0);
      for (Object next = one.channel.readOutbound(); next != null; next = one.channel.readOutbound()) {
         if (next instanceof ByteBuf packet) {
            bytes += packet.readableBytes();
            packet.release();
         }
      }
      check(each < 1_000, "1,000 sidebars of 15 lines, 3 of them new: " + Math.round(each * 10) / 10.0 + " ms each time, " + bytes + " bytes for one player in " + rounds + " times");
      games.forEach(game -> game.channel.finishAndReleaseAll());
   }

   private static int number(ByteBuf bytes) {
      int value = 0, shift = 0;
      byte one;
      do {
         one = bytes.readByte();
         value |= (one & 0x7f) << shift;
         shift += 7;
      } while (one < 0);
      return value;
   }

   private static ByteBuf write(ByteBuf bytes, int number) {
      int rest = number;
      while ((rest & ~0x7f) != 0) {
         bytes.writeByte(rest & 0x7f | 0x80);
         rest >>>= 7;
      }
      return bytes.writeByte(rest);
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private record Env(EditorBrowser browser) {
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("vc-screens-");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/shop.yml"), COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/all.yml"), TRIGGERS, StandardCharsets.UTF_8);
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
      return new Env(new EditorBrowser(service, () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }));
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

   /** The trace of a saved definition for the facts typed as in chat. */
   private static DryRun.Trace trace(Env env, DraftTarget.Kind kind, String name, String facts) {
      DryRunInput.Result input = DryRunInput.parse(facts);
      if (!input.ok()) {
         throw new IllegalArgumentException(input.problems().toString());
      }
      EditorBrowser.View view = env.browser.dryRunSaved(admin(), kind, name, input.context());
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
