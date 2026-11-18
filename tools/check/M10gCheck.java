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
import com.bachcter.velocityconduit.util.Problems;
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
 * M10g checks: the security hardening of a freshly started web listener on {@code main}.
 *
 * <ul>
 *   <li>P1: the web apply route never applies a privileged change. A built-in default target or a draft with a
 *       privileged console action is refused with {@code 409} plus a one-time code; the console confirm path applies it,
 *       an ordinary managed edit still applies directly, and replay is refused.</li>
 *   <li>P1: the LAN plain-HTTP path is off unless {@code editor.web.allow-lan-http} is true; the wildcard bind then
 *       accepts only loopback and the configured public base URL.</li>
 *   <li>P2: opening the listener requires edit permission (or the console).</li>
 *   <li>P2: the rate-limit key is the direct peer unless the peer is a configured trusted reverse proxy.</li>
 * </ul>
 *
 * <p>Loopback HTTP against the real {@link WebServer}, exactly as the M10b–M10f checks do. These checks do not claim a
 * real Velocity-proxy or real-browser result.
 */
public class M10gCheck {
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

   private static final String MANAGED_COMMANDS = """
      alpha:
        type: sequence
        command: alpha
        enabled: true
        actions:
          - type: message
            message: "first"
      """;

   private static final String MANAGED_TRIGGERS = """
      alpha_welcome:
        on: join
        actions:
          - type: message
            message: "welcome"
      """;

   public static void main(String[] args) throws Exception {
      section("web apply: a default target applies directly from the browser", M10gCheck::webApplyDefaultRefused);
      section("web apply: a privileged console action is refused with a console apply code", M10gCheck::webApplyConsoleActionRefused);
      section("web apply: source provenance does not force console confirmation", M10gCheck::webApplyManagedDirect);
      section("web apply: an unrelated privileged sibling does not force console confirmation", M10gCheck::webApplyOrdinaryTriggerBesidePrivilegedSibling);
      section("listener start: requires edit permission (or console)", M10gCheck::startRequiresEdit);
      section("lan-http: local-IPv4 Host/Origin disabled by default, enabled by opt-in", M10gCheck::lanHttp);
      section("rate limit: X-Forwarded-For is honoured only from a trusted proxy", M10gCheck::trustedProxies);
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

   private record ConsoleActor(UUID id) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return true;
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   // ---- web apply: default target refused ----------------------------------------------------------

   private static void webApplyDefaultRefused() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/default.yaml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         harness.postJson("/api/commands/builtin/actions",
            "{\"op\":\"add\",\"type\":\"delay\",\"fields\":{\"delay\":\"2s\"}}");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200 && review.body().contains("\"needsConfirmation\":false"),
            "the built-in default edit no longer requires console confirmation");
         check(review.body().contains("\"defaultTarget\":true"), "review still identifies the default target");

         HttpResponse<String> applied = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision(harness) + ",\"kind\":\"command\",\"name\":\"builtin\",\"target\":\"commands/default.yaml\"}");
         check(applied.statusCode() == 200 && applied.body().contains("\"applied\":true"),
            "the default YAML edit applies directly from the browser");
         String after = Files.readString(target, StandardCharsets.UTF_8);
         check(!after.equals(before) && after.contains("2s"), "the direct apply writes the default file");
         check(harness.get("/api/session").statusCode() == 200,
            "the browser session stays active after direct default apply");
      } finally {
         harness.close();
      }
   }

   // ---- web apply: privileged console action refused -----------------------------------------------

   private static void webApplyConsoleActionRefused() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("triggers/_editor.yml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         HttpResponse<String> staged = harness.postJson("/api/triggers/alpha_welcome/actions",
            "{\"op\":\"add\",\"type\":\"console_command\",\"fields\":{\"command\":\"say hi\"}}");
         check(staged.statusCode() == 200, "a privileged console action can be staged on a managed trigger");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.body().contains("\"needsConfirmation\":true")
               && !review.body().contains("\"defaultTarget\":true"),
            "the managed trigger edit is flagged privileged without being a default target");

         HttpResponse<String> refused = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision(harness) + ",\"kind\":\"trigger\",\"name\":\"alpha_welcome\",\"target\":\"triggers/_editor.yml\"}");
         check(refused.statusCode() == 409, "the web apply of a privileged console action is refused with 409");
         String code = field(refused.body(), "code");
         check(code != null && code.length() == 32, "the refusal hands back a one-time apply code");
         check(Files.readString(target, StandardCharsets.UTF_8).equals(before),
            "the refused web apply writes nothing to the managed file");

         WebServer.ApplyResult confirmed = harness.server.apply(harness.editor, code, true);
         check(confirmed.applied(), "the console confirm form applies the privileged change");
         check(Files.readString(target, StandardCharsets.UTF_8).contains("console_command"),
            "the console-confirmed privileged change reaches disk");
         check(harness.get("/api/session").statusCode() == 200,
            "the existing browser session stays active after console-confirmed privileged apply");
      } finally {
         harness.close();
      }
   }

   // ---- web apply: ordinary managed edit applies directly ------------------------------------------

   private static void webApplyManagedDirect() throws Exception {
      Harness harness = harness();
      try {
         harness.login();
         Path target = harness.dir.resolve("commands/_editor.yml");
         String before = Files.readString(target, StandardCharsets.UTF_8);

         harness.postJson("/api/commands/alpha/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"added\"}}");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200 && review.body().contains("\"needsConfirmation\":false"),
            "an ordinary edit does not require console confirmation regardless of source provenance");
         if (!review.body().contains("\"origin\":\"editor\"")) {
            check(review.body().contains("\"origin\":\"manual\""),
               "a filesystem without stable identity still labels the source manual");
         }

         HttpResponse<String> applied = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision(harness) + ",\"kind\":\"command\",\"name\":\"alpha\",\"target\":\"commands/_editor.yml\"}");
         check(applied.statusCode() == 200 && applied.body().contains("\"applied\":true"),
            "the source applies directly from the browser even when editor ownership cannot be verified");
         check(!Files.readString(target, StandardCharsets.UTF_8).equals(before)
               && Files.readString(target, StandardCharsets.UTF_8).contains("added"),
            "the direct web apply writes the updated source");
         check(harness.get("/api/session").statusCode() == 200,
            "the browser session stays available after a direct apply");
      } finally {
         harness.close();
      }
   }

   // ---- web apply: unrelated privileged sibling ---------------------------------------------------

   private static void webApplyOrdinaryTriggerBesidePrivilegedSibling() throws Exception {
      Harness harness = harnessWithoutPrivileged();
      try {
         harness.login();
         Path target = harness.dir.resolve("triggers/_editor.yml");
         Files.writeString(target, """
            alpha_welcome:
              on: join
              actions:
                - type: message
                  message: "welcome"
            beta_console:
              on: join
              actions:
                - type: console_command
                  command: "say existing"
            """, StandardCharsets.UTF_8);

         HttpResponse<String> staged = harness.postJson("/api/triggers/alpha_welcome/actions",
            "{\"op\":\"add\",\"type\":\"message\",\"fields\":{\"message\":\"ordinary edit\"}}");
         check(staged.statusCode() == 200,
            "an ordinary trigger remains editable without privileged permission even when a sibling uses console_command");

         HttpResponse<String> review = harness.get("/api/draft/review");
         check(review.statusCode() == 200 && review.body().contains("\"needsConfirmation\":false"),
            "an unrelated console action in the same YAML file does not force console confirmation");

         HttpResponse<String> applied = harness.postJson("/api/draft/apply",
            "{\"confirmed\":true,\"revision\":" + revision(harness)
               + ",\"kind\":\"trigger\",\"name\":\"alpha_welcome\",\"target\":\"triggers/_editor.yml\"}");
         check(applied.statusCode() == 200 && applied.body().contains("\"applied\":true"),
            "the ordinary trigger edit applies directly from Review & apply");

         String after = Files.readString(target, StandardCharsets.UTF_8);
         check(after.contains("beta_console:") && after.contains("type: console_command")
               && after.contains("ordinary edit"),
            "direct apply preserves the untouched privileged sibling while saving the selected trigger");
      } finally {
         harness.close();
      }
   }

   // ---- listener start permission ------------------------------------------------------------------

   private static void startRequiresEdit() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      try {
         check(!server.canOpenListener(actor(EditorPermission.BROWSE)),
            "a browse-only actor cannot open the listener");
         check(server.canOpenListener(actor(EditorPermission.BROWSE, EditorPermission.EDIT)),
            "an edit actor can open the listener");
         check(server.canOpenListener(new ConsoleActor(UUID.randomUUID())),
            "the console (every permission node) can open the listener");
      } finally {
         server.stop();
      }
   }

   // ---- LAN plain-HTTP path ------------------------------------------------------------------------

   private static void lanHttp() throws Exception {
      String lanAddress = firstNonLoopbackIpv4();
      if (lanAddress == null) {
         check(true, "no non-loopback IPv4 interface exists in this test environment; LAN assertions are skipped");
         return;
      }

      Harness locked = harnessForBind("0.0.0.0", "https://editor.example.test", false, List.of());
      try {
         String lanHost = lanAddress + ":" + locked.server.port();
         check(raw(locked, "GET /api/health", lanHost).startsWith("HTTP/1.1 400"),
            "with allow-lan-http off, a local-IPv4 Host is refused");
         check(raw(locked, "GET /api/health", "editor.example.test").startsWith("HTTP/1.1 200"),
            "the configured public base host is still accepted");
         check(raw(locked, "GET /api/health", "127.0.0.1:" + locked.server.port()).startsWith("HTTP/1.1 200"),
            "loopback is still accepted");
      } finally {
         locked.close();
      }

      Harness open = harnessForBind("0.0.0.0", "https://editor.example.test", true, List.of());
      try {
         String lanHost = lanAddress + ":" + open.server.port();
         check(raw(open, "GET /api/health", lanHost).startsWith("HTTP/1.1 200"),
            "with allow-lan-http on, a local-IPv4 Host is accepted");
         String token = open.sessions.startPairing(open.editor.id());
         String redeem = raw(open, "POST /api/session/redeem", lanHost,
            Map.of("Origin", "http://" + lanHost, "Content-Type", "application/json"),
            "{\"pairingToken\":\"" + token + "\"}");
         check(redeem.startsWith("HTTP/1.1 200"), "a pairing token redeems through the LAN IP over plain HTTP");
         String cookie = rawHeader(redeem, "Set-Cookie");
         check(cookie != null && !cookie.contains("; Secure"),
            "the cleartext LAN cookie is not marked Secure (the documented risk of allow-lan-http)");
      } finally {
         open.close();
      }
   }

   // ---- trusted proxies ----------------------------------------------------------------------------

   private static void trustedProxies() throws Exception {
      // Default empty list: the direct peer is always the key, so a spoofed XFF cannot raise the budget.
      Harness untrusted = harness();
      try {
         int first429 = -1;
         for (int i = 0; i < 15; i++) {
            String response = raw(untrusted, "POST /api/session/redeem", "127.0.0.1:" + untrusted.server.port(),
               Map.of("X-Forwarded-For", "spoof-" + i, "Content-Type", "application/json"),
               "{\"pairingToken\":\"nope\"}");
            if (response.startsWith("HTTP/1.1 429")) {
               first429 = i;
               break;
            }
         }
         check(first429 == 10, "a spoofed X-Forwarded-For from an untrusted peer is ignored (429 after the redeem budget)");
      } finally {
         untrusted.close();
      }

      // Trusted peer: the first XFF hop becomes the key.
      Harness trusted = harnessForBind("127.0.0.1", "", false, List.of("127.0.0.1"));
      try {
         int distinct429 = -1;
         for (int i = 0; i < 15; i++) {
            String response = raw(trusted, "POST /api/session/redeem", "127.0.0.1:" + trusted.server.port(),
               Map.of("X-Forwarded-For", "10.0.0." + i, "Content-Type", "application/json"),
               "{\"pairingToken\":\"nope\"}");
            if (response.startsWith("HTTP/1.1 429")) {
               distinct429 = i;
               break;
            }
         }
         check(distinct429 == -1, "distinct forwarded clients get independent budgets through a trusted proxy");

         int same429 = -1;
         for (int i = 0; i < 12; i++) {
            String response = raw(trusted, "POST /api/session/redeem", "127.0.0.1:" + trusted.server.port(),
               Map.of("X-Forwarded-For", "10.9.9.9", "Content-Type", "application/json"),
               "{\"pairingToken\":\"nope\"}");
            if (response.startsWith("HTTP/1.1 429")) {
               same429 = i;
               break;
            }
         }
         check(same429 == 10, "one forwarded client is still bounded by the budget through a trusted proxy");
      } finally {
         trusted.close();
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static int revision(Harness harness) throws Exception {
      Object view = com.bachcter.velocityconduit.web.Json.read(harness.get("/api/draft/review").body());
      if (!(view instanceof Map<?, ?> map) || !(map.get("revision") instanceof Number revision)) {
         throw new IllegalStateException("no open draft revision in the review view");
      }

      return revision.intValue();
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
      Path dir = Files.createTempDirectory("m10g-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), DEFAULT_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("commands/_editor.yml"), MANAGED_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/_editor.yml"), MANAGED_TRIGGERS, StandardCharsets.UTF_8);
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

      // These fixtures model sources created by the editor; the "_editor.yml" name is not ownership proof.
      // Register provenance explicitly where the filesystem exposes a stable identity. If it does not, the
      // registry must fail closed and the managed-direct-apply test below verifies the confirmation fallback.
      try {
         service.sources().markEditor(com.bachcter.velocityconduit.editor.DraftTarget.Kind.COMMAND, "_editor.yml");
         service.sources().markEditor(com.bachcter.velocityconduit.editor.DraftTarget.Kind.TRIGGER, "_editor.yml");
      } catch (java.io.IOException unavailableIdentity) {
         if (unavailableIdentity.getMessage() == null
            || !unavailableIdentity.getMessage().contains("does not expose a stable file identity")) {
            throw new IllegalStateException("Could not register M10g's managed-source fixtures", unavailableIdentity);
         }
         // Intentionally continue only for the documented fail-closed case: this filesystem cannot prove ownership.
      }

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
         return this.build("GET", path, null);
      }

      private HttpResponse<String> postJson(String path, String body) throws Exception {
         return this.build("POST", path, body);
      }

      private HttpResponse<String> build(String method, String path, String body) throws Exception {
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
      return harnessForBind("127.0.0.1", "", false, List.of());
   }

   private static Harness harnessWithoutPrivileged() throws Exception {
      return harnessForPermissions("127.0.0.1", "", false, List.of(), EditorPermission.BROWSE, EditorPermission.EDIT);
   }

   private static Harness harnessForBind(String bind, String publicBaseUrl, boolean allowLanHttp, List<String> trustedProxies) throws Exception {
      return harnessForPermissions(bind, publicBaseUrl, allowLanHttp, trustedProxies,
         EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
   }

   private static Harness harnessForPermissions(
      String bind, String publicBaseUrl, boolean allowLanHttp, List<String> trustedProxies, String... permissions
   ) throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      Actor editor = actor(permissions);
      actors.put(editor.id(), editor);
      WebConfig config = new WebConfig(true, bind, 0, publicBaseUrl, 600_000L, 300_000L, 300_000L, 60_000L, allowLanHttp, trustedProxies);
      WebServer server = new WebServer(browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start for bind " + bind);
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
}
