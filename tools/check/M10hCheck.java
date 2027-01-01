import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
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
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.TargetPolicy;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebActors;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.bachcter.velocityconduit.web.WebViews;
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
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M10h checks: the Add Definition workflow (GitHub issue #35). A permitted editor can start a brand-new Command or
 * Trigger in the web editor, edit it in the detached draft, and complete it through the shared Review &amp; apply path.
 *
 * <p>Covers: create is draft-only (no file, no reload), the new definition opens in its editor (draft-aware detail /
 * form / action list / trigger settings), name charset and length plus duplicate rejection against every source,
 * permission checks, discard leaves no trace, and a successful apply writes only the managed target. Rollback on a
 * rejected reload and one-time-code replay are covered by the existing M10d suite; this check adds the new-definition
 * apply and a rejected-reload rollback for a never-before-written target.
 *
 * <p>No proxy and no Velocity runtime: the browser core is built as the M8c/M10b/M10c checks build it, and the web
 * layer is driven over loopback HTTP. Unit/loopback checks do not claim a real-proxy or real-browser result.
 */
public class M10hCheck {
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
      alert:
        type: broadcast
        command: alert [message:greedy_string]
        message: "<red>Heads up</red>"
      """;

   private static final String MANUAL_COMMANDS = """
      greet:
        command: greet [message:greedy_string]
        type: broadcast
        message: "Hello %player%"
      """;

   private static final String DEFAULT_TRIGGERS = """
      builtin_welcome:
        on: join
        actions:
          - type: message
            message: "Built-in welcome"
      chain_root:
        on: join
        enabled: false
        actions:
          - type: message
            message: "Explorer chain root"
        then: [chain_after, chain_audit]
      chain_after:
        on: chain
        enabled: false
        actions:
          - type: message
            message: "Explorer after target"
      chain_audit:
        on: chain
        enabled: false
        actions:
          - type: message
            message: "Explorer audit target"
      """;

   public static void main(String[] args) throws Exception {
      section("core: a new command is a draft-only, disabled skeleton", M10hCheck::coreCreateCommand);
      section("core: Add command/trigger targets the selected YAML file", M10hCheck::coreCreateInSelectedFile);
      section("core: a new trigger is created with its starting event", M10hCheck::coreCreateTrigger);
      section("core: name charset, length and duplicate rejection", M10hCheck::names);
      section("core: browse-only cannot create; discard leaves no trace", M10hCheck::permissionsAndDiscard);
      section("web: static assets revalidate with ETags and need no manual version suffix", M10hCheck::staticAssetsRevalidate);
      section("web: add command opens it in the editor without writing", M10hCheck::webAddCommand);
      section("web: Add command/trigger writes to the chosen YAML target on apply", M10hCheck::webAddToSelectedFile);
      section("web: deleting default/manual YAML requires a console token", M10hCheck::deleteWholeFileConsoleConfirmation);
      section("web: add trigger requires an event, then edits settings", M10hCheck::webAddTrigger);
      section("web: duplicate/invalid names and csrf/permission refusals", M10hCheck::webRefusals);
      section("web: apply a new command writes only the managed target", M10hCheck::webApplyNewCommand);
      section("web: a rejected reload rolls back a never-written target", M10hCheck::webRollbackNewTarget);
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

   // ---- core ---------------------------------------------------------------------------------------

   private static void coreCreateCommand() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation create = browser.create(editor, DraftTarget.Kind.COMMAND, "spark");
      check(create.session().target().sourceName().equals("commands/_editor.yml"), "a new command targets the editor-managed file");
      check(TargetPolicy.writable(create.session().target()), "the new target is a writable managed source");
      check(!Files.exists(dir.resolve("commands/_editor.yml")), "creating a command writes no file");
      check(
         create.validation().ok(),
         "a new disabled placeholder validates (M8b contract: the shared core does not validate a disabled draft)"
      );

      DraftSession session = browser.service().sessions().find(editor.id()).orElseThrow();
      check(session.document().isSection("spark"), "the new command lives in the detached draft");

      EditorBrowser.Detail detail = (EditorBrowser.Detail)browser.detail(editor, DraftTarget.Kind.COMMAND, "spark");
      check(detail.entry().name().equals("spark"), "the draft-only command resolves in the detail view");
      check(detail.entry().origin().equals("editor"), "the draft-only command is labelled editor-managed");
      check(detail.canEditHere(), "the draft-only command reports itself editable");

      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)browser.draftCommandForm(editor, DraftTarget.Kind.COMMAND, "spark");
      check(form.types().contains("message_self"), "the form offers the command types");

      EditorBrowser.Operation fill = browser.applyCommandForm(editor, DraftTarget.Kind.COMMAND, "spark", "message_self", Map.of("message", "hi"));
      check(fill.validation().ok(), "once typed and given its field the new command validates");
      check(!Files.exists(dir.resolve("commands/_editor.yml")), "editing the new command still writes no file");
   }

   private static void coreCreateInSelectedFile() throws Exception {
      Path commandDir = fixture();
      EditorBrowser commandBrowser = browser(commandDir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation manualAppend = commandBrowser.create(
         editor, DraftTarget.Kind.COMMAND, "manual_added",
         Map.of("type", "sequence", "actions", List.of()), "manual.yml"
      );
      check(manualAppend.session().target().sourceName().equals("commands/manual.yml"),
         "Add command keeps the selected manual YAML file as its draft target");
      check(manualAppend.session().target().allowManualAppend() && TargetPolicy.writable(manualAppend.session().target()) && !TargetPolicy.requiresConfirmation(manualAppend.session().target()),
         "manual YAML sources are writable without console confirmation");
      check(manualAppend.validation().ok(), "the selected-file command draft validates");
      check(!Files.readString(commandDir.resolve("commands/manual.yml"), StandardCharsets.UTF_8).contains("manual_added"),
         "adding to a selected file remains draft-only until apply");
      EditorBrowser.Detail addedDetail = (EditorBrowser.Detail)commandBrowser.detail(editor, DraftTarget.Kind.COMMAND, "manual_added");
      check(addedDetail.canEditHere(), "the new command in a manual file opens as editable");
      check(addedDetail.entry().origin().equals("manual") && !addedDetail.entry().managed(),
         "a draft-only command in a manual file retains manual provenance");
      EditorBrowser.Detail existingManual = (EditorBrowser.Detail)commandBrowser.detail(editor, DraftTarget.Kind.COMMAND, "greet");
      check(existingManual.canEditHere(), "existing definitions in the selected manual file are editable too");

      Path triggerDir = fixture();
      EditorBrowser triggerBrowser = browser(triggerDir);
      Actor triggerEditor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation triggerAppend = triggerBrowser.create(
         triggerEditor, DraftTarget.Kind.TRIGGER, "selected_file_trigger", Map.of("on", List.of("join")), "default.yaml"
      );
      check(triggerAppend.session().target().sourceName().equals("triggers/default.yaml"),
         "Add trigger keeps the selected default YAML file as its draft target");
      check(TargetPolicy.writable(triggerAppend.session().target()), "the selected default YAML file remains an allowed target");
      check(triggerAppend.validation().ok(), "the selected-file trigger draft validates");
      EditorBrowser.Detail defaultAdded = (EditorBrowser.Detail)triggerBrowser.detail(
         triggerEditor, DraftTarget.Kind.TRIGGER, "selected_file_trigger"
      );
      check(defaultAdded.entry().origin().equals("default") && !defaultAdded.entry().managed(),
         "a draft-only trigger in a default file retains default provenance");
      check(!Files.exists(triggerDir.resolve("triggers/_editor.yml")),
         "adding a trigger to a selected file does not create the fallback _editor.yml");
   }

   private static void coreCreateTrigger() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation create = browser.create(editor, DraftTarget.Kind.TRIGGER, "onspawn", Map.of("on", List.of("join")));
      check(create.session().target().sourceName().equals("triggers/_editor.yml"), "a new trigger targets the editor-managed file");
      check(!Files.exists(dir.resolve("triggers/_editor.yml")), "creating a trigger writes no file");

      EditorBrowser.TriggerSettings settings = browser.draftTriggerSettings(editor, "onspawn");
      check(settings.events().contains("join"), "the settings form shows the starting event");
      check(settings.options().contains("join"), "the settings form offers the event vocabulary");
      check(settings.shownFields().contains("on") && settings.hiddenFields().contains("scope"), "the settings form reports which fields apply");
      Map<String, Object> settingsPayload = WebViews.triggerSettings(settings);
      // M16: with no integration view nothing is marked; with an inactive VeloAuth the event and condition say so.
      check(!String.valueOf(settingsPayload.get("eventInfo")).contains("needsState"), "without an integration view no event is marked as needing one");
      browser.integrationView(id -> java.util.Optional.of(new com.bachcter.velocityconduit.integration.IntegrationReport(
         id, "VeloAuth", com.bachcter.velocityconduit.integration.Integration.Kind.PLUGIN, com.bachcter.velocityconduit.integration.IntegrationState.ABSENT, "", "", 0, "")));
      Map<String, Object> marked = WebViews.triggerSettings(browser.draftTriggerSettings(editor, "onspawn"));
      Map<?, ?> eventInfo = (Map<?, ?>)marked.get("eventInfo");
      // each login source has its own event: VeloAuth's is marked while VeloAuth is absent, the proxy's and the command's are not
      check(!((Map<?, ?>)eventInfo.get("online_mode_auth_success")).containsKey("needsState") && !((Map<?, ?>)eventInfo.get("external_auth_success")).containsKey("needsState"),
         "the proxy's and the command's login events need no integration and are not marked");
      check("absent".equals(((Map<?, ?>)eventInfo.get("veloauth_auth_success")).get("needsState"))
            && "VeloAuth".equals(((Map<?, ?>)eventInfo.get("veloauth_auth_success")).get("source")) && "Velocity proxy".equals(((Map<?, ?>)eventInfo.get("join")).get("source")),
         "VeloAuth's login event is marked as needing VeloAuth and every event carries its source heading");
      check(!((Map<?, ?>)eventInfo.get("join")).containsKey("needsState"), "join needs nothing and is not marked");
      Map<?, ?> player = (Map<?, ?>)((Map<?, ?>)marked.get("conditionSchema")).get("player");
      boolean upMarked = false;
      boolean authMarked = true;
      boolean serverMarked = false;
      for (Object leaf : (List<?>)player.get("leaves")) {
         Map<?, ?> item = (Map<?, ?>)leaf;
         if ("server_up".equals(item.get("id"))) {
            upMarked = "absent".equals(item.get("needsState"));
         }
         if ("auth_method".equals(item.get("id"))) {
            authMarked = item.containsKey("needsState");
         }
         if ("server".equals(item.get("id"))) {
            serverMarked = item.containsKey("needsState");
         }
      }
      check(upMarked && !authMarked && !serverMarked, "the server_up condition of an absent integration is marked; auth_method and server are not");
      browser.integrationView(id -> java.util.Optional.of(new com.bachcter.velocityconduit.integration.IntegrationReport(
         id, "VeloAuth", com.bachcter.velocityconduit.integration.Integration.Kind.PLUGIN, com.bachcter.velocityconduit.integration.IntegrationState.ACTIVE, "1", "", 0, "")));
      check(!String.valueOf(WebViews.triggerSettings(browser.draftTriggerSettings(editor, "onspawn")).get("conditionSchema")).contains("needsState"), "an active integration marks nothing");
      browser.integrationView(null);
      Object fieldSpecs = settingsPayload.get("fieldSpecs");
      check(fieldSpecs instanceof List<?> specs && specs.stream().noneMatch(item ->
            item instanceof Map<?, ?> field && "on_failure".equals(field.get("key"))),
         "handler lists are not generic field specs any more");
      Object actionSlots = settingsPayload.get("actionSlots");
      check(actionSlots instanceof List<?> slots && slots.stream().anyMatch(item -> item instanceof Map<?, ?> slot && "on_failure".equals(slot.get("key")))
            && slots.stream().anyMatch(item -> item instanceof Map<?, ?> slot && "on_error".equals(slot.get("key")))
            && slots.stream().anyMatch(item -> item instanceof Map<?, ?> slot && "actions".equals(slot.get("key"))),
         "the web API publishes the trigger's action slots (actions, on_failure, on_error) from the slot registry");
      Object dedicated = settingsPayload.get("dedicatedFields");
      check(dedicated instanceof List<?> keys && keys.containsAll(List.of("on", "scope", "enabled", "actions", "on_failure", "on_error")),
         "the web API names the trigger keys that have their own control, so the page keeps no such list");
      Object eventContexts = settingsPayload.get("eventContexts");
      check(eventContexts instanceof Map<?, ?> contexts && "scope".equals(contexts.get("interval")),
         "the web API publishes event execution contexts for generic visibility rules");
      Object eventCapabilities = settingsPayload.get("eventCapabilities");
      check(eventCapabilities instanceof Map<?, ?> capabilities
            && capabilities.get("schedule") instanceof List<?> values && values.contains("schedule"),
         "the web API publishes reusable event capabilities for generic field visibility");

      EditorBrowser.TriggerSettings chainSettings = browser.draftTriggerSettings(editor, "chain_root");
      List<String> expectedTargets = List.of("chain_after", "chain_audit");
      check(chainSettings.thenTargets().equals(expectedTargets), "trigger settings preserve the actual ordered then target names");
      check(expectedTargets.equals(WebViews.triggerSettings(chainSettings).get("thenTargets")), "the web API serializes then targets separately from count summaries");

      EditorBrowser.ActionList actions = (EditorBrowser.ActionList)browser.draftActionList(editor, DraftTarget.Kind.TRIGGER, "onspawn");
      check(actions.types().contains("run_trigger"), "the new trigger opens its action editor");

      EditorBrowser.Operation eventOnly = browser.setTriggerSettings(editor, "onspawn", List.of("join"), null);
      check(eventOnly.validation().ok(), "setting the trigger's event validates");
      check(browser.draftTriggerSettings(editor, "onspawn").scope() == null, "a join trigger keeps no scope");

      // M13F F2: opening another target over unsaved edits needs an explicit Discard.
      browser.cancel(editor);
      browser.create(editor, DraftTarget.Kind.TRIGGER, "beat", Map.of("on", List.of("interval")));
      EditorBrowser.Operation proxied = browser.setTriggerSettings(editor, "beat", List.of("interval"), "proxy");
      check(proxied.validation().ok(), "an interval trigger accepts a proxy scope");
      check(browser.draftTriggerSettings(editor, "beat").proxyWide(), "the settings form reports the proxy-wide trigger");
      check(!Files.exists(dir.resolve("triggers/_editor.yml")), "editing the new trigger still writes no file");
   }

   private static void names() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "bad name!")).contains("not a valid"),
         "an invalid character in a name is refused"
      );
      String tooLong = "x".repeat(EditorBrowser.MAX_NAME_LENGTH + 1);
      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.COMMAND, tooLong)).contains("too long"),
         "an over-long name is refused"
      );
      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "builtin")).contains("already exists"),
         "a name already in the built-in default is refused"
      );
      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "greet")).contains("already exists"),
         "a name already in a hand-authored file is refused"
      );
      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.TRIGGER, "builtin_welcome")).contains("already exists"),
         "a trigger name already loaded is refused"
      );
      check(!Files.exists(dir.resolve("commands/_editor.yml")), "a refused name never creates a file");

      // A refused create must not open or replace the caller's existing draft.
      EditorBrowser.Operation first = browser.create(editor, DraftTarget.Kind.COMMAND, "keeper");
      DraftSession session = first.session();
      check(
         expectMessage(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "bad name!")).contains("not a valid"),
         "a second bad create is refused"
      );
      check(
         browser.service().sessions().find(editor.id()).orElseThrow() == session,
         "a refused create leaves the open draft untouched"
      );
   }

   private static void permissionsAndDiscard() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor browseOnly = actor(EditorPermission.BROWSE);

      check(
         expectMessage(() -> browser.create(browseOnly, DraftTarget.Kind.COMMAND, "nope")).contains("permission"),
         "a browse-only actor cannot create a definition"
      );

      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation create = browser.create(editor, DraftTarget.Kind.COMMAND, "gone");
      browser.discard(editor, create.session());
      check(browser.service().sessions().find(editor.id()).isEmpty(), "discarding the draft clears it");
      check(!Files.exists(dir.resolve("commands/_editor.yml")), "discarding a new definition leaves no file behind");
   }

   // ---- web ----------------------------------------------------------------------------------------

   private static void staticAssetsRevalidate() throws Exception {
      Harness harness = harness();
      try {
         // M22: the page script is split into /js files; the first and the last stand for all of them
         for (String path : List.of("/", "/index.html", "/js/core.js", "/js/main.js", "/style.css")) {
            HttpResponse<String> response = harness.get(path);
            check(response.statusCode() == 200, path + " is served");
            check(
               response.headers().firstValue("cache-control").orElse("").contains("no-cache"),
               path + " requires cache revalidation"
            );
            String etag = response.headers().firstValue("etag").orElse("");
            check(!etag.isBlank(), path + " sends an ETag validator");

            HttpResponse<String> unchanged = harness.getWithHeader(path, "If-None-Match", etag);
            check(unchanged.statusCode() == 304, path + " returns 304 when the ETag matches");
            check(unchanged.body().isEmpty(), path + " sends no response body for 304");
            check(
               unchanged.headers().firstValue("etag").orElse("").equals(etag),
               path + " repeats its ETag on 304"
            );
         }

         HttpResponse<String> index = harness.get("/");
         check(index.body().contains("src=\"/js/core.js\"") && index.body().contains("src=\"/js/main.js\""), "index references JavaScript without a version suffix");
         check(harness.get("/app.js").statusCode() == 404 && harness.get("/js/Core.js").statusCode() == 404
               && harness.get("/js/core.css").statusCode() == 404 && harness.get("/js/nothing-here.js").statusCode() == 404,
            "only existing /js/<lower-case name>.js script files are served (M22): not the old app.js, nor any other name");
         check(index.body().contains("href=\"/style.css\""), "index references CSS without a version suffix");
         // M42: how it looks here (editor.look) stands on the page, so that nothing else is seen first
         check(index.body().contains("<body data-look=\"{&quot;colors&quot;:{&quot;normal&quot;:&quot;auto&quot;"), "the page says how it looks");
         harness.server.setLook(() -> new com.bachcter.velocityconduit.web.WebLook("#2fb5ea #3ddc84", "auto", "auto", 0L, false, true, false));
         HttpResponse<String> other = harness.getWithHeader("/", "If-None-Match", index.headers().firstValue("etag").orElse(""));
         check(other.statusCode() == 200 && other.body().contains("&quot;#2fb5ea #3ddc84&quot;") && other.body().contains("&quot;grow&quot;:0,&quot;animations&quot;:false"),
            "and after a change a browser that has the old page gets the new one");
         check(!index.body().contains("?v="), "index does not need manually maintained cache-busting versions");
      } finally {
         harness.close();
      }
   }

   private static void webAddCommand() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> create = harness.postJson("/api/commands", "{\"name\":\"spark\"}");
         check(create.statusCode() == 200, "the add command route is accepted");
         check(create.body().contains("\"name\":\"spark\""), "the response names the new definition");
         check(create.body().contains("commands/_editor.yml"), "the draft targets the editor-managed file");
         check(!Files.exists(harness.dir.resolve("commands/_editor.yml")), "the add route writes no file");

         HttpResponse<String> detail = harness.get("/api/commands/spark");
         check(detail.statusCode() == 200, "the new command opens in the detail view");
         check(detail.body().contains("\"origin\":\"editor\""), "the new command is labelled editor-managed");
         check(detail.body().contains("\"form\":{"), "the new command opens its command form");

         HttpResponse<String> fill = harness.postJson("/api/commands/spark/form", "{\"type\":\"message_self\",\"fields\":{\"message\":\"hi\"}}");
         check(fill.statusCode() == 200, "a form edit on the new command is accepted");
         check(fill.body().contains("\"ok\":true"), "the filled new command validates");
         check(!Files.exists(harness.dir.resolve("commands/_editor.yml")), "form editing the new command writes no file");
      } finally {
         harness.close();
      }
   }

   private static void webAddToSelectedFile() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> create = harness.postJson(
            "/api/commands", "{\"name\":\"selected_command\",\"type\":\"sequence\",\"targetFile\":\"manual.yml\"}"
         );
         check(create.statusCode() == 200, "the Add command API accepts a selected YAML file");
         check(create.body().contains("\"file\":\"commands/manual.yml\""),
            "the selected manual YAML file is used as the draft target");
         check(!Files.readString(harness.dir.resolve("commands/manual.yml"), StandardCharsets.UTF_8).contains("selected_command"),
            "selecting a YAML file still leaves the on-disk source untouched before apply");

         HttpResponse<String> detail = harness.get("/api/commands/selected_command");
         check(detail.statusCode() == 200 && detail.body().contains("\"canEditHere\":true"),
            "the newly added definition is editable even when its selected source is manual");

         HttpResponse<String> action = harness.postJson(
            "/api/commands/selected_command/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"in selected file\"}}"
         );
         check(action.statusCode() == 200, "the new command's action editor remains bound to the selected file");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200, "the selected-file draft can be reviewed");
         int revision = number(review.body(), "revision");
         HttpResponse<String> applied = harness.postJson(
            "/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision
               + ",\"kind\":\"command\",\"name\":\"selected_command\",\"target\":\"commands/manual.yml\"}"
         );
         check(applied.statusCode() == 200 && applied.body().contains("\"applied\":true"),
            "a manual-source apply succeeds directly from the browser");
         check(Files.readString(harness.dir.resolve("commands/manual.yml"), StandardCharsets.UTF_8).contains("selected_command"),
            "the manual YAML file is updated without a console round trip");

         String saved = Files.readString(harness.dir.resolve("commands/manual.yml"), StandardCharsets.UTF_8);
         check(saved.contains("greet") && saved.contains("selected_command") && saved.contains("in selected file"),
            "applying appends the new command to the selected manual file and preserves existing definitions");
         check(!Files.exists(harness.dir.resolve("commands/_editor.yml")),
            "selected-file Add does not create the fallback _editor.yml");
      } finally {
         harness.close();
      }

      Harness triggerHarness = harness();
      try {
         triggerHarness.login();
         HttpResponse<String> create = triggerHarness.postJson(
            "/api/triggers", "{\"name\":\"selected_trigger\",\"event\":\"join\",\"targetFile\":\"default.yaml\"}"
         );
         check(create.statusCode() == 200, "the Add trigger API accepts a selected YAML file");
         check(create.body().contains("\"file\":\"triggers/default.yaml\""),
            "the selected trigger YAML file is used as the draft target");
         check(!Files.exists(triggerHarness.dir.resolve("triggers/_editor.yml")),
            "selected-file Add trigger does not create the fallback _editor.yml");
      } finally {
         triggerHarness.close();
      }
   }

   private static void deleteWholeFileConsoleConfirmation() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Actor console = new Actor(WebActors.CONSOLE_ID, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
         for (String name : List.of("manual.yml", "default.yaml")) {
            Path file = harness.dir.resolve("commands").resolve(name);
            String fingerprint = ManagedFileWriter.fingerprint(file);
            HttpResponse<String> response = harness.send("DELETE", "/api/commands/files/" + name,
               "{\"fingerprint\":\"" + fingerprint + "\",\"confirmed\":true}");
            check(response.statusCode() == 409 && response.body().contains("\"needsConsoleConfirmation\":true"),
               "deleting " + name + " requests console confirmation");
            String code = field(response.body(), "code");
            check(code != null && code.length() == 32, "the delete confirmation code is opaque and one-time");
            check(Files.exists(file), "the file remains untouched before console confirmation");
            WebServer.FileDeleteResult deleted = harness.server.confirmFileDelete(console, code);
            check(deleted.deleted() && !Files.exists(file), "the console token deletes " + name);
            WebServer.FileDeleteResult replay = harness.server.confirmFileDelete(console, code);
            check(!replay.deleted(), "the delete confirmation token cannot be replayed");
         }
      } finally {
         harness.close();
      }
   }

   private static void webAddTrigger() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> noEvent = harness.postJson("/api/triggers", "{\"name\":\"onspawn\"}");
         check(noEvent.statusCode() == 400, "a trigger without an event is refused");
         HttpResponse<String> badEvent = harness.postJson("/api/triggers", "{\"name\":\"onspawn\",\"event\":\"not_an_event\"}");
         check(badEvent.statusCode() == 400, "an unknown event is refused");

         HttpResponse<String> create = harness.postJson("/api/triggers", "{\"name\":\"onspawn\",\"event\":\"join\"}");
         check(create.statusCode() == 200, "a trigger with an event is created");
         check(!Files.exists(harness.dir.resolve("triggers/_editor.yml")), "the add trigger route writes no file");

         HttpResponse<String> detail = harness.get("/api/triggers/onspawn");
         check(detail.statusCode() == 200, "the new trigger opens in the detail view");
         check(detail.body().contains("\"trigger\":{"), "the detail includes the trigger settings form");
         check(detail.body().contains("\"options\""), "the settings form exposes the event vocabulary");

         HttpResponse<String> settings = harness.postJson(
            "/api/triggers/onspawn/trigger", "{\"op\":\"settings\",\"events\":[\"join\",\"server_switch\"]}"
         );
         check(settings.statusCode() == 200, "the trigger settings route is accepted");
         check(settings.body().contains("\"events\":[\"join\",\"server_switch\"]"), "the saved events are returned");

         HttpResponse<String> actions = harness.postJson(
            "/api/triggers/onspawn/actions", "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"welcome\"}}"
         );
         check(actions.statusCode() == 200, "an action can be added to the new trigger");
         check(!Files.exists(harness.dir.resolve("triggers/_editor.yml")), "editing the new trigger writes no file");
      } finally {
         harness.close();
      }
   }

   private static void webRefusals() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.postJson("/api/commands", "{\"name\":\"spark\"}");
         HttpResponse<String> duplicate = harness.postJson("/api/commands", "{\"name\":\"builtin\"}");
         check(duplicate.statusCode() == 400, "the add route refuses a duplicate name");

         HttpResponse<String> invalid = harness.postJson("/api/commands", "{\"name\":\"bad name!\"}");
         check(invalid.statusCode() == 400, "the add route refuses an invalid name");

         HttpResponse<String> noCsrf = harness.postJsonNoCsrf("/api/commands", "{\"name\":\"nocsrf\"}");
         check(noCsrf.statusCode() == 403, "the add route requires the csrf token");
      } finally {
         harness.close();
      }

      Harness readOnly = harness(EditorPermission.BROWSE);
      try {
         readOnly.login();
         HttpResponse<String> refused = readOnly.postJson("/api/commands", "{\"name\":\"nope\"}");
         check(refused.statusCode() == 403, "a browse-only session cannot create a definition");
      } finally {
         readOnly.close();
      }
   }

   private static void webApplyNewCommand() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.postJson("/api/commands", "{\"name\":\"spark\"}");
         harness.postJson("/api/commands/spark/form", "{\"type\":\"message_self\",\"fields\":{\"message\":\"hi\"}}");
         String before = "commands/_editor.yml";
         check(!Files.exists(harness.dir.resolve(before)), "the target does not exist before apply");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200, "the new definition has a review step");
         int revision = number(review.body(), "revision");

         HttpResponse<String> apply = harness.postJson(
            "/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision + ",\"kind\":\"command\",\"name\":\"spark\",\"target\":\"commands/_editor.yml\"}"
         );
         check(apply.statusCode() == 200, "applying a new managed command is accepted from the browser");
         check(apply.body().contains("\"applied\":true"), "the apply reports success");

         String after = Files.readString(harness.dir.resolve(before), StandardCharsets.UTF_8);
         check(after.contains("spark") && after.contains("hi"), "the new definition is written to the managed target");

         HttpResponse<String> detail = harness.get("/api/commands/spark");
         check(detail.statusCode() == 200, "the applied definition is reloaded and viewable");
      } finally {
         harness.close();
      }
   }

   private static void webRollbackNewTarget() throws Exception {
      Harness harness = harness(
         new String[] {EditorPermission.BROWSE, EditorPermission.EDIT},
         () -> new LoadReport(false, 1, 0, 0, 0, 0, new Problems())
      );
      try {
         harness.login();
         harness.postJson("/api/commands", "{\"name\":\"spark\"}");
         harness.postJson("/api/commands/spark/form", "{\"type\":\"message_self\",\"fields\":{\"message\":\"hi\"}}");
         String review = harness.get("/api/draft/review").body();
         int revision = number(review, "revision");

         HttpResponse<String> apply = harness.postJson(
            "/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision + ",\"kind\":\"command\",\"name\":\"spark\",\"target\":\"commands/_editor.yml\"}"
         );
         check(apply.statusCode() == 409, "a rejected reload refuses the apply");
         check(!Files.exists(harness.dir.resolve("commands/_editor.yml")), "a rejected reload leaves no new file behind");
      } finally {
         harness.close();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static String expectMessage(Runnable runnable) {
      try {
         runnable.run();
         return "";
      } catch (RuntimeException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m10h-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/manual.yml"), MANUAL_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/default.yaml"), DEFAULT_TRIGGERS, StandardCharsets.UTF_8);
      return dir;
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

   private static EditorService service(Path dir, ManagedFileWriter.Reloader reloader) {
      return new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, reloader);
   }

   private static EditorBrowser browser(Path dir) {
      return browser(dir, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
   }

   private static EditorBrowser browser(Path dir, ManagedFileWriter.Reloader reloader) {
      EditorService service = service(dir, reloader);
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

   private record Clock(long[] value) implements LongSupplier {
      @Override
      public long getAsLong() {
         return this.value[0];
      }
   }

   private static final class Harness implements AutoCloseable {
      private final Path dir;
      private final WebServer server;
      private final WebSessions sessions;
      private final HttpClient client;
      private final Actor editor;
      private String csrf;
      private String cookie;
      private boolean omitCsrf;

      private Harness(Path dir, WebServer server, WebSessions sessions, Actor editor) {
         this.dir = dir;
         this.server = server;
         this.sessions = sessions;
         this.editor = editor;
         this.client = HttpClient.newHttpClient();
      }

      private void login() throws Exception {
         HttpResponse<String> redeem = this.send("POST", "/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.editor.id()) + "\"}");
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

      private HttpResponse<String> getWithHeader(String path, String name, String value) throws Exception {
         HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + path))
            .header(name, value)
            .GET()
            .build();
         return this.client.send(request, HttpResponse.BodyHandlers.ofString());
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
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + path));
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
      return harness(
         permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions,
         () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems())
      );
   }

   private static Harness harness(String[] permissions, ManagedFileWriter.Reloader reloader) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir, reloader);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(dir, server, sessions, editor);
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
}
