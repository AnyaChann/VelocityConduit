import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M11-T2 acceptance checks: the transport/DTO layer exposes the structured identity the M11-T1 {@code Diagnostic}
 * carries, without touching the existing keys or the parser's prose.
 *
 * <p>Driven over loopback HTTP against the real {@link WebServer}, exactly as the M10d/M10e/M10g checks are: the
 * draft-validation responses (the {@code /api/draft}-family routes) and {@code /api/draft/review} must expose
 * {@code field}, {@code code} and {@code actionIndex} per feedback row, a known error must map to its own field name,
 * and {@code detail} (plus {@code level}/{@code file}/{@code definition}/{@code where}) must stay as before.
 *
 * <p>No proxy and no Velocity runtime: this validates the DTO contract only.
 */
public class M11bCheck {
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
      """;

   public static void main(String[] args) throws Exception {
      section("draft validation: a known command error exposes field + code + null actionIndex", M11bCheck::fieldError);
      section("review DTO: an action-list error exposes the one-based actionIndex and keeps every existing key", M11bCheck::reviewDto);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- checks -------------------------------------------------------------------------------------

   private static void fieldError() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> response = harness.postJson("/api/commands/builtin/field", "{\"field\":\"command\",\"clear\":true}");
         check(response.statusCode() == 200, "clearing a required command field responds 200 with validation");
         String body = response.body();
         check(body.contains("\"field\":\"command\""), "the feedback row names the command field: " + field(body, "field"));
         check(body.contains("\"code\":\"field.missing\""), "the feedback row carries the stable code field.missing");
         check(body.contains("\"actionIndex\":null"), "a top-level field has a null actionIndex");
         check(body.contains("missing required field 'command'"), "the parser's detail is unchanged (verbatim message)");
         check(body.contains("\"detail\":\"missing required field 'command'\""), "detail is emitted verbatim without the route prefix");
      } finally {
         harness.close();
      }
   }

   private static void reviewDto() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         // Open the draft through the real route, then stage an action-list error directly on the detached draft:
         // the block editor refuses a blank required field before it reaches the parser, so a parser-level per-action
         // diagnostic is staged here and read back through the real HTTP review DTO.
         harness.postJson("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
         var session = harness.browser.service().sessions().find(harness.editor.id()).orElseThrow();
         session.set("builtin.actions", List.of(Map.of("type", "message")), System.currentTimeMillis());

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200, "the review route responds");
         String body = review.body();
         check(body.contains("\"validation\""), "the review still embeds the validation result");

         // New structured identity for the action-list problem.
         check(body.contains("\"field\":\"actions.1.message\""), "the review validation row exposes the field path");
         check(body.contains("\"code\":\"field.missing\""), "the review validation row exposes the stable code");
         check(body.contains("\"actionIndex\":1"), "the review validation row exposes the one-based action index");

         // Existing keys and the prose are unchanged.
         check(body.contains("\"level\":\"ERROR\""), "the existing level key is unchanged");
         check(body.contains("\"file\":\"commands/default.yaml\""), "the existing file key is unchanged");
         check(body.contains("\"definition\":\"builtin\""), "the existing definition key is unchanged");
         check(body.contains("\"where\":\"action 1\""), "the existing where key is unchanged");
         check(body.contains("\"detail\":\"action 1: missing required field 'message'\""),
            "the existing detail key is unchanged (route prefix plus verbatim message)");
      } finally {
         harness.close();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m11b-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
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

   private static EditorBrowser browser(Path dir) {
      EditorService service = new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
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

   private static final class Harness implements AutoCloseable {
      private final WebSessions sessions;
      private final WebServer server;
      private final EditorBrowser browser;
      private final HttpClient client;
      private final Actor editor;
      private String csrf;
      private String cookie;

      private Harness(WebSessions sessions, WebServer server, EditorBrowser browser, Actor editor) {
         this.sessions = sessions;
         this.server = server;
         this.browser = browser;
         this.editor = editor;
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private void login() throws Exception {
         HttpResponse<String> redeem = this.postJson(
            "/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.editor.id()) + "\"}"
         );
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

      private HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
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

   private static Harness harness() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(sessions, server, browser, editor);
   }

   private static String field(String json, String key) {
      if (json == null) {
         return null;
      }

      String needle = "\"" + key + "\":\"";
      int start = json.indexOf(needle);
      return start < 0 ? null : json.substring(start + needle.length(), json.indexOf('"', start + needle.length()));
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

   private static void check(boolean condition, String name) {
      if (condition) {
         passed++;
         System.out.println("  ok    " + name);
      } else {
         failed++;
         System.out.println("  FAIL  " + name);
      }
   }

   private interface Body {
      void run() throws Exception;
   }
}
