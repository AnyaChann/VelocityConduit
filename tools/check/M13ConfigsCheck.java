import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebLook;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/** M13 Configs service checks: allow-list, draft/review/apply, source fidelity, backup, and reload rollback. */
public final class M13ConfigsCheck {
   private static int passed;
   private static int failed;

   private static final String CONFIG = """
      # Keep this administrator comment.
      settings:
        useLegacyColours: true
      state:
        prune-after: off
      chain:
        max-depth: 8 # preserve inline comment
        max-runs: 32
        retries: 3
        retry-delay: 1s
      editor:
        backups:
          max-per-file: 20
        web:
          enabled: false
          bind: 127.0.0.1
          port: 38123
          public-base-url: ""
          session-ttl: 10m
          pairing-ttl: 5m
          apply-ttl: 5m
          idle-timeout: 15m
          allow-lan-http: false
          trusted-proxies: []
      """;

   private static final DraftValidator.Context CONTEXT =
      new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS);

   public static void main(String[] args) throws Exception {
      section("Configs: Weditor tab and styling stay aligned with existing workspace tabs", M13ConfigsCheck::weditorTabIntegration);
      section("Configs: snapshots expose supported fields and readonly connection settings", M13ConfigsCheck::snapshot);
      section("Configs: only allowlisted keys can be drafted", M13ConfigsCheck::allowList);
      section("Configs: invalid existing retention cannot be hidden by fallback defaults", M13ConfigsCheck::invalidExistingRetention);
      section("Configs: Review/apply patches only changed scalars and creates a backup", M13ConfigsCheck::successfulApply);
      section("Configs: how Weditor looks (M42)", M13ConfigsCheck::look);
      section("Configs: rejected reload restores the exact original bytes", M13ConfigsCheck::reloadRollback);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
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

   @FunctionalInterface
   private interface Body { void run() throws Exception; }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok    " : "  FAIL  ") + name);
      if (ok) passed++; else failed++;
   }

   private static final class Actor implements EditorActor {
      private final UUID id = UUID.randomUUID();
      @Override public UUID id() { return id; }
      @Override public boolean hasPermission(String node) {
         return node.equals(EditorPermission.BROWSE) || node.equals(EditorPermission.EDIT);
      }
   }

   private static Path tempConfig(String prefix) throws Exception {
      Path dir = Files.createTempDirectory(prefix);
      Files.writeString(dir.resolve("config.yaml"), CONFIG, StandardCharsets.UTF_8);
      return dir;
   }

   private static DraftValidator.Context context() { return CONTEXT; }

   private static LoadReport success() {
      return new LoadReport(true, 0, 0, 0, 0, 0, new Problems());
   }

   private static LoadReport reject() {
      Problems problems = new Problems();
      problems.error("config.yaml", "deliberate test rejection");
      return new LoadReport(false, 0, 0, 0, 0, 0, problems);
   }

   private static Map<String, Object> fields(Map<String, Object> snapshot) {
      return (Map<String, Object>)snapshot.get("fields");
   }

   private static Map<String, Object> change(String key, Object value) {
      return Map.of(key, value);
   }

   private static Map<String, Object> openAndReview(EditorService service, Actor actor, Map<String, Object> snapshot,
      Map<String, Object> values) throws Exception {
      service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), values);
      return service.reviewConfigDraft(actor);
   }

   private static void weditorTabIntegration() throws Exception {
      String html = Files.readString(Path.of("src/main/resources/web/index.html"), StandardCharsets.UTF_8);
      String css = WebSources.style(); // M42: every web/css file in its order
      // M22: the page script, every web/js file in load order
      String app = WebSources.app();
      check(html.contains("class=\"tab-configs\" id=\"configs-tab\"")
         && html.contains("id=\"configs-host\" class=\"configs hidden\""),
         "Configs uses the same navigation row and a dedicated workspace host");
      check(css.contains(".tab, .tab-help, .tab-recovery, .tab-configs, .tab-overview {")
         && css.contains(".tab.active, .tab-help.active, .tab-recovery.active, .tab-configs.active, .tab-overview.active {")
         // M19a: the active cue is an inset box-shadow on the shared .active rule (left rail), no longer an ::after bar
         && css.contains("box-shadow: inset 2px 0 0 var(--accent)"),
         "Configs shares the existing tab colors, active indicator, and spacing rules");
      int genericInputStyle = css.indexOf("input:not([type=");
      int searchInputStyle = css.indexOf(".search-field > input:is([type=");
      check(genericInputStyle >= 0 && searchInputStyle > genericInputStyle
         && css.indexOf("calc(var(--search-inset) + 26px)", searchInputStyle) > searchInputStyle,
         "search padding overrides generic input padding so the magnifier never overlaps the placeholder");
      check(app.contains("function renderConfigs()")
         && app.contains("var configsTab = document.getElementById(\"configs-tab\")")
         && app.contains("function applyConfigDraft()"),
         "Configs is wired into navigation and the existing-style review/apply flow");
      check(app.contains("reviewSeq: 0")
         && app.contains("var requestSeq = ++state.reviewSeq;")
         && app.contains("if (requestSeq !== state.reviewSeq) return;")
         && app.contains("state.reviewSeq++;"),
         "a late Review response cannot reopen the panel after navigation or editing");
      check(app.contains("var expectedReviewKind = state.kind === \"triggers\" ? \"trigger\" : \"command\";")
         && app.contains("if (state.draft.kind !== expectedReviewKind) state.reviewOpen = false;"),
         "a Review from a different Commands/Triggers workspace is not restored on reload");
      // The review is a side panel beside the Explorer/Detail panes: it shows the draft whichever definition is open,
      // so choosing another definition keeps it (a late response is still dropped while it is closed); switching
      // Commands/Triggers still dismisses it.
      check(app.contains("if (!state.reviewOpen) state.reviewSeq++;")
         && app.contains("syncUnsavedInputMarker(event.target);")
         && app.contains("        hideReview();\n        // M36: each kind remembers its own open definition")
         && app.contains("        rememberSelectionOfKind();\n        state.kind = tab.dataset.kind;"),
         "editing or switching tabs dismisses stale Review context; the review panel follows the draft across definitions");
   }

   private static void snapshot() throws Exception {
      Path dir = tempConfig("m13-config-snapshot");
      EditorService service = new EditorService(dir, M13ConfigsCheck::context, M13ConfigsCheck::success);
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      Map<String, Object> values = fields(snapshot);
      Map<String, Object> web = (Map<String, Object>)snapshot.get("web");
      check(Boolean.TRUE.equals(snapshot.get("canEdit")), "edit permission is reflected by the server");
      check(Integer.valueOf(8).equals(values.get("chain.max-depth")), "stored chain.max-depth is exposed");
      check(Integer.valueOf(8).equals(((Map<String, Object>)snapshot.get("effective")).get("chain.max-depth")),
         "effective chain.max-depth is exposed separately");
      check(Integer.valueOf(20).equals(values.get("editor.backups.max-per-file")), "backup retention is exposed");
      check(Integer.valueOf(38123).equals(web.get("port")), "web port is available for readonly display");
      check(Boolean.FALSE.equals(web.get("enabled")), "web enabled state is available for readonly display");
      check(!values.containsKey("settings.useLegacyColours"), "deprecated global formatter toggle is not editable");
   }

   private static void allowList() throws Exception {
      Path dir = tempConfig("m13-config-policy");
      EditorService service = new EditorService(dir, M13ConfigsCheck::context, M13ConfigsCheck::success);
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      boolean webDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("editor.web.port", 8080));
      } catch (IllegalArgumentException expected) {
         webDenied = expected.getMessage().contains("read-only");
      }
      check(webDenied, "editor.web.port is rejected by the service, not just by disabled UI controls");

      boolean unknownDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("new.custom.key", "value"));
      } catch (IllegalArgumentException expected) {
         unknownDenied = expected.getMessage().contains("not supported");
      }
      check(unknownDenied, "unknown YAML paths are rejected");

      boolean legacyDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("settings.useLegacyColours", true));
      } catch (IllegalArgumentException expected) {
         legacyDenied = expected.getMessage().contains("not supported");
      }
      check(legacyDenied, "deprecated useLegacyColours cannot be edited in Configs");

      boolean rangeDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("chain.max-depth", ChainSettings.MAX_DEPTH_LIMIT + 1));
      } catch (IllegalArgumentException expected) {
         rangeDenied = expected.getMessage().contains("between 1 and " + ChainSettings.MAX_DEPTH_LIMIT);
      }
      check(rangeDenied, "invalid chain limits are rejected by the server before a draft can be opened");

      boolean zeroRetentionDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("editor.backups.max-per-file", 0));
      } catch (IllegalArgumentException expected) {
         zeroRetentionDenied = expected.getMessage().contains("between 1 and 100");
      }
      check(zeroRetentionDenied, "zero backup retention is rejected by the server, not silently defaulted");

      boolean highRetentionDenied = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("editor.backups.max-per-file", 101));
      } catch (IllegalArgumentException expected) {
         highRetentionDenied = expected.getMessage().contains("between 1 and 100");
      }
      check(highRetentionDenied, "backup retention above the maximum is rejected");
   }

   private static void invalidExistingRetention() throws Exception {
      Path dir = tempConfig("m13-config-invalid-retention");
      Path target = dir.resolve("config.yaml");
      String invalid = CONFIG.replace("max-per-file: 20", "max-per-file: 0");
      Files.writeString(target, invalid, StandardCharsets.UTF_8);
      byte[] original = Files.readAllBytes(target);
      EditorService service = new EditorService(dir, M13ConfigsCheck::context, M13ConfigsCheck::success);
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      check(Integer.valueOf(0).equals(fields(snapshot).get("editor.backups.max-per-file")),
         "the invalid stored retention value remains visible for correction");
      check(Integer.valueOf(20).equals(((Map<String, Object>)snapshot.get("effective")).get("editor.backups.max-per-file")),
         "the effective fallback is also reported separately");

      boolean rejected = false;
      try {
         service.openConfigDraft(actor, String.valueOf(snapshot.get("fingerprint")), change("chain.max-depth", 12));
      } catch (IllegalArgumentException expected) {
         rejected = expected.getMessage().contains("validation failed");
      }
      check(rejected, "another setting cannot be applied while a malformed retention value remains");
      check(java.util.Arrays.equals(original, Files.readAllBytes(target)),
         "invalid existing config remains byte-identical when draft validation rejects it");
   }

   private static void successfulApply() throws Exception {
      Path dir = tempConfig("m13-config-apply");
      Path target = dir.resolve("config.yaml");
      byte[] original = Files.readAllBytes(target);
      EditorService service = new EditorService(dir, M13ConfigsCheck::context, M13ConfigsCheck::success);
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      Map<String, Object> review = openAndReview(service, actor, snapshot, change("chain.max-depth", 12));
      check(Boolean.FALSE.equals(review.get("confirmed")), "review is unconfirmed until the apply request");
      check(((List<?>)review.get("changes")).size() == 1, "review lists only the requested change");

      ManagedFileWriter.Outcome outcome = service.applyConfigDraft(actor,
         ((Number)review.get("revision")).intValue(), String.valueOf(review.get("reviewToken")), true);
      check(outcome.saved(), "confirmed apply saves when reload accepts");
      String written = Files.readString(target, StandardCharsets.UTF_8);
      check(written.contains("max-depth: 12"), "only the requested max-depth value changes");
      check(written.contains("# Keep this administrator comment."), "file-level comments are preserved");
      check(written.contains("max-depth: 12 # preserve inline comment"), "inline comments are preserved");
      check(!java.util.Arrays.equals(original, Files.readAllBytes(target)), "config bytes change for the reviewed edit");
      Path backupDir = dir.resolve(".editor-backups");
      boolean backupExists = false;
      if (Files.isDirectory(backupDir)) {
         try (Stream<Path> entries = Files.list(backupDir)) { backupExists = entries.anyMatch(Files::isRegularFile); }
      }
      check(backupExists, "a pre-write recovery backup is created");
      check(Integer.valueOf(12).equals(fields(service.configSnapshot(actor)).get("chain.max-depth")),
         "the refreshed snapshot reports the applied value");
   }

   private static final String LOOK = """
        look:
          colors:
            normal: auto # the line
            warning: "#FFF"
            critical: "#ff8a5c, #F5307A"
          grow-time: 800ms
          animations: true
          sliding: false
          game-pictures: false
      """;

   private static WebLook lookOf(String lines, Problems problems) throws Exception {
      return WebLook.parse(YamlDocument.create(new ByteArrayInputStream(("editor:\n  look:\n" + lines).getBytes(StandardCharsets.UTF_8))), problems);
   }

   private static void look() throws Exception {
      Problems none = new Problems();
      check(lookOf("    x: 1\n", none).equals(WebLook.DEFAULTS) && none.size() == 0, "a file that says nothing about it has Weditor's own look");
      WebLook bundled = WebLook.parse(YamlDocument.create(WebLook.class.getResourceAsStream("/config.yaml")), none);
      check(bundled.equals(WebLook.DEFAULTS) && none.size() == 0, "and so has the file the plugin brings: " + bundled);
      Problems wrong = new Problems();
      WebLook fallen = lookOf("    colors:\n      normal: #2fb5ea\n      warning: red\n      critical: \"#111111 #222222 #333333\"\n    grow-time: 11s\n    animations: maybe\n    game-pictures: perhaps\n", wrong);
      String said = wrong.entries().toString();
      check(fallen.equals(WebLook.DEFAULTS) && wrong.size() == 6 && !wrong.hasErrors(), "what cannot be read is reported, the default stands, and nothing else suffers: " + wrong.size());
      check(said.contains("Write a colour in quotes"), "a colour without quotes, which YAML takes for a comment, says so");
      check(lookOf("    grow-time: 0\n", none).growMillis() == 0 && lookOf("    grow-time: 1.5s\n", none).growTime().equals("1.5s") && lookOf("    grow-time: 10s\n", none).growMillis() == 10_000 && none.size() == 0, "the time may be a plain 0, and is at most ten seconds");

      Path dir = tempConfig("m13-config-look");
      Path target = dir.resolve("config.yaml");
      Files.writeString(target, CONFIG.replace("  web:\n", LOOK + "  web:\n"), StandardCharsets.UTF_8);
      EditorService service = new EditorService(dir, M13ConfigsCheck::context, M13ConfigsCheck::success);
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      Map<String, Object> effective = (Map<String, Object>)snapshot.get("effective");
      check("#fff".equals(effective.get(WebLook.WARNING)) && "#ff8a5c #f5307a".equals(effective.get(WebLook.CRITICAL)) && "800ms".equals(effective.get(WebLook.GROW_TIME))
         && Boolean.FALSE.equals(effective.get(WebLook.SLIDING)) && "2.5s".equals(((Map<String, Object>)snapshot.get("defaults")).get(WebLook.GROW_TIME)), "the tab gets the values as they are read: " + effective);
      Map<String, Object> review = openAndReview(service, actor, snapshot, Map.of(WebLook.NORMAL, " #2FB5EA  #3ddc84 ", WebLook.GROW_TIME, "3s", WebLook.ANIMATIONS, false, WebLook.GAME_PICTURES, true));
      ManagedFileWriter.Outcome outcome = service.applyConfigDraft(actor, ((Number)review.get("revision")).intValue(), String.valueOf(review.get("reviewToken")), true);
      String written = Files.readString(target, StandardCharsets.UTF_8);
      Problems after = new Problems();
      WebLook now = WebLook.parse(YamlDocument.create(new ByteArrayInputStream(written.getBytes(StandardCharsets.UTF_8))), after);
      check(outcome.saved() && now.equals(new WebLook("#2fb5ea #3ddc84", "#fff", "#ff8a5c #f5307a", 3000, false, false, true)) && after.size() == 0, "a colour from the tab is written so that YAML reads it as one: " + now);
      check(written.contains("# the line") && written.contains("warning: \"#FFF\""), "and nothing beside it changes");
      check(((Map<String, Object>)service.configSnapshot(actor).get("look")).equals(now.toMap()), "the page gets its new look with the answer");
      for (Map<String, Object> bad : List.of(change(WebLook.NORMAL, "red"), change(WebLook.NORMAL, "#12345"), change(WebLook.NORMAL, "#111 #222 #333"), change(WebLook.NORMAL, "\"><script>"), change(WebLook.GROW_TIME, "11s"), change(WebLook.GROW_TIME, "soon"), change(WebLook.SLIDING, "yes"), change(WebLook.GAME_PICTURES, "yes"))) {
         boolean refused = false;
         try {
            service.openConfigDraft(actor, String.valueOf(service.configSnapshot(actor).get("fingerprint")), bad);
         } catch (IllegalArgumentException expected) {
            refused = expected.getMessage().contains("must be");
         }
         check(refused, "the server refuses " + bad);
      }
   }

   private static void reloadRollback() throws Exception {
      Path dir = tempConfig("m13-config-rollback");
      Path target = dir.resolve("config.yaml");
      byte[] original = Files.readAllBytes(target);
      AtomicInteger reloadCount = new AtomicInteger();
      EditorService service = new EditorService(dir, M13ConfigsCheck::context,
         () -> reloadCount.getAndIncrement() == 0 ? reject() : success());
      Actor actor = new Actor();
      Map<String, Object> snapshot = service.configSnapshot(actor);
      Map<String, Object> review = openAndReview(service, actor, snapshot, change("chain.max-runs", 48));
      ManagedFileWriter.Outcome outcome = service.applyConfigDraft(actor,
         ((Number)review.get("revision")).intValue(), String.valueOf(review.get("reviewToken")), true);
      check(!outcome.saved(), "a rejected reload is reported as a failed apply");
      check(java.util.Arrays.equals(original, Files.readAllBytes(target)), "failed reload restores the exact original config bytes");
      check(reloadCount.get() >= 2, "the previous config is reloaded after rollback");
   }
}
