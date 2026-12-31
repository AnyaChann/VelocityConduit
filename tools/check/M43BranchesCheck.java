import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftInspector;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ShowPlan;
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
 * M43d, actions inside actions in the editor: the lists of a choice, a draw or a repeat are read, edited, tried and shown like
 * any other list, in the core and over HTTP.
 */
public class M43BranchesCheck {
   private static int passed;
   private static int failed;
   private static final DraftTarget.Kind COMMAND = DraftTarget.Kind.COMMAND;
   private static final DraftTarget.Kind TRIGGER = DraftTarget.Kind.TRIGGER;

   private static final String COMMANDS = """
      commands:
        gift:
          command: /gift
          actions:
            - {type: message, message: first}
            # who gets what
            - type: choose
              branches:
                - if: [{permission: network.vip}]
                  actions:
                    - {type: message, message: vip}
                    - type: repeat
                      times: 3
                      every: 1s
                      actions:
                        - {type: title, title: "%turns_left%"}
                - if: [{server: lobby}]
                  actions:
                    - {type: stop}
              else:
                - {type: message, message: nobody}
            - type: random
              branches:
                - {weight: 9, actions: [{type: message, message: nothing}]}
                - {weight: 1, actions: [{type: message, message: gold}]}
            - {type: message, message: last, if: [{permission: a.b}], to: server}
        plain:
          command: /plain
          actions:
            - {type: message, message: one}
            - {type: message, message: two}
      """;
   private static final String TRIGGERS = """
      triggers:
        hourly:
          on: schedule
          at: "21:30"
          scope: proxy
          actions:
            - type: for_each
              players: everyone
              actions:
                - {type: message, message: "hello %player_name%"}
        away:
          on: server_switch
          actions:
            - type: wait_for
              until: [{server: survival}]
              within: 30s
              otherwise:
                - {type: run_trigger, trigger: late}
        late:
          on: chain
          actions: [{type: message, message: late}]
      """;

   public static void main(String[] args) throws Exception {
      section("the rows of a list, with what is inside them", M43BranchesCheck::rows);
      section("an action inside a branch: added, changed, copied, moved, taken out", M43BranchesCheck::inside);
      section("a branch: added, copied, moved, set, taken out", M43BranchesCheck::branches);
      section("what a new one looks like", M43BranchesCheck::fresh);
      section("what is refused", M43BranchesCheck::refusals);
      section("a dry run", M43BranchesCheck::tried);
      section("show me", M43BranchesCheck::shown);
      section("what needs the second yes", M43BranchesCheck::privileged);
      section("over HTTP", M43BranchesCheck::web);
      System.out.println("\nM43 branches check: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static EditorBrowser.ActionList list(Env env, DraftTarget.Kind kind, String name) {
      return (EditorBrowser.ActionList)env.browser.actionList(admin(), kind, name);
   }

   private static EditorBrowser.ActionRow row(Env env, String name, int index) {
      return list(env, COMMAND, name).entries().get(index);
   }

   private static String yaml(Env env, String name) throws Exception {
      return env.browser.source(admin(), COMMAND, name).yaml();
   }

   private static boolean whole(EditorBrowser.Operation operation) {
      return !operation.validation().problems().hasErrors();
   }

   private static List<String> texts(EditorBrowser.RowPart part) {
      return part.rows().stream().map(one -> one.fields().getOrDefault("message", one.type())).toList();
   }

   private static void rows() throws Exception {
      Env env = env();
      EditorBrowser.ActionRow choose = row(env, "gift", 1);
      check(choose.parts().size() == 3 && choose.parts().stream().map(EditorBrowser.RowPart::path).toList().equals(List.of("branches.1.actions", "branches.2.actions", "else")), "the lists of a choice", choose.parts());
      check(choose.parts().get(0).conditions().equals(List.of(Map.of("permission", "network.vip"))) && choose.parts().get(2).conditions() == null, "what a branch needs", choose.parts().get(0).conditions());
      EditorBrowser.ActionRow repeat = choose.parts().get(0).rows().get(1);
      check(repeat.parts().size() == 1 && repeat.parts().get(0).rows().get(0).type().equals("title") && repeat.fields().get("times").equals("3"), "a list two levels down", repeat);
      EditorBrowser.ActionRow random = row(env, "gift", 2);
      check(random.parts().stream().map(EditorBrowser.RowPart::weight).toList().equals(List.of("9", "1")), "the weights of a draw", random.parts());
      EditorBrowser.ActionRow last = row(env, "gift", 3);
      check(last.fields().get("to").equals("server") && last.conditions().get("if").equals(List.of(Map.of("permission", "a.b"))) && !last.fields().containsKey("if") && last.foreignFields().isEmpty(), "for whom and only if", last);
      EditorBrowser.ActionRow wait = list(env, TRIGGER, "away").entries().get(0);
      check(wait.conditions().containsKey("until") && wait.parts().get(0).path().equals("otherwise") && wait.parts().get(0).there(), "what a wait is for", wait);
      EditorBrowser.ActionList hourly = list(env, TRIGGER, "hourly");
      check(hourly.types().contains("broadcast") && !hourly.types().contains("variable") && hourly.typesInside().contains("run_trigger") && hourly.typesInside().containsAll(hourly.types()), "what may stand in a list below 'for_each'", hourly.typesInside());
      check(list(env, COMMAND, "plain").typesInside().isEmpty(), "elsewhere it is the same everywhere");
   }

   private static void inside() throws Exception {
      Env env = env();
      EditorActor actor = admin();
      String first = "actions.2.branches.1.actions";
      EditorBrowser.Operation added = env.browser.addAction(actor, COMMAND, "gift", first, "message", Map.of("message", "more"));
      check(whole(added) && texts(row(env, "gift", 1).parts().get(0)).equals(List.of("vip", "repeat", "more")), "added at the end of the branch", texts(row(env, "gift", 1).parts().get(0)));
      env.browser.editAction(actor, COMMAND, "gift", first, 2, null, Map.of("message", "changed", "if", List.of(Map.of("server", "hub"))));
      EditorBrowser.ActionRow changed = row(env, "gift", 1).parts().get(0).rows().get(2);
      check(changed.fields().get("message").equals("changed") && changed.conditions().get("if").equals(List.of(Map.of("server", "hub"))), "changed, with a condition of its own", changed);
      env.browser.editAction(actor, COMMAND, "gift", first, 2, null, Map.of("if", List.of(), "to", ""));
      check(row(env, "gift", 1).parts().get(0).rows().get(2).conditions().isEmpty() && !yaml(env, "gift").contains("hub"), "without it again", yaml(env, "gift"));
      env.browser.duplicateAction(actor, COMMAND, "gift", first, 2);
      env.browser.moveAction(actor, COMMAND, "gift", first, 3, -1);
      check(row(env, "gift", 1).parts().get(0).rows().size() == 4, "copied and moved");
      env.browser.deleteAction(actor, COMMAND, "gift", first, 3);
      env.browser.addAction(actor, COMMAND, "gift", first + ".2.actions", "sound", Map.of("sound", "entity.player.levelup"));
      check(row(env, "gift", 1).parts().get(0).rows().get(1).parts().get(0).rows().size() == 2, "two levels down", row(env, "gift", 1));
      env.browser.deleteAction(actor, COMMAND, "gift", "actions.2.else", 0);
      check(!row(env, "gift", 1).parts().get(2).there() && !yaml(env, "gift").contains("else"), "the last of an 'else' takes it along", yaml(env, "gift"));
      env.browser.addAction(actor, COMMAND, "gift", "actions.2.else", "message", Map.of("message", "again"));
      check(texts(row(env, "gift", 1).parts().get(2)).equals(List.of("again")), "and the first brings it back");
      check(yaml(env, "gift").contains("# who gets what"), "the comment above the action stays", yaml(env, "gift"));
      EditorBrowser.Operation copy = env.browser.duplicateAction(actor, COMMAND, "gift", "actions", 1);
      env.browser.addAction(actor, COMMAND, "gift", "actions.3.else", "message", Map.of("message", "only here"));
      check(whole(copy) && row(env, "gift", 1).parts().get(2).rows().size() == 1 && row(env, "gift", 2).parts().get(2).rows().size() == 2, "a copy shares nothing with what it is a copy of");
   }

   private static EditorBrowser.Operation branch(Env env, int index, String op, int branch, int delta, Map<String, Object> values) {
      return env.browser.changeBranch(admin(), COMMAND, "gift", "", "actions", index, new ActionLists.BranchChange(op, branch, delta, values));
   }

   private static void branches() throws Exception {
      Env env = env();
      EditorBrowser.Operation fresh = branch(env, 1, "add", -1, 0, Map.of());
      check(!whole(fresh), "it says that a branch needs conditions", fresh.validation().problems().entries());
      check(row(env, "gift", 1).parts().size() == 4 && row(env, "gift", 1).parts().get(2).conditions().equals(List.of()), "a new one stands before the 'else', without conditions", row(env, "gift", 1).parts());
      EditorBrowser.Operation set = branch(env, 1, "set", 2, 0, Map.of("if", List.of(Map.of("any", List.of(Map.of("server", "a"), Map.of("server", "b"))))));
      check(whole(set), "a branch may do nothing", set.validation().problems().entries());
      EditorBrowser.Operation filled = env.browser.addAction(admin(), COMMAND, "gift", "actions.2.branches.3.actions", "message", Map.of("message", "third"));
      check(whole(filled), "with one it is whole", filled.validation().problems().entries());
      branch(env, 1, "move", 2, -2, Map.of());
      check(texts(row(env, "gift", 1).parts().get(0)).equals(List.of("third")), "moved to the top");
      branch(env, 1, "copy", 0, 0, Map.of());
      check(texts(row(env, "gift", 1).parts().get(1)).equals(List.of("third")) && row(env, "gift", 1).parts().size() == 5, "copied");
      branch(env, 1, "remove", 0, 0, Map.of());
      check(row(env, "gift", 1).parts().size() == 4, "taken out");
      EditorBrowser.Operation weight = branch(env, 2, "set", 1, 0, Map.of("weight", "5"));
      check(whole(weight) && row(env, "gift", 2).parts().get(1).weight().equals("5") && yaml(env, "gift").contains("weight: 5"), "a weight is a number", yaml(env, "gift"));
   }

   private static void fresh() throws Exception {
      Env env = env();
      EditorActor actor = admin();
      env.browser.addAction(actor, COMMAND, "plain", "choose", Map.of());
      check(row(env, "plain", 2).parts().size() == 2 && !row(env, "plain", 2).parts().get(1).there(), "a choice begins with one branch", row(env, "plain", 2));
      env.browser.addAction(actor, COMMAND, "plain", "random", Map.of());
      check(row(env, "plain", 3).parts().stream().map(EditorBrowser.RowPart::weight).toList().equals(List.of("1", "1")), "a draw with two", row(env, "plain", 3));
      env.browser.addAction(actor, COMMAND, "plain", "repeat", Map.of("times", "3"));
      env.browser.addAction(actor, COMMAND, "plain", "wait_for", Map.of("within", "30s"));
      check(row(env, "plain", 4).parts().size() == 1 && row(env, "plain", 5).conditions().get("until").equals(List.of()), "a repeat with its list, a wait with nothing to wait for yet", row(env, "plain", 5));
      Env other = env();
      EditorBrowser.Operation message = other.browser.addAction(actor, TRIGGER, "hourly", "message", Map.of("message", "hi"));
      check(whole(message) && list(other, TRIGGER, "hourly").entries().get(1).fields().get("to").equals("everyone"), "where nobody started it, a message is for everyone", message.validation().problems().entries());
      EditorBrowser.Operation below = other.browser.addAction(actor, TRIGGER, "hourly", "actions.1.actions", "message", Map.of("message", "hi"));
      check(whole(below) && !list(other, TRIGGER, "hourly").entries().get(0).parts().get(0).rows().get(1).fields().containsKey("to"), "below 'for_each' it is for that player");
      env.browser.editAction(actor, COMMAND, "plain", 4, "animation", Map.of());
      check(!row(env, "plain", 4).fields().containsKey("while") && row(env, "plain", 4).parts().isEmpty(), "another type leaves nothing behind that means something else", row(env, "plain", 4));
   }

   private static void refusals() throws Exception {
      Env env = env();
      for (String place : List.of("actions.9.else", "actions.2.branches.7.actions", "actions.1.actions", "actions.2.actions", "actions.2.branches.1.else", "actions.2", "actions..else", "nothing.1.actions")) {
         check(refused(() -> env.browser.addAction(admin(), COMMAND, "gift", place, "message", Map.of("message", "x"))), "no list at " + place);
      }
      check(refused(() -> branch(env, 0, "add", -1, 0, Map.of())) && refused(() -> branch(env, 1, "remove", 5, 0, Map.of())), "no branches there, or not so many");
      check(refused(() -> branch(env, 1, "set", 0, 0, Map.of("weight", 3))) && refused(() -> branch(env, 2, "set", 0, 0, Map.of("if", List.of()))), "a choice has conditions, a draw has weights");
      branch(env, 2, "remove", 0, 0, Map.of());
      check(refused(() -> branch(env, 2, "remove", 0, 0, Map.of())), "the last branch stays");
      check(refused(() -> branch(env, 1, "move", 0, -1, Map.of())) && refused(() -> branch(env, 1, "twist", 0, 0, Map.of())), "past the end, or an unknown change");
   }

   private static boolean refused(Runnable job) {
      try {
         job.run();
         return false;
      } catch (EditorBrowser.EditorOperationException expected) {
         return true;
      }
   }

   private static void tried() throws Exception {
      Env env = env();
      String vip = text(trace(env, COMMAND, "gift", "permission network.vip server hub line /gift"));
      check(vip.contains("branch 1") && vip.contains("title") && !vip.contains("branch 2: server"), "the first branch that holds, and no other", vip);
      check(vip.contains("90 % of the time") && vip.contains("10 % of the time"), "a draw says how likely each is", vip);
      check(vip.contains("left out: its conditions do not hold"), "what is left out, and why", vip);
      String lobby = text(trace(env, COMMAND, "gift", "permission none server lobby line /gift"));
      check(lobby.contains("branch 2: server") && lobby.contains("remaining actions: not reached (it ends before them)") && !lobby.contains("% of the time"), "after a stop nothing", lobby);
      String neither = text(trace(env, COMMAND, "gift", "permission none server hub line /gift"));
      check(neither.contains("when none of them holds") && neither.contains("% of the time"), "neither of them", neither);
      String unknown = text(trace(env, COMMAND, "gift", "line /gift"));
      check(unknown.contains("[UNKNOWN] branch 1") && unknown.contains("it may end here") && unknown.contains("only when its conditions hold"), "what nobody can tell", unknown);
      String late = text(trace(env, TRIGGER, "away", "event server_switch server hub"));
      check(late.contains("waits until") && late.contains("when 30s are over") && late.contains("'late'"), "a wait, and what comes when it takes too long", late);
      String there = text(trace(env, TRIGGER, "away", "event server_switch server survival"));
      check(there.contains("goes on at once") && !there.contains("'late'"), "nothing to wait for", there);
      branch(env, 2, "set", 0, 0, Map.of("weight", 3));
      String preview = String.join("\n", ((EditorBrowser.FlowView)env.browser.flow(admin())).preview().render());
      check(preview.contains("branch 1: 75 % of the time") && preview.contains("for: server") && preview.contains("branch 2: "), "the preview in words has the branches", preview);
   }

   private static void shown() throws Exception {
      Env env = env();
      ShowPlan plan = env.browser.showing(admin(), COMMAND, "gift", "").plan();
      check(plan.steps().stream().map(ShowPlan.Step::type).toList().equals(List.of("message", "message", "title", "delay", "title", "delay", "title", "message", "message")), "the first branch, every turn, the likeliest draw",
         plan.steps().stream().map(ShowPlan.Step::type).toList());
      check(plan.steps().get(2).values().get("turns_left").equals("2") && plan.steps().get(6).values().get("turns_left").equals("0"), "each turn knows its number", plan.steps().get(2).values());
      check(plan.steps().get(8).forOthers() && !plan.steps().get(0).forOthers(), "what others get is said");
      check(plan.leftOut().contains(new ShowPlan.LeftOut("choose", "", 2)) && plan.leftOut().contains(new ShowPlan.LeftOut("random", "", 1)), "and how many branches are not shown", plan.leftOut());
   }

   private static void privileged() throws Exception {
      for (String[] one : new String[][] {
         {"{type: connect, server: a}", "no"}, {"{type: connect, server: a, to: player}", "no"}, {"{type: connect, server: a, to: everyone}", "yes"},
         {"{type: player_command, command: x, runs-on: velocity}", "no"}, {"{type: player_command, command: x, runs-on: velocity, to: server}", "yes"},
         {"{type: message, message: x, to: everyone}", "no"}, {"{type: for_each, players: everyone, actions: [{type: choose, branches: [{if: [], actions: [{type: connect, server: a}]}]}]}", "yes"},
         {"{type: for_each, players: everyone, actions: [{type: message, message: x}]}", "no"}, {"{type: repeat, times: 2, actions: [{type: kick, message: x}]}", "yes"}
      }) {
         check(DraftInspector.hasPrivilegedActions(DraftDocuments.load("x:\n  actions: [" + one[0] + "]\n")) == one[1].equals("yes"), one[1] + ": " + one[0]);
      }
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
         JsonObject read = json(ask.apply("/api/commands/gift/actions", null).body()).getAsJsonObject().getAsJsonObject("actions");
         JsonObject choose = read.getAsJsonArray("items").get(1).getAsJsonObject();
         check(choose.getAsJsonArray("parts").size() == 3 && choose.getAsJsonArray("parts").get(0).getAsJsonObject().getAsJsonArray("items").size() == 2, "GET actions with their branches", choose);
         JsonObject schemas = read.getAsJsonObject("schemas");
         check(schemas.getAsJsonArray("message").toString().contains("\"common\":true") && schemas.getAsJsonArray("choose").toString().contains("BRANCHES"), "the fields all share are marked", schemas.get("message"));
         HttpResponse<String> added = ask.apply("/api/commands/gift/actions", "{\"op\":\"add\",\"slot\":\"actions.2.else\",\"type\":\"message\",\"fields\":{\"message\":\"n\",\"to\":\"everyone\"}}");
         JsonObject answer = json(added.body()).getAsJsonObject();
         check(added.statusCode() == 200 && answer.getAsJsonObject("actions").getAsJsonArray("items").size() == 4, "an edit inside answers with the whole list", added.body());
         HttpResponse<String> branch = ask.apply("/api/commands/gift/actions", "{\"op\":\"branch\",\"slot\":\"actions\",\"index\":1,\"change\":\"set\",\"branch\":0,\"values\":{\"if\":[{\"server\":\"x\"}]}}");
         check(branch.statusCode() == 200 && yaml(env, "gift").contains("server: x"), "a branch is set", branch.body());
         check(ask.apply("/api/commands/gift/actions", "{\"op\":\"add\",\"slot\":\"actions.9.else\",\"type\":\"message\",\"fields\":{\"message\":\"n\"}}").statusCode() / 100 == 4, "a list that is not there");
         // a trigger answers with all of its lists, and one that follows a failure can be taken away as a whole
         String hourly = "/api/triggers/hourly/actions";
         JsonObject whole = json(ask.apply(hourly, null).body()).getAsJsonObject().getAsJsonObject("handlers");
         check(whole.keySet().equals(java.util.Set.of("on_failure", "on_error")) && whole.getAsJsonObject("on_failure").getAsJsonArray("items").isEmpty() && !whole.getAsJsonObject("on_failure").has("schemas")
            && whole.getAsJsonObject("on_failure").has("types"), "the lists that follow a failure come with the first one, without saying again what is the same", whole.keySet().toString());
         for (int round = 0; round < 2; round++) {
            ask.apply(hourly, "{\"op\":\"add\",\"slot\":\"on_failure\",\"type\":\"broadcast\",\"fields\":{\"message\":\"n\"}}");
         }
         int held = json(ask.apply(hourly, null).body()).getAsJsonObject().getAsJsonObject("handlers").getAsJsonObject("on_failure").getAsJsonArray("items").size();
         HttpResponse<String> cleared = ask.apply(hourly, "{\"op\":\"clear\",\"slot\":\"on_failure\"}");
         String written = json(ask.apply("/api/triggers/hourly/yaml", null).body()).toString();
         check(held == 2 && cleared.statusCode() == 200 && json(cleared.body()).getAsJsonObject().getAsJsonObject("actions").getAsJsonArray("items").isEmpty() && !written.contains("on_failure"),
            "two actions after a failure, taken away with one press: nothing of the list stays in the file", held + " " + cleared.body());
         check(ask.apply(hourly, "{\"op\":\"clear\",\"slot\":\"actions\"}").statusCode() / 100 == 4, "what it does cannot be taken away like that", "");
         JsonObject proxy = json(ask.apply("/api/triggers/hourly/actions", null).body()).getAsJsonObject().getAsJsonObject("actions");
         check(proxy.has("typesInside") && proxy.getAsJsonObject("schemas").has("run_trigger"), "what may stand below 'for_each', with its fields");
      } finally {
         server.stop();
      }
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private record Env(EditorBrowser browser) {
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("vc-branches-");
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
