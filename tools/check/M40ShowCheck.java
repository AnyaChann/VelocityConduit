import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.actions.VisibleAction;
import com.bachcter.velocityconduit.animation.Animations;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowMe;
import com.bachcter.velocityconduit.editor.ShowPlan;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.velocitypowered.api.proxy.Player;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;

/**
 * M40b: Show me. Whatever a definition holds, the one who looks at it is sent texts, titles, bars and sounds and nothing
 * else: no command, no move, no counter, nobody else. Every kind of command, trigger and action there is goes through it.
 * Also: long waits are cut, Stop clears the screen, an open draft is what is shown, a switched-off definition can be shown,
 * and who may show what to whom through Weditor.
 */
public final class M40ShowCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   /** All a viewer may ever be asked or sent. A call that is not in here fails the check. */
   private static final Set<String> ALLOWED = Set.of("stopSound", "getUniqueId", "getUsername", "isActive", "getEffectiveLocale", "getPlayerSettings", "getCurrentServer", "getPing", "getProtocolVersion", "getClientBrand", "getVirtualHost",
      "getRemoteAddress", "hashCode", "equals", "toString", "sendMessage", "showTitle", "sendTitlePart", "clearTitle", "resetTitle", "sendActionBar", "showBossBar", "hideBossBar", "playSound", "get", "getOrDefault", "pointers", "identity");
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin(); // a list of players asks the proxy who is there
      directory = Files.createTempDirectory("m40show");
      section("only what says it can be shown", M40ShowCheck::kinds);
      section("every action there is", M40ShowCheck::everyAction);
      section("every command there is", M40ShowCheck::everyCommand);
      section("the order, the waits and the values", M40ShowCheck::order);
      section("stop, again, and someone who leaves", M40ShowCheck::stopping);
      section("off, faulty, subcommands and an open draft", M40ShowCheck::sources);
      section("who may show what to whom", M40ShowCheck::web);
      section("with 1,000 players", M40ShowCheck::crowd);
      try (Stream<Path> paths = Files.walk(directory)) {
         for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
      }
      System.out.println("M40ShowCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   /** A new action becomes visible by a decision, not by an accident: this list has to be changed with it. */
   private static void kinds() throws Exception {
      Path classes = Path.of(VisibleAction.class.getProtectionDomain().getCodeSource().getLocation().toURI());
      Set<String> visible = new TreeSet<>();
      try (Stream<Path> files = Files.walk(classes)) {
         for (Path file : files.filter(path -> path.toString().endsWith("Action.class")).toList()) {
            Class<?> type = Class.forName(classes.relativize(file).toString().replace(java.io.File.separatorChar, '.').replaceAll("\\.class$", ""), false, M40ShowCheck.class.getClassLoader());
            if (VisibleAction.class.isAssignableFrom(type) && !type.isInterface()) visible.add(type.getSimpleName());
         }
      }
      check(visible.equals(new TreeSet<>(Set.of("ActionBarAction", "AnimationAction", "BookAction", "BossBarAction", "BroadcastAction", "ClearBossbarAction", "ClearChatAction", "ClearSidebarAction", "ClearTitleAction", "DialogAction", "FindPlayerAction", "ListPlayersAction", "MenuAction", "MessageOtherPlayerAction", "MessageSelfAction", "ReplyAction", "SidebarAction", "SoundAction", "StopSoundAction", "TitleAction", "ToggleAction"))), "the visible ones are " + visible);
   }

   private static void everyAction() throws Exception {
      Set<String> shown = new TreeSet<>(), left = new TreeSet<>();
      for (ActionTypeRegistry.Type type : actionTypes()) {
         boolean proxy = !type.scopes().contains(ActionTypeRegistry.Scope.TRIGGER);
         String actions = type.example().strip().indent(2);
         String text = "all:\n  on: " + (proxy ? "proxy_start" : "join") + "\n  actions:\n" + actions.indent(2)
            + "other:\n  on: chain\n  actions: [{type: message, message: other}]\n";
         ShowPlan plan;
         try {
            plan = plan(DraftTarget.Kind.TRIGGER, withTargets(text), "all", "");
         } catch (ShowPlan.NotShown error) {
            check(false, type.id() + ": the example is not read\n" + text);
            continue;
         }

         Viewer viewer = new Viewer("Alex");
         play(viewer, plan);
         check(viewer.forbidden.isEmpty(), type.id() + ": nothing but " + viewer.calls + " " + viewer.forbidden);
         if (plan.leftOut().stream().anyMatch(one -> one.type().equals(type.id()))) left.add(type.id());
         if (plan.steps().stream().anyMatch(one -> one.type().equals(type.id()))) shown.add(type.id());
      }
      check(shown.equals(new TreeSet<>(Set.of("actionbar", "animation", "book", "bossbar", "broadcast", "clear_bossbar", "clear_chat", "clear_sidebar", "clear_title", "dialog", "menu", "message", "sidebar", "sound", "stop_sound", "title"))), "shown: " + shown);
      Set<String> all = actionTypes().stream().map(ActionTypeRegistry.Type::id).collect(Collectors.toCollection(TreeSet::new));
      all.removeAll(shown);
      all.removeAll(Set.of("for_each", "repeat", "stop")); // M43d: of these the steps are what is in them
      all.addAll(Set.of("menu", "dialog")); // M43f: they are shown, and what a click in them does is left out
      check(left.equals(all), "left out: everything else " + left);

      ShowPlan chain = plan(DraftTarget.Kind.TRIGGER, "all:\n  on: join\n  actions: [{type: message, message: hi}]\n  then: [other]\n  on_failure: [{type: message, message: no}]\nother:\n  on: chain\n  actions: [{type: message, message: other}]\n", "all", "");
      Viewer viewer = new Viewer("Alex");
      play(viewer, chain);
      check(viewer.calls.equals(List.of("message hi")) && chain.leftOut().equals(List.of(new ShowPlan.LeftOut("run_trigger", "other"))), "a chain is named and not started, on_failure is not played " + viewer.calls + chain.leftOut());
   }

   private static List<ActionTypeRegistry.Type> actionTypes() {
      return Stream.of(ActionTypeRegistry.Scope.values()).flatMap(scope -> REGISTRIES.actions().types(scope).stream()).distinct()
         .map(REGISTRIES.actions()::find).filter(java.util.Objects::nonNull).toList();
   }

   /** The triggers an example calls have to be there. */
   private static String withTargets(String text) {
      StringBuilder out = new StringBuilder(text);
      java.util.regex.Matcher names = java.util.regex.Pattern.compile("(?:trigger: |triggers: |  {4,}- |, |\\[)([a-z][a-z0-9_-]+)(?=[\\],\\n:])").matcher(text);
      Set<String> done = new TreeSet<>(Set.of("all", "other"));
      while (names.find()) {
         if (done.add(names.group(1))) out.append(names.group(1)).append(":\n  on: chain\n  actions: [{type: message, message: x}]\n");
      }
      return out.toString();
   }

   private static void everyCommand() throws Exception {
      Map<String, String> got = new LinkedHashMap<>();
      for (CommandTypeRegistry.Type type : REGISTRIES.commands().ids().stream().map(REGISTRIES.commands()::find).toList()) {
         String text = type.example();
         ShowPlan plan = plan(DraftTarget.Kind.COMMAND, text, text.substring(0, text.indexOf(':')), "");
         Viewer viewer = new Viewer("Alex");
         play(viewer, plan);
         check(viewer.forbidden.isEmpty(), type.id() + ": nothing but " + viewer.calls + " " + viewer.forbidden);
         got.put(type.id(), viewer.calls + " " + plan.leftOut().stream().map(one -> one.type() + " " + one.line()).toList());
      }
      check(got.get("broadcast").equals("[message [Alert] <message>] []"), "broadcast: the viewer alone, without its permission " + got.get("broadcast"));
      check(got.get("message_other_player").equals("[message Alex poked you!] []"), "message_other_player: the viewer reads it " + got.get("message_other_player"));
      check(got.get("server").equals("[message Welcome back to the lobby] [connect lobby]"), "server: the words, not the move " + got.get("server"));
      check(got.get("console_command").equals("[] [console_command send %player_name% lobby]"), "console_command: nothing " + got.get("console_command"));
      check(got.get("find").contains("Alex") && got.get("toggle").split("message ").length == 3, "find: as if they looked for themselves; toggle: both its texts " + got.get("find") + got.get("toggle"));
      check(got.get("alias").equals("[] [player_command home %home%]"), "alias: nothing " + got.get("alias"));
      ShowPlan sound = plan(DraftTarget.Kind.COMMAND, "a:\n  type: sequence\n  command: /a\n  sound: entity.player.levelup\n  actions: [{type: message, message: one}, {delay: 1s}, {type: message, message: two}]\n", "a", "");
      Viewer viewer = new Viewer("Alex");
      play(viewer, sound);
      check(viewer.calls.equals(List.of("message one", "sound minecraft:entity.player.levelup", "message two")), "a command's own sound comes where it does in a real run " + viewer.calls);
   }

   private static void order() throws Exception {
      ShowPlan plan = plan(DraftTarget.Kind.TRIGGER, """
         hello:
           on: [first_join, join]
           conditions: [{server: nowhere}]
           once: true
           cooldown: 1h
           actions:
             - {type: title, title: "Hi %player_name%", subtitle: "from %previous_server%"}
             - {delay: 2s}
             - {type: console_command, command: "give %player_name% diamond"}
             - {delay: 1m}
             - {type: bossbar, message: "event %trigger%, first %first_join%", duration: 5m}
             - {type: message, message: "<red>%luckperms_changed_group%"}
             - {delay: 3s}
             - {type: set_var, name: coins, op: add, value: 5}
         """, "hello", "");
      check(plan.steps().stream().map(step -> step.type() + " " + step.millis() + ">" + step.previewMillis()).toList()
         .equals(List.of("title 5000>5000", "delay 2000>2000", "delay 60000>5000", "bossbar 300000>10000", "message 0>0")), "waits and what stays are cut, a wait for nothing is gone " + plan.steps());
      check(plan.examples().equals(List.of("luckperms_changed_group", "previous_server")), "what only a real run knows " + plan.examples());
      check(plan.leftOut().size() == 2 && plan.leftOut().get(0).line().contains("give %player_name% diamond"), "what is left out has its line " + plan.leftOut());
      Viewer viewer = new Viewer("Alex");
      Clock clock = play(viewer, plan);
      check(viewer.calls.equals(List.of("title Hi Alex/from <previous_server>", "bar event " + "first_join, first true", "message <luckperms_changed_group>", "bar gone"))
         || viewer.calls.equals(List.of("title Hi Alex/from <previous_server>", "bar event " + "join, first true", "message <luckperms_changed_group>", "bar gone")), "played with their own name " + viewer.calls);
      check(clock.now == 17_000L, "all of it takes 17 seconds, not more than an hour: " + clock.now);

      ShowPlan moving = plan(DraftTarget.Kind.TRIGGER, """
         hello:
           on: first_join
           actions:
             - {type: animation, show: title, text: "Hi %player_name%", in: none, stay: 20s, out: none, to: everyone, view_permission: staff}
             - {type: message, message: now}
         """, "hello", "");
      Viewer reader = new Viewer("Alex");
      Clock time = play(reader, moving);
      check(moving.steps().get(0).forOthers() && moving.steps().get(0).fields().get("text").equals("Hi %player_name%") && !moving.steps().get(1).forOthers(), "an animation for everyone is known to be one " + moving.steps());
      check(time.now >= 20_000L && time.now <= 20_050L && reader.calls.stream().anyMatch(call -> call.endsWith("TITLE Hi Alex")) && reader.calls.get(reader.calls.size() - 1).equals("message now") && reader.forbidden.isEmpty(),
         "it is played whole, to the one who looks at it alone, and the next action waits: " + time.now + " " + reader.calls + reader.forbidden);

      ShowPlan together = plan(DraftTarget.Kind.COMMAND, """
         poke:
           type: sequence
           command: "/poke [who:player] [why:string]"
           actions:
             - {type: animation, show: title, text: "%who%", stay: 3s, wait: false}
             - {type: animation, show: subtitle, text: "%why%", stay: 1s}
             - {type: animation, show: title, text: "after them", stay: 0s}
         """, "poke", "");
      check(together.steps().stream().map(ShowPlan.Step::joins).toList().equals(List.of(true, false, false)), "a page is told which of them begin together " + together.steps());
      java.util.Map<String, String> filled = together.filled();
      check(filled.size() == 2 && filled.containsKey("who") && filled.get("who") == null && "<why>".equals(filled.get("why")), "and what the run puts into their texts; the viewer's own name is left open " + filled);
   }

   private static void stopping() throws Exception {
      ShowPlan plan = plan(DraftTarget.Kind.TRIGGER, """
         a:
           on: join
           actions:
             - {type: title, title: one}
             - {type: bossbar, message: bar, duration: 30s}
             - {type: actionbar, message: line}
             - {delay: 2s}
             - {type: title, title: two}
         """, "a", "");
      Viewer viewer = new Viewer("Alex");
      Clock clock = new Clock();
      ShowMe show = show(viewer, clock);
      show.start(viewer.player, plan);
      check(show.running() == 1 && show.stop(viewer.id) && viewer.calls.subList(3, 6).containsAll(List.of("title cleared", "bar gone", "line ")), "Stop clears the screen " + viewer.calls);
      clock.run();
      check(viewer.calls.size() == 6 && !show.stop(viewer.id) && show.running() == 0, "and nothing comes after it " + viewer.calls);

      viewer.calls.clear();
      show.start(viewer.player, plan);
      show.start(viewer.player, plan);
      check(viewer.calls.stream().filter("bar gone"::equals).count() == 1 && viewer.calls.stream().filter("bar bar"::equals).count() == 2 && show.running() == 1, "a new one ends the one before " + viewer.calls);
      clock.run();
      check(viewer.calls.stream().filter("title two/"::equals).count() == 1 && viewer.calls.stream().filter("bar gone"::equals).count() == 2 && show.running() == 0, "so its end comes once, and nothing is remembered " + viewer.calls);

      viewer.calls.clear();
      show.start(viewer.player, plan);
      viewer.active = false;
      clock.run();
      check(!viewer.calls.contains("title two/") && show.running() == 0, "someone who left is sent nothing more " + viewer.calls);

      clock.now = 1_000_000L;
      UUID admin = UUID.randomUUID();
      check(show.ready(admin) && !show.ready(admin) && show.ready(UUID.randomUUID()), "a short wait between two uses, for each admin");
      clock.now += ShowMe.PAUSE;
      check(show.ready(admin), "then again");
   }

   private static void sources() throws Exception {
      String text = "shop:\n  enabled: false\n  type: message_self\n  command: /shop\n  aliases: [taken]\n  message: root\n  subcommands:\n    vip:\n      enabled: false\n      type: message_self\n      command: /vip [who:player]\n      message: 'vip %who%'\n"
         + "taken:\n  type: message_self\n  command: /taken\n  message: x\n";
      ShowPlan root = plan(DraftTarget.Kind.COMMAND, text, "shop", "");
      ShowPlan vip = plan(DraftTarget.Kind.COMMAND, text, "shop", "vip");
      Viewer viewer = new Viewer("Alex");
      play(viewer, root);
      play(viewer, vip);
      check(viewer.calls.equals(List.of("message root", "message vip Alex")) && root.parts().equals(List.of("vip")), "one that is off, and its subcommand " + viewer.calls);
      check(refused(text, "shop", "nothing").equals("diag.show.missing") && refused(text, "nobody", "").equals("diag.show.missing"), "what is not there is said");
      check(refused("shop:\n  type: message_self\n  command: /shop\n", "shop", "").equals("diag.show.faulty"), "a mistake has to be corrected first");

      try (Web web = new Web(List.of("Alex", "Steve"), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         byte[] before = Files.readAllBytes(web.file);
         EditorBrowser.Showing saved = web.browser.showing(web.actor, DraftTarget.Kind.TRIGGER, "hello", "");
         DraftSession draft = web.service.open(web.actor, new DraftTarget(DraftTarget.Kind.TRIGGER, "hello", Path.of("triggers/network.yml")));
         draft.document().set("hello.actions", List.of(Map.of("type", "message", "message", "changed")));
         String dump = draft.document().dump();
         int revision = draft.revision();
         EditorBrowser.Showing open = web.browser.showing(web.actor, DraftTarget.Kind.TRIGGER, "hello", "");
         Viewer reader = new Viewer("Alex");
         play(reader, saved.plan());
         play(reader, open.plan());
         check(!saved.fromDraft() && open.fromDraft() && reader.calls.equals(List.of("message hello", "message changed")), "an open draft is what is shown " + reader.calls);
         check(draft.document().dump().equals(dump) && draft.revision() == revision && java.util.Arrays.equals(before, Files.readAllBytes(web.file)), "neither the draft nor the file is touched");
         check(!web.browser.showing(web.actor, DraftTarget.Kind.TRIGGER, "off", "").fromDraft(), "another definition is read as saved");
      }
   }

   private static String refused(String text, String name, String part) throws Exception {
      try {
         plan(DraftTarget.Kind.COMMAND, text, name, part);
         return "shown";
      } catch (ShowPlan.NotShown error) {
         return error.text().key();
      }
   }

   private static void web() throws Exception {
      try (Web web = new Web(List.of("Alex", "Steve"), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         check(web.json("GET", "/api/show", null, 200).toString().equals("{\"you\":\"Alex\",\"players\":[]}"), "someone from the game is shown nobody else");
         JsonObject answer = web.json("POST", "/api/triggers/hello/show", "{\"player\":\"Steve\"}", 200);
         check(answer.get("player").getAsString().equals("Alex") && web.viewers.get("Alex").calls.equals(List.of("message hello")) && web.viewers.get("Steve").calls.isEmpty(), "they see it themselves, also when the request names another " + answer);
         check(web.json("POST", "/api/triggers/hello/show", "{}", 429).toString().contains("diag.show.soon"), "not twice at once");
         check(web.json("POST", "/api/triggers/nobody/show", "{}", 404) != null && web.send("GET", "/api/triggers/hello/show", null).statusCode() == 405, "one that is not there, and a request that only reads");
         web.now.addAndGet(5_000L);
         JsonObject off = web.json("POST", "/api/triggers/off/show", "{}", 200);
         check(off.toString().contains("\"steps\":[{\"type\":\"title\",\"everyone\":false,\"wait\":0,\"shown\":5000,\"joins\":false,\"really\":null,\"fields\":{\"title\":\"%previous_server%\"}},{\"type\":\"delay\",\"everyone\":false,\"wait\":5000,\"shown\":0,\"joins\":false,\"really\":60000,\"fields\":{}},{\"type\":\"message\",\"everyone\":false,\"wait\":0,\"shown\":0,\"joins\":false,\"really\":null,\"fields\":{\"message\":\"bye\"}}]")
            && off.toString().contains("\"leftOut\":[{\"type\":\"connect\",\"line\":") && off.get("examples").toString().equals("[\"previous_server\"]") && off.get("values").toString().equals("{\"previous_server\":\"<previous_server>\"}"), "the page can follow it " + off);
         check(web.json("POST", "/api/show/stop", "{}", 200).get("stopped").getAsBoolean() && web.viewers.get("Alex").calls.contains("title cleared"), "and end it");
         web.viewers.get("Alex").online = false;
         check(web.json("POST", "/api/triggers/hello/show", "{\"player\":\"Steve\"}", 409).toString().contains("diag.show.nobody") && web.viewers.get("Steve").calls.isEmpty(), "who is not in the game sees nothing, and nobody else does");
         int sent = web.viewers.get("Alex").calls.size();
         JsonObject drawn = web.json("POST", "/api/triggers/hello/show", "{\"simulate\":true}", 200);
         check(drawn.get("player").isJsonNull() && drawn.get("steps").toString().contains("\"fields\":{\"message\":\"hello\"}") && web.json("POST", "/api/triggers/hello/show", "{\"simulate\":true}", 200) != null
            && web.viewers.get("Alex").calls.size() == sent && web.viewers.get("Steve").calls.isEmpty(), "with nobody in the game a page can still draw it, as often as it likes " + drawn);
      }

      trying();

      try (Web console = new Web(null, List.of("Alex", "Steve"), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         check(console.json("GET", "/api/show", null, 200).toString().equals("{\"you\":null,\"players\":[{\"name\":\"Alex\",\"server\":\"lobby\"},{\"name\":\"Steve\",\"server\":\"lobby\"}]}"), "the console chooses among those online");
         check(console.json("POST", "/api/triggers/hello/show", "{}", 409) != null && console.json("POST", "/api/triggers/hello/show", "{\"player\":\"Gone\"}", 409) != null, "it has to name one who is there");
         JsonObject answer = console.json("POST", "/api/triggers/hello/show", "{\"player\":\"Steve\"}", 200);
         List<String> steve = console.viewers.get("Steve").calls;
         check(answer.get("player").getAsString().equals("Steve") && steve.size() == 2 && steve.get(0).contains("preview") && steve.get(1).equals("message hello") && console.viewers.get("Alex").calls.isEmpty(), "and that one is told what it is " + steve);
         for (int i = 0; i < 3; i++) console.json("POST", "/api/show/try", "{\"player\":\"Alex\",\"actions\":[" + moving("Take " + i) + "]}", 200);
         List<String> alex = console.viewers.get("Alex").calls;
         check(alex.stream().filter(call -> call.contains("preview")).count() == 1 && alex.stream().filter(call -> call.startsWith("line Take")).count() == 3, "while something is made for them, they are told once " + alex);
      }

      try (Web reader = new Web(List.of("Alex"), Set.of(EditorPermission.BROWSE))) {
         check(reader.json("GET", "/api/show", null, 403) != null && reader.json("POST", "/api/triggers/hello/show", "{}", 403) != null && reader.json("POST", "/api/show/stop", "{}", 403) != null
            && reader.viewers.get("Alex").calls.isEmpty(), "someone who may only look around shows nothing");
      }
   }

   private static String moving(String text) {
      return "{\"type\":\"animation\",\"fields\":{\"text\":\"" + text + "\",\"in\":\"none\"}}";
   }

   /** What is being made in Weditor and is in no definition yet. */
   private static void trying() throws Exception {
      try (Web web = new Web(List.of("Alex", "Steve"), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         byte[] before = Files.readAllBytes(web.file);
         List<String> alex = web.viewers.get("Alex").calls;
         JsonObject answer = web.json("POST", "/api/show/try", "{\"player\":\"Steve\",\"actions\":[" + moving("Hi %player_name% %kicked_from%") + "]}", 200);
         check(answer.toString().equals("{\"player\":\"Alex\",\"examples\":[\"kicked_from\"]}") && alex.equals(List.of("line Hi Alex <kicked_from>")) && web.viewers.get("Steve").calls.isEmpty(), "they see what they are making, and nobody else does " + answer + alex);
         check(web.json("POST", "/api/show/stop", "{}", 200).get("stopped").getAsBoolean() && alex.get(alex.size() - 1).equals("line "), "until they stop it " + alex);
         int shown = alex.size();
         check(web.json("POST", "/api/show/try", "{\"actions\":[{\"type\":\"animation\",\"fields\":{}}]}", 422).toString().contains("diag.animation.needsText")
            && web.json("POST", "/api/show/try", "{\"actions\":[{\"type\":\"animation\",\"fields\":{\"text\":\"x\",\"in\":\"zoom\"}}]}", 422) != null
            && web.json("POST", "/api/show/try", "{\"actions\":[]}", 422) != null && web.json("POST", "/api/show/try", "{}", 422) != null && alex.size() == shown, "a mistake is told and not shown " + alex);
         check(web.json("POST", "/api/show/try", "{\"actions\":[{\"type\":\"console_command\",\"fields\":{\"command\":\"stop\"}},{\"type\":\"connect\",\"fields\":{\"server\":\"lobby\"}}]}", 200) != null && alex.size() == shown && web.viewers.get("Alex").forbidden.isEmpty(),
            "what is not to be seen does not happen " + alex + web.viewers.get("Alex").forbidden);
         check(java.util.Arrays.equals(before, Files.readAllBytes(web.file)) && web.service.sessions().find(web.actor.id(), DraftTarget.Kind.TRIGGER).isEmpty(), "nothing is written, and no draft is opened");
         web.now.addAndGet(60_000L);
         int taken = 0;
         for (int i = 0; i < 40; i++) taken += web.send("POST", "/api/show/try", "{\"actions\":[" + moving("again") + "]}").statusCode() == 200 ? 1 : 0;
         web.now.addAndGet(5_000L);
         check(taken == 20 && web.send("POST", "/api/show/try", "{\"actions\":[" + moving("again") + "]}").statusCode() == 200, "faster than anybody changes it is too fast, for five seconds " + taken);
         check(web.send("GET", "/api/show/try", null).statusCode() == 405, "and a request that only reads shows nothing");
         web.viewers.get("Alex").online = false;
         check(web.json("POST", "/api/show/try", "{\"player\":\"Steve\",\"actions\":[" + moving("x") + "]}", 409) != null && web.viewers.get("Steve").calls.isEmpty(), "with nobody in the game there is nobody to show it to");
      }

      try (Web reader = new Web(List.of("Alex"), Set.of(EditorPermission.BROWSE))) {
         check(reader.json("POST", "/api/show/try", "{\"actions\":[" + moving("x") + "]}", 403) != null && reader.json("POST", "/api/triggers/hello/show", "{\"simulate\":true}", 403) != null && reader.viewers.get("Alex").calls.isEmpty(), "someone who may only look around shows nothing");
      }
   }

   private static void crowd() throws Exception {
      List<String> names = IntStream.range(0, 1000).mapToObj(i -> String.format("Player_%04d", i)).toList();
      try (Web console = new Web(null, names, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         String body = "";
         long best = Long.MAX_VALUE;
         for (int i = 0; i < 10; i++) {
            long start = System.nanoTime();
            body = console.send("GET", "/api/show", null).body();
            best = Math.min(best, System.nanoTime() - start);
         }
         check(body.length() < 60_000 && best < 200_000_000L, "the list of names is " + body.length() / 1024 + " KB and takes " + best / 1000 + " µs");
         console.json("POST", "/api/triggers/hello/show", "{\"player\":\"Player_0999\"}", 200);
         check(console.viewers.values().stream().filter(one -> !one.calls.isEmpty()).count() == 1, "one of a thousand is sent something");
      }
   }

   // ---------------------------------------------------------------- helpers

   private static ShowPlan plan(DraftTarget.Kind kind, String text, String name, String part) throws Exception {
      YamlDocument document = DraftDocuments.load(text);
      String file = kind.directory() + "/network.yml";
      ConfigManager.Source source = new ConfigManager.Source(file, document);
      boolean command = kind == DraftTarget.Kind.COMMAND;
      DraftValidator.Context context = new DraftValidator.Context(command ? List.of(source) : List.of(), command ? List.of() : List.of(source), ChainSettings.DEFAULTS, REGISTRIES);
      return ShowPlan.of(context, new DraftTarget(kind, name, Path.of(file)), document, text, part, M40ShowCheck::written);
   }

   private static ShowPlan.Written written(Map<String, Object> item) {
      Map<String, String> fields = new LinkedHashMap<>();
      item.forEach((key, value) -> fields.put(key, String.valueOf(value)));
      return new ShowPlan.Written(String.valueOf(item.getOrDefault("command", item.getOrDefault("server", ""))), fields);
   }

   /** The animations of the proxy, with this check's time. Whoever asks for everybody who is online has gone wrong. */
   private static void animate(Viewer viewer, Clock clock) {
      Animations.use(new Animations(() -> clock.now, tick -> {
         boolean[] over = {false};
         Runnable[] again = {null};
         again[0] = () -> {
            if (over[0]) return;
            clock.later(50L, again[0]);
            tick.run();
         };
         clock.later(50L, again[0]);
         return () -> over[0] = true;
      }, Runnable::run, () -> {
         viewer.forbidden.add("everybody");
         return List.of();
      }, error -> viewer.forbidden.add(String.valueOf(error))));
   }

   private static ShowMe show(Viewer viewer, Clock clock) {
      return new ShowMe(id -> Optional.of(viewer.player), name -> Optional.of(viewer.player), clock::later, error -> viewer.forbidden.add(String.valueOf(error)), () -> clock.now);
   }

   private static Clock play(Viewer viewer, ShowPlan plan) {
      Clock clock = new Clock();
      animate(viewer, clock);
      show(viewer, clock).start(viewer.player, plan);
      clock.run();
      return clock;
   }

   /** Time that passes when it is told to. */
   private static final class Clock {
      private record Task(long at, Runnable body) {
      }

      long now;
      private final List<Task> tasks = new ArrayList<>();

      void later(long millis, Runnable body) {
         this.tasks.add(new Task(this.now + millis, body));
      }

      void run() {
         while (!this.tasks.isEmpty()) {
            Task next = this.tasks.stream().min(Comparator.comparingLong(Task::at)).orElseThrow();
            this.tasks.remove(next);
            this.now = Math.max(this.now, next.at());
            next.body().run();
         }
      }
   }

   /** A player who writes down what they are sent, and what they must never be asked. */
   private static final class Viewer {
      final UUID id = UUID.randomUUID();
      final List<String> calls = new ArrayList<>();
      final List<String> forbidden = new ArrayList<>();
      final Player player;
      boolean active = true;
      boolean online = true;

      Viewer(String name) {
         this.player = (Player)Proxy.newProxyInstance(M40ShowCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, args) -> {
            if (!ALLOWED.contains(method.getName())) this.forbidden.add(method.getName());
            switch (method.getName()) {
               case "getUniqueId": return this.id;
               case "getUsername": return name;
               case "isActive": return this.active;
               case "getEffectiveLocale": return Locale.ENGLISH;
               case "getPing": return 7L;
               case "sendMessage": this.calls.add("message " + plain(args[0])); return null;
               case "sendActionBar": this.calls.add("line " + plain(args[0])); return null;
               case "showTitle": this.calls.add("title " + plain(((Title)args[0]).title()) + "/" + plain(((Title)args[0]).subtitle())); return null;
               case "sendTitlePart": this.calls.add("part " + args[0] + (args[1] instanceof Component ? " " + plain(args[1]) : "")); return null;
               case "clearTitle", "resetTitle": this.calls.add("title cleared"); return null;
               case "showBossBar": this.calls.add("bar " + plain(((BossBar)args[0]).name())); return null;
               case "hideBossBar": this.calls.add("bar gone"); return null;
               case "playSound": this.calls.add("sound " + ((net.kyori.adventure.sound.Sound)args[0]).name().asString()); return null;
               case "hashCode": return System.identityHashCode(proxy);
               case "equals": return proxy == args[0];
               case "toString": return name;
               default:
                  Class<?> type = method.getReturnType();
                  return type == boolean.class ? (Object)false : type == int.class ? (Object)0 : type == long.class ? (Object)0L : type == Optional.class ? Optional.empty() : null;
            }
         });
      }

      private static String plain(Object component) {
         return PlainTextComponentSerializer.plainText().serialize((Component)component);
      }
   }

   /** Weditor with one person signed in: the first of the players, or the console when that is null. */
   private static final class Web implements AutoCloseable {
      final AtomicLong now = new AtomicLong(1_800_000_000_000L);
      final Map<String, Viewer> viewers = new LinkedHashMap<>();
      final Path file;
      final EditorService service;
      final EditorBrowser browser;
      final EditorActor actor;
      final WebServer server;
      final HttpClient client = HttpClient.newHttpClient();
      final String cookie;
      final String token;

      Web(List<String> players, Set<String> permissions) throws Exception {
         this(players.get(0), players, permissions);
      }

      Web(String who, List<String> players, Set<String> permissions) throws Exception {
         for (String name : players) this.viewers.put(name, new Viewer(name));
         Animations.use(new Animations(this.now::get, tick -> () -> { }, Runnable::run, () -> { throw new IllegalStateException("everybody"); }, error -> { throw new IllegalStateException(error); }));
         Path folder = Files.createTempDirectory(directory, "web");
         this.file = folder.resolve("triggers/network.yml");
         Files.createDirectories(this.file.getParent());
         Files.createDirectories(folder.resolve("commands"));
         Files.writeString(this.file, """
            hello: {on: join, actions: [{type: message, message: hello}]}
            off: {on: join, enabled: false, actions: [{type: title, title: "%previous_server%"}, {delay: 1m}, {type: connect, server: lobby}, {type: message, message: bye}]}
            """);
         List<ConfigManager.Source> triggers = List.of(new ConfigManager.Source("triggers/network.yml", DraftDocuments.read(this.file)));
         DraftValidator.Context context = new DraftValidator.Context(List.of(), triggers, ChainSettings.DEFAULTS, REGISTRIES);
         this.service = new EditorService(folder, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         this.browser = new EditorBrowser(this.service, () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources()));
         WebSessions sessions = new WebSessions(600_000L, 300_000L, this.now::get);
         UUID person = who == null ? WebActors.CONSOLE_ID : this.viewers.get(who).id;
         this.actor = new EditorActor() {
            @Override
            public UUID id() {
               return person;
            }

            @Override
            public boolean hasPermission(String node) {
               return permissions.contains(node);
            }
         };
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 900_000L);
         this.server = new WebServer(this.browser, sessions, id -> this.actor, () -> config, message -> { }, message -> { }, this.now::get);
         this.server.setLiveFacts(new LiveFacts() {
            @Override
            public List<String> servers() {
               return List.of("lobby");
            }

            @Override
            public List<String> players() {
               return Web.this.viewers.keySet().stream().toList();
            }

            @Override
            public Optional<OnlinePlayer> player(String name) {
               return Optional.ofNullable(Web.this.viewers.get(name)).map(one -> new OnlinePlayer(name, "lobby", node -> false, one.id));
            }

            @Override
            public int onlinePlayers() {
               return Web.this.viewers.size();
            }

            @Override
            public List<ServerPlayers> playersByServer() {
               return List.of();
            }
         });
         this.server.setShowMe(new ShowMe(id -> this.find(one -> one.id.equals(id)), name -> Optional.ofNullable(this.viewers.get(name)).filter(one -> one.online).map(one -> one.player),
            (delay, task) -> { }, error -> { throw new IllegalStateException(error); }, this.now::get));
         if (!this.server.start()) throw new IllegalStateException("the web server did not start");
         HttpRequest redeem = HttpRequest.newBuilder(this.uri("/api/session/redeem")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(person) + "\"}")).build();
         HttpResponse<String> signedIn = this.client.send(redeem, HttpResponse.BodyHandlers.ofString());
         this.cookie = signedIn.headers().firstValue("set-cookie").orElse("").split(";")[0];
         this.token = JsonParser.parseString(signedIn.body()).getAsJsonObject().get("csrfToken").getAsString();
      }

      private Optional<Player> find(java.util.function.Predicate<Viewer> wanted) {
         return this.viewers.values().stream().filter(one -> one.online).filter(wanted).findFirst().map(one -> one.player);
      }

      private URI uri(String path) {
         return URI.create("http://127.0.0.1:" + this.server.port() + path);
      }

      HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri(path)).header("Cookie", this.cookie).header("X-CSRF-Token", this.token).header("Content-Type", "application/json")
            .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      /** The answer when it has the status it should have. */
      JsonObject json(String method, String path, String body, int status) throws Exception {
         HttpResponse<String> answer = this.send(method, path, body);
         if (answer.statusCode() != status) throw new IllegalStateException(method + " " + path + " " + answer.statusCode() + " " + answer.body());
         return JsonParser.parseString(answer.body()).getAsJsonObject();
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL stopped by " + error);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name);
      if (ok) passed++; else failed++;
   }
}
