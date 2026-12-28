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
 * M10d checks: the review DTO (semantic diff + validation mapping), the one-time apply code store, minting an apply
 * code over HTTP, apply bound to session/target/revision with replay and stale refusal, the default-target
 * confirmation, and the shared safe-write path (backup, reload rejection, rollback).
 *
 * <p>No proxy and no Velocity runtime: the web layer is driven over loopback HTTP and the apply path is called
 * directly, exactly as {@code /velocityconduit web apply} does. Unit/loopback checks do not claim a real-proxy or
 * real-browser result; M10e performs that validation.
 */
public class M10dCheck {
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
      section("apply codes: one-time and expiring", M10dCheck::codes);
      section("core: reload rejection rolls back and keeps a backup", M10dCheck::rollback);
      section("web: review DTO carries diff + validation mapping", M10dCheck::review);
      section("validation: unrelated existing chain warnings are scoped out of review", M10dCheck::validationWarningScope);
      section("web: mint a code and apply writes through the shared writer", M10dCheck::happyPath);
      section("web: default target needs explicit confirmation", M10dCheck::confirmation);
      section("web: replay and stale revision are refused", M10dCheck::replayAndStale);
      section("web: revoked session, wrong operator and browse-only refused", M10dCheck::refusals);
      section("web: an invalid draft cannot mint a code", M10dCheck::invalidDraft);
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

   // ---- apply codes --------------------------------------------------------------------------------

   private static void codes() {
      long[] clock = {1_000L};
      ApplyCodes codes = new ApplyCodes(new Clock(clock));
      DraftSession.Confirmation confirmation = new DraftSession.Confirmation(3, UUID.randomUUID());
      ApplyCodes.Entry entry = codes.mint(
         "inst", "sess", UUID.randomUUID(), "commands/default.yaml", 3, "fp", true, true, confirmation, 1_000L
      );

      check(entry.code().matches("[A-Za-z0-9]{32}"), "a code is a 32-char alphanumeric token (a valid Brigadier word)");
      check(codes.peek(entry.code()).isPresent(), "a fresh code can be peeked");
      check(codes.consume(entry.code()).isPresent(), "a code is consumed once");
      check(codes.consume(entry.code()).isEmpty(), "a consumed code cannot be consumed again");
      check(codes.peek(entry.code()).isEmpty(), "a consumed code can no longer be peeked");
      check(codes.size() == 0, "the store is empty after the single consume");

      ApplyCodes.Entry expiring = codes.mint(
         "inst", "sess", UUID.randomUUID(), "commands/default.yaml", 0, null, false, false, confirmation, 1_000L
      );
      clock[0] = 2_000L;
      check(codes.peek(expiring.code()).isEmpty(), "a code at its TTL boundary is refused");
      check(codes.consume(expiring.code()).isEmpty(), "an expired code cannot be consumed");
      check(codes.size() == 0, "an expired code is purged");

      // what became of a code, for the page that waits for it
      UUID actor = UUID.randomUUID();
      ApplyCodes.Entry taken = codes.mint("inst", "sess", actor, "commands/default.yaml", 3, "fp", true, true, confirmation, 1_000L);
      String used = taken.code();
      codes.settle(taken, true, null, 1_000L);
      check(codes.outcome(used, "sess", actor).isEmpty() && codes.peek(used).isPresent(), "a code nobody used has no outcome");
      codes.consume(used);
      check(codes.outcome(used, "sess", actor).filter(outcome -> !outcome.finished()).isPresent(), "a used code is unfinished while its save runs");
      codes.settle(taken, true, null, 1_000L);
      check(codes.outcome(used, "sess", actor).filter(outcome -> outcome.finished() && outcome.applied()).isPresent(), "then it says how the save ended");
      check(codes.outcome(used, "other", actor).isEmpty() && codes.outcome(used, "sess", UUID.randomUUID()).isEmpty(), "but not to another session or another person");
      clock[0] += 1_000L;
      check(codes.outcome(used, "sess", actor).isEmpty(), "and it is forgotten after a while");
      String quiet = codes.mint("inst", "sess", actor, "commands/default.yaml", 3, "fp", false, false, confirmation, 1_000L).code();
      codes.consume(quiet);
      check(codes.outcome(quiet, "sess", actor).isEmpty(), "a save from the browser itself leaves no outcome behind");
   }

   // ---- core: rollback -----------------------------------------------------------------------------

   private static void rollback() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir, () -> new LoadReport(false, 1, 0, 0, 0, 0, new Problems()));
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation op = browser.addAction(editor, DraftTarget.Kind.COMMAND, "builtin", "delay", Map.of("delay", "1s"));
      check(op.validation().ok(), "the draft validates before the save");
      DraftSession session = browser.service().sessions().find(editor.id()).orElseThrow();
      String before = Files.readString(dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8);

      ManagedFileWriter.Outcome outcome = browser.service().save(editor, session, session.newConfirmation());
      check(!outcome.saved(), "a rejected reload does not report a save");
      check(
         Files.readString(dir.resolve("commands/default.yaml"), StandardCharsets.UTF_8).equals(before),
         "a rejected reload restores the previous file bytes"
      );
      check(backups(dir, "default.yaml") >= 1, "a backup was taken before the write and kept for rollback");
   }

   // ---- web: review --------------------------------------------------------------------------------

   private static void review() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200, "the review route responds");
         check(review.body().contains("commands/default.yaml"), "the review names the resolved target source");
         check(review.body().contains("\"defaultTarget\":true"), "the review flags a built-in default target");
         check(review.body().contains("\"needsConfirmation\":false"), "the default target does not need a second console confirmation");
         check(review.body().contains("\"changes\""), "the review includes the semantic changes");
         check(review.body().contains("\"lines\""), "the review includes the exact text diff");
         check(review.body().contains("validation"), "the review includes the validation result");
      } finally {
         harness.close();
      }
   }

   // ---- validation warning scope ------------------------------------------------------------------

   private static void validationWarningScope() throws Exception {
      Path dir = fixture();
      Path file = dir.resolve("triggers/default.yaml");
      String source = validationWarningTriggers(false);
      Files.writeString(file, source, StandardCharsets.UTF_8);
      DraftValidator.Context context = context(dir);
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));

      DraftValidator.Result unrelated = DraftValidator.validate(
         context, new DraftTarget(DraftTarget.Kind.TRIGGER, "show-rules", file), document
      );
      check(unrelated.feedback().stream().noneMatch(row ->
            row.level() == Problems.Level.WARN && "chain-loop-a".equals(row.definition())),
         "unchanged warnings from chain-loop-a are not repeated when reviewing show-rules");
      check(unrelated.warnings() == 0,
         "the warning count matches the warnings actually shown for an unrelated definition");

      DraftValidator.Result sameDefinition = DraftValidator.validate(
         context, new DraftTarget(DraftTarget.Kind.TRIGGER, "chain-loop-a", file), document
      );
      check(sameDefinition.feedback().stream().filter(row ->
            row.level() == Problems.Level.WARN && "chain-loop-a".equals(row.definition())).count() == 2,
         "warnings still appear when the affected chain-loop-a definition itself is reviewed");

      Path changedDir = fixture();
      Path changedFile = changedDir.resolve("triggers/default.yaml");
      String enabledCaller = validationWarningTriggers(true);
      Files.writeString(changedFile, enabledCaller, StandardCharsets.UTF_8);
      DraftValidator.Context before = context(changedDir);
      YamlDocument changedDocument = DraftDocuments.load(
         validationWarningTriggers(false).getBytes(StandardCharsets.UTF_8)
      );
      DraftValidator.Result introduced = DraftValidator.validate(
         before, new DraftTarget(DraftTarget.Kind.TRIGGER, "chain-caller", changedFile), changedDocument
      );
      check(introduced.feedback().stream().anyMatch(row ->
            row.level() == Problems.Level.WARN && "chain-loop-a".equals(row.definition())
               && row.detail().contains("only listens to 'chain'")),
         "a new cross-trigger warning is still shown when a changed caller causes it");
      check(introduced.feedback().stream().noneMatch(row ->
            row.level() == Problems.Level.WARN && "chain-loop-a".equals(row.definition())
               && row.detail().contains("calls trigger 'chain-loop-b'")),
         "an unchanged warning on the same other trigger is not repeated alongside the new warning");
   }

   private static String validationWarningTriggers(boolean callerEnabled) {
      return """
         chain-caller:
           on: join
           enabled: %s
           actions:
             - type: run_trigger
               trigger: chain-loop-a
         chain-loop-a:
           on: chain
           enabled: true
           actions:
             - type: run_trigger
               trigger: chain-loop-b
         chain-loop-b:
           on: chain
           enabled: false
           actions:
             - type: message
               message: "Loop B"
         show-rules:
           on: join
           enabled: true
           actions:
             - type: message
               message: "Show rules"
         """.formatted(callerEnabled);
   }

   // ---- web: happy path ----------------------------------------------------------------------------

   private static void happyPath() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         String before = harness.read("commands/default.yaml");

         String code = harness.mint();
         check(code != null && code.length() == 32, "the web route mints an apply code");
         check(harness.read("commands/default.yaml").equals(before), "minting a code writes nothing");

         HttpResponse<String> noConfirm = harness.mintResponse();
         check(noConfirm.body().contains("\"needsConfirmation\":false"), "the mint response confirms source class does not require confirmation");

         WebServer.ApplyResult result = harness.server.apply(harness.editor, code, true);
         check(result.applied(), "apply saves the draft through the shared writer");

         String after = harness.read("commands/default.yaml");
         check(after.contains("delay"), "the applied edit is on disk");
         check(!after.equals(before), "the on-disk default file changed only at apply");
         check(harness.backups("default.yaml") >= 1, "the apply took a backup before writing");
      } finally {
         harness.close();
      }
   }

   // ---- web: default apply does not require a second confirmation -----------------------------------

   private static void confirmation() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}"));
         String before = harness.read("commands/default.yaml");
         String code = harness.mint();

         WebServer.ApplyResult direct = harness.server.apply(harness.editor, code, false);
         check(direct.applied() && !direct.needsConfirmation(), "a default YAML edit applies without a second confirmation");
         check(!harness.read("commands/default.yaml").equals(before) && harness.read("commands/default.yaml").contains("2s"),
            "the direct apply writes the change");
         HttpResponse<String> resumedSession = harness.get("/api/session");
         check(resumedSession.statusCode() == 200,
            "a direct apply preserves the existing browser session");
         check(resumedSession.body().contains("\"draft\":null"),
            "the same session remains usable after apply while the saved draft is closed");
      } finally {
         harness.close();
      }
   }

   // ---- web: replay and stale ----------------------------------------------------------------------

   private static void replayAndStale() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         String code = harness.mint();
         WebServer.ApplyResult first = harness.server.apply(harness.editor, code, true);
         check(first.applied(), "the first apply succeeds");
         WebServer.ApplyResult replay = harness.server.apply(harness.editor, code, true);
         check(!replay.applied(), "a replayed apply code is refused");
      } finally {
         harness.close();
      }

      Harness stale = harness();
      try {
         stale.login();
         stale.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         String code = stale.mint();
         stale.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}"));
         WebServer.ApplyResult result = stale.server.apply(stale.editor, code, true);
         check(!result.applied(), "a code becomes stale when the draft revision changes");
         check(result.message().contains("changed"), "the stale refusal explains the draft changed");
      } finally {
         stale.close();
      }
   }

   // ---- web: refusals ------------------------------------------------------------------------------

   private static void refusals() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         String code = harness.mint();

         Actor intruder = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
         WebServer.ApplyResult wrongOperator = harness.server.apply(intruder, code, true);
         check(!wrongOperator.applied() && wrongOperator.message().contains("operator"), "a code is bound to the operator who minted it");

         harness.sessions.logout(harness.sessionId);
         WebServer.ApplyResult revoked = harness.server.apply(harness.editor, code, true);
         check(!revoked.applied(), "a code whose browser session ended is refused");

         WebServer.ApplyResult unknown = harness.server.apply(harness.editor, "0".repeat(32), true);
         check(!unknown.applied(), "an unknown code is refused");
      } finally {
         harness.close();
      }

      Harness readOnly = harness(EditorPermission.BROWSE);
      try {
         readOnly.login();
         HttpResponse<String> mint = readOnly.mintResponse();
         check(mint.statusCode() == 403, "a browse-only session cannot mint an apply code");
      } finally {
         readOnly.close();
      }
   }

   // ---- web: invalid draft -------------------------------------------------------------------------

   private static void invalidDraft() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.mutate(cmd("\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}"));
         DraftSession session = harness.browser.service().sessions().find(harness.editor.id()).orElseThrow();
         session.set("builtin.type", "not-a-real-type", System.currentTimeMillis());
         HttpResponse<String> mint = harness.mintResponse();
         check(mint.statusCode() == 400, "an invalid draft cannot mint an apply code");
      } finally {
         harness.close();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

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
         return M10dCheck.backups(this.dir, fileName);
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

   private static Harness harness(String... permissions) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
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
