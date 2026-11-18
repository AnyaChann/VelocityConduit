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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M12c: the Weditor backup browser and deliberate restore handoff (docs/M12_BACKUP_RESTORE_SCOPE.md sections 4, 5 and 8,
 * plus the M12c slice). Pure logic plus the real {@link WebServer} over loopback HTTP; no proxy. The recovery view is
 * read-only until the operator starts a restore, and the restore itself is confirmed out of band through the console
 * gate, never by a browser {@code confirmed} flag.
 */
public class M12cCheck {
   private static int passed;
   private static int failed;

   // Three historical versions of one command file. V1 keeps a comment and an unknown field so a byte-exact restore can
   // be proven to preserve both.
   private static final String V1 = "greet:\n  type: broadcast\n  command: greet\n  message: one # keep me\n  future-field: 7\n";
   private static final String CURRENT = "greet:\n  type: broadcast\n  command: greet\n  message: current\n  enabled: true\n";
   private static final String V3 = "greet:\n  type: broadcast\n  command: greet\n  message: three\n  enabled: true\n";

   public static void main(String[] args) throws Exception {
      section("browse: recovery groups and snapshots come from the shared service", M12cCheck::browse);
      section("delete: only the selected retained snapshot is removed", M12cCheck::deleteBackup);
      section("protect: important snapshots survive retention and deletion requires unprotecting", M12cCheck::protectBackup);
      section("preview: selecting a backup writes nothing and shows a bounded diff", M12cCheck::previewReadOnly);
      section("restore: browser start mints a code; console confirm restores exactly", M12cCheck::restoreRoundTrip);
      section("status: pending before confirmation, confirmed with the authoritative result after", M12cCheck::status);
      section("recreate: a missing target is recreated from its old snapshot", M12cCheck::recreate);
      section("stale: a target changed after preview fails the confirmation without overwriting", M12cCheck::stale);
      section("security: permissions, wrong owner and path smuggling are refused", M12cCheck::security);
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
      if (ok) passed++; else failed++;
   }

   // ---- environment -----------------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor editor() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
   }

   private static Actor reader() {
      return new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
   }

   private static Actor console() {
      return new Actor(WebActors.CONSOLE_ID, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   }

   // ---- browse ----------------------------------------------------------------------------------------

   private static void browse() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);

         var groups = h.get("/api/backups?kind=commands");
         check(groups.statusCode() == 200, "GET /api/backups returns 200");
         check(groups.body().contains("\"total\":1"), "one backed-up command source is listed");
         check(groups.body().contains("\"targetName\":\"greet.yml\""), "the group names the original target file");
         check(groups.body().contains("\"count\":2"), "both retained snapshots are counted");

         var list = h.get("/api/backups/commands/greet.yml");
         check(list.statusCode() == 200, "GET /api/backups/<kind>/<name> returns 200");
         check(count(list.body(), "\"id\":\"") == 2, "both snapshots are listed");
         long[] stamps = timestamps(list.body());
         check(stamps.length == 2 && stamps[0] > stamps[1], "snapshots are listed newest first");

         // The malformed entry beside the real snapshots is ignored by the shared inventory.
         check(!list.body().contains("notabackup"), "a malformed backup filename cannot be selected");

         var triggers = h.get("/api/backups?kind=triggers");
         check(triggers.statusCode() == 200 && triggers.body().contains("\"total\":0"), "empty history is reported honestly");
      }
   }

   // ---- delete ----------------------------------------------------------------------------------------

   private static void deleteBackup() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(reader());
         String readOnlyId = h.newestBackupId("commands", "greet.yml");
         var refused = h.postJson("/api/backups/delete", "{\"id\":\"" + readOnlyId + "\"}");
         check(refused.statusCode() == 403, "a browse-only actor cannot delete a backup");

         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");
         byte[] targetBefore = Files.readAllBytes(h.dir.resolve("commands/greet.yml"));
         var deleted = h.postJson("/api/backups/delete", "{\"id\":\"" + id + "\"}");
         check(deleted.statusCode() == 200 && deleted.body().contains("\"deleted\":true"), "an editor can delete one selected snapshot");
         check(count(h.get("/api/backups/commands/greet.yml").body(), "\"id\":\"") == 1,
            "deleting one snapshot leaves the other retained snapshot available");
         check(java.util.Arrays.equals(targetBefore, Files.readAllBytes(h.dir.resolve("commands/greet.yml"))),
            "deleting a backup never changes the live YAML target");

         var replay = h.postJson("/api/backups/delete", "{\"id\":\"" + id + "\"}");
         check(replay.statusCode() == 404, "a deleted snapshot ID cannot be replayed");
      }
   }

   // ---- preview ---------------------------------------------------------------------------------------

   // ---- protection -------------------------------------------------------------------------------------

   private static void protectBackup() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");

         var protectedResult = h.postJson("/api/backups/protect", "{\"id\":\"" + id + "\",\"protected\":true}");
         check(protectedResult.statusCode() == 200 && protectedResult.body().contains("\"protected\":true"),
            "an editor can protect a retained snapshot");
         var list = h.get("/api/backups/commands/greet.yml");
         check(list.body().contains("\"protectedSnapshot\":true"), "the protection state is exposed in backup metadata");

         var deletion = h.postJson("/api/backups/delete", "{\"id\":\"" + id + "\"}");
         check(deletion.statusCode() == 409, "a protected snapshot cannot be deleted until protection is removed");

         var unprotectedResult = h.postJson("/api/backups/protect", "{\"id\":\"" + id + "\",\"protected\":false}");
         check(unprotectedResult.statusCode() == 200 && unprotectedResult.body().contains("\"protected\":false"),
            "an editor can remove protection from a snapshot");
         var deletionAfterUnprotect = h.postJson("/api/backups/delete", "{\"id\":\"" + id + "\"}");
         check(deletionAfterUnprotect.statusCode() == 200, "the snapshot can be deleted after it is explicitly unprotected");

         h.login(reader());
         String remaining = h.newestBackupId("commands", "greet.yml");
         var refused = h.postJson("/api/backups/protect", "{\"id\":\"" + remaining + "\",\"protected\":true}");
         check(refused.statusCode() == 403, "a browse-only actor cannot protect a snapshot");
      }
   }

   private static void previewReadOnly() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");
         byte[] before = Files.readAllBytes(h.dir.resolve("commands/greet.yml"));
         Path snapshotPath = h.dir.resolve("commands/.editor-backups/greet.yml.20261026T110000000.bak");
         DraftValidator.Result fullValidation = DraftValidator.validate(
            context(h.dir), new DraftTarget(DraftTarget.Kind.COMMAND, null, h.dir.resolve("commands/greet.yml")),
            Files.readAllBytes(snapshotPath)
         );
         check(fullValidation.problems().warnings() == 2,
            "fixture reproduces two unrelated warnings from the trigger configuration");
         check(fullValidation.warnings() == 0,
            "backup draft feedback counts only warnings relevant to this whole YAML file");
         Path triggerFile = h.dir.resolve("triggers/default.yaml");
         DraftValidator.Result triggerValidation = DraftValidator.validate(
            context(h.dir), new DraftTarget(DraftTarget.Kind.TRIGGER, null, triggerFile), Files.readAllBytes(triggerFile)
         );
         check(triggerValidation.problems().warnings() == 2 && triggerValidation.warnings() == 2,
            "a whole-file preview still reports warnings that originate in the selected YAML source");

         var preview = h.get("/api/backups/preview/" + id);
         check(preview.statusCode() == 200, "GET /api/backups/preview/<id> returns 200");
         check(preview.body().contains("\"operation\":\"overwrite\""), "an existing target previews as an overwrite");
         check(preview.body().contains("\"wouldBeAccepted\":true"), "a valid current-configuration snapshot is accepted");
          check(preview.body().contains("\"validation\":{\"ok\":true,\"errors\":0,\"warnings\":0,"),
             "backup preview excludes the two pre-existing chain warnings from another YAML source");
         check(preview.body().contains("\"diff\""), "the preview includes a bounded diff");
         check(preview.body().contains("\"op\":\"+\"") || preview.body().contains("\"op\":\"-\""), "the diff contains changed lines");

         byte[] after = Files.readAllBytes(h.dir.resolve("commands/greet.yml"));
         check(java.util.Arrays.equals(before, after), "previewing a backup mutates nothing on disk");
      }
   }

   // ---- restore round trip ----------------------------------------------------------------------------

   private static void restoreRoundTrip() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");
         byte[] before = Files.readAllBytes(h.dir.resolve("commands/greet.yml"));

         var start = h.postJson("/api/backups/restore", "{\"id\":\"" + id + "\"}");
         check(start.statusCode() == 409, "starting a restore does not apply it; a confirmation is required");
         check(start.body().contains("\"confirmationRequired\":true"), "the response marks the pending confirmation");
         String code = jsonString(start.body(), "code");
         check(code != null && !code.isBlank(), "the server returns an opaque one-time code");
         check(start.body().contains("/velocityconduit weditor restore " + code + " confirm"), "the response names the console confirm form");

         check(java.util.Arrays.equals(before, Files.readAllBytes(h.dir.resolve("commands/greet.yml"))),
            "nothing is written before the console confirmation");

         WebServer.BackupRestoreResult result = h.server.confirmBackupRestore(h.console, code);
         check(result.restored(), "the console confirmation restores the snapshot");
         check(java.util.Arrays.equals(V3.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(h.dir.resolve("commands/greet.yml"))),
            "the restored file is byte-for-byte the selected snapshot");
         check(result.recoveryBackup() != null, "a recovery backup of the pre-restore state is reported");
         check(Files.exists(h.dir.resolve("commands/.editor-backups").resolve(result.recoveryBackup())),
            "the recovery backup exists on disk");

         // The one-time code is spent.
         WebServer.BackupRestoreResult replay = h.server.confirmBackupRestore(h.console, code);
         check(!replay.restored(), "a replayed restore code is refused");
      }
   }

   // ---- status ----------------------------------------------------------------------------------------

   private static void status() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");
         var start = h.postJson("/api/backups/restore", "{\"id\":\"" + id + "\"}");
         String code = jsonString(start.body(), "code");

         var pending = h.get("/api/backups/restore/" + code);
         check(pending.statusCode() == 200 && pending.body().contains("\"status\":\"pending\""),
            "the browser sees a pending restore before confirmation");

         h.server.confirmBackupRestore(h.console, code);
         var confirmed = h.get("/api/backups/restore/" + code);
         check(confirmed.body().contains("\"status\":\"confirmed\""), "the browser learns the authoritative outcome");
         check(confirmed.body().contains("\"restored\":true"), "the outcome reports success");

         var unknown = h.get("/api/backups/restore/not-a-real-code");
         check(unknown.body().contains("\"status\":\"unknown\""), "an unknown code is reported as unknown, never applied");
      }
   }

   // ---- recreate --------------------------------------------------------------------------------------

   private static void recreate() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         Path target = h.dir.resolve("commands/greet.yml");
         Files.delete(target);

         String id = h.newestBackupId("commands", "greet.yml");
         var preview = h.get("/api/backups/preview/" + id);
         check(preview.body().contains("\"operation\":\"recreate\""), "a missing target previews as a recreate");

         var start = h.postJson("/api/backups/restore", "{\"id\":\"" + id + "\"}");
         String code = jsonString(start.body(), "code");
         WebServer.BackupRestoreResult result = h.server.confirmBackupRestore(h.console, code);
         check(result.restored(), "a deleted source is recreated from its snapshot");
         check(Files.exists(target) && java.util.Arrays.equals(V3.getBytes(StandardCharsets.UTF_8), Files.readAllBytes(target)),
            "the recreated file matches the selected snapshot exactly");
      }
   }

   // ---- stale -----------------------------------------------------------------------------------------

   private static void stale() throws Exception {
      try (Harness h = Harness.create()) {
         h.login(h.editor);
         String id = h.newestBackupId("commands", "greet.yml");
         var start = h.postJson("/api/backups/restore", "{\"id\":\"" + id + "\"}");
         String code = jsonString(start.body(), "code");

         byte[] concurrent = "greet:\n  type: broadcast\n  command: greet\n  message: concurrent-change\n  enabled: true\n".getBytes(StandardCharsets.UTF_8);
         Files.write(h.dir.resolve("commands/greet.yml"), concurrent);

         WebServer.BackupRestoreResult result = h.server.confirmBackupRestore(h.console, code);
         check(!result.restored(), "a target changed after preview fails the restore stale");
         check(java.util.Arrays.equals(concurrent, Files.readAllBytes(h.dir.resolve("commands/greet.yml"))),
            "the concurrent change is not overwritten");
      }
   }

   // ---- security --------------------------------------------------------------------------------------

   private static void security() throws Exception {
      try (Harness h = Harness.create()) {
         // A browse-only actor cannot start a restore.
         Actor readOnly = reader();
         h.login(readOnly);
         String id = h.newestBackupId("commands", "greet.yml");
         var refused = h.postJson("/api/backups/restore", "{\"id\":\"" + id + "\"}");
         check(refused.statusCode() == 403, "a browse-only actor cannot start a restore");

         // A client cannot smuggle a path through the opaque id.
         h.login(h.editor);
         var smuggled = h.postJson("/api/backups/restore", "{\"id\":\"../../../../etc/passwd\"}");
         check(smuggled.statusCode() == 404, "a forged backup id resolves to nothing");

         var traversal = h.get("/api/backups/commands/..%2f..%2fconfig.yaml");
         check(traversal.statusCode() == 404, "an out-of-root target name cannot be selected");

         // Only the console, or the admin who started it, may confirm.
         String realId = h.newestBackupId("commands", "greet.yml");
         var start = h.postJson("/api/backups/restore", "{\"id\":\"" + realId + "\"}");
         String code = jsonString(start.body(), "code");
         Actor other = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
         WebServer.BackupRestoreResult foreign = h.server.confirmBackupRestore(other, code);
         check(!foreign.restored(), "a different admin cannot confirm someone else's restore code");

         // A rejected foreign attempt must not consume the initiating admin's one-time code.
         WebServer.BackupRestoreResult owner = h.server.confirmBackupRestore(h.editor, code);
         check(owner.restored(), "a foreign confirmation attempt does not consume the owner's restore code");
         check(Files.readString(h.dir.resolve("commands/greet.yml"), StandardCharsets.UTF_8).equals(V3),
            "the owner can still restore the selected snapshot after a foreign attempt");

         // Once the owner has completed the restore, replay is refused.
         WebServer.BackupRestoreResult replay = h.server.confirmBackupRestore(h.console, code);
         check(!replay.restored(), "a successfully used restore code is refused on replay");
      }
   }

   // ---- helpers ---------------------------------------------------------------------------------------

   private static int count(String haystack, String needle) {
      int total = 0;
      int at = 0;
      while ((at = haystack.indexOf(needle, at)) >= 0) { total++; at += needle.length(); }
      return total;
   }

   private static String jsonString(String json, String key) {
      if (json == null) return null;
      String needle = "\"" + key + "\":\"";
      int start = json.indexOf(needle);
      if (start < 0) return null;
      int from = start + needle.length();
      int end = json.indexOf('"', from);
      return end < 0 ? null : json.substring(from, end);
   }

   private static long[] timestamps(String json) {
      List<Long> values = new ArrayList<>();
      String needle = "\"timestamp\":";
      int at = 0;
      while ((at = json.indexOf(needle, at)) >= 0) {
         int from = at + needle.length();
         int end = from;
         while (end < json.length() && (Character.isDigit(json.charAt(end)) || json.charAt(end) == '-')) end++;
         values.add(Long.parseLong(json.substring(from, end)));
         at = end;
      }
      long[] out = new long[values.size()];
      for (int i = 0; i < out.length; i++) out[i] = values.get(i);
      return out;
   }

   // ---- harness ---------------------------------------------------------------------------------------

   private record Clock(long[] value) implements java.util.function.LongSupplier {
      @Override
      public long getAsLong() {
         return this.value[0];
      }
   }

   private static final class Harness implements AutoCloseable {
      private final Path dir;
      private final WebServer server;
      private final WebSessions sessions;
      private final HttpClient client = HttpClient.newHttpClient();
      private final Actor editor;
      private final Actor console;
      private final Map<UUID, EditorActor> actors;
      private String csrf;
      private String cookie;

      private Harness(Path dir, WebServer server, WebSessions sessions, Map<UUID, EditorActor> actors, Actor editor, Actor console) {
         this.dir = dir;
         this.server = server;
         this.sessions = sessions;
         this.actors = actors;
         this.editor = editor;
         this.console = console;
      }

      private static Harness create() throws Exception {
         Path dir = Files.createTempDirectory("m12c-check");
         Files.createDirectories(dir.resolve("commands/.editor-backups"));
         Files.createDirectories(dir.resolve("triggers/.editor-backups"));
         Files.writeString(dir.resolve("commands/greet.yml"), CURRENT, StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("commands/.editor-backups/greet.yml.20261026T100000000.bak"), V1, StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("commands/.editor-backups/greet.yml.20261026T110000000.bak"), V3, StandardCharsets.UTF_8);
         Files.writeString(dir.resolve("commands/.editor-backups/notabackup.txt"), "ignored", StandardCharsets.UTF_8);
         // These two stable warnings belong to another source and must not inflate the preview badge for greet.yml.
         Files.writeString(dir.resolve("triggers/default.yaml"), """
            chain-loop-a:
              on: chain
              enabled: true
              actions:
                - type: run_trigger
                  trigger: chain-loop-b
            chain-loop-b:
              on: chain
              enabled: false
            """, StandardCharsets.UTF_8);

         Actor editor = editor();
         Actor console = console();
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(editor.id(), editor);
         actors.put(console.id(), console);

         EditorService service = new EditorService(dir, () -> context(dir),
            () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         EditorBrowser browser = browser(dir, service);
         long[] clock = {System.currentTimeMillis()};
         WebSessions sessions = new WebSessions(600_000L, 300_000L, new Clock(clock));
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
         WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
         if (!server.start()) throw new IllegalStateException("web server did not start");
         return new Harness(dir, server, sessions, actors, editor, console);
      }

      private void login(Actor actor) throws Exception {
         actors.put(actor.id(), actor);
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + sessions.startPairing(actor.id()) + "\"}");
         this.csrf = jsonString(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
         }
      }

      private String base() {
         return "http://127.0.0.1:" + server.port();
      }

      private HttpResponse<String> get(String path) throws Exception {
         return send("GET", path, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return send("POST", path, body);
      }

      private HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base() + path));
         if (body != null) request.header("Content-Type", "application/json");
         if (csrf != null) request.header("X-CSRF-Token", csrf);
         if (cookie != null) request.header("Cookie", cookie);
         request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
         return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      private String newestBackupId(String kind, String name) throws Exception {
         HttpResponse<String> list = this.get("/api/backups/" + kind + "/" + name);
         return jsonString(list.body(), "id");
      }

      @Override
      public void close() {
         server.stop();
      }
   }

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> {
         DraftValidator.Context context = context(dir);
         return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
      };
      return new EditorBrowser(service, catalog);
   }

   private static DraftValidator.Context context(Path dir) {
      try {
         return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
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
         for (Path file : files) result.add(source(dir, file));
      }
      return result;
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }
}
