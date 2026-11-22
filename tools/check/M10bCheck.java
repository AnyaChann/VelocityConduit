import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M10b checks: the web session lifecycle and the read-only visual browser adapter. Two layers are exercised:
 * <ul>
 *   <li>{@link WebSessions} directly — single-use redemption, pairing/session expiry, logout;</li>
 *   <li>the real {@link WebServer} over loopback HTTP — health, cookie auth, permission revocation, CSRF/origin,
 *       source labels, the inert action preview and path traversal.</li>
 * </ul>
 *
 * The browser core is built exactly as the M8b checks build it, so this runs with no proxy and no Velocity runtime.
 */
public class M10bCheck {
   private static int passed;
   private static int failed;

   private static final String MANUAL_COMMANDS = """
      greet:
        command: greet [message:greedy_string]
        type: broadcast
        message: "Hello %player%"
        aliases: [hi]
      """;

   private static final String MANUAL_TRIGGERS = """
      welcome:
        on: join
        actions:
          - type: message
            message: "Welcome!"
      """;

   private static final String DEFAULT_TRIGGERS = """
      builtin_welcome:
        on: join
        actions:
          - type: message
            message: "Built-in welcome"
      """;

   public static void main(String[] args) throws Exception {
      section("sessions: single-use redeem", M10bCheck::singleUse);
      section("sessions: pairing and session expiry", M10bCheck::expiry);
      section("config: defaults and remote-bind refusal", M10bCheck::config);
      section("http: health and auth", M10bCheck::httpAuth);
      section("http: permission revocation", M10bCheck::revocation);
      section("http: csrf and origin", M10bCheck::csrf);
      section("http: source labels and inert preview", M10bCheck::listingAndDetail);
      section("yaml: definitions keep their source-file order", M10bCheck::yamlDefinitionOrder);
      section("yaml: new trigger files appear in the Explorer", M10bCheck::yamlNewTriggerSource);
      section("http: static assets and traversal", M10bCheck::staticAssets);
      section("http: redeem rate limit", M10bCheck::rateLimit);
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

   // ---- actor fixtures -----------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   // ---- session unit checks ------------------------------------------------------------------------

   private static void singleUse() {
      long[] clock = {1_000L};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, () -> clock[0]);
      UUID id = UUID.randomUUID();
      String token = sessions.startPairing(id);

      Optional<WebSessions.Session> first = sessions.redeem(token);
      check(first.isPresent(), "a fresh pairing token redeems");
      check(first.get().actorId().equals(id), "the session carries the initiating actor");
      check(!first.get().csrfToken().isBlank() && !first.get().id().equals(first.get().csrfToken()), "session id and csrf token are distinct and non-empty");
      check(sessions.redeem(token).isEmpty(), "a pairing token cannot be redeemed twice");
      check(sessions.sessionCount() == 1, "exactly one session exists after the first redeem");
   }

   private static void expiry() {
      long[] clock = {0L};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, () -> clock[0]);
      UUID id = UUID.randomUUID();

      String pairing = sessions.startPairing(id);
      clock[0] = 300_000L; // exactly at pairing expiry
      check(sessions.redeem(pairing).isEmpty(), "a pairing token at its TTL is refused");

      String fresh = sessions.startPairing(id);
      WebSessions.Session session = sessions.redeem(fresh).orElseThrow();
      check(sessions.find(session.id()).isPresent(), "the session resolves before expiry");
      clock[0] = 300_001L + 600_000L; // past the redeemed session TTL
      check(sessions.find(session.id()).isEmpty(), "the session is refused after its TTL");
      check(sessions.sessionCount() == 0, "an expired session is dropped");
      check(sessions.logout(session.id()) == false, "logging out an expired session is a no-op");
   }

   private static void config() throws Exception {
      WebConfig defaults = WebConfig.defaults();
      check(!defaults.enabled(), "the web editor is off by default");
      check(defaults.loopbackBind(), "the default bind is loopback");
      check(defaults.refusal() == null, "a disabled feature has no refusal");
      check(defaults.port() == 38123, "the default web port is the uncommon 38123 rather than a common service port");
      check(defaults.idleTimeoutMillis() == WebConfig.DEFAULT_IDLE_TIMEOUT_MILLIS, "listener idle timeout defaults to 15 minutes");
      check(defaults.baseUrl().equals("http://127.0.0.1:38123"), "the default URL is the loopback bind, not a request header");

      YamlDocument doc = DraftDocuments.load(("""
         editor:
           web:
             enabled: true
             bind: 0.0.0.0
             port: 9000
         """).getBytes(StandardCharsets.UTF_8));
      WebConfig remote = WebConfig.parse(doc, new Problems());
      check(remote.enabled() && !remote.loopbackBind(), "a non-loopback bind is parsed");
      check(remote.refusal() != null, "a remote bind without public-base-url is refused");

      YamlDocument secure = DraftDocuments.load(("""
         editor:
           web:
             enabled: true
             bind: 0.0.0.0
             public-base-url: https://mc.example.com
             idle-timeout: 9m
         """).getBytes(StandardCharsets.UTF_8));
      WebConfig https = WebConfig.parse(secure, new Problems());
      check(https.refusal() == null, "a remote bind with a root https base URL is allowed");
      check(https.secure() && https.baseUrl().equals("https://mc.example.com"), "the https base URL is used verbatim");
      check(https.idleTimeoutMillis() == 540_000L, "a valid idle-timeout setting is parsed");

      YamlDocument pathed = DraftDocuments.load(("""
         editor:
           web:
             enabled: true
             bind: 0.0.0.0
             public-base-url: https://mc.example.com/editor
         """).getBytes(StandardCharsets.UTF_8));
      Problems pathedProblems = new Problems();
      WebConfig rejected = WebConfig.parse(pathed, pathedProblems);
      check(rejected.publicBaseUrl().isEmpty(), "a base URL with a path is rejected and falls back to the default");
      check(pathedProblems.size() >= 1, "rejecting a base URL with a path emits a warning");
      check(rejected.refusal() != null, "a remote bind whose path base URL was rejected is still refused");

      YamlDocument bad = DraftDocuments.load(("""
         editor:
           web:
             port: not-a-number
             session-ttl: nonsense
             idle-timeout: nonsense
         """).getBytes(StandardCharsets.UTF_8));
      Problems problems = new Problems();
      WebConfig fallback = WebConfig.parse(bad, problems);
      check(fallback.port() == WebConfig.DEFAULT_PORT, "an invalid port falls back to the default");
      check(fallback.sessionTtlMillis() == WebConfig.DEFAULT_SESSION_TTL_MILLIS, "an invalid ttl falls back to the default");
      check(fallback.idleTimeoutMillis() == WebConfig.DEFAULT_IDLE_TIMEOUT_MILLIS, "an invalid idle-timeout falls back to the default");
      check(problems.size() >= 2, "each invalid web setting is reported");
   }

   // ---- http integration checks --------------------------------------------------------------------

   private static void httpAuth() throws Exception {
      Harness harness = harness();
      try {
         check(harness.get("/api/health").statusCode() == 200, "health needs no session");
         check(harness.get("/api/commands").statusCode() == 401, "the listing refuses an anonymous request");
         check(harness.postJson("/api/session/redeem", "{\"pairingToken\":\"nonsense\"}").statusCode() == 401, "an unknown pairing token fails generically");

         HttpResponse<String> redeem = harness.redeem(harness.sessions.startPairing(harness.editor.id()));
         check(redeem.statusCode() == 200, "a valid pairing token redeems over HTTP");
         check(harness.csrf != null, "redeem returns a csrf token");
         check(harness.get("/api/commands").statusCode() == 200, "the listing works with the session cookie");
         check(harness.get("/api/session").body().contains("actor"), "the session view returns the actor");

         harness.clearCookies();
         check(harness.get("/api/commands").statusCode() == 401, "dropping the cookie returns to anonymous");
      } finally {
         harness.close();
      }
   }

   private static void revocation() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         check(harness.get("/api/commands").statusCode() == 200, "the session can browse before revocation");
         harness.actors.remove(harness.editor.id());
         check(harness.get("/api/commands").statusCode() == 401, "removing the actor (disconnect) blocks the session");
      } finally {
         harness.close();
      }
   }

   private static void csrf() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> without = harness.postJsonNoCsrf("/api/session/logout", "{}");
         check(without.statusCode() == 403, "a state-changing request without the csrf header is refused");
         HttpResponse<String> crossOrigin = harness.postJson("/api/session/logout", "{}", "Origin", "https://evil.example");
         check(crossOrigin.statusCode() == 403, "a cross-origin request is refused");
         HttpResponse<String> withCsrf = harness.postJson("/api/session/logout", "{}");
         check(withCsrf.statusCode() == 200, "a same-origin request with the csrf header is accepted");
         check(harness.get("/api/session").statusCode() == 401, "logout drops the session");
      } finally {
         harness.close();
      }
   }

   private static void listingAndDetail() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> commands = harness.get("/api/commands");
         check(commands.statusCode() == 200 && commands.body().contains("\"items\""), "the command listing returns items");
         check(commands.body().contains("\"name\":\"greet\",\"file\":\"commands/editor-manual.yml\",\"origin\":\"manual\""),
            "a manual command is labelled manual");
         check(commands.body().contains("\"name\":\"greet\",\"file\":\"commands/default.yaml\",\"origin\":\"default\""),
            "the shipped built-in file is labelled default");
         String expectedEditorOrigin = harness.editorOriginVerified ? "editor" : "manual";
         check(commands.body().contains("\"name\":\"added\",\"file\":\"commands/_editor.yml\",\"origin\":\"" + expectedEditorOrigin + "\""),
            harness.editorOriginVerified ? "a provenance-verified editor-managed definition is labelled editor"
               : "an editor source without verifiable file identity remains labelled manual");

         HttpResponse<String> detail = harness.get("/api/commands/seq");
         check(detail.statusCode() == 200 && detail.body().contains("\"actions\""), "a sequence detail returns its action timeline");
         check(detail.body().contains("\"result\":\"STATIC\""), "a message action is a static preview");
         check(detail.body().contains("\"result\":\"NOT_SIMULATED\""), "a console action is not simulated");

         HttpResponse<String> trigger = harness.get("/api/triggers/welcome");
         check(trigger.statusCode() == 200 && trigger.body().contains("\"origin\":\"manual\""), "a trigger detail resolves and is labelled");
         check(harness.get("/api/commands/missing").statusCode() == 404, "an unknown definition is a 404");
      } finally {
         harness.close();
      }
   }

   private static void yamlDefinitionOrder() throws Exception {
      Harness harness = harness();
      try {
         write(harness.dir.resolve("commands/order.yml"), """
            zulu:
              type: broadcast
              command: zulu
              message: "first in YAML"
              enabled: false
            alpha:
              type: broadcast
              command: alpha
              message: "second in YAML"
              enabled: false
            """);
         harness.login();
         HttpResponse<String> response = harness.get("/api/commands");
         String body = response.body();
         int zulu = body.indexOf("\"name\":\"zulu\",\"file\":\"commands/order.yml\"");
         int alpha = body.indexOf("\"name\":\"alpha\",\"file\":\"commands/order.yml\"");
         check(response.statusCode() == 200 && zulu >= 0 && alpha >= 0 && zulu < alpha,
            "the command API preserves definition order from inside each YAML source");
      } finally {
         harness.close();
      }
   }

   private static void yamlNewTriggerSource() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         // Add a YAML source after the browser server is already running. The file list is read from disk on demand,
         // so the definition catalog must also refresh from the current files rather than a startup-time snapshot.
         write(harness.dir.resolve("triggers/test.yaml"), """
            test_first:
              on: join
              enabled: false
            test_second:
              on: leave
              enabled: false
            test_third:
              on: server_switch
              enabled: false
            """);
         write(harness.dir.resolve("triggers/wrapped.yaml"), """
            triggers:
              wrapped_first:
                on: join
                enabled: false
              wrapped_second:
                on: leave
                enabled: false
            """);
         write(harness.dir.resolve("triggers/test.yml"), """
            triggers:
              test_one:
                on: join
                enabled: false
              test_two:
                on: leave
                enabled: false
              test_three:
                on: first_join
                enabled: false
              test_four:
                on: server_switch
                enabled: false
              test_five:
                on: disconnect
                enabled: false
            """);

         // Put more than one API page before test.yml, matching a real default.yaml followed by a small custom file.
         StringBuilder overflow = new StringBuilder();
         for (int index = 0; index < 21; index++) {
            overflow.append("overflow_").append(String.format(java.util.Locale.ROOT, "%02d", index))
               .append(":\n  on: join\n  enabled: false\n");
         }
         write(harness.dir.resolve("triggers/overflow.yml"), overflow.toString());

         HttpResponse<String> response = harness.get("/api/triggers");
         HttpResponse<String> nextPage = harness.get("/api/triggers?page=2&pageSize=20");
         String firstPage = response.body();
         String body = firstPage + nextPage.body();
         int first = body.indexOf("\"name\":\"test_first\"");
         int second = body.indexOf("\"name\":\"test_second\"");
         int third = body.indexOf("\"name\":\"test_third\"");
         int wrappedFirst = body.indexOf("\"name\":\"wrapped_first\"");
         int wrappedSecond = body.indexOf("\"name\":\"wrapped_second\"");
         int testOne = body.indexOf("\"name\":\"test_one\"");
         int testTwo = body.indexOf("\"name\":\"test_two\"");
         int testThree = body.indexOf("\"name\":\"test_three\"");
         int testFour = body.indexOf("\"name\":\"test_four\"");
         int testFive = body.indexOf("\"name\":\"test_five\"");
         check(response.statusCode() == 200 && nextPage.statusCode() == 200
               && firstPage.contains("\"pages\":2")
               && !firstPage.contains("\"name\":\"test_one\"")
               && nextPage.body().contains("\"name\":\"test_one\"")
               && first >= 0 && second > first && third > second
               && body.contains("\"file\":\"triggers/test.yaml\"")
               && testOne > third && testTwo > testOne && testThree > testTwo
               && testFour > testThree && testFive > testFour
               && body.contains("\"file\":\"triggers/test.yml\"")
               && wrappedFirst > testFive && wrappedSecond > wrappedFirst
               && body.contains("\"file\":\"triggers/wrapped.yaml\""),
            "new trigger YAML files, including a five-definition test.yml, appear in source order");
         check(response.headers().firstValue("Cache-Control").orElse("").contains("no-store"),
            "live definitions are returned with no-store cache policy");

         HttpResponse<String> files = harness.get("/api/triggers/files");
         String fileBody = files.body();
         check(files.statusCode() == 200
               && fileBody.contains("\"name\":\"test.yaml\"")
               && fileBody.contains("\"path\":\"triggers/test.yaml\"")
               && fileBody.contains("\"definitions\":3")
               && fileBody.contains("\"name\":\"wrapped.yaml\",\"path\":\"triggers/wrapped.yaml\"")
               && fileBody.contains("\"path\":\"triggers/wrapped.yaml\",\"origin\":\"manual\",\"definitions\":2")
               && fileBody.contains("\"path\":\"triggers/test.yml\",\"origin\":\"manual\",\"definitions\":5"),
            "the Explorer metadata reports actual counts for direct and wrapped trigger files");
      } finally {
         harness.close();
      }
   }

   private static void staticAssets() throws Exception {
      Harness harness = harness();
      try {
         HttpResponse<String> index = harness.getRaw("/");
         check(index.statusCode() == 200 && index.body().contains("Web Editor"), "the index page is served");
         check(String.valueOf(index.headers().firstValue("Content-Security-Policy").orElse("")).contains("default-src 'none'"), "a restrictive CSP is sent");
         // M22: the page script is every /js file index.html loads, each fetched from the server
         StringBuilder script = new StringBuilder();
         boolean served = true;
         for (String path : WebSources.scriptPaths(index.body())) {
            HttpResponse<String> part = harness.getRaw(path);
            served &= part.statusCode() == 200;
            script.append(part.body()).append('\n');
         }
         String app = script.toString();
         check(served, "every bundled script file is served");
         check(app.contains("cache: \"no-store\""),
            "the browser bypasses cache for live definition listings");
         check(app.contains("function fetchAllDefinitionPages")
               && app.contains("pageSize=200"),
            "the Explorer fetches every API page before grouping definitions by file");
         check(harness.getRaw("/../pom.xml").statusCode() == 404, "path traversal is refused");
         check(harness.getRaw("/secret.txt").statusCode() == 404, "an unknown asset is a 404");
      } finally {
         harness.close();
      }
   }

   private static void rateLimit() throws Exception {
      Harness harness = harness();
      try {
         int last = 0;
         for (int attempt = 0; attempt < 12; attempt++) {
            last = harness.postJson("/api/session/redeem", "{\"pairingToken\":\"guess\"}").statusCode();
         }
         check(last == 429, "repeated redeem attempts are rate-limited");
      } finally {
         harness.close();
      }
   }

   // ---- harness ------------------------------------------------------------------------------------

   private record Clock(long[] value) implements java.util.function.LongSupplier {
      @Override
      public long getAsLong() {
         return this.value[0];
      }
   }

   private static final class Harness implements AutoCloseable {
      private final Path dir;
      private final EditorBrowser browser;
      private final WebSessions sessions;
      private final Map<UUID, EditorActor> actors;
      private final WebServer server;
      private final HttpClient client;
      private final Actor editor;
      private final boolean editorOriginVerified;
      private String csrf;
      private String cookie;
      private boolean omitCsrf;

      private Harness(Path dir, EditorBrowser browser, WebSessions sessions, Map<UUID, EditorActor> actors,
                      WebServer server, Actor editor, boolean editorOriginVerified) {
         this.dir = dir;
         this.browser = browser;
         this.sessions = sessions;
         this.actors = actors;
         this.server = server;
         this.editor = editor;
         this.editorOriginVerified = editorOriginVerified;
         // A plain HttpClient; the session cookie is captured from Set-Cookie and sent back as a normal browser would,
         // rather than relying on CookieManager's non-standard serialisation.
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private HttpResponse<String> redeem(String token) throws Exception {
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + token + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
         }

         return redeem;
      }

      private void login() throws Exception {
         this.redeem(this.sessions.startPairing(this.editor.id()));
      }

      private void clearCookies() {
         this.cookie = null;
      }

      private HttpResponse<String> get(String path) throws Exception {
         return this.send("GET", path, null, null, null);
      }

      private HttpResponse<String> getRaw(String path) throws Exception {
         return this.send("GET", path, null, null, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.send("POST", path, body, null, null);
      }

      private HttpResponse<String> postJsonNoCsrf(String path, String body) throws Exception {
         this.omitCsrf = true;
         try {
            return this.send("POST", path, body, null, null);
         } finally {
            this.omitCsrf = false;
         }
      }

      private HttpResponse<String> postJson(String path, String body, String header, String value) throws Exception {
         return this.send("POST", path, body, header, value);
      }

      private HttpResponse<String> send(String method, String path, String body, String header, String value) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }

         if (header != null) {
            request.header(header, value);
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

   private static Harness harness() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/editor-manual.yml"), MANUAL_COMMANDS);
      write(dir.resolve("commands/default.yaml"), MANUAL_COMMANDS);
      write(dir.resolve("commands/_editor.yml"), """
         added:
           type: broadcast
           command: added
           enabled: false
         """);
      write(dir.resolve("triggers/editor-manual.yml"), MANUAL_TRIGGERS);
      write(dir.resolve("triggers/default.yaml"), DEFAULT_TRIGGERS);
      write(dir.resolve("commands/seq.yml"), """
         seq:
           type: sequence
           command: seq
           actions:
             - type: message
               message: "hi %player%"
             - type: console_command
               command: "say done"
             - type: sound
               sound: ui.toast.in
         """);

      EditorService service = service(dir);
      // The source fixture's underscore filename alone does not establish provenance. Register it explicitly,
      // and keep the fail-closed manual expectation if this filesystem has no stable file identity.
      boolean editorOriginVerified = false;
      try {
         service.sources().markEditor(DraftTarget.Kind.COMMAND, "_editor.yml");
         editorOriginVerified = true;
      } catch (java.io.IOException unavailableIdentity) {
         // Production policy intentionally leaves unprovable source identities on the manual-confirmation path.
      }
      EditorBrowser browser = browser(dir, service);
      long[] clock = {System.currentTimeMillis()};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, new Clock(clock));
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      Actor editor = actor(EditorPermission.BROWSE);
      actors.put(editor.id(), editor);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(dir, browser, sessions, actors, server, editor, editorOriginVerified);
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m10b-check");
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
