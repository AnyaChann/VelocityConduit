import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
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
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M10c checks: the shared write-target policy (editor-managed + built-in default sources), the action block editor
 * (add/copy/remove/reorder/edit) on a detached draft, unknown-field preservation, and the web draft-mutation routes.
 *
 * <p>No proxy and no Velocity runtime: the browser core is built exactly as the M8c/M10b checks build it, and the web
 * layer is driven over loopback HTTP. Unit/loopback checks do not claim a real-proxy or real-browser result.
 */
public class M10cCheck {
   private static int passed;
   private static int failed;

   private static final String DEFAULT_COMMANDS = """
      builtin:
        type: sequence
        command: builtin
        enabled: true
        actions:
          - type: message
            message: "built in"
            x-note: keep-default
          - type: sound
            sound: ui.toast.in
      alert:
        type: broadcast
        command: alert [message:greedy_string]
        message: "<red>Heads up</red>"
        x-owner: ops
      """;

   private static final String MANUAL_COMMANDS = """
      greet:
        command: greet [message:greedy_string]
        type: broadcast
        message: "Hello %player%"
        x-owner: ops-team
      """;

   private static final String MANAGED_COMMANDS = """
      alpha:
        type: sequence
        command: alpha
        enabled: true
        actions:
          - type: message
            message: "first"
            x-note: keep-me
      """;

   public static void main(String[] args) throws Exception {
      section("policy: source classes and writability", M10cCheck::policy);
      section("core: all source classes are writable", M10cCheck::defaultWrites);
      section("core: block add/copy/remove/reorder/edit", M10cCheck::blocks);
      section("core: unknown fields are preserved", M10cCheck::unknownFields);
      section("web: action list view and schema", M10cCheck::webView);
      section("web: block mutations edit the draft only", M10cCheck::webMutations);
      section("web: trigger action blocks are editable (M10 fix B)", M10cCheck::webTriggerBlocks);
      section("web: command field/form editing (M10 fix B)", M10cCheck::webCommandForm);
      section("web: sequence invocation command is editable alongside its actions", M10cCheck::webSequenceCommandForm);
      section("web: manual editable, csrf and permission checks", M10cCheck::webRefusals);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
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
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   // ---- actors -------------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   // ---- policy -------------------------------------------------------------------------------------

   private static void policy() {
      check(TargetPolicy.classify("commands/_editor.yml") == TargetPolicy.Source.MANUAL, "a filename alone cannot prove editor ownership");
      check(TargetPolicy.classify("commands/default.yaml") == TargetPolicy.Source.DEFAULT, "the shipped commands default is default class");
      check(TargetPolicy.classify("triggers/default.yaml") == TargetPolicy.Source.DEFAULT, "the shipped triggers default is default class");
      check(TargetPolicy.classify("commands/greet.yml") == TargetPolicy.Source.MANUAL, "a hand-authored file is manual");
      check(TargetPolicy.classify("commands/default.yaml").writable(), "the built-in default is writable");
      check(TargetPolicy.classify("commands/_editor.yml").writable(), "a manually named underscore YAML remains editable");
      check(TargetPolicy.classify("commands/greet.yml").writable(), "a hand-authored file is writable");
      check(!TargetPolicy.classify("commands/default.yaml").requiresConfirmation(), "editing the built-in default does not require a console apply token");
      check(!TargetPolicy.classify("commands/greet.yml").requiresConfirmation(), "editing a manual YAML source does not require a console apply token");
      check(!TargetPolicy.classify("commands/_editor.yml").requiresConfirmation(), "an underscore filename alone never proves editor ownership, but editing the YAML does not require a console token");
      check(TargetPolicy.classify((String)null) == TargetPolicy.Source.MANUAL, "a null source is manual");
   }

   // ---- core: default source writability ------------------------------------------------------------

   private static void defaultWrites() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      DefinitionEntry builtin = browser.catalog().find(DraftTarget.Kind.COMMAND, "builtin").orElseThrow();
      check(builtin.origin().equals("default"), "the built-in entry reports the 'default' origin");

      EditorBrowser.Operation add = browser.addAction(editor, DraftTarget.Kind.COMMAND, "builtin", "delay", Map.of("delay", "1s"));
      check(add.validation().ok(), "adding an action to a built-in default validates");
      check(
         add.session().target().sourceName().equals("commands/default.yaml"),
         "the draft targets the built-in default file, not a client path"
      );

      Actor enabler = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation disable = browser.setEnabled(enabler, DraftTarget.Kind.COMMAND, "builtin", false);
      check(disable.session().target().sourceName().equals("commands/default.yaml"), "disabling a built-in default opens a draft on the default file");
      check(disable.validation().ok(), "the disabled built-in default still validates");

      Actor manualEnabler = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation manualDisable = browser.setEnabled(manualEnabler, DraftTarget.Kind.COMMAND, "greet", false);
      check(manualDisable.validation().ok()
            && manualDisable.session().target().sourceName().equals("commands/manual.yml"),
         "enabling/disabling a manual definition stages changes against its original YAML file");

      Actor manualDeleter = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation manualDelete = browser.delete(manualDeleter, DraftTarget.Kind.COMMAND, "greet");
      check(manualDelete.validation().ok()
            && manualDelete.session().target().sourceName().equals("commands/manual.yml"),
         "deleting a manual definition is allowed in a detached draft");
   }

   // ---- core: block operations ---------------------------------------------------------------------

   private static void blocks() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      browser.addAction(editor, DraftTarget.Kind.COMMAND, "alpha", "sound", Map.of("sound", "ui.toast.in"));
      DraftSession session = browser.service().sessions().find(editor.id()).orElseThrow();
      check(actions(session, "alpha").size() == 2, "an action is appended to the managed sequence");

      check(
         expectMessage(() -> browser.addAction(editor, DraftTarget.Kind.COMMAND, "alpha", "message", Map.of("message", "  ")))
            .contains("required field 'message'"),
         "adding an action with a blank required field is rejected by the shared editor core"
      );
      check(actions(session, "alpha").size() == 2, "a rejected incomplete action does not enter the draft");
      check(
         expectMessage(() -> browser.editAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, null, Map.of("message", "")))
            .contains("required field 'message'"),
         "saving an action with an empty required field is rejected"
      );
      check("first".equals(actions(session, "alpha").get(0).get("message")), "a rejected incomplete edit leaves the original block intact");

      browser.duplicateAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0);
      List<Map<String, Object>> afterCopy = actions(session, "alpha");
      check(afterCopy.size() == 3, "copy inserts one block");
      check(
         ActionLists.typeOf(afterCopy.get(1)).equals("message") && "first".equals(afterCopy.get(1).get("message")),
         "the copy is inserted directly after the original"
      );

      browser.editAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, null, Map.of("message", "second"));
      check("second".equals(actions(session, "alpha").get(0).get("message")), "edit replaces a block's field");

      browser.moveAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, 1);
      List<Map<String, Object>> moved = actions(session, "alpha");
      check("first".equals(moved.get(0).get("message")) && "second".equals(moved.get(1).get("message")), "move swaps the two blocks");

      browser.deleteAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0);
      check(actions(session, "alpha").size() == 2, "remove drops one block");

      check(
         expectMessage(() -> browser.moveAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, -1)).contains("already at the top"),
         "moving the first block up is refused"
      );
   }

   // ---- core: unknown fields -----------------------------------------------------------------------

   private static void unknownFields() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      browser.addAction(editor, DraftTarget.Kind.COMMAND, "alpha", "delay", Map.of("delay", "1s"));
      DraftSession session = browser.service().sessions().find(editor.id()).orElseThrow();
      check(actions(session, "alpha").get(0).containsKey("x-note"), "the fixture action carries a foreign field");

      browser.duplicateAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0);
      List<Map<String, Object>> duplicated = actions(session, "alpha");
      check(duplicated.get(1).containsKey("x-note"), "a copied block keeps the foreign field");
      check("keep-me".equals(duplicated.get(1).get("x-note")), "the copied foreign field keeps its value");

      browser.editAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, null, Map.of("message", "second"));
      check(actions(session, "alpha").get(0).containsKey("x-note"), "an edited block keeps the foreign field");

      browser.moveAction(editor, DraftTarget.Kind.COMMAND, "alpha", 0, 1);
      check(
         actions(session, "alpha").get(0).containsKey("x-note") || actions(session, "alpha").get(1).containsKey("x-note"),
         "a moved block keeps the foreign field"
      );

      EditorBrowser.ActionList list = (EditorBrowser.ActionList)browser.draftActionList(editor, DraftTarget.Kind.COMMAND, "alpha");
      boolean reported = false;
      for (EditorBrowser.ActionRow row : list.entries()) {
         if (row.foreignFields().contains("x-note")) {
            reported = true;
         }
      }

      check(reported, "the block view points out the preserved foreign field");
   }

   // ---- web ----------------------------------------------------------------------------------------

   private static void webView() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> list = harness.get("/api/commands/builtin/actions");
         check(list.statusCode() == 200, "the action list route responds");
         check(list.body().contains("\"schemas\""), "the route exposes the per-type field schema");
         check(list.body().contains("\"types\""), "the route exposes the valid action types");
         check(list.body().contains("\"items\""), "the route returns the action blocks");
         check(list.body().contains("x-note"), "the block view reports the preserved foreign field");

         HttpResponse<String> detail = harness.get("/api/commands/builtin");
         check(detail.body().contains("\"canEditHere\":true"), "a built-in default command reports itself editable");
         check(detail.body().contains("\"origin\":\"default\""), "the built-in default is labelled default");
      } finally {
         harness.close();
      }
   }

   private static void webMutations() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         String before = Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);

         HttpResponse<String> add = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
         check(add.statusCode() == 200, "a web add is accepted");
         check(add.body().contains("\"validation\":{\"ok\":true") || add.body().contains("\"ok\":true"), "the added block validates");
         check(add.body().contains("commands/default.yaml"), "the web draft targets the built-in default file");
         check(add.body().contains("\"delay\""), "the refreshed action list shows the new block");

         HttpResponse<String> copy = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"copy\",\"index\":0}");
         check(copy.statusCode() == 200, "a web copy is accepted");
         check(copy.body().contains("keep-default"), "the copied built-in block keeps its foreign field");

         HttpResponse<String> move = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"move\",\"index\":0,\"delta\":1}");
         check(move.statusCode() == 200, "a web reorder is accepted");

         HttpResponse<String> edit = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"edit\",\"index\":0,\"type\":\"message\",\"fields\":{\"message\":\"edited\"}}");
         check(edit.statusCode() == 200, "a web edit is accepted");
         check(edit.body().contains("edited"), "the edited value is reflected");

         HttpResponse<String> remove = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"remove\",\"index\":0}");
         check(remove.statusCode() == 200, "a web remove is accepted");

         String after = Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);
         check(before.equals(after), "no web mutation writes the file (the draft is detached)");

         HttpResponse<String> bad = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"wat\"}");
         check(bad.statusCode() == 400, "an unknown op is refused");
      } finally {
         harness.close();
      }
   }

   private static void webTriggerBlocks() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         String before = Files.readString(harness.dir.resolve("triggers/default.yaml"), StandardCharsets.UTF_8);

         HttpResponse<String> list = harness.get("/api/triggers/builtin_welcome/actions");
         check(list.statusCode() == 200, "the trigger action list route responds");
         check(list.body().contains("\"types\""), "the trigger route exposes the valid action types");
         check(list.body().contains("run_trigger") && list.body().contains("title"), "a player trigger offers run_trigger and title");
         check(list.body().contains("\"previewMode\""), "the trigger block view carries the preview mode");

         HttpResponse<String> add = harness.postJson(
            "/api/triggers/builtin_welcome/actions", "{\"op\":\"add\",\"type\":\"run_trigger\",\"fields\":{\"trigger\":\"other\"}}"
         );
         check(add.statusCode() == 200, "a web trigger add is accepted");
         check(add.body().contains("run_trigger"), "the refreshed trigger list shows the new block");

         // M13F F2: the trigger Draft holds unsaved edits, so opening a command over it needs an explicit Discard.
         check(harness.postJson("/api/draft/discard", "{}").statusCode() == 200, "the trigger draft is discarded before switching targets");

         HttpResponse<String> cmdAdd = harness.postJson(
            "/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"run_trigger\",\"fields\":{\"trigger\":\"x\"}}"
         );
         check(cmdAdd.statusCode() == 200, "a command sequence takes run_trigger too (M43d)");

         String after = Files.readString(harness.dir.resolve("triggers/default.yaml"), StandardCharsets.UTF_8);
         check(before.equals(after), "no trigger block mutation writes the file (the draft is detached)");

         HttpResponse<String> proxy = harness.get("/api/triggers/proxy_beat/actions");
         check(proxy.statusCode() == 200, "the proxy-wide trigger action list responds");
         check(proxy.body().contains("console_command"), "a proxy-wide trigger offers console_command");
         check(!proxy.body().replaceAll("(?s).*\"types\":\\[([^\\]]*)\\].*", "$1").contains("run_trigger"), "a proxy-wide trigger does not offer run_trigger");
      } finally {
         harness.close();
      }
   }

   private static void webCommandForm() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> detail = harness.get("/api/commands/alert");
         check(detail.statusCode() == 200, "a non-sequence command detail responds");
         check(detail.body().contains("\"form\":{"), "a non-sequence command detail includes the command form");
         check(detail.body().contains("\"types\":["), "the form exposes the type choices");
         check(detail.body().contains("\"message\""), "the broadcast form exposes its message field");

         String before = Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);
         HttpResponse<String> form = harness.postJson(
            "/api/commands/alert/form", "{\"type\":\"message_self\",\"fields\":{\"message\":\"hello\"}}"
         );
         check(form.statusCode() == 200, "a whole-form edit is accepted");
         check(form.body().contains("\"type\":\"message_self\""), "the updated form reflects the new type");
         check(form.body().contains("hello"), "the updated form reflects the new field value");

         HttpResponse<String> field = harness.postJson("/api/commands/alert/field", "{\"field\":\"message\",\"value\":\"bye\"}");
         check(field.statusCode() == 200, "a single-field edit is accepted");
         check(field.body().contains("bye"), "the updated form reflects the field edit");

         HttpResponse<String> bad = harness.postJson("/api/commands/alert/field", "{\"field\":\"actions\",\"value\":\"x\"}");
         check(bad.statusCode() == 400, "a field not valid for the type is refused");

         String after = Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);
         check(before.equals(after), "no form/field mutation writes the file (the draft is detached)");
      } finally {
         harness.close();
      }
   }

   private static void webSequenceCommandForm() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> sequence = harness.get("/api/commands/builtin");
         check(sequence.statusCode() == 200, "a sequence command detail responds");
         check(sequence.body().contains("\"form\":{\"type\":\"sequence\"")
               && sequence.body().contains("\"key\":\"command\""),
            "a sequence exposes its invocation command field as well as its action editor");
         String beforeSequence = Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);
         HttpResponse<String> commandField = harness.postJson("/api/commands/builtin/field",
            "{\"field\":\"command\",\"value\":\"/sequence-call-test\"}");
         check(commandField.statusCode() == 200 && commandField.body().contains("/sequence-call-test")
               && commandField.body().contains("\"type\":\"sequence\""),
            "a sequence invocation command can be set through the shared draft field route");
         HttpResponse<String> updatedSequence = harness.get("/api/commands/builtin");
         check(updatedSequence.statusCode() == 200 && updatedSequence.body().contains("/sequence-call-test"),
            "the sequence detail reflects its updated invocation command");
         check(Files.readString(harness.dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8).equals(beforeSequence),
            "editing a sequence invocation command does not write the live YAML before Review & apply");

         // M22: the page script is every /js file index.html loads, each fetched from the server
         StringBuilder script = new StringBuilder();
         boolean served = true;
         for (String path : WebSources.scriptPaths(harness.get("/").body())) {
            HttpResponse<String> part = harness.get(path);
            served &= part.statusCode() == 200;
            script.append(part.body()).append('\n');
         }
         String appBody = script.toString();
         check(served && appBody.contains("renderCommandForm(d.form, d.name, true)")
               && appBody.contains("sequenceInvocationOnly ? t(\"ui.renderCommandForm.invocationFields\") : t(\"ui.renderCommandForm.commandFields\")")
               && uiText(appBody, "Invocation fields") && uiText(appBody, "Command fields"),
            "the browser renders sequence invocation fields alongside the action-block editor");
         // The type is picked in commandTypePicker (a chip and a list, like a trigger's events); the select under it is only
         // the form's value. A pick still submits with typeChanged = true, for sequences too.
         check(appBody.contains("commandTypePicker(select, function () { submitForm(name, true); })")
               && !appBody.contains("select.hidden = true")
               && appBody.contains("filter(function (spec) { return spec.common; })") && appBody.contains("if (commonOnly && common.indexOf(key) < 0) return;"),
            "the Type selector stays visible for sequences and switches without sending stale type-specific fields or coercing enabled");

         HttpResponse<String> toBroadcast = harness.postJson("/api/commands/builtin/form",
            "{\"type\":\"broadcast\",\"fields\":{\"command\":\"/sequence-call-test\",\"message\":\"hello\"}}");
         check(toBroadcast.statusCode() == 200 && toBroadcast.body().contains("\"type\":\"broadcast\""),
            "a sequence can be switched to another command type");
         HttpResponse<String> broadcastDetail = harness.get("/api/commands/builtin");
         check(broadcastDetail.statusCode() == 200 && broadcastDetail.body().contains("\"form\":{\"type\":\"broadcast\""),
            "switching away from sequence refreshes the detail to the ordinary command form");

         HttpResponse<String> toSequence = harness.postJson("/api/commands/builtin/form",
            "{\"type\":\"sequence\",\"fields\":{\"command\":\"/sequence-call-test\"}}");
         check(toSequence.statusCode() == 200 && toSequence.body().contains("\"type\":\"sequence\""),
            "a command can be switched back to sequence");
         HttpResponse<String> sequenceAgain = harness.get("/api/commands/builtin");
         check(sequenceAgain.statusCode() == 200 && sequenceAgain.body().contains("\"form\":{\"type\":\"sequence\""),
            "switching back to sequence refreshes the command detail");
         HttpResponse<String> sequenceActions = harness.get("/api/commands/builtin/actions");
         check(sequenceActions.statusCode() == 200
               && sequenceActions.body().contains("\"route\":\"builtin.actions\"")
               && sequenceActions.body().contains("\"type\":\"sequence\"")
               && sequenceActions.body().contains("built in")
               && sequenceActions.body().contains("ui.toast.in"),
            "switching back to sequence restores the actions that the type switch kept as inactive (M13F F4.4: a switch never deletes data)");
      } finally {
         harness.close();
      }
   }

   private static void webRefusals() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path manualPath = harness.dir.resolve("commands/manual.yml");
         String beforeManual = Files.readString(manualPath, StandardCharsets.UTF_8);
         HttpResponse<String> manual = harness.postJson("/api/commands/greet/enabled", "{\"enabled\":false}");
         check(manual.statusCode() == 200 && manual.body().contains("\"enabled\":false")
               && manual.body().contains("\"changed\":true"),
            "the web API hot-disables a hand-written YAML definition");
         String afterHotToggle = Files.readString(manualPath, StandardCharsets.UTF_8);
         check(!afterHotToggle.equals(beforeManual) && afterHotToggle.contains("enabled: false"),
            "hot Enable/Disable writes the manual source immediately through the safe-save path");
         String withoutInsertedFlag = afterHotToggle.replace("  enabled: false\n", "");
         check(withoutInsertedFlag.equals(beforeManual) || withoutInsertedFlag.equals(beforeManual + "\n"),
            "adding the missing enabled flag preserves all original manual YAML presentation");
         HttpResponse<String> afterToggleSession = harness.get("/api/session");
         check(afterToggleSession.statusCode() == 200 && !afterToggleSession.body().contains("\"enabledChanged\":true"),
            "hot Enable/Disable does not leave a draft or staged override");

         HttpResponse<String> noCsrf = harness.postJsonNoCsrf("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
         check(noCsrf.statusCode() == 403, "a mutation without the csrf header is refused");

         harness.actors.remove(harness.editor.id());
         HttpResponse<String> revoked = harness.postJson("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
         check(revoked.statusCode() == 401, "a revoked session cannot mutate a draft");

         Harness readOnly = harness(EditorPermission.BROWSE);
         try {
            readOnly.login();
            HttpResponse<String> noEdit = readOnly.postJson("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
            check(noEdit.statusCode() == 403, "a browse-only session cannot mutate a draft");
         } finally {
            readOnly.close();
         }
      } finally {
         harness.close();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static List<Map<String, Object>> actions(DraftSession session, String name) {
      return ActionLists.readList(session.document().getSection(name).get("actions"));
   }

   private static String expectMessage(Runnable runnable) {
      try {
         runnable.run();
         return "";
      } catch (RuntimeException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }

   private static Path fixture() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS);
      write(dir.resolve("commands/manual.yml"), MANUAL_COMMANDS);
      write(dir.resolve("commands/_editor.yml"), MANAGED_COMMANDS);
      write(dir.resolve("triggers/default.yaml"), """
         builtin_welcome:
           on: join
           actions:
             - type: message
               message: "Built-in welcome"
         proxy_beat:
           on: schedule
           at: "12:00"
           actions:
             - type: broadcast
               message: "tick"
         """);
      return dir;
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m10c-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      return dir;
   }

   private static void write(Path file, String text) throws Exception {
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      Path directory = dir.resolve(kind);
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(directory)) {
         List<Path> files = listing
            .filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList();
         for (Path file : files) {
            result.add(source(dir, file));
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static EditorService service(Path dir) {
      return new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
   }

   private static EditorBrowser browser(Path dir) {
      EditorService service = service(dir);
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      return new EditorBrowser(service, catalog);
   }

   // ---- web harness --------------------------------------------------------------------------------

   private record Clock(long[] value) implements java.util.function.LongSupplier {
      @Override
      public long getAsLong() {
         return this.value[0];
      }
   }

   private static final class Harness implements AutoCloseable {
      private final Path dir;
      private final Map<UUID, EditorActor> actors;
      private final WebSessions sessions;
      private final WebServer server;
      private final HttpClient client;
      private final Actor editor;
      private String csrf;
      private String cookie;
      private boolean omitCsrf;

      private Harness(Path dir, Map<UUID, EditorActor> actors, WebSessions sessions, WebServer server, Actor editor) {
         this.dir = dir;
         this.actors = actors;
         this.sessions = sessions;
         this.server = server;
         this.editor = editor;
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private void login() throws Exception {
         this.redeem(this.sessions.startPairing(this.editor.id()));
      }

      private void redeem(String token) throws Exception {
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + token + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
         }
      }

      private HttpResponse<String> get(String path) throws Exception {
         return this.send("GET", path, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.send("POST", path, body);
      }

      private HttpResponse<String> postJsonNoCsrf(String path, String body) throws Exception {
         this.omitCsrf = true;
         try {
            return this.send("POST", path, body);
         } finally {
            this.omitCsrf = false;
         }
      }

      private HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }

         if (this.csrf != null && !this.omitCsrf) {
            request.header("X-CSRF-Token", this.csrf);
         }

         if (this.cookie != null) {
            request.header("Cookie", this.cookie);
         }

         request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static Harness harness(String... permissions) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      long[] clock = {System.currentTimeMillis()};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, new Clock(clock));
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(dir, actors, sessions, server, editor);
   }

   private static int number(String json, String key) {
      if (json == null) {
         return -1;
      }

      String needle = "\"" + key + "\":";
      int start = json.indexOf(needle);
      if (start < 0) {
         return -1;
      }

      int from = start + needle.length();
      int end = from;
      while (end < json.length() && Character.isDigit(json.charAt(end))) {
         end++;
      }

      return end == from ? -1 : Integer.parseInt(json.substring(from, end));
   }

   private static String field(String json, String key) {
      if (json == null) {
         return null;
      }

      String needle = "\"" + key + "\":\"";
      int start = json.indexOf(needle);
      return start < 0 ? null : json.substring(start + needle.length(), json.indexOf('"', start + needle.length()));
   }

   /**
    * Step 5: Weditor's text lives in the language files. A text counts as present when app.js contains it, or when the
    * English catalog holds it under a key that app.js names.
    */
   private static boolean uiText(String app, String english) {
      if (app.contains(english)) {
         return true;
      }

      for (var entry : com.bachcter.velocityconduit.i18n.LanguageCatalog.bundled().language("en").orElseThrow().messages().entrySet()) {
         String key = entry.getKey();
         String base = key.endsWith(".one") || key.endsWith(".other") ? key.substring(0, key.lastIndexOf('.')) : key;
         if (entry.getValue().contains(english.replace("{", "")) && (app.contains("\"" + key + "\"") || app.contains("\"" + base + "\""))) {
            return true;
         }
      }

      return false;
   }

}
