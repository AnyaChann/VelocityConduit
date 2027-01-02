import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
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
import com.bachcter.velocityconduit.util.Problems;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M13F F2 pure-logic and loopback-HTTP checks for the Draft application boundary:
 * <ul>
 *   <li>compare-and-set revision: a stale expected revision is refused with a structured conflict and changes nothing;</li>
 *   <li>target switch: a Draft with unsaved edits is never implicitly replaced by opening another target;</li>
 *   <li>the Web contract: {@code REVISION_CONFLICT} and {@code DRAFT_SWITCH_REQUIRED} are explicit 409 codes, and a
 *       request without {@code revision} stays unconditional for existing clients.</li>
 * </ul>
 * Design: docs/M13F_EDITOR_CORE_DESIGN.md sections 4.2, 9.4 and 14.
 */
public class M13F2Check {
   private static int passed;
   private static int failed;

   private static final String TRIGGERS = """
      welcome:
        on: join
        actions:
          - type: message
            message: "Welcome!"
      tick:
        on: interval
        every: 5m
        scope: proxy
        actions:
          - type: message
            message: "tick"
      """;

   private static final String COMMANDS = """
      alpha:
        type: message_self
        command: /alpha
        message: old
        enabled: true
      beta:
        type: sequence
        command: /beta
        enabled: true
        actions:
          - type: message
            message: "hi"
      """;

   public static void main(String[] args) throws Exception {
      section("browser: compare-and-set revision", M13F2Check::compareAndSet);
      section("browser: a Draft with unsaved edits is never implicitly replaced", M13F2Check::targetSwitch);
      section("browser: an adapter may declare its own pending Draft replaceable", M13F2Check::replaceablePolicy);
      section("browser: only a Draft that changes something is pending", M13F2Check::onlyChangesArePending);
      section("F-01: Chat's command form and action list read the open Draft", M13F2Check::draftAwareReads);
      section("web: stale revision is a structured 409 and changes nothing", M13F2Check::webRevisionConflict);
      section("web client: the page sends its Draft revision and reacts to the 409 codes", M13F2Check::webClientContract);
      section("web: opening another target of the same kind over unsaved edits is a structured 409 (M36: the other kind opens beside it)", M13F2Check::webDraftSwitch);

      section("web: undo and redo (M44d)", M13F2Check::webSteps);

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- browser level ----

   private static void compareAndSet() throws Exception {
      Fixture f = fixture();
      Actor editor = f.editor;

      f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", null);
      check(true, "a null expected revision is unconditional");
      f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", 0);
      check(true, "with no Draft the caller sees revision 0");
      check(conflict(() -> f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", 5)) == 0,
         "a claimed revision with no Draft is a conflict reporting the current revision 0");

      EditorBrowser.Operation first = f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alpha", "message", "one");
      DraftSession session = first.session();
      check(session.revision() == 1, "the first mutation moves the Draft to revision 1");
      f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", 1);
      check(true, "the current revision is accepted");
      check(conflict(() -> f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", 0)) == 1,
         "a stale revision is a conflict reporting the current revision 1");
      check(conflict(() -> f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "alpha", 2)) == 1,
         "a revision from the future is also a conflict");
      f.browser.requireRevision(editor, DraftTarget.Kind.COMMAND, "other", 0);
      check(true, "a different definition is not affected by alpha's Draft (revision 0 for it)");
      check(session.revision() == 1, "checking a revision never changes the Draft");
   }

   private static int conflict(Runnable action) {
      try {
         action.run();
         return -1;
      } catch (EditorBrowser.RevisionConflictException e) {
         return e.currentRevision();
      }
   }

   private static void onlyChangesArePending() throws Exception {
      Fixture f = fixture();
      Actor editor = f.editor;

      // Saving the value the file already has is not a change: no pending Draft, no revision.
      EditorBrowser.Operation same = f.browser.setTriggerField(editor, "tick", "every", "5m", false);
      check(!same.session().changed(), "setting a field to its current value changes nothing");
      check(f.browser.currentDraft(editor).isEmpty(), "and leaves no pending Draft behind");

      // A real change is pending; undoing it releases the Draft again.
      f.browser.setTriggerField(editor, "tick", "every", "10m", false);
      check(f.browser.currentDraft(editor).map(d -> d.name().equals("tick")).orElse(false), "a real change is a pending Draft");
      EditorBrowser.Operation undone = f.browser.setTriggerField(editor, "tick", "every", "5m", false);
      check(!undone.session().changed(), "changing a value back to the file's value is no change");
      check(f.browser.currentDraft(editor).isEmpty(), "so the Draft is released instead of offered for review");

      // An unchanged Draft does not hold another definition hostage.
      f.browser.setTriggerField(editor, "tick", "every", "5m", false);
      f.browser.trigger(editor, "welcome");
      check(true, "opening another definition over an unchanged Draft is allowed");
   }

   private static void targetSwitch() throws Exception {
      Fixture f = fixture();
      Actor editor = f.editor;

      // A Draft that was only opened has nothing to lose: it is replaced as before.
      f.browser.trigger(editor, "welcome");
      f.browser.trigger(editor, "tick");
      check(f.browser.currentDraft(editor).isEmpty(), "an untouched Draft is replaced by the next target, and changing nothing it is not pending");

      // An edited Draft is protected.
      EditorBrowser.Operation edit = f.browser.setTriggerField(editor, "tick", "every", "10m", false);
      DraftSession tick = edit.session();
      int revision = tick.revision();
      int operations = tick.operations().size();
      String dump = tick.document().dump();

      EditorBrowser.DraftSwitchRequiredException switchRequired = null;
      try {
         f.browser.trigger(editor, "welcome");
      } catch (EditorBrowser.DraftSwitchRequiredException e) {
         switchRequired = e;
      }

      check(switchRequired != null, "opening another target over unsaved edits is refused with DraftSwitchRequired");
      check(switchRequired != null && switchRequired.currentName().equals("tick") && switchRequired.requestedName().equals("welcome"),
         "the refusal names the held and the requested targets");
      check(f.browser.currentDraft(editor).map(d -> d.name().equals("tick")).orElse(false), "the held Draft is still the actor's Draft");
      check(tick.revision() == revision && tick.operations().size() == operations && tick.document().dump().equals(dump),
         "the held Draft is untouched by the refused switch");

      // M36: a target of the other kind is no switch: it gets a Draft of its own beside the held one
      EditorBrowser.Operation beside = f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alpha", "message", "x");
      check(beside.session().target().name().equals("alpha")
         && f.browser.service().sessions().find(editor.id(), DraftTarget.Kind.TRIGGER).orElse(null) == tick && tick.revision() == revision,
         "M36: a target of the other kind opens beside the held Draft, which stays as it was");

      check(f.browser.setTriggerField(editor, "tick", "every", "15m", false).session() == tick, "continuing on the held target keeps the same Draft");

      // Discarding is the explicit decision that allows the switch.
      try (var ignored = f.browser.service().sessions().scope(DraftTarget.Kind.TRIGGER)) {
         check(f.browser.cancel(editor), "discarding the Draft succeeds");
      }
      check(f.browser.service().sessions().find(editor.id(), DraftTarget.Kind.COMMAND).isPresent(), "M36: discarding the trigger Draft leaves the command Draft");
      boolean opened = true;
      try {
         f.browser.trigger(editor, "welcome");
      } catch (EditorBrowser.DraftSwitchRequiredException e) {
         opened = false;
      }
      check(opened, "after Discard the other target opens");
   }

   private static void webClientContract() throws Exception {
      // M22: the packaged page script, every web/js file in load order
      String app = WebSources.appFromClasspath();

      check(app.contains("function rawApi(path, options)") && app.contains("function api(path, options)"),
         "api() wraps the raw transport so every caller is guarded");
      check(app.contains("GUARDED_ROUTE") && app.contains("(?:form|field|actions|trigger|steps|subcommands|usages|yaml)"),
         "every Draft-mutating route (form, field, actions, trigger, steps, subcommands, usages, yaml) is guarded");
      check(app.contains("body.revision = expectedDraftRevision(match[1], match[2])"),
         "the page sends the revision it last saw (0 when it holds no Draft for the target)");
      check(app.contains("guardedQueue.then(run, run)"), "guarded requests run one at a time, each with the revision the previous one produced");
      check(app.contains("body.code === \"REVISION_CONFLICT\"") && app.contains("refreshDetail(); loadList();"),
         "a revision conflict adopts the server Draft and reloads the definition");
      check(app.contains("body.code === \"DRAFT_SWITCH_REQUIRED\"") && app.contains("error.draftSwitchRequired = true"),
         "a blocked target switch is explained to the person");
   }
   private static void replaceablePolicy() throws Exception {
      Fixture f = fixture();
      Actor editor = f.editor;
      // M36: a Draft is replaced only by a target of its own kind, so the policy is tried between two commands
      f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alpha", "message", "x");

      f.browser.replaceableDrafts((actor, session) -> true);
      f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "beta", "command", "/beta2");
      check(f.browser.currentDraft(editor).map(d -> d.name().equals("beta")).orElse(false),
         "a Draft the adapter declares replaceable is superseded by the next target");

      f.browser.replaceableDrafts((actor, session) -> false);
      boolean refused = false;
      try {
         f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alpha", "message", "y");
      } catch (EditorBrowser.DraftSwitchRequiredException e) {
         refused = true;
      }
      check(refused, "with the policy withdrawn the unsaved Draft is protected again");

      f.browser.replaceableDrafts(null);
      check(f.browser.currentDraft(editor).map(d -> d.name().equals("beta")).orElse(false), "a null policy means nothing is replaceable and changes nothing");
   }

   private static String formValue(EditorBrowser.CommandForm form, String key) {
      return form.fields().stream().filter(field -> field.key().equals(key)).findFirst().orElseThrow().value();
   }

   private static void draftAwareReads() throws Exception {
      Fixture f = fixture();
      Actor editor = f.editor;
      Actor reader = actor(EditorPermission.BROWSE);

      check(formValue((EditorBrowser.CommandForm)f.browser.commandForm(editor, DraftTarget.Kind.COMMAND, "alpha"), "message").equals("old"),
         "with no Draft the form is the live configuration");

      f.browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alpha", "message", "draft-value");
      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)f.browser.commandForm(editor, DraftTarget.Kind.COMMAND, "alpha");
      check(formValue(form, "message").equals("draft-value"), "the form shows the open Draft's edit before it is applied");
      check(formValue((EditorBrowser.CommandForm)f.browser.draftCommandForm(editor, DraftTarget.Kind.COMMAND, "alpha"), "message").equals("draft-value"),
         "the Web entry point reads the same view");
      check(formValue((EditorBrowser.CommandForm)f.browser.commandForm(reader, DraftTarget.Kind.COMMAND, "alpha"), "message").equals("old"),
         "another actor without a Draft still sees the live value");

      check(f.browser.cancel(editor), "discarding the Draft succeeds");
      check(formValue((EditorBrowser.CommandForm)f.browser.commandForm(editor, DraftTarget.Kind.COMMAND, "alpha"), "message").equals("old"),
         "after Discard the form is live again");

      EditorBrowser.ActionList live = (EditorBrowser.ActionList)f.browser.actionList(editor, DraftTarget.Kind.COMMAND, "beta");
      check(live.entries().size() == 1, "with no Draft the action list is the live configuration");
      f.browser.addAction(editor, DraftTarget.Kind.COMMAND, "beta", "delay", Map.of("delay", "1s"));
      EditorBrowser.ActionList draft = (EditorBrowser.ActionList)f.browser.actionList(editor, DraftTarget.Kind.COMMAND, "beta");
      check(draft.entries().size() == 2, "the action list shows the action added in the open Draft");
      check(((EditorBrowser.ActionList)f.browser.draftActionList(editor, DraftTarget.Kind.COMMAND, "beta")).entries().size() == 2,
         "the Web entry point reads the same view");
      check(((EditorBrowser.ActionList)f.browser.actionList(reader, DraftTarget.Kind.COMMAND, "beta")).entries().size() == 1,
         "another actor without a Draft still sees the live list");
   }

   // ---- web level ----

   private static void webRevisionConflict() throws Exception {
      try (Harness h = harness()) {
         h.login();
         HttpResponse<String> first = h.postJson("/api/commands/alpha/form", form("one", 0));
         check(first.statusCode() == 200, "a mutation carrying the current revision succeeds");
         check(first.body().contains("\"revision\":1"), "the response reports the new revision");

         DraftSession session = h.session();
         String dump = session.document().dump();
         int operations = session.operations().size();

         HttpResponse<String> stale = h.postJson("/api/commands/alpha/form", form("two", 0));
         check(stale.statusCode() == 409, "a stale revision is refused with 409");
         check(stale.body().contains("\"code\":\"REVISION_CONFLICT\""), "the refusal carries the REVISION_CONFLICT code");
         check(stale.body().contains("\"expectedRevision\":0") && stale.body().contains("\"revision\":1"), "the refusal reports expected and current revisions");
         check(stale.body().contains("\"draft\":{"), "the refusal carries the current Draft summary");
         check(session.revision() == 1 && session.operations().size() == operations && session.document().dump().equals(dump),
            "the stale mutation changed nothing");

         HttpResponse<String> current = h.postJson("/api/commands/alpha/form", form("two", 1));
         check(current.statusCode() == 200 && current.body().contains("\"revision\":2"), "retrying with the current revision succeeds");

         HttpResponse<String> unconditional = h.postJson("/api/commands/alpha/form", form("three", null));
         check(unconditional.statusCode() == 200, "a request without a revision stays unconditional");

         HttpResponse<String> bad = h.postJson("/api/commands/alpha/form", "{\"type\":\"message_self\",\"fields\":{\"message\":\"x\"},\"revision\":\"1\"}");
         check(bad.statusCode() == 400, "a non-numeric revision is a 400");
         HttpResponse<String> fraction = h.postJson("/api/commands/alpha/form", form("x", 1.5));
         check(fraction.statusCode() == 400, "a fractional revision is a 400");

         int before = h.session().revision();
         HttpResponse<String> staleField = h.postJson("/api/commands/alpha/field", "{\"field\":\"message\",\"value\":\"y\",\"revision\":0}");
         check(staleField.statusCode() == 409 && staleField.body().contains("REVISION_CONFLICT"), "the single-field route is guarded too");
         check(h.session().revision() == before, "the stale single-field edit changed nothing");

         // M13F F8: the nested builders added after F2 are guarded by the same revision protocol.
         String child = "\"op\":\"add\",\"child\":\"extra\",\"type\":\"message_self\",\"fields\":{\"command\":\"alpha extra\",\"message\":\"m\"}";
         HttpResponse<String> staleSub = h.postJson("/api/commands/alpha/subcommands", "{" + child + ",\"revision\":" + (before - 1) + "}");
         check(staleSub.statusCode() == 409 && staleSub.body().contains("REVISION_CONFLICT"), "the subcommand route is guarded by the revision");
         check(h.session().revision() == before, "the stale subcommand add changed nothing");
         HttpResponse<String> currentSub = h.postJson("/api/commands/alpha/subcommands", "{" + child + ",\"revision\":" + before + "}");
         check(currentSub.statusCode() == 200 && h.session().revision() == before + 1, "the same add at the current revision is applied once");
         HttpResponse<String> staleStep = h.postJson("/api/commands/alpha/steps", "{\"op\":\"add\",\"fields\":{},\"revision\":" + (before - 1) + "}");
         check(staleStep.statusCode() == 409 && staleStep.body().contains("REVISION_CONFLICT"), "the step route is guarded by the revision");
      }
   }

   private static void webSteps() throws Exception {
      try (Harness h = harness()) {
         h.login();
         check(h.postJson("/api/draft/undo", "{}", "commands").statusCode() >= 400, "nothing to take back before the first change");
         h.postJson("/api/commands/alpha/form", form("one", 0));
         String two = h.postJson("/api/commands/alpha/form", form("two", 1)).body();
         check(two.contains("\"changed\":true") && two.contains("\"undo\":true") && two.contains("\"redo\":false"), "the draft says what can be taken back", two);
         String back = h.postJson("/api/draft/undo", "{}", "commands").body();
         check(back.contains("\"undo\":true") && back.contains("\"redo\":true") && h.session().document().dump().contains("one"), "undo takes back the last change", back);
         back = h.postJson("/api/draft/undo", "{}", "commands").body();
         check(back.contains("\"changed\":false") && back.contains("\"undo\":false") && back.contains("\"redo\":true"), "the draft stays when all is taken back, for redo", back);
         check(!h.browser.service().sessions().hasAny(h.editor.id()), "but it is no unsaved change: Configs can be edited");
         check(h.postJson("/api/triggers/welcome/trigger", "{\"op\":\"scope\",\"scope\":\"proxy\"}").statusCode() != 409, "and it stands in nobody's way");
         String again = h.postJson("/api/draft/redo", "{}", "commands").body();
         check(again.contains("\"changed\":true") && h.session(DraftTarget.Kind.COMMAND).document().dump().contains("one"), "redo puts it back", again);
         int revision = h.session(DraftTarget.Kind.COMMAND).revision();
         check(h.postJson("/api/commands/alpha/form", form("three", revision)).body().contains("\"redo\":false"), "a new change ends what could be put back");
         check(h.postJson("/api/draft/redo", "{}", "commands").statusCode() >= 400, "so redo has nothing to do");
      }
   }

   private static void webDraftSwitch() throws Exception {
      try (Harness h = harness()) {
         h.login();
         check(h.postJson("/api/commands/alpha/form", form("one", null)).statusCode() == 200, "an edit opens the command Draft");
         DraftSession session = h.session(DraftTarget.Kind.COMMAND);
         int revision = session.revision();

         // M36: a person holds a Draft of each kind, so a trigger opens beside the command Draft without a question
         HttpResponse<String> beside = h.postJson("/api/triggers/welcome/trigger", "{\"op\":\"scope\",\"scope\":\"proxy\"}");
         check(beside.statusCode() != 409 && h.session(DraftTarget.Kind.TRIGGER) != null, "M36: opening a trigger over unsaved command edits is no refusal: it gets a Draft of its own");
         check(h.session(DraftTarget.Kind.TRIGGER) != null && h.session(DraftTarget.Kind.COMMAND) == session && session.revision() == revision,
            "M36: the command Draft is untouched beside it");

         HttpResponse<String> blocked = h.postJson("/api/commands/beta/form", form("two", null));
         check(blocked.statusCode() == 409, "opening another command over unsaved command edits is a 409");
         check(blocked.body().contains("\"code\":\"DRAFT_SWITCH_REQUIRED\""), "the refusal carries DRAFT_SWITCH_REQUIRED");
         check(blocked.body().contains("\"current\":{\"kind\":\"command\",\"name\":\"alpha\"}"), "the refusal names the held Draft");
         check(blocked.body().contains("\"requested\":{\"kind\":\"command\",\"name\":\"beta\"}"), "the refusal names the requested target");
         check(h.session(DraftTarget.Kind.COMMAND) == session && session.revision() == revision, "the held command Draft is untouched");

         check(h.postJson("/api/draft/discard", "{}", "commands").statusCode() == 200, "Discard is the explicit decision");
         check(h.session(DraftTarget.Kind.COMMAND) == null && h.session(DraftTarget.Kind.TRIGGER) != null, "M36: Discard on the Commands page lets go of the command Draft only");
         HttpResponse<String> open = h.postJson("/api/commands/beta/form", form("two", null));
         check(open.statusCode() != 409, "after Discard the other command opens");
      }
   }

   private static String form(String message, Number revision) {
      return "{\"type\":\"message_self\",\"fields\":{\"message\":\"" + message + "\"}"
         + (revision == null ? "" : ",\"revision\":" + revision) + "}";
   }

   // ---- harness ----

   private record Fixture(EditorBrowser browser, Actor editor) {
   }

   private static Fixture fixture() throws Exception {
      Path dir = prepare();
      EditorService service = service(dir);
      return new Fixture(browser(dir, service), actor(EditorPermission.BROWSE, EditorPermission.EDIT));
   }

   private static Path prepare() throws Exception {
      Path dir = Files.createTempDirectory("m13f2-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("triggers/editor-manual.yml"), TRIGGERS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/_editor.yml"), COMMANDS, StandardCharsets.UTF_8);
      return dir;
   }

   private static final class Harness implements AutoCloseable {
      private final EditorBrowser browser;
      private final WebSessions sessions;
      private final WebServer server;
      private final HttpClient client = HttpClient.newHttpClient();
      private final Actor editor;
      private String csrf;
      private String cookie;

      private Harness(EditorBrowser browser, WebSessions sessions, WebServer server, Actor editor) {
         this.browser = browser;
         this.sessions = sessions;
         this.server = server;
         this.editor = editor;
      }

      private void login() throws Exception {
         String token = this.sessions.startPairing(this.editor.id());
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + token + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
         }
      }

      private DraftSession session() {
         return this.browser.service().sessions().find(this.editor.id()).orElse(null);
      }

      private DraftSession session(DraftTarget.Kind kind) {
         return this.browser.service().sessions().find(this.editor.id(), kind).orElse(null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.postJson(path, body, null);
      }

      /** M36: like the page, a draft route names the kind of the tab it was sent from. */
      private HttpResponse<String> postJson(String path, String body, String kind) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + path));
         request.header("Content-Type", "application/json");
         if (kind != null) {
            request.header("X-VC-Kind", kind);
         }
         if (this.csrf != null) {
            request.header("X-CSRF-Token", this.csrf);
         }

         if (this.cookie != null) {
            request.header("Cookie", this.cookie);
         }

         request.POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static Harness harness() throws Exception {
      Path dir = prepare();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      long[] clock = {System.currentTimeMillis()};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, () -> clock[0]);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      actors.put(editor.id(), editor);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(browser, sessions, server, editor);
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

   private static void check(boolean ok, String name, Object detail) {
      check(ok, ok ? name : name + " -> " + detail);
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) {
         passed++;
      } else {
         failed++;
      }
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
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

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> new DefinitionCatalog(
         ConfigManager.readSourcesForEditor(dir, DraftTarget.Kind.COMMAND),
         ConfigManager.readSourcesForEditor(dir, DraftTarget.Kind.TRIGGER),
         service.sources()
      );
      return new EditorBrowser(service, catalog);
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
