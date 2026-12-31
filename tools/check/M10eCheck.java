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
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.RateLimiter;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M10e checks: the web/API hardening boundary (CSRF, same-origin, Host header, body size, rate limits, security
 * headers, static-asset traversal) and the M10e built-in help endpoint. Runs the real {@link WebServer} over loopback
 * HTTP against temp files and a fake reloader, exactly as the M10b–M10d checks do.
 *
 * <p>These are loopback checks. They do not claim a real Velocity proxy or a real-browser result; that validation is
 * reported separately (M10e release note / CTE-46 QA) and must be run against a real proxy.
 */
public class M10eCheck {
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

   public static void main(String[] args) throws Exception {
      section("host header: only a served address is accepted", M10eCheck::hostHeader);
      section("wildcard bind: the actual LAN IPv4 Host is accepted", M10eCheck::wildcardBindHostHeader);
      section("csrf: state-changing calls need the double-submit token", M10eCheck::csrf);
      section("enabled: web toggle applies immediately through the safe-save path", M10eCheck::enabledToggle);
      section("backup history: graph API returns globally ordered snapshot entries", M10eCheck::backupHistoryGraph);
      section("enabled: same-source drafts block hot toggles without changing the file", M10eCheck::enabledToggleDraftConflict);
      section("enabled: switching console/backend actions on or off needs the console confirmation", M10eCheck::enabledTogglePrivilegedDefinition);
      section("actions: required fields cannot be blank through the web API", M10eCheck::requiredActionFields);
      section("triggers: interval and structured settings are editable through the web API", M10eCheck::triggerFieldsWebApi);
      section("web apply: explicit confirmation applies through the shared save path", M10eCheck::webApply);
      section("M34d: renaming or deleting one definition stages a draft and applies through the same path", M10eCheck::definitionRenameDelete);
      section("origin: cross-origin is refused, same-origin and non-browser allowed", M10eCheck::origin);
      section("body size: an oversized body is refused with 413", M10eCheck::bodySize);
      section("large contents: sent in parts, complete or not at all", M10eCheck::uploads);
      section("rate limit: redeem and apply-code are bounded per host", M10eCheck::rateLimits);
      section("headers: restrictive CSP and no CORS", M10eCheck::securityHeaders);
      section("static: assets served, traversal and unknown refused", M10eCheck::staticAssets);
      section("help: the quick-start endpoint is read-only", M10eCheck::helpEndpoint);
      section("session: a pairing token is single-use and logout revokes", M10eCheck::session);
      section("csrf: a page reload restores the token from GET /api/session", M10eCheck::csrfAfterReload);
      section("web off: stop revokes sessions and apply codes, before and after restart", M10eCheck::webOffRevokes);
      section("rate limit: expired windows purge and the key count is capped", M10eCheck::rateLimiterBounds);
      section("rate limit: a distinct-host flood cannot evict a blocked attacker", M10eCheck::rateLimiterFloodCannotEvictBlocker);
      section("web idle timeout: browser activity resets deadline and expiry revokes credentials", M10eCheck::idleTimeout);
      section("web lifecycle: enabled listener starts on-demand and still reconciles off/rebind", M10eCheck::reloadReconcile);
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

   private static void check(boolean ok, String name, String detail) {
      check(ok, name);
      if (!ok) {
         System.out.println("        " + detail);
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

   // ---- host header --------------------------------------------------------------------------------

   private static void hostHeader() throws Exception {
      Harness harness = harness();
      try {
         check(raw(harness, "GET /api/health", "127.0.0.1:" + harness.server.port()).startsWith("HTTP/1.1 200"), "the served address is accepted");
         check(raw(harness, "GET /api/health", "evil.example.com").startsWith("HTTP/1.1 400"), "a forged Host is refused with 400");
         check(raw(harness, "GET /api/health", "127.0.0.1").startsWith("HTTP/1.1 400"), "a Host without the real port is refused");
         check(raw(harness, "GET /api/session", "evil.example.com").startsWith("HTTP/1.1 400"), "the guard covers session routes");
      } finally {
         harness.close();
      }
   }

   private static void wildcardBindHostHeader() throws Exception {
      Harness harness = harnessForBind("0.0.0.0", "https://editor.example.test");
      try {
         String lanAddress = firstNonLoopbackIpv4();
         if (lanAddress == null) {
            check(true, "no non-loopback IPv4 interface exists in this test environment; LAN Host assertion is skipped");
         } else {
            // M10g: the cleartext local-IPv4 path is off by default; the LAN Host is refused unless allow-lan-http is on
            // (M10gCheck covers the opt-in). Only the configured public base URL and loopback are accepted here.
            String lanHost = lanAddress + ":" + harness.server.port();
            check(raw(harness, "GET /api/health", lanHost).startsWith("HTTP/1.1 400"),
               "with allow-lan-http off (default), a wildcard bind refuses a real local IPv4 Host");
         }

         check(raw(harness, "GET /api/health", "evil.example.test:" + harness.server.port()).startsWith("HTTP/1.1 400"),
            "wildcard bind still refuses unconfigured/unknown Host values");
         check(raw(harness, "GET /api/health", "127.0.0.1:" + harness.server.port()).startsWith("HTTP/1.1 200"),
            "loopback is still accepted on a wildcard bind");

         String publicToken = harness.sessions.startPairing(harness.editor.id());
         String publicRedeem = raw(harness, "POST /api/session/redeem", "editor.example.test",
            Map.of("Origin", "https://editor.example.test", "Content-Type", "application/json"),
            "{\"pairingToken\":\"" + publicToken + "\"}");
         check(publicRedeem.startsWith("HTTP/1.1 200"),
            "a pairing token redeems through the configured public hostname");
         String publicCookie = rawHeader(publicRedeem, "Set-Cookie");
         check(publicCookie != null && publicCookie.contains("; Secure"),
            "the cookie remains Secure when accessed through the configured public HTTPS hostname");
      } finally {
         harness.close();
      }
   }

   private static String firstNonLoopbackIpv4() throws Exception {
      Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
      if (interfaces == null) {
         return null;
      }

      while (interfaces.hasMoreElements()) {
         NetworkInterface network = interfaces.nextElement();
         Enumeration<InetAddress> addresses = network.getInetAddresses();
         while (addresses.hasMoreElements()) {
            InetAddress address = addresses.nextElement();
            if (address instanceof Inet4Address && !address.isAnyLocalAddress()
               && !address.isLoopbackAddress() && !address.isLinkLocalAddress()) {
               return address.getHostAddress();
            }
         }
      }

      return null;
   }

   // ---- csrf ---------------------------------------------------------------------------------------

   private static void csrf() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         // The session cookie is present, so the request reaches the CSRF check rather than the 401 for "no session".
         HttpResponse<String> missing = harness.send("POST", "/api/session/logout", "{}", null, true);
         check(missing.statusCode() == 403, "a state-changing POST without the CSRF token is refused");

         HttpResponse<String> wrong = harness.send("POST", "/api/session/logout", "{}", "not-the-token", true);
         check(wrong.statusCode() == 403, "a wrong CSRF token is refused");

         HttpResponse<String> ok = harness.postJson("/api/session/logout", "{}");
         check(ok.statusCode() == 200, "the matching CSRF token is accepted");
      } finally {
         harness.close();
      }
   }

   // ---- enabled-state toggle ------------------------------------------------------------------------

   private static void enabledToggle() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         Path backups = harness.dir.resolve("commands/.editor-backups");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         HttpResponse<String> disabled = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":false}");
         check(disabled.statusCode() == 200, "an authorized hot-disable request succeeds");
         check(disabled.body().contains("\"enabled\":false") && disabled.body().contains("\"changed\":true"),
            "the response reports the committed disabled state");
         check(!disabled.body().contains("\"draft\":{"),
            "hot disable does not create or return a detached draft");

         String disabledText = Files.readString(target, StandardCharsets.UTF_8);
         check(!disabledText.equals(before) && disabledText.contains("enabled: false"),
            "hot disable writes the live YAML source immediately");
         check(Files.isDirectory(backups), "the backup directory is created for a hot toggle");
         try (var snapshots = Files.list(backups)) {
            check(snapshots.count() == 1, "hot disable creates a recovery backup before writing");
         }

         HttpResponse<String> session = harness.get("/api/session");
         check(session.statusCode() == 200 && !session.body().contains("\"enabledChanged\":true"),
            "the session does not retain a staged enabled override after hot disable");

         HttpResponse<String> malformed = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":\"false\"}");
         check(malformed.statusCode() == 400, "a non-boolean enabled value is refused");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(disabledText),
            "invalid toggle requests leave the live configuration unchanged");

         HttpResponse<String> restored = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":true}");
         check(restored.statusCode() == 200 && restored.body().contains("\"enabled\":true")
               && restored.body().contains("\"changed\":true"),
            "hot enable writes the live state back without a draft/apply step");
         check(Files.readString(target, StandardCharsets.UTF_8).contains("enabled: true"),
            "hot enable persists the enabled value");
         try (var snapshots = Files.list(backups)) {
            // The file differs from its backup only in enabled lines: that backup already holds the state before the
            // switches, so a run of switches shares it instead of filling max-per-file (ToggleBackupCheck).
            check(snapshots.count() == 1, "the next switch shares the backup taken before the first one");
         }

         HttpResponse<String> noOp = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":true}");
         check(noOp.statusCode() == 200 && noOp.body().contains("\"changed\":false"),
            "requesting the current state is a no-op instead of rewriting the YAML");
         try (var snapshots = Files.list(backups)) {
            check(snapshots.count() == 1, "a no-op toggle does not create a redundant backup");
         }
      } finally {
         harness.close();
      }
   }

   private static void backupHistoryGraph() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> changed = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":false}");
         check(changed.statusCode() == 200, "a normal editor write creates a retained snapshot for the history graph");

         HttpResponse<String> history = harness.get("/api/backups/history?kind=commands&page=1&pageSize=20");
         check(history.statusCode() == 200, "the global snapshot history endpoint is served");
         check(history.body().contains("\"snapshots\":[")
               && history.body().contains("\"targetName\":\"default.yaml\"")
               && history.body().contains("\"timestamp\":")
               && history.body().contains("\"sizeBytes\":"),
            "the history response contains global snapshot metadata needed by graph nodes");
      } finally {
         harness.close();
      }
   }

   private static void enabledToggleDraftConflict() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);
         HttpResponse<String> staged = harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"pending edit\"}}");
         check(staged.statusCode() == 200, "a normal field/action edit can open a detached draft");
         HttpResponse<String> toggle = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":false}");
         check(toggle.statusCode() == 400 && toggle.body().contains("a draft with unsaved changes"),
            "a hot toggle is refused while a draft targets the same YAML file");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "a refused toggle leaves the live YAML untouched so the draft does not become stale");
      } finally {
         harness.close();
      }
   }

   private static void enabledTogglePrivilegedDefinition() throws Exception {
      Harness harness = harness(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);
         String privilegedDefinition = "danger:\n"
            + "  type: console_command\n"
            + "  command: danger\n"
            + "  enabled: false\n"
            + "  to-run:\n"
            + "    1:\n"
            + "      executes-on: console\n"
            + "      runs-on: velocity\n"
            + "      command: say hot-toggle-guard\n";
         Files.writeString(target, before + privilegedDefinition, StandardCharsets.UTF_8);

         // Switching on: nothing is written from the browser; the change waits in a draft for the console confirmation.
         HttpResponse<String> enable = harness.postJson("/api/commands/danger/enabled", "{\"enabled\":true}");
         String enableCode = field(enable.body(), "code");
         check(enable.statusCode() == 200 && enable.body().contains("\"needsConfirmation\":true") && enableCode != null
               && enable.body().contains("/velocityconduit weditor apply " + enableCode + " confirm"),
            "switching on a definition with console/backend actions answers with the one-time console confirm command", enable.body());
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before + privilegedDefinition),
            "switching it on from the browser writes nothing before the console confirmation");
         check(!harness.get("/api/session").body().contains("\"draft\":null"),
            "the change waits in the person's draft");
         check(!harness.server.apply(harness.editor, enableCode, false).applied(),
            "the code alone, without confirm, does not apply it");
         WebServer.ApplyResult enabled = harness.server.apply(harness.editor, enableCode, true);
         check(enabled.applied() && Files.readString(target, StandardCharsets.UTF_8).contains("command: danger\n  enabled: true\n"),
            "confirming the code in the console switches it on", String.valueOf(enabled.text()));

         // Switching off needs the same confirmation: it is a privileged change too.
         String afterEnable = Files.readString(target, StandardCharsets.UTF_8);
         HttpResponse<String> disable = harness.postJson("/api/commands/danger/enabled", "{\"enabled\":false}");
         String disableCode = field(disable.body(), "code");
         check(disable.statusCode() == 200 && disable.body().contains("\"needsConfirmation\":true") && disableCode != null,
            "switching it off also answers with a console confirm command instead of saving", disable.body());
         check(Files.readString(target, StandardCharsets.UTF_8).equals(afterEnable),
            "switching it off from the browser writes nothing before the console confirmation");
         WebServer.ApplyResult disabled = harness.server.apply(harness.editor, disableCode, true);
         check(disabled.applied() && Files.readString(target, StandardCharsets.UTF_8).contains("command: danger\n  enabled: false\n"),
            "confirming that code switches it off", String.valueOf(disabled.text()));

         // A definition without console actions still switches at once.
         HttpResponse<String> plain = harness.postJson("/api/commands/builtin/enabled", "{\"enabled\":false}");
         check(plain.statusCode() == 200 && plain.body().contains("\"changed\":true") && !plain.body().contains("needsConfirmation"),
            "a definition without console actions is still switched immediately", plain.body());
      } finally {
         harness.close();
      }
   }


   // ---- required action fields ----------------------------------------------------------------------

   private static void requiredActionFields() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         HttpResponse<String> rejected = harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"  \"}}");
         check(rejected.statusCode() == 400 && rejected.body().contains("required field 'message'"),
            "the web API rejects an action with a whitespace-only required field");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "a rejected incomplete action does not write the live configuration file");

         HttpResponse<String> accepted = harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"ready\"}}");
         check(accepted.statusCode() == 200, "a required field with actual content is accepted");
         check(accepted.body().contains("\"message\":\"ready\""),
            "the valid action is present in the detached draft response");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "even a valid action remains draft-only until explicitly applied");
      } finally {
         harness.close();
      }
   }

   // ---- trigger field editing ----------------------------------------------------------------------

   private static void triggerFieldsWebApi() throws Exception {
      Harness harness = harness();
      try {
         Files.writeString(harness.dir.resolve("triggers/interval-editor.yml"), """
            interval_editor:
              enabled: false
              on: interval
              every: "10m"
              actions:
                - type: message
                  message: "interval tick"
            """, StandardCharsets.UTF_8);
         harness.login();

         HttpResponse<String> detail = harness.get("/api/triggers/interval_editor");
         check(detail.statusCode() == 200 && detail.body().contains("\"every\":\"10m\""),
            "the trigger detail exposes the original interval value as editable structured data");

         HttpResponse<String> interval = harness.postJson("/api/triggers/interval_editor/trigger", """
            {"op":"field","field":"every","value":"25m"}
            """);
         check(interval.statusCode() == 200 && interval.body().contains("\"every\":\"25m\""),
            "the field operation updates interval.every through TriggerEditor");

         HttpResponse<String> conditions = harness.postJson("/api/triggers/interval_editor/trigger", """
            {"op":"field","field":"conditions","value":[{"server":"lobby"}]}
            """);
         check(conditions.statusCode() == 200 && conditions.body().contains("\"conditions\":[{\"server\":\"lobby\"}]"),
            "structured condition JSON round-trips through the web form and core parser");

         check(Files.readString(harness.dir.resolve("triggers/interval-editor.yml"), StandardCharsets.UTF_8).contains("every: \"10m\""),
            "trigger field edits remain in the detached draft until apply");
      } finally {
         harness.close();
      }
   }

   // ---- web apply ----------------------------------------------------------------------------------

   private static void webApply() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         HttpResponse<String> staged = harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}}");
         check(staged.statusCode() == 200, "a valid action can be staged before Review & apply");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "staging still leaves the live configuration file unchanged");

         HttpResponse<String> unconfirmed = harness.postJson("/api/draft/apply", "{}");
         check(unconfirmed.statusCode() == 400,
            "the web apply route refuses requests without an explicit review confirmation");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "a missing review confirmation cannot write the target file");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200 && review.body().contains("\"needsConfirmation\":false"),
            "the built-in default edit no longer requires console confirmation");
         check(review.body().contains("\"kind\":\"command\"")
               && review.body().contains("\"file\":\"commands/default.yaml\""),
              "Review exposes the canonical kind and target values used by browser confirmation");

         HttpResponse<String> laterEdit = harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"added after review\"}}");
         check(laterEdit.statusCode() == 200, "a second edit advances the draft revision");
         HttpResponse<String> staleApply = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":1,\"kind\":\"command\",\"name\":\"builtin\",\"target\":\"commands/default.yaml\"}");
         check(staleApply.statusCode() == 409, "the web apply route refuses a confirmation for an older reviewed revision");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "a stale review cannot apply newer, unreviewed draft changes");

         HttpResponse<String> applied = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":2,\"kind\":\"command\",\"name\":\"builtin\",\"target\":\"commands/default.yaml\"}");
         check(applied.statusCode() == 200 && applied.body().contains("\"applied\":true"),
            "a current reviewed default-file edit applies directly from the browser");
         check(!Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "the direct browser apply writes the reviewed draft to the target file");
         check(harness.get("/api/session").statusCode() == 200,
            "the browser session remains active after direct apply");
      } finally {
         harness.close();
      }
   }

   // ---- M34d: rename and delete one definition ---------------------------------------------------

   private static void definitionRenameDelete() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         check(harness.postJson("/api/commands/builtin/rename", "{}").statusCode() == 400, "a rename without a new name is refused");
         HttpResponse<String> bad = harness.postJson("/api/commands/builtin/rename", "{\"to\":\"not a name!\"}");
         check(bad.statusCode() >= 400 && bad.statusCode() < 500, "a name with spaces and punctuation is refused, with its reason: " + bad.body());
         harness.postJson("/api/draft/discard", "{}");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before), "refused or staged requests leave the file as it was");

         HttpResponse<String> staged = harness.postJson("/api/commands/builtin/rename", "{\"to\":\"renamed\"}");
         check(staged.statusCode() == 200 && staged.body().contains("\"op\":\"rename\"") && staged.body().contains("\"to\":\"renamed\""),
            "rename stages a draft and says what it is: " + staged.body());
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before), "staging a rename writes nothing");
         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200 && review.body().contains("renamed"), "Review shows the rename: " + review.body());
         int revision = revisionOf(staged.body());
         HttpResponse<String> applied = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision + ",\"kind\":\"command\",\"name\":\"builtin\",\"target\":\"commands/default.yaml\"}");
         String after = Files.readString(target, StandardCharsets.UTF_8);
         check(applied.statusCode() == 200 && after.contains("renamed:") && !after.contains("\nbuiltin:") && !after.startsWith("builtin:"),
            "applying the rename writes the new name and not the old: " + applied.body() + " / " + after);
         check(after.contains("x-note: keep-default"), "what the editor does not understand is kept through the rename");
         check(after.contains("command: renamed") && !after.contains("command: builtin"), "the command text follows the new name: " + after);
         check(!staged.body().contains("command.name_mismatch"), "and the loader's 'command text starts with' warning does not appear");

         harness.postJson("/api/draft/discard", "{}");
         HttpResponse<String> removed = harness.postJson("/api/commands/renamed/delete", "{}");
         check(removed.statusCode() == 200 && removed.body().contains("\"op\":\"delete\""), "delete stages a draft: " + removed.body());
         check(Files.readString(target, StandardCharsets.UTF_8).equals(after), "staging a deletion writes nothing");
         int deleteRevision = revisionOf(removed.body());
         HttpResponse<String> deleted = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + deleteRevision + ",\"kind\":\"command\",\"name\":\"renamed\",\"target\":\"commands/default.yaml\"}");
         check(deleted.statusCode() == 200 && !Files.readString(target, StandardCharsets.UTF_8).contains("renamed:"),
            "applying the deletion removes the definition from the file: " + deleted.body());
         check(harness.postJson("/api/commands/missing/delete", "{}").statusCode() >= 400, "deleting a definition that is not there is refused");
      } finally {
         harness.close();
      }

      Harness viewer = harness(EditorPermission.BROWSE);
      try {
         viewer.login();
         check(viewer.postJson("/api/commands/builtin/delete", "{}").statusCode() == 403, "a session without the edit permission cannot stage a deletion");
         check(viewer.postJson("/api/commands/builtin/rename", "{\"to\":\"other\"}").statusCode() == 403, "nor a rename");
      } finally {
         viewer.close();
      }
   }

   private static int revisionOf(String body) {
      java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"revision\":(\\d+)").matcher(body);
      return m.find() ? Integer.parseInt(m.group(1)) : -1;
   }

   // ---- origin -------------------------------------------------------------------------------------

   private static void origin() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         HttpResponse<String> evil = harness.getWithOrigin("/api/session", "http://evil.example.com");
         check(evil.statusCode() == 403, "a cross-origin request is refused");

         HttpResponse<String> same = harness.getWithOrigin("/api/session", "http://127.0.0.1:" + harness.server.port());
         check(same.statusCode() == 200, "a same-origin request is allowed");

         HttpResponse<String> none = harness.get("/api/session");
         check(none.statusCode() == 200, "a non-browser client with no Origin can still read (mutations still need CSRF)");
      } finally {
         harness.close();
      }
   }

   // ---- body size ----------------------------------------------------------------------------------

   private static void bodySize() throws Exception {
      Harness harness = harness();
      try {
         check(harness.postJson("/api/session/redeem", "{\"pairingToken\":\"" + "a".repeat(70 * 1024) + "\"}").statusCode() == 413, "before anybody has signed in, 64 KB is the most");
         harness.login();
         check(harness.postJson("/api/commands/builtin/actions", message("word ".repeat(14 * 1024))).statusCode() == 200, "a signed-in admin may send a long text");
         check(harness.postJson("/api/commands/builtin/actions", message("word ".repeat(2_600_000))).statusCode() == 413, "a body over the limit is refused with 413");
      } finally {
         harness.close();
      }
   }

   private static String message(String text) {
      return "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"" + text + "\"}}";
   }

   private static void uploads() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         String route = "/api/commands/builtin/actions";
         String body = message("word ".repeat(240_000));
         int part = 512 * 1024;
         java.util.function.Function<String, String> begin = text -> {
            try {
               return field(harness.postJson("/api/upload?size=" + text.length(), text.substring(0, Math.min(part, text.length()))).body(), "id");
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         };
         String id = begin.apply(body);
         check(id != null && harness.named(route, id).statusCode() == 409, "a content whose parts are not all there is refused, not used as it is");
         check(harness.postJson("/api/upload?id=" + id + "&at=" + 2 * part, body.substring(2 * part)).statusCode() == 409, "a part out of turn is refused");
         check(harness.postJson("/api/upload?id=" + id + "&at=" + part, body.substring(part, 2 * part)).statusCode() == 200, "the next part is taken");
         check(harness.postJson("/api/upload?id=" + id + "&at=" + part, body.substring(part, 2 * part)).statusCode() == 200, "and once more, when its answer was lost");
         check(harness.postJson("/api/upload?id=" + id + "&at=" + 2 * part, body.substring(2 * part)).statusCode() == 200, "and the last one");
         check(harness.named(route, "another").statusCode() == 409, "another name than the one it was given is refused");
         HttpResponse<String> used = harness.named(route, id);
         check(used.statusCode() == 200 && used.body().contains("\"draft\""), "the request that names it is handled as if it had carried it (" + used.statusCode() + ")");
         check(harness.named(route, id).statusCode() == 409, "it is used once");
         check(harness.postJson("/api/upload?size=" + 13 * 1024 * 1024, "a").statusCode() == 413, "more than 12 MB is refused before it is sent");
         check(harness.postJson("/api/upload?size=" + 2 * part, "a".repeat(part + 1)).statusCode() == 413, "so is a part that is too large");
         check(harness.send("POST", "/api/upload?size=5", "hello", null, true).statusCode() == 403, "it needs the CSRF token");
         check(harness.send("POST", "/api/upload?size=5", "hello", harness.csrf, false).statusCode() == 401, "and a session");
         String first = begin.apply(body);
         String second = begin.apply("{}");
         check(harness.named(route, first).statusCode() == 409 && second != null, "a session has one at a time: a new one takes the place of the last");
      } finally {
         harness.close();
      }
      Harness reader = harness(EditorPermission.BROWSE);
      try {
         reader.login();
         check(reader.postJson("/api/upload?size=5", "hello").statusCode() == 403, "who may only look can send nothing");
      } finally {
         reader.close();
      }
   }

   // ---- rate limits --------------------------------------------------------------------------------

   private static void rateLimits() throws Exception {
      // Redeem and apply-code share the remote host but use separate budgets; each gets its own server so tripping one
      // does not block the other's login.
      Harness redeem = harness();
      try {
         int redeem429 = -1;
         for (int i = 0; i < 15; i++) {
            HttpResponse<String> response = redeem.postJson("/api/session/redeem", "{\"pairingToken\":\"nope\"}");
            if (response.statusCode() == 429) {
               redeem429 = i;
               break;
            }
         }
         check(redeem429 == 10, "redeem allows its budget then returns 429");
      } finally {
         redeem.close();
      }

      Harness apply = harness();
      try {
         apply.login();
         int apply429 = -1;
         int allowed = 0;
         for (int i = 0; i < 40; i++) {
            HttpResponse<String> response = apply.postJson("/api/draft/apply-code", "{}");
            if (response.statusCode() == 429) {
               apply429 = i;
               break;
            }

            allowed++;
         }
         check(apply429 == 30, "apply-code allows the budget then returns 429");
         check(allowed == 30, "exactly the apply-code budget is allowed before 429");
      } finally {
         apply.close();
      }
   }

   // ---- security headers ---------------------------------------------------------------------------

   private static void securityHeaders() throws Exception {
      Harness harness = harness();
      try {
         HttpResponse<String> health = harness.get("/api/health");
         check(header(health, "content-security-policy") != null, "a restrictive Content-Security-Policy is set");
         check(String.valueOf(header(health, "content-security-policy")).contains("img-src 'self' data:"),
            "the CSP allows inline data: images (the search and folder icons) but no remote image source");
         check("nosniff".equalsIgnoreCase(header(health, "x-content-type-options")), "X-Content-Type-Options: nosniff is set");
         check("no-referrer".equalsIgnoreCase(header(health, "referrer-policy")), "Referrer-Policy: no-referrer is set");
         check("DENY".equalsIgnoreCase(header(health, "x-frame-options")), "X-Frame-Options: DENY is set");
         check(header(health, "access-control-allow-origin") == null, "no permissive CORS header is sent");
      } finally {
         harness.close();
      }
   }

   // ---- static assets ------------------------------------------------------------------------------

   private static void staticAssets() throws Exception {
      Harness harness = harness();
      try {
         String host = "127.0.0.1:" + harness.server.port();
         String index = raw(harness, "GET /index.html", host);
         check(index.startsWith("HTTP/1.1 200"), "the bundled index is served");
         check(index.contains("Help") && index.contains("help-host"), "the index includes the Help entry point");

         String css = raw(harness, "GET /style.css", host);
         check(css.startsWith("HTTP/1.1 200") && css.contains(".definition-preview")
               && css.contains(".action-preview") && css.contains(".select-menu")
               && css.contains(".explorer-icon-button") && css.contains(".explorer-folder-row")
               && css.replace("\r\n", "\n").contains(".detail { min-height: 0;"),
            "the stylesheet covers integrated editors, contextual Explorer icons and document-scrolling detail");
         check(css.contains(".type-panel") && css.contains(".select-control > .select-trigger")
               && css.contains("#trigger-settings .select-control")
               && css.contains(".trigger-settings-group")
               && css.contains(".trigger-setting-field")
               && css.contains(".trigger-setting-json")
               && css.contains(".trigger-condition-editor")
               && css.contains(".trigger-condition-node")
               && css.contains(".trigger-condition-list.nested")
               && css.contains("@media (max-width: 680px)")
               && css.contains("background: var(--bg);")
               && css.contains("border: 1px solid var(--line-strong);"),
            "command Type and trigger settings dropdowns share the custom form-control styling");
         check(css.contains("input[aria-invalid=\"true\"]")
               && css.contains("border-color: var(--err) !important")
               // M21: the danger tint is a theme token now (rgba(248, 81, 73, .18) in the dark theme)
               && css.contains("box-shadow: 0 0 0 3px rgba(var(--danger-rgb), .18) !important")
               && css.contains("outline: none !important"),
            "validation states use the shared bordered error treatment");
         check(css.contains(".primary {")
               && css.contains(".switch.on .switch-track")
               && css.contains(".switch.on .switch-thumb")
               && css.contains("\n.form-actions {") && css.contains("\n.apply-actions {"),
            "primary save/apply and enable/disable actions have distinct visual hierarchy");
         check(css.contains(".link { border: 1px solid var(--line-strong); background: transparent; color: var(--text);")
               && css.contains(".link:hover:not(:disabled)")
               && css.contains(".link.danger { color: var(--danger-text);")
               && css.contains(".link.danger:hover:not(:disabled)"),
            "secondary actions retain outlined link-button styling with clear hover and destructive states");
         check(css.contains(".backup-history-caption")
               && css.contains(".backup-list")
               && css.contains(".backup-timeline-list")
               && css.contains(".backup-row.backup-timeline-row::before")
               && css.contains(".backup-timeline-node-current")
               && !css.contains(".backup-graph-list")
               && !css.contains(".backup-global-timeline")
               && !css.contains(".backups-view-toggle")
               && css.contains("@media (max-width: 640px)"),
            "backup history uses a responsive per-file timeline without a global Graph view");

         // M22: the page script is every /js file index.html loads, each fetched raw from the server
         String indexPage = raw(harness, "GET /", host);
         StringBuilder script = new StringBuilder();
         boolean served = true;
         for (String path : WebSources.scriptPaths(indexPage)) {
            String part = raw(harness, "GET " + path, host);
            served &= part.startsWith("HTTP/1.1 200");
            script.append(part).append('\n');
         }
         String app = script.toString();
         check(served, "every bundled script file is served");
         check(!uiText(app, "function renderBackupGraph(host, payload)")
               && !app.contains("/api/backups/history?kind=")
               && !app.contains("backup-graph-list")
               && !app.contains("backups-view-toggle")
               && app.contains("class: \"backup-list backup-timeline-list\"")
               && app.contains("backup-timeline-head")
               && app.contains("backup-timeline-row")
               && app.contains("function renderBackupGroups(list, payload, options)")
               && app.contains("function renderBackupList(host, payload)")
               && app.contains("function pinLabel(pinned)")
               && uiText(app, "Pin this version (keep it from automatic cleanup)")
               && uiText(app, "Unpin this version (allow automatic cleanup)")
               && app.contains("function setBackupProtection(backup, protect)")
               && app.contains("/api/backups/protect")
               && app.contains("row.dataset.backupId === backup.id"),
            "backup overview keeps the File browser and a per-file timeline while protecting important snapshots");
         check(app.contains("/form") && app.contains("/field"), "app.js wires the command /form and /field routes (M10 fix B)");
         check(app.contains("function explorerActionIcon(name)")
                && app.contains("function explorerDefinitionIcon(kind)")
                && app.contains("command: [") && app.contains("trigger: [")
                && app.contains("explorerDefinitionIcon(state.kind)")
                && app.contains("explorerDefinitionIcon(group.kind)")
                && css.contains(".yaml-icon-command") && css.contains(".yaml-icon-trigger")
                && app.contains("explorerActionButton(")
                && app.contains("plus: [") && app.contains("pencil: [") && app.contains("trash: [")
                && uiText(app, "Create YAML file") && app.contains("state.targetFileName = file.name"),
             "the Explorer uses distinct command/trigger SVG icons and accessible contextual actions");
         check(!app.contains("add-definition") && !app.contains("add-file"),
            "contextual Explorer actions replace the top-bar Add YAML / Add command buttons");
          check(app.split("placeholder: fieldPlaceholder\\(spec\\)", -1).length - 1 == 4 && !app.contains("field-help"),
             "the command, subcommand and action forms and those of actions inside others take their placeholder from one helper, without duplicate helper text");
          check(app.contains("function decorateSelect(select, size, labels)")
                && app.contains("select._selectUiSync = sync")
                && app.contains("Array.prototype.forEach.call(select.options, function (option, index)")
                && app.contains("document.body.appendChild(menu)")
                && app.contains("decorateSelect(targetFileSelect)")
                // Scope is a pair of radio choices that set the (hidden) select the save sends.
                && app.contains("name: \"trigger-scope-choice\"")
                && app.contains("scopeSelect.dispatchEvent(new Event(\"change\", { bubbles: true }))")
                && app.contains("decorateSelect(eventSelect)"),
             "dropdowns show all options in a scrollable portalled list, and a trigger's scope is a pair of choices");
         check(app.contains("var scopeLabel = el(\"p\", { class: \"event-family-title\", text: i18nT(\"ui.renderTriggerSettings.runs\") });") && uiText(app, "Runs for")
               && app.contains("scopeLabel.classList.toggle(\"hidden\", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));")
               && app.contains("scopeControl.classList.toggle(\"hidden\", !triggerRuleApplies(t.scopeWhen, selectedEvents, context, t.eventCapabilities || {}));")
               && app.contains("body: { op: \"settings\", events: events, scope: scopeSelect ? scopeSelect.value : \"\" }")
               && app.contains("if (state.selected === name) refreshDetail();"),
            "trigger settings dynamically scope the interval field and refresh Actions from the saved draft");
         check(app.contains("function createTriggerFieldEditor(trigger, name, spec)")
               && app.contains("function createTriggerConditionEditor(trigger, key)")
               && app.contains("kind === \"condition-tree\"")
               && app.contains("value = JSON.parse(control._conditionValue !== undefined ? JSON.stringify(control._conditionValue) : control.value || \"[]\");")
               && app.contains("(schema.leaves || []).forEach(function (leaf) {")
               && app.contains("groups.forEach(function (option) {")
               && app.contains("function triggerConditionSchema(trigger, key)")
               && app.contains("function ensureGroup(spec)")
               && app.contains("function submitTriggerField(name, key, control, kind, clear, required, quiet)")
               && app.contains("var groups = schema.groups || [];")
               && app.contains("var fieldSpecs = Array.isArray(t.fieldSpecs) ? t.fieldSpecs : [];")
               && app.contains("var group = ensureGroup(spec);")
               && app.contains("entry.row.classList.toggle(\"hidden\", !visible);")
               && app.contains("function findTriggerFieldWithin(root, key)")
               && app.contains("findTriggerFieldWithin(document.getElementById(\"trigger-settings\"), key)"),
            "the Weditor renders typed editors for interval, schedule, filters, conditions and handlers");
         check(app.contains("/actions"), "app.js wires the action block routes (M10 fix B)");
         check(app.contains("id: \"action-preview\"") && uiText(app, "Preview (draft)")
               && app.contains("actionPreviewFromList")
               && app.contains("result: item.result ||") && app.contains("previewMode: item.previewMode ||")
               && app.contains("host.appendChild(state.kind === \"commands\" ? commandPreview() : actionPreviewFromList(tree.alist))"),
            "editable definitions keep a draft preview visible and preserve shared preview semantics");
         check(app.contains("/enabled") && app.contains("id: \"enabled-toggle\"")
                && app.contains("setDefinitionEnabled(!d.enabled)")
              && app.contains("class: \"switch\" + (d.enabled ? \" on\" : \"\")")
              && app.contains("\"aria-checked\": String(!!d.enabled)")
                && !app.contains("id: \"enabled-enable\"")
                && !app.contains("id: \"enabled-disable\""),
             "app.js uses a single state-dependent Enable/Disable control");
         // The per-definition source notice was removed (the header badge names the source; the Help tab explains the
         // flow). What must hold: the switch still says it saves immediately, and no text claims manual/default files
         // need a console token.
         check(uiText(app, "Enable/Disable: saves immediately with validation, backup and reload. With console or backend actions, it is confirmed in the console first.")
                && app.contains("if (resp && resp.needsConfirmation)") && app.contains("renderConsoleConfirm(resp);")
                && !uiText(app, "manual and default files require a one-time console/chat apply token"),
             "source guidance matches direct apply and preserves privileged-action confirmation");
         check(uiText(app, "It is the only file here, so the folder will be empty; the plugin does not make its default file again.")
               && app.contains("t(\"ui.files.deleteLast\")"),
            "the last YAML file deletion is described as a real delete, not a reset");
         check(app.contains("function activityHeartbeat()") && app.contains("installActivityHeartbeat()")
               && app.contains("lastHumanActivityAt") && app.contains("api(\"/api/session\")"),
            "recent real browser interaction refreshes the listener idle deadline, including local form editing"); 
         check(app.contains("var deletingFile = body && body.needsConsoleConfirmation === true;")
               && app.contains("if (!deletingFile) waitForConsoleCode(body);")
               && app.contains("api(\"/api/draft/apply-code/\" + encodeURIComponent(wait.code))")
               && app.contains("return Promise.all([askConsoleCode(\"commands\"), askConsoleCode(\"triggers\")]);")
               && app.contains("lastActivityPingAt = 0;")
               && uiText(app, "Console confirmation succeeded. Your browser session remains active")
               && app.contains("held.revision < open.revision) state.draftsByKind[kind] = open;") && app.contains("refreshDetail();"),
            "the existing editor session notices console apply completion and refreshes its draft without a new pairing link");
         check(app.contains("function startActivityHeartbeat()") && app.contains("function stopActivityHeartbeat()")
               && app.contains("clearInterval(activityTimer)") && app.contains("document.visibilityState === \"hidden\""),
            "the activity heartbeat interval is paused while the tab is hidden so it cannot keep the listener alive");
         check(app.contains("function renderConsoleConfirm(") && uiText(app, "Console confirmation required")
               && app.contains("velocityconduit weditor apply ") && uiText(app, "Copy command")
               && app.contains("body.needsConfirmation"),
            "a privileged-action web apply surface shows the console apply code instead of applying from the browser");
         int applyPromptStart = app.indexOf("function saveDraftNow()");
         int consolePromptStart = app.indexOf("// A draft with privileged console/backend actions is never applied from the browser.", applyPromptStart);
         String applyPrompt = applyPromptStart >= 0 && consolePromptStart > applyPromptStart
            ? app.substring(applyPromptStart, consolePromptStart) : "";
         check(app.contains("function showApplyConfirmation(onContinue, onCancel)")
               && app.contains("id: \"confirm-overlay-host\"")
               && app.contains("role: \"dialog\"")
               && app.contains("\"aria-modal\": \"true\"")
               && app.contains("\"aria-labelledby\": \"confirm-dialog-title\"")
               && uiText(app, "This draft runs commands as the console or on a backend server, so it is saved from the proxy console. You get a one-time code to run there; the file is backed up first.")
               && applyPrompt.contains("showApplyConfirmation(function () { submitApplyRequest(reviewData).then(resolve); }")
               && !applyPrompt.contains("window.confirm(reason)")
               && css.contains(".confirm-overlay") && css.contains(".confirm-dialog"),
            "sensitive apply uses an accessible in-page confirmation dialog instead of the browser-native confirm");
         check(app.contains("function showValidationToasts(") && app.contains("function validationMessage(")
               && app.contains("function findValidationTarget("),
            "validation feedback uses contextual transient toasts and can locate fields/actions");
         check(app.contains("clearToasts(\"validation\")") && app.contains("toast-locate")
               && app.contains("action-block-"),
            "validation toasts can clear on new validation and locate a relevant editor control");
         check(app.contains("function validationFieldKey(row)")
               && app.contains("var path = structuredFieldPath(row);")
               && app.contains("if (path) return fieldLeafKey(path);")
               && app.contains("function markValidationTarget(target, level, key)")
               && app.contains("target.setAttribute(\"aria-invalid\", \"true\")")
               && app.contains("function clearValidationForInput(target)")
               && !app.contains("var tokens = clue.split"),
            "validation prefers explicit parser field paths, marks fields immediately, clears per-field state, and avoids fuzzy word matching");
         check(css.contains(".toast.warn") && css.contains(".toast.success")
               && css.contains(".validation-target") && css.contains(".validation-error-target")
               && css.contains(".validation-warning-target") && css.contains("input[aria-invalid=\"true\"]"),
            "toast levels, immediate invalid fields, and Locate focus have visible styles");
         check(app.contains("function submitApplyRequest(reviewData)")
               && app.contains("review();"),
            "an apply conflict can reload Review without shadowing the review function");

         int tabHandlerStart = app.indexOf("tab.addEventListener(\"click\"");
         int kindUpdate = app.indexOf("state.kind = tab.dataset.kind;", tabHandlerStart);
         int hideHelpCall = kindUpdate >= 0 ? app.indexOf("hideHelp();", kindUpdate) : -1;
         check(tabHandlerStart >= 0 && kindUpdate > tabHandlerStart && hideHelpCall > kindUpdate,
            "tab state updates before hideHelp synchronizes selected-tab styling");
         int dirtyStart = app.indexOf("function hasUnsavedInput()");
         int dirtyEnd = app.indexOf("function guardUnsaved", dirtyStart);
         String dirtyCheck = dirtyStart >= 0 && dirtyEnd > dirtyStart ? app.substring(dirtyStart, dirtyEnd) : "";
         check(app.contains("function syncUnsavedInputMarker(input)")
               && app.contains("detailRoot.addEventListener(\"input\", markDirty)")
               && app.contains("syncUnsavedInputMarker(input);")
               && dirtyCheck.contains("data-unsaved-input")
               && dirtyCheck.contains("var marked = detail.querySelectorAll")
               && dirtyCheck.contains("syncUnsavedInputMarker(marked[i])")
               && !dirtyCheck.contains("input.value !== input.defaultValue"),
            "discard prompts re-check marked controls against current values to ignore stale dirty markers");
         int carryStart = app.indexOf("function captureActionFormForRedraw()");
         int carryEnd = app.indexOf("function restoreActionForm(", carryStart);
         String carryCheck = carryStart >= 0 && carryEnd > carryStart ? app.substring(carryStart, carryEnd) : "";
         check(carryCheck.contains("input.getAttribute(\"data-unsaved-input\") === \"true\") changed = true;")
               && carryCheck.contains("if (tree.at.index === null && !changed) return null;"),
            "untouched Add-action defaults are not carried across redraws as unsaved user input");
         check(app.contains("function isCurrentDetail()")
               && app.contains("actionSeq === state.actionSeq")
               && app.contains("detailSeq === state.detailSeq")
               && app.contains("if (!isCurrentDetail()) return;"),
            "late action requests cannot populate a different or newer definition's editor");
         check(app.contains("updateActionFormValidity") && uiText(app, "Required: ")
               && app.contains("props[\"aria-required\"]"),
            "the action builder marks mandatory fields and prevents blank Add/Save operations");
         check(app.contains("sessionStorage") && app.contains("WORKSPACE_STORAGE_KEY")
               && app.contains("restoreSelection") && app.contains("reviewOpen"),
            "app.js resumes tab, search, selected definition and Review after a same-tab reload");
         check(app.contains("state.draft.enabledChanged") && app.contains("readWorkspaceSnapshot"),
            "the resumed enabled badge is rebuilt from the server draft, not persisted client-side");
         check(app.contains("writeRouteWorkspace") && app.contains("vc-workspace=")
               && app.contains("history.replaceState"),
            "the active tab and definition survive reload through the URL when sessionStorage is unavailable");
         check(app.contains("Keep the open detail even when the currently filtered list")
               && app.contains("loadDetail({ name: restoringSelection })"),
            "the selected definition reopens even when the current search filter no longer lists it");
         check(app.contains("\"triggers\""), "app.js wires the triggers tab to the block editor (M10 fix B)");
         check(app.contains("previewMode"), "app.js distinguishes raw from rendered previews (M10 fix B)");
         check(app.contains("renderMinecraftText"), "app.js renders the supported preview formats (M10 fix B)");
         // M13a: the gate text lives in the English language file; app.js names it by key.
         String english = com.bachcter.velocityconduit.i18n.LanguageCatalog.bundled().message("en", "gate.badHost").orElse("");
         check(app.contains("unexpected Host header") && app.contains("gateT(\"gate.badHost\")")
               && english.startsWith("The server rejected this hostname"),
            "app.js distinguishes a hostname rejection from an invalid/expired one-time pairing token");
         // CTE-59: an action that is not simulated must never look like a picture of what players see. The preview draws a
         // text only for a simulated action the server calls rendered; every other step is described, and the line above
         // the steps counts those.
         check(app.contains("var rendered = isStatic && item.previewMode === \"rendered\";"), "app.js draws a preview from previewMode (CTE-59)");
         int describedBranch = app.indexOf("if (!isStatic) {");
         int drawnBranch = app.indexOf("} else if (effect === \"delay\") {", describedBranch);
         String describedStep = describedBranch >= 0 && drawnBranch > describedBranch ? app.substring(describedBranch, drawnBranch) : "";
         check(describedStep.contains("sim-note") && !describedStep.contains("text(") && app.contains("tn(\"ui.preview.described\", described)"),
               "an action that is not simulated is described and counted, never drawn (CTE-59)");

         check(raw(harness, "GET /../pom.xml", host).startsWith("HTTP/1.1 404"), "a path-traversal request is refused");
         check(raw(harness, "GET /nope.js", host).startsWith("HTTP/1.1 404"), "an unknown asset is a plain 404");
         check(raw(harness, "POST /index.html", host).startsWith("HTTP/1.1 405"), "a non-GET on a static asset is refused");
      } finally {
         harness.close();
      }
   }

   // ---- help ---------------------------------------------------------------------------------------

   private static void helpEndpoint() throws Exception {
      Harness harness = harness();
      try {
         HttpResponse<String> help = harness.get("/api/help");
         check(help.statusCode() == 200, "the help endpoint responds without a session");
         check(help.body().contains("quickStart"), "the help carries the quick-start steps");
         check(help.body().contains("workflows"), "the help carries the detailed workflow guides");
         check(help.body().contains("Create a Command"), "the help explains how to create a command");
         check(help.body().contains("Handle failures in a trigger") && help.body().contains("on_failure"), "the help explains the action list slots");
         check(help.body().contains("Build a console command with steps and subcommands"), "the help explains steps and subcommands");
         check(help.body().contains("Create a Trigger"), "the help explains how to create a trigger");
         check(help.body().contains("Review changes before saving"), "the help explains review and apply");
         check(help.body().contains("troubleshooting"), "the help carries common troubleshooting guidance");
         check(help.body().contains("safety"), "the help carries safety and recovery notes");
         check(help.body().contains("command"), "the help mentions the built-in commands");

         HttpResponse<String> post = harness.postJson("/api/help", "{}");
         check(post.statusCode() == 405, "the help endpoint is read-only");
      } finally {
         harness.close();
      }
   }

   // ---- session ------------------------------------------------------------------------------------

   private static void session() throws Exception {
      Harness harness = harness();
      try {
         String token = harness.sessions.startPairing(harness.editor.id());
         check(harness.postJson("/api/session/redeem", "{\"pairingToken\":\"" + token + "\"}").statusCode() == 200, "a fresh pairing token redeems");
         check(harness.postJson("/api/session/redeem", "{\"pairingToken\":\"" + token + "\"}").statusCode() == 401, "a pairing token cannot be redeemed twice");

         harness.login();
         check(harness.get("/api/session").statusCode() == 200, "a live session can read its state");
         harness.postJson("/api/session/logout", "{}");
         check(harness.get("/api/session").statusCode() == 401, "a revoked session cannot read state");
      } finally {
         harness.close();
      }
   }

   // ---- csrf after reload --------------------------------------------------------------------------

   private static void csrfAfterReload() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         // A page reload (F5) keeps the HttpOnly cookie but loses the in-memory CSRF token.
         harness.csrf = null;

         HttpResponse<String> session = harness.get("/api/session");
         check(session.statusCode() == 200, "the session view is reachable with only the cookie after a reload");
         String token = field(session.body(), "csrfToken");
         check(token != null && !token.isEmpty(), "GET /api/session returns the CSRF token");

         harness.csrf = token;
         HttpResponse<String> logout = harness.postJson("/api/session/logout", "{}");
         check(logout.statusCode() == 200, "a state-changing POST succeeds with the token restored after the reload");
      } finally {
         harness.close();
      }
   }

   // ---- web off revokes ----------------------------------------------------------------------------

   private static void webOffRevokes() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         harness.postJson("/api/commands/builtin/actions", "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"1s\"}}");
         String code = field(harness.postJson("/api/draft/apply-code", "{}").body(), "code");
         check(code != null, "an apply code is minted while the web editor is on");

         harness.server.stop();
         WebServer.ApplyResult afterStop = harness.server.apply(harness.editor, code, true);
         check(!afterStop.applied(), "a code issued before web off is refused once the listener is stopped");

         check(harness.server.start(), "the listener starts again");
         check(harness.get("/api/session").statusCode() == 401, "a session cookie from before web off is revoked");
         WebServer.ApplyResult afterRestart = harness.server.apply(harness.editor, code, true);
         check(!afterRestart.applied(), "the same code is still refused after the web editor is turned back on");
      } finally {
         harness.close();
      }
   }

   // ---- rate limiter bounds ------------------------------------------------------------------------

   private static void rateLimiterBounds() throws Exception {
      long[] clock = {0L};
      RateLimiter limiter = new RateLimiter(100, 1_000L, () -> clock[0], 3);
      limiter.allow("host-0");
      limiter.allow("host-1");
      limiter.allow("host-2");
      check(limiter.trackedKeys() == 3, "windows up to the cap are tracked");
      check(!limiter.allow("host-3"), "a new key is refused while the cap is full of live windows");
      check(limiter.trackedKeys() == 3, "the total tracked keys are capped under many unique hosts");

      clock[0] = 1_001L;
      check(limiter.trackedKeys() == 0, "expired windows are purged");
      check(limiter.allow("host-0"), "an expired key is allowed again after its window passes");
   }

   /**
    * Regression for the CTE-53 eviction bypass: a blocked attacker is the oldest (soonest-expiring) window, so a
    * flood of distinct hosts inside one window must not evict it. The clock advances 1 ms per flooded key, so every
    * flooded window stays live for the whole flood and the test cannot pass on the frozen-clock purge alone.
    */
   private static void rateLimiterFloodCannotEvictBlocker() throws Exception {
      long[] clock = {1_000_000L};
      RateLimiter limiter = new RateLimiter(30, 60_000L, () -> clock[0], 10_000);
      for (int i = 0; i < 30; i++) {
         check(limiter.allow("attacker"), "the attacker's attempt " + (i + 1) + " is allowed");
      }

      check(!limiter.allow("attacker"), "the attacker is blocked once over budget");

      for (int i = 0; i < 10_000; i++) {
         clock[0]++;
         limiter.allow("spoof-" + i);
      }

      check(limiter.trackedKeys() <= 10_000, "the tracked-key map stays bounded during the distinct-host flood");
      check(!limiter.allow("attacker"), "a 10k distinct-host flood cannot evict the blocked attacker's live window");

      clock[0] += 60_001L;
      check(limiter.trackedKeys() == 0, "windows purge only once the clock passes the real window");
      check(limiter.allow("attacker"), "the attacker is allowed again only after its real window expires");
   }

   // ---- listener idle timeout ----------------------------------------------------------------------

   private static void idleTimeout() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      long[] clock = {100_000L};
      WebSessions sessions = new WebSessions(600_000L, 300_000L, () -> clock[0]);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 60_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { }, () -> clock[0]);
      try {
         check(server.start(), "an enabled listener starts explicitly");
         check(server.idleMillisRemaining() == 60_000L, "the idle deadline begins when the listener starts");

         String pairing = sessions.startPairing(editor.id());
         HttpClient client = HttpClient.newHttpClient();
         URI base = URI.create("http://127.0.0.1:" + server.port());
         HttpRequest loginRequest = HttpRequest.newBuilder(base.resolve("/api/session/redeem"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + pairing + "\"}"))
            .build();
         HttpResponse<String> login = client.send(loginRequest, HttpResponse.BodyHandlers.ofString());
         check(login.statusCode() == 200, "a real browser-session redemption succeeds");
         String setCookie = login.headers().firstValue("set-cookie").orElse("");
         String cookie = setCookie.split(";", 2)[0];
         check(!cookie.isBlank(), "session redemption returns a browser cookie");

         clock[0] += 50_000L;
         HttpRequest activityRequest = HttpRequest.newBuilder(base.resolve("/api/session"))
            .header("Cookie", cookie).GET().build();
         HttpResponse<String> activity = client.send(activityRequest, HttpResponse.BodyHandlers.ofString());
         check(activity.statusCode() == 200, "an authenticated browser request succeeds");
         check(server.idleMillisRemaining() == 60_000L, "authenticated browser activity resets the idle deadline");
         String pendingPairing = sessions.startPairing(editor.id());

         clock[0] += 59_999L;
         check(!server.stopIfIdle(), "the listener stays open immediately before the idle deadline");
         check(server.running(), "status remains running before timeout");

         clock[0]++;
         check(server.stopIfIdle(), "the listener stops when the idle timeout is reached");
         check(!server.running(), "idle timeout closes the listener");
         check(sessions.sessionCount() == 0, "idle timeout revokes all browser sessions");
         check(sessions.redeem(pendingPairing).isEmpty(), "idle timeout revokes unused pairing tokens");
         check(server.idleMillisRemaining() == -1L, "stopped listener reports no active idle deadline");
      } finally {
         server.stop();
      }
   }

   // ---- reload sync --------------------------------------------------------------------------------

   private static void reloadReconcile() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      actors.put(editor.id(), editor);
      WebConfig[] config = {new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L)};
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config[0], message -> { }, message -> { });
      try {
         check(!server.running(), "an enabled config does not open a listener during construction");
         server.reconcile();
         check(!server.running(), "reloading an enabled config never auto-starts an idle listener");

         check(server.start(), "the explicit on-demand start opens the listener while enabled");
         WebSessions.Session session = sessions.redeem(sessions.startPairing(editor.id())).orElseThrow();

         config[0] = new WebConfig(false, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
         server.reconcile();
         check(!server.running(), "a reload that disables the feature stops the listener");
         check(sessions.find(session.id()).isEmpty(), "a reload that disables the feature revokes sessions");

         config[0] = new WebConfig(true, "0.0.0.0", 0, "", 600_000L, 300_000L, 300_000L);
         server.reconcile();
         check(!server.running(), "an enabled reload still honours the refusal rules (remote bind, no base URL)");

         config[0] = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
         server.reconcile();
         check(!server.running(), "a valid enabled reload leaves the idle listener stopped");
         check(server.start(), "the explicit start works after config is corrected");

         int previousPort = server.port();
         WebSessions.Session sessionBeforeRebind = sessions.redeem(sessions.startPairing(editor.id())).orElseThrow();
         int nextPort = freePort();
         config[0] = new WebConfig(true, "127.0.0.1", nextPort, "", 600_000L, 300_000L, 300_000L);
         server.reconcile();
         check(server.running() && server.port() == nextPort, "a port change reload restarts a listener that was already active");
         check(server.port() != previousPort, "the listener is no longer bound to the old ephemeral port");
         check(sessions.find(sessionBeforeRebind.id()).isEmpty(), "restarting on a new port revokes existing sessions");
      } finally {
         server.stop();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static int freePort() throws Exception {
      try (ServerSocket socket = new ServerSocket(0)) {
         return socket.getLocalPort();
      }
   }

   private static String header(HttpResponse<?> response, String name) {
      return response.headers().firstValue(name).orElse(null);
   }

   /** A raw HTTP/1.1 request over a socket, so the {@code Host} header and path are exactly what we send. */
   private static String raw(Harness harness, String requestLine, String host) throws Exception {
      return raw(harness, requestLine, host, Map.of(), null);
   }

   private static String raw(Harness harness, String requestLine, String host, Map<String, String> headers, String body) throws Exception {
      try (Socket socket = new Socket()) {
         socket.connect(new InetSocketAddress("127.0.0.1", harness.server.port()), 5_000);
         socket.setSoTimeout(5_000);
         OutputStream out = socket.getOutputStream();
         String payload = body == null ? "" : body;
         StringBuilder request = new StringBuilder(requestLine + " HTTP/1.1\r\nHost: " + host + "\r\n");
         headers.forEach((name, value) -> request.append(name).append(": ").append(value).append("\r\n"));
         if (body != null) {
            request.append("Content-Length: ").append(payload.getBytes(StandardCharsets.UTF_8).length).append("\r\n");
         }
         request.append("Connection: close\r\n\r\n").append(payload);
         out.write(request.toString().getBytes(StandardCharsets.UTF_8));
         out.flush();
         StringBuilder response = new StringBuilder();
         try (BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
               response.append(line).append('\n');
            }
         }

         return response.toString();
      }
   }

   private static String rawHeader(String response, String name) {
      for (String line : response.split("\\n")) {
         int colon = line.indexOf(':');
         if (colon > 0 && line.substring(0, colon).equalsIgnoreCase(name)) {
            return line.substring(colon + 1).trim();
         }
      }

      return null;
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m10e-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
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

   private static EditorBrowser browser(Path dir) {
      EditorService service = new EditorService(dir, () -> {
         try {
            return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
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
      private final Actor editor;
      private final Path dir;
      private final HttpClient client;
      private String csrf;
      private String cookie;

      private Harness(WebSessions sessions, WebServer server, Actor editor, Path dir) {
         this.sessions = sessions;
         this.server = server;
         this.editor = editor;
         this.dir = dir;
         this.client = HttpClient.newHttpClient();
      }

      private String base() {
         return "http://127.0.0.1:" + this.server.port();
      }

      private void login() throws Exception {
         HttpResponse<String> redeem = this.postJson("/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.editor.id()) + "\"}");
         this.csrf = field(redeem.body(), "csrfToken");
         String setCookie = redeem.headers().firstValue("set-cookie").orElse(null);
         if (setCookie != null) {
            int semicolon = setCookie.indexOf(';');
            this.cookie = semicolon < 0 ? setCookie : setCookie.substring(0, semicolon);
         }
      }

      private HttpResponse<String> get(String path) throws Exception {
         return this.send("GET", path, null, this.csrf, true);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.send("POST", path, body, this.csrf, true);
      }

      /** A request whose body was sent before, in parts. */
      private HttpResponse<String> named(String path, String upload) throws Exception {
         return this.client.send(HttpRequest.newBuilder(URI.create(this.base() + path)).header("X-CSRF-Token", this.csrf).header("Cookie", this.cookie)
            .header("X-VC-Upload", upload).POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
      }

      private HttpResponse<String> getWithOrigin(String path, String origin) throws Exception {
         return this.build("GET", path, null, this.csrf, true, origin);
      }

      private HttpResponse<String> send(String method, String path, String body, String csrfHeader, boolean withCookie) throws Exception {
         return this.build(method, path, body, csrfHeader, withCookie, null);
      }

      private HttpResponse<String> build(String method, String path, String body, String csrfHeader, boolean withCookie, String origin) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(this.base() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }

         if (csrfHeader != null) {
            request.header("X-CSRF-Token", csrfHeader);
         }

         if (withCookie && this.cookie != null) {
            request.header("Cookie", this.cookie);
         }

         if (origin != null) {
            request.header("Origin", origin);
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
      return harnessForBind("127.0.0.1", "", permissions);
   }

   private static Harness harnessForBind(String bind, String publicBaseUrl, String... permissions) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions.length == 0 ? new String[] {EditorPermission.BROWSE, EditorPermission.EDIT} : permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, bind, 0, publicBaseUrl, 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }

      return new Harness(sessions, server, editor, dir);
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
