import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.ApplyCodes;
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
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M15c.4 / M15c.7 checks: the draft's remaining idle time, the activity heartbeat that keeps a person's own draft alive
 * (and nobody else's), and the pending console apply code a reloaded page can read back (same session only).
 */
public class M15cCheck {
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
      """;

   private static final String MANAGED_COMMANDS = """
      alpha:
        type: sequence
        command: alpha
        enabled: true
        actions:
          - type: message
            message: "first"
      """;

   public static void main(String[] args) throws Exception {
      section("draft idle time: remaining and keep-alive", M15cCheck::idle);
      section("web: timing carries the draft's remaining time", M15cCheck::timing);
      section("web: the heartbeat keeps the actor's own draft alive", M15cCheck::touch);
      section("web: a pending console code can be read back by the same session only", M15cCheck::pending);
      section("web: what became of a console code, asked by the code", M15cCheck::fate);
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

   // ---- tests --------------------------------------------------------------------------------------

   private static void idle() throws Exception {
      long[] now = {1_000_000L};
      DraftSessionManager manager = new DraftSessionManager(600_000L, new Clock(now));
      UUID admin = UUID.randomUUID();
      UUID other = UUID.randomUUID();
      Path dir = fixture();
      Path file = dir.resolve("commands/_editor.yml");
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "alpha", file);
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      check(manager.remainingMillis(admin).isEmpty(), "no draft, no remaining time");
      manager.open(admin, target, document, "fp");
      manager.open(other, target, document, "fp");
      check(manager.remainingMillis(admin).getAsLong() == 600_000L, "a fresh draft has the whole idle time left");
      now[0] += 240_000L;
      check(manager.remainingMillis(admin).getAsLong() == 360_000L, "time passes");
      check(manager.remainingMillis(admin).getAsLong() == 360_000L, "reading the remaining time does not renew it");
      manager.touch(admin);
      check(manager.remainingMillis(admin).getAsLong() == 600_000L, "touching the draft renews it");
      check(manager.remainingMillis(other).getAsLong() == 360_000L, "touching one admin's draft does not renew another's");
      now[0] += 370_000L;
      check(manager.remainingMillis(other).isEmpty() && manager.find(other).isEmpty(), "an untouched draft is discarded when its time is up");
      check(manager.remainingMillis(admin).getAsLong() == 230_000L, "the touched one is still there");
   }

   private static void timing() throws Exception {
      try (Harness web = harness()) {
         web.login();
         Object none = web.get("/api/session").body();
         check(!String.valueOf(none).contains("draftRemainingMs"), "without a draft the timing has no draft time");
         web.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         String body = web.get("/api/session").body();
         check(body.contains("\"draftRemainingMs\""), "with a draft the timing says how long it will last");
         long left = Long.parseLong(body.replaceAll("(?s).*\"draftRemainingMs\":(\\d+).*", "$1"));
         check(left > 0 && left <= 600_000L, "and the number is within the draft's idle timeout (" + left + ")");
      }
   }

   private static void touch() throws Exception {
      try (Harness web = harness()) {
         web.login();
         HttpResponse<String> empty = web.postJson("/api/draft/touch", "{}");
         check(empty.statusCode() == 200 && empty.body().contains("\"draft\":null") && !empty.body().contains("draftRemainingMs"), "touching without a draft is a harmless no-op");
         web.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         HttpResponse<String> kept = web.postJson("/api/draft/touch", "{}");
         check(kept.statusCode() == 200 && kept.body().contains("\"name\":\"builtin\"") && kept.body().contains("draftRemainingMs"), "touching keeps the draft and reports it");
         String saved = web.cookie;
         HttpResponse<String> anonymous = web.client.send(HttpRequest.newBuilder(URI.create(web.base() + "/api/draft/touch"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
         check(anonymous.statusCode() == 401, "touch needs a session");
         web.cookie = saved;
         HttpResponse<String> noCsrf = web.client.send(HttpRequest.newBuilder(URI.create(web.base() + "/api/draft/touch"))
            .header("Cookie", saved).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString());
         check(noCsrf.statusCode() == 403, "touch changes a clock, so it needs the CSRF header");
         HttpResponse<String> wrongMethod = web.get("/api/draft/touch");
         check(wrongMethod.statusCode() == 405, "touch is POST only");
      }
      try (Harness web = harness(EditorPermission.BROWSE)) {
         web.login();
         HttpResponse<String> readOnly = web.postJson("/api/draft/touch", "{}");
         check(readOnly.statusCode() == 200 && readOnly.body().contains("\"draft\":null"), "a browse-only session can touch and simply has no draft");
      }
   }

   private static void pending() throws Exception {
      try (Harness web = harness(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED)) {
         web.login();
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "no draft, nothing pending");
         HttpResponse<String> made = web.postJson("/api/triggers/builtin_welcome/actions", cmd("\"op\":\"add\",\"type\":\"console_command\",\"fields\":{\"command\":\"say hi\"}"));
         check(made.statusCode() == 200, "a privileged action is added to a trigger draft (" + made.statusCode() + ")");
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "a draft nobody asked to apply has nothing pending");
         String csrf = web.csrf;
         int draftRevision = Integer.parseInt(web.get("/api/draft").body().replaceAll("(?s).*\"revision\":(\\d+).*", "$1"));
         HttpResponse<String> blocked = web.postJson("/api/draft/apply", "{\"confirmed\":true,\"revision\":" + draftRevision + ",\"kind\":\"trigger\",\"name\":\"builtin_welcome\",\"target\":\"triggers/default.yaml\"}");
         check(blocked.statusCode() == 409 && blocked.body().contains("needsConfirmation"), "a privileged draft is not applied from the browser");
         String code = field(blocked.body(), "code");
         check(code != null && code.length() == 32, "and it hands out a code for the console");
         HttpResponse<String> again = web.get("/api/draft/pending-apply");
         check(again.body().contains("\"pending\":true") && code.equals(field(again.body(), "code")), "a reloaded page reads back the same code");
         check(again.body().contains("weditor apply " + code + " confirm"), "with the exact console command");
         check(code.equals(field(web.get("/api/draft/pending-apply").body(), "code")), "reading it twice gives the same code, so nothing new is minted");
         check(again.body().contains("\"expiresAt\"") && !again.body().contains("baseFingerprint"), "it carries the expiry and no internal field");

         // another browser session of the same admin never sees it
         String firstCookie = web.cookie;
         web.login();
         check(!web.cookie.equals(firstCookie) && web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "another session of the same admin does not see the code");
         web.cookie = firstCookie;
         web.csrf = csrf;
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":true"), "the session that was given the code still does");

         // a change to the draft makes the old code stale, and so not pending
         web.postJson("/api/triggers/builtin_welcome/actions", cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}"));
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "after another edit the old code no longer applies, so it is not offered");

         // applying through the console consumes it
         HttpResponse<String> second = web.postJson("/api/draft/apply", "{\"confirmed\":true,\"revision\":" + Integer.parseInt(web.get("/api/draft").body().replaceAll("(?s).*\"revision\":(\\d+).*", "$1")) + ",\"kind\":\"trigger\",\"name\":\"builtin_welcome\",\"target\":\"triggers/default.yaml\"}");
         String secondCode = field(second.body(), "code");
         check(web.get("/api/draft/pending-apply").body().contains(secondCode), "the new code is the pending one");
         WebServer.ApplyResult done = web.server.apply(web.editor, secondCode, true);
         check(done.applied(), "the console applies it");
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "once applied nothing is pending");
      }
      try (Harness web = harness(EditorPermission.BROWSE)) {
         web.login();
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "a browse-only session never has a pending code");
      }
   }

   private static final String PRIVILEGED = "\"op\":\"add\",\"type\":\"console_command\",\"fields\":{\"command\":\"say hi\"}";

   /** Puts a console action into the welcome trigger and asks for its code. */
   private static String waiting(Harness web) throws Exception {
      web.postJson("/api/triggers/builtin_welcome/actions", cmd(PRIVILEGED));
      return field(web.send("POST", "/api/draft/apply-code", "{}").body(), "code");
   }

   private static String fateOf(Harness web, String code) throws Exception {
      return field(web.get("/api/draft/apply-code/" + code).body(), "status");
   }

   private static void fate() throws Exception {
      String[] all = {EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED};
      try (Harness web = harness(all)) {
         web.login();
         String code = waiting(web);
         HttpResponse<String> first = web.get("/api/draft/apply-code/" + code);
         check(first.body().contains("\"status\":\"waiting\"") && first.body().contains("\"commands\":null") && first.body().contains("\"name\":\"builtin_welcome\""),
            "a code nobody used is waiting, with the draft of its kind beside it (" + first.body() + ")");
         check("expired".equals(fateOf(web, "nosuchcode")), "an unknown code counts as run out");
         String cookie = web.cookie;
         String csrf = web.csrf;
         web.login();
         check("expired".equals(fateOf(web, code)), "another session learns nothing about it");
         web.cookie = cookie;
         web.csrf = csrf;

         // a draft of the other kind has nothing to do with it
         web.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         check("waiting".equals(fateOf(web, code)), "an edit in Commands leaves the trigger's code waiting");
         check(web.server.apply(web.editor, code, false).needsConfirmation() && "waiting".equals(fateOf(web, code)), "asking the console without 'confirm' does not use it up");

         String twin = field(web.send("POST", "/api/draft/apply", "{\"confirmed\":true,\"revision\":1,\"kind\":\"trigger\",\"name\":\"builtin_welcome\",\"target\":\"triggers/default.yaml\"}", "triggers").body(), "code");
         check(twin != null && !twin.equals(code) && "waiting".equals(fateOf(web, twin)), "another tab is given a code of its own for the same draft");
         check(web.server.apply(web.editor, code, true).applied(), "the console confirms");
         check("applied".equals(fateOf(web, twin)) && !web.server.apply(web.editor, twin, true).applied(), "the other tab hears that it was saved, too, and its code is used up");
         HttpResponse<String> done = web.get("/api/draft/apply-code/" + code);
         check(done.body().contains("\"status\":\"applied\"") && done.body().contains("\"triggers\":null") && done.body().contains("\"name\":\"builtin\""),
            "then it says applied, the trigger's draft is gone and the command's is still there (" + done.body() + ")");
         check(!web.server.apply(web.editor, code, true).applied() && "applied".equals(fateOf(web, code)), "running the used code again does not change what became of it");
      }
      try (Harness web = harness(all)) {
         web.login();
         String code = waiting(web);
         String before = web.read("triggers/default.yaml");
         web.postJson("/api/triggers/builtin_welcome/actions", cmd(PRIVILEGED));
         check("changed".equals(fateOf(web, code)), "after another edit the code is no longer good for the draft");
         String second = field(web.postJson("/api/draft/apply-code", "{}").body(), "code");
         // the ten quiet minutes, or Discard in another tab: the draft is gone and the code was never used
         web.browser.service().sessions().disconnectAll(web.editor.id());
         HttpResponse<String> gone = web.get("/api/draft/apply-code/" + second);
         check(gone.body().contains("\"status\":\"closed\"") && gone.body().contains("\"triggers\":null"), "a draft that is gone without the console reads closed, not applied (" + gone.body() + ")");
         WebServer.ApplyResult late = web.server.apply(web.editor, second, true);
         HttpResponse<String> failed = web.get("/api/draft/apply-code/" + second);
         check(!late.applied() && failed.body().contains("\"status\":\"failed\"") && failed.body().contains(late.message()), "using it now fails, and the page gets the reason (" + failed.body() + ")");
         check(before.equals(web.read("triggers/default.yaml")), "nothing was written");
      }
      try (Harness web = harness(all)) {
         web.login();
         String code = waiting(web);
         web.browser.service().sessions().disconnectAll(web.editor.id());
         String before = web.read("triggers/default.yaml");
         // another draft of the same file, edited as often as the first one
         web.postJson("/api/triggers/builtin_welcome/actions", cmd(PRIVILEGED.replace("say hi", "say something else")));
         check(web.get("/api/draft").body().contains("\"revision\":1"), "a new draft of the same file has the same revision number");
         check("changed".equals(fateOf(web, code)), "the first draft's code does not wait for the new one (" + fateOf(web, code) + ")");
         check(web.get("/api/draft/pending-apply").body().contains("\"pending\":false"), "a reloaded page is not offered it either");
         check(!web.server.apply(web.editor, code, true).applied() && before.equals(web.read("triggers/default.yaml")), "and it cannot save a change it was not made for");
      }
      try (Harness web = harness(300L, all)) {
         web.login();
         String code = waiting(web);
         Thread.sleep(350L);
         HttpResponse<String> out = web.get("/api/draft/apply-code/" + code);
         check(out.body().contains("\"status\":\"expired\"") && out.body().contains("\"name\":\"builtin_welcome\""), "a code that ran out says so while its draft is still open (" + out.body() + ")");
         check(web.send("POST", "/api/draft/apply-code/" + code, "{}").statusCode() == 405, "it is only read");
         web.cookie = null;
         check(web.get("/api/draft/apply-code/" + code).statusCode() == 401, "and needs a session");
      }
   }

   // ---- apply codes --------------------------------------------------------------------------------

   private static String cmd(String json) {
      return "{" + json + "}";
   }

   private static int backups(Path dir, String fileName) throws Exception {
      Path backups = dir.resolve("commands/.editor-backups");
      if (!Files.isDirectory(backups)) {
         return 0;
      }

      try (Stream<Path> listing = Files.list(backups)) {
         return (int)listing.filter(path -> path.getFileName().toString().startsWith(fileName + ".")).count();
      }
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m10d-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/_editor.yml"), MANAGED_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/default.yaml"), """
         builtin_welcome:
           on: join
           actions:
             - type: message
               message: "Built-in welcome"
         """, StandardCharsets.UTF_8);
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
      private final Map<UUID, EditorActor> actors;
      private final WebSessions sessions;
      private final WebServer server;
      private final EditorBrowser browser;
      private final HttpClient client;
      private final Actor editor;
      private String csrf;
      private String cookie;
      private String sessionId;

      private Harness(
         Path dir, Map<UUID, EditorActor> actors, WebSessions sessions, WebServer server, EditorBrowser browser, Actor editor
      ) {
         this.dir = dir;
         this.actors = actors;
         this.sessions = sessions;
         this.server = server;
         this.browser = browser;
         this.editor = editor;
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private String read(String relative) throws Exception {
         return Files.readString(this.dir.resolve(relative), StandardCharsets.UTF_8);
      }

      private int backups(String fileName) throws Exception {
         return M15cCheck.backups(this.dir, fileName);
      }

      private void login() throws Exception {
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.editor.id()) + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
            int equals = this.cookie.indexOf('=');
            this.sessionId = equals < 0 ? null : this.cookie.substring(equals + 1);
         }
      }

      private void mutate(String json) throws Exception {
         HttpResponse<String> response = this.postJson("/api/commands/builtin/actions", json);
         if (response.statusCode() != 200) {
            throw new IllegalStateException("mutation failed: " + response.statusCode() + " " + response.body());
         }
      }

      private HttpResponse<String> mintResponse() throws Exception {
         return this.postJson("/api/draft/apply-code", "{}");
      }

      private String mint() throws Exception {
         HttpResponse<String> response = this.mintResponse();
         return response.statusCode() == 200 ? field(response.body(), "code") : null;
      }

      private HttpResponse<String> get(String path) throws Exception {
         return this.send("GET", path, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.send("POST", path, body);
      }

      private HttpResponse<String> send(String method, String path, String body) throws Exception {
         return this.send(method, path, body, null);
      }

      private HttpResponse<String> send(String method, String path, String body, String kind) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }

         if (kind != null) {
            request.header("X-VC-Kind", kind);
         }

         if (this.csrf != null) {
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
      return harness(300_000L, permissions);
   }

   private static Harness harness(long applyTtl, String... permissions) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, applyTtl);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(dir, actors, sessions, server, browser, editor);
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
