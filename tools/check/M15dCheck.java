import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.commands.WebCommand;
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
import com.bachcter.velocityconduit.web.Json;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M15d.2 checks: the {@code timing} object of {@code GET /api/session} that powers the expiry warning. Runs the real
 * {@link WebServer} over loopback HTTP with an injected clock (no sleeping), as M10bCheck/M10eCheck do. These are loopback
 * checks, not a real-proxy or real-browser result.
 */
public class M15dCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("timing: present, integral and consistent right after sign-in", M15dCheck::timingAfterSignIn);
      section("timing: remaining values follow the clock and renewal", M15dCheck::timingFollowsClock);
      section("timing: the sign-in cap bounds renewal and is reported", M15dCheck::hardCap);
      section("timing: the TTL comes from WebSessions, not from the live config", M15dCheck::ttlFromSessions);
      section("timing: unauthenticated and health calls expose nothing and do not refresh the idle clock", M15dCheck::unauthenticated);
      section("timing: a session read changes no lifetime", M15dCheck::readOnly);
      section("start: each failure names its cause and the setting to change", M15dCheck::startFailures);
      section("check: the connection checklist and its hints", M15dCheck::diagnose);
      section("command: weditor start, check and status", M15dCheck::commands);
      section("extend: + adds 15 minutes to the session and the listener, within limits", M15dCheck::extend);
      section("extend: guards", M15dCheck::extendGuards);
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

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static final class Fixture implements AutoCloseable {
      final long[] clock = {1_000_000L};
      final WebSessions sessions;
      final WebServer server;
      final Actor editor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      final HttpClient client = HttpClient.newHttpClient();
      String cookie;
      String csrf;

      Fixture(long sessionTtl, long maxLifetime, WebConfig config) throws Exception {
         this(sessionTtl, maxLifetime, config, true);
      }

      Fixture(long sessionTtl, long maxLifetime, WebConfig config, boolean start) throws Exception {
         Path dir = Files.createTempDirectory("m15d-check");
         Files.createDirectories(dir.resolve("commands"));
         Files.createDirectories(dir.resolve("triggers"));
         Files.writeString(dir.resolve("commands/default.yaml"), "builtin:\n  type: sequence\n  command: builtin\n  actions:\n    - type: message\n      message: hi\n", StandardCharsets.UTF_8);
         this.sessions = new WebSessions(sessionTtl, 300_000L, maxLifetime, () -> this.clock[0]);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.editor.id(), this.editor);
         this.server = new WebServer(browser(dir), this.sessions, actors::get, () -> config, m -> { }, m -> { }, () -> this.clock[0]);
         if (start) {
            check(this.server.start(), "listener starts");
         }
      }

      URI uri(String path) {
         return URI.create("http://127.0.0.1:" + this.server.port() + path);
      }

      void login() throws Exception {
         String token = this.sessions.startPairing(this.editor.id());
         HttpRequest request = HttpRequest.newBuilder(this.uri("/api/session/redeem"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + token + "\"}")).build();
         HttpResponse<String> response = this.client.send(request, HttpResponse.BodyHandlers.ofString());
         check(response.statusCode() == 200, "sign-in succeeds");
         String setCookie = response.headers().firstValue("set-cookie").orElse("");
         this.cookie = setCookie.split(";", 2)[0];
         Object parsed = Json.read(response.body());
         this.csrf = parsed instanceof Map<?, ?> map && map.get("csrfToken") != null ? String.valueOf(map.get("csrfToken")) : null;
      }

      /** POST /api/session/extend ("+"); {@code csrf} false leaves the header out. */
      HttpResponse<String> extend(boolean csrf, boolean cookie) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri("/api/session/extend")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{}"));
         if (cookie && this.cookie != null) request.header("Cookie", this.cookie);
         if (csrf && this.csrf != null) request.header("X-CSRF-Token", this.csrf);
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @SuppressWarnings("unchecked")
      Map<String, Object> extendBody() throws Exception {
         HttpResponse<String> response = this.extend(true, true);
         check(response.statusCode() == 200, "extend answers 200");
         return (Map<String, Object>) Json.read(response.body());
      }

      HttpResponse<String> session() throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri("/api/session")).GET();
         if (this.cookie != null) {
            request.header("Cookie", this.cookie);
         }
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @SuppressWarnings("unchecked")
      Map<String, Object> timing() throws Exception {
         HttpResponse<String> response = this.session();
         check(response.statusCode() == 200, "session view is available");
         Object body = Json.read(response.body());
         return (Map<String, Object>) ((Map<String, Object>) body).get("timing");
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static long ms(Map<String, Object> timing, String key) {
      Object value = timing.get(key);
      return value instanceof Number number ? number.longValue() : Long.MIN_VALUE;
   }

   private static WebConfig config(long sessionTtl, long idle) {
      return new WebConfig(true, "127.0.0.1", 0, "", sessionTtl, 300_000L, 300_000L, idle);
   }

   private static void timingAfterSignIn() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         Map<String, Object> timing = f.timing();
         check(timing != null, "the session view carries a timing object");
         List<String> keys = new ArrayList<>(List.of("sessionTtlMs", "idleTimeoutMs", "sessionRemainingMs", "idleRemainingMs", "hardRemainingMs"));
         for (String key : keys) {
            Object value = timing.get(key);
            check(value instanceof Number number && number.doubleValue() == Math.rint(number.doubleValue()) && number.longValue() >= 0, key + " is a non-negative integer");
         }
         check(ms(timing, "sessionTtlMs") == 600_000L, "sessionTtlMs is the renewal window");
         check(ms(timing, "idleTimeoutMs") == 900_000L, "idleTimeoutMs is the listener idle window");
         check(ms(timing, "sessionRemainingMs") == 600_000L, "a just-renewed session has its full window left");
         check(ms(timing, "idleRemainingMs") == 900_000L, "the listener idle clock was just refreshed by this request");
         check(ms(timing, "hardRemainingMs") == 8L * 60 * 60 * 1000 - 0L, "the sign-in cap starts at the maximum lifetime");
      }
   }

   private static void timingFollowsClock() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         f.clock[0] += 120_000L;
         Map<String, Object> timing = f.timing();
         check(ms(timing, "sessionRemainingMs") == 600_000L, "an authenticated read renews the session window");
         check(ms(timing, "idleRemainingMs") == 900_000L, "an authenticated read renews the listener idle window");
         check(ms(timing, "hardRemainingMs") == 8L * 60 * 60 * 1000 - 120_000L, "the cap shrinks with elapsed time");
      }
   }

   @SuppressWarnings("unchecked")
   private static Map<String, Object> timingOf(Map<String, Object> body) {
      return (Map<String, Object>) body.get("timing");
   }

   private static void extend() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         Map<String, Object> first = f.extendBody();
         check(ms(first, "addedMs") == 900_000L, "one press adds 15 minutes");
         check(ms(timingOf(first), "sessionRemainingMs") == 1_500_000L && ms(timingOf(first), "idleRemainingMs") == 1_800_000L,
            "to the session (10 -> 25 min) and to the listener's idle shutdown (15 -> 30 min)");
         Map<String, Object> second = f.extendBody();
         check(ms(timingOf(second), "sessionRemainingMs") == 2_400_000L, "a second press adds another 15 minutes");
         Map<String, Object> third = f.extendBody();
         check(ms(timingOf(third), "sessionRemainingMs") == 3_300_000L && ms(timingOf(third), "idleRemainingMs") == 3_600_000L,
            "the listener is held at one hour ahead");
         Map<String, Object> fourth = f.extendBody();
         check(ms(timingOf(fourth), "sessionRemainingMs") == 3_600_000L && ms(fourth, "addedMs") == 300_000L, "the session stops at one hour ahead (only the missing 5 minutes are added)");
         Map<String, Object> fifth = f.extendBody();
         check(ms(fifth, "addedMs") == 0L && ms(timingOf(fifth), "sessionRemainingMs") == 3_600_000L, "at the limit a press adds nothing");

         f.clock[0] += 20 * 60 * 1000L;
         Map<String, Object> read = f.timing();
         check(ms(read, "sessionRemainingMs") == 2_400_000L, "ordinary use never shortens the extended time: it just counts down (" + ms(read, "sessionRemainingMs") + ")");
         f.clock[0] += 35 * 60 * 1000L;
         check(f.session().statusCode() == 200 && ms(f.timing(), "sessionRemainingMs") == 600_000L, "once the extra time is used up, ordinary renewal takes over again");
      }

      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         check(f.server.running(), "(listener running)");
         f.clock[0] += 14 * 60 * 1000L;
         check(!f.server.stopIfIdle(), "(not idle yet)");
         f.clock[0] += 2 * 60 * 1000L;
         check(f.server.stopIfIdle(), "without a press the listener closes after its 15 idle minutes, as before");
      }

      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         f.extendBody();
         f.clock[0] += 16 * 60 * 1000L;
         check(!f.server.stopIfIdle() && f.server.running(), "after a press the listener is still open past its original 15 minutes");
         f.clock[0] += 15 * 60 * 1000L;
         check(f.server.stopIfIdle(), "and closes once the added time has run out too");
      }

      long hard = 20 * 60 * 1000L;
      try (Fixture f = new Fixture(600_000L, hard, config(600_000L, 3_600_000L))) {
         f.login();
         Map<String, Object> capped = f.extendBody();
         check(ms(timingOf(capped), "sessionRemainingMs") == hard && ms(capped, "addedMs") == hard - 600_000L, "the sign-in cap bounds what + can add");
         check(ms(f.extendBody(), "addedMs") == 0L, "and at the cap + adds nothing");
      }

      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         String firstCookie = f.cookie;
         f.extendBody();
         f.login();
         check(ms(f.timing(), "sessionRemainingMs") == 600_000L, "a press changes only the session that pressed it");
         f.cookie = firstCookie;
         check(ms(f.timing(), "sessionRemainingMs") >= 1_500_000L, "(the first session kept its time)");
      }
   }

   private static void extendGuards() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         check(f.extend(true, false).statusCode() == 401, "extend needs a session");
         f.login();
         check(f.extend(false, true).statusCode() == 403, "and the CSRF header: it changes a deadline");
         HttpResponse<String> get = f.client.send(HttpRequest.newBuilder(f.uri("/api/session/extend")).header("Cookie", f.cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
         check(get.statusCode() == 405, "and it is POST only");
         int limited = 0;
         for (int i = 0; i < 40; i++) if (f.extend(true, true).statusCode() == 429) limited++;
         check(limited > 0, "repeated presses are rate limited");
      }
   }

   private static void hardCap() throws Exception {
      long hard = 20 * 60 * 1000L;
      try (Fixture f = new Fixture(600_000L, hard, config(600_000L, 3_600_000L))) {
         f.login();
         // Stay active (a request every five minutes) so only the sign-in cap, not idleness, can end the session.
         for (int i = 0; i < 3; i++) {
            f.clock[0] += 5 * 60 * 1000L;
            if (i < 2) {
               check(f.session().statusCode() == 200, "an active session stays signed in");
            }
         }
         Map<String, Object> timing = f.timing();
         check(ms(timing, "hardRemainingMs") == 5 * 60 * 1000L, "five minutes remain before the cap");
         check(ms(timing, "sessionRemainingMs") == 5 * 60 * 1000L, "renewal never extends the session past the cap");
         check(ms(timing, "sessionRemainingMs") <= ms(timing, "hardRemainingMs"), "the session end never exceeds the cap");
         f.clock[0] += 5 * 60 * 1000L + 1L;
         check(f.session().statusCode() == 401, "the session ends at the cap");
      }
   }

   private static void ttlFromSessions() throws Exception {
      // The sessions object was built with a 10 minute window while the live config says 30 minutes (a reload that
      // changed session-ttl). The page must be told what the sessions actually enforce.
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(1_800_000L, 900_000L))) {
         f.login();
         Map<String, Object> timing = f.timing();
         check(ms(timing, "sessionTtlMs") == 600_000L, "sessionTtlMs follows WebSessions, not the live config");
         check(ms(timing, "sessionRemainingMs") == 600_000L, "sessionRemainingMs follows the real expiry");
      }
   }

   private static void unauthenticated() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 60_000L))) {
         f.login();
         f.clock[0] += 30_000L;
         long before = f.server.idleMillisRemaining();
         f.cookie = null;
         HttpResponse<String> anonymous = f.session();
         check(anonymous.statusCode() == 401, "an unauthenticated session read is refused");
         check(!anonymous.body().contains("timing") && !anonymous.body().contains("RemainingMs"), "the refusal exposes no timing");
         HttpResponse<String> health = f.client.send(HttpRequest.newBuilder(f.uri("/api/health")).GET().build(), HttpResponse.BodyHandlers.ofString());
         check(health.statusCode() == 200 && !health.body().contains("timing") && !health.body().contains("RemainingMs"), "the health endpoint carries no timing");
         check(f.server.idleMillisRemaining() == before, "unauthenticated calls do not refresh the listener idle clock");
      }
   }

   private static void readOnly() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, config(600_000L, 900_000L))) {
         f.login();
         int sessions = f.sessions.sessionCount();
         f.timing();
         f.timing();
         check(f.sessions.sessionCount() == sessions, "reading the timing creates no session");
         check(f.sessions.pairingCount() == 0, "reading the timing creates no pairing token");
      }
   }


   // ---- M15d.3: start failures --------------------------------------------------------------------

   private static WebConfig full(boolean enabled, String bind, int port, String publicUrl, boolean lan, List<String> proxies) {
      return new WebConfig(enabled, bind, port, publicUrl, 600_000L, 300_000L, 300_000L, 900_000L, lan, proxies);
   }

   private static String english(com.bachcter.velocityconduit.i18n.Text text) {
      return text == null ? "" : text.english();
   }

   private static void startFailures() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(false, "127.0.0.1", 0, "", false, List.of()), false)) {
         check(!f.server.start() && english(f.server.lastStartFailure()).contains("editor.web.enabled"), "a switched-off feature says which setting to turn on");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "0.0.0.0", 0, "", false, List.of()), false)) {
         check(!f.server.start() && english(f.server.lastStartFailure()).contains("public-base-url"), "a remote bind without a public URL names public-base-url");
      }
      try (ServerSocket taken = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
           Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", taken.getLocalPort(), "", false, List.of()), false)) {
         check(!f.server.start(), "a port that is already in use does not start");
         String reason = english(f.server.lastStartFailure());
         check(reason.contains("already used by another program") && reason.contains("editor.web.port") && reason.contains(String.valueOf(taken.getLocalPort())), "it says the port is in use and which setting to change");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "203.0.113.77", 38999, "https://editor.example.test", false, List.of()), false)) {
         check(!f.server.start(), "an address that is not this machine's does not start");
         check(english(f.server.lastStartFailure()).contains("editor.web.bind"), "it names editor.web.bind");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", 0, "", false, List.of()), false)) {
         check(f.server.start() && f.server.lastStartFailure() == null, "a good start leaves no failure behind");
         f.server.stop();
         check(f.server.lastStartFailure() == null, "stopping is not a failure");
      }
   }

   // ---- M15d.4: the checklist ---------------------------------------------------------------------

   private static String joined(List<WebServer.Check> rows) {
      StringBuilder out = new StringBuilder();
      for (WebServer.Check row : rows) out.append(row.level()).append(' ').append(row.text().english()).append('\n');
      return out.toString();
   }

   private static void diagnose() throws Exception {
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(false, "127.0.0.1", 0, "", false, List.of()), false)) {
         List<WebServer.Check> rows = f.server.diagnose();
         check(rows.size() == 1 && rows.get(0).level() == WebServer.CheckLevel.FAIL, "a switched-off feature is one failing line");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", 0, "", false, List.of()), false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("reachable only from this machine") && text.contains("not running"), "the default loopback setup is explained");
         check(f.server.start(), "listener starts");
         String running = joined(f.server.diagnose());
         check(running.contains("OK The listener is running") && running.contains("OK The listener answers on 127.0.0.1:"), "a running listener is checked with one request to itself");
         long idleBefore = f.server.idleMillisRemaining();
         f.clock[0] += 5_000L;
         f.server.diagnose();
         check(f.server.idleMillisRemaining() == idleBefore - 5_000L, "the check does not refresh the idle clock");
         String pairing = f.sessions.startPairing(f.editor.id());
         check(!joined(f.server.diagnose()).contains(pairing), "the check never prints a token");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "0.0.0.0", 0, "https://editor.example.test", false, List.of()), false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("is refused") && text.contains("allow-lan-http"), "a wildcard bind with LAN HTTP off explains the Host refusal");
         check(text.contains("Secure") && text.contains("trusted-proxies"), "an https public URL mentions the Secure cookie and trusted proxies");
         check(f.server.diagnose().stream().anyMatch(row -> row.level() == WebServer.CheckLevel.WARN), "an empty trusted-proxies list is a warning");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "0.0.0.0", 0, "https://editor.example.test", true, List.of("10.0.0.2")), false)) {
         String text = joined(f.server.diagnose());
         check(!text.contains("is refused") && !text.contains("trusted-proxies"), "opting in to LAN HTTP and naming the proxy removes those hints");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", 0, "https://editor.example.test", false, List.of()), false)) {
         check(joined(f.server.diagnose()).contains("reverse proxy on this machine"), "a loopback bind with a public URL is explained as proxy-only");
      }
      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "0.0.0.0", 0, "", false, List.of()), false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("FAIL The listener will not start") && text.contains("public-base-url"), "a refused configuration is a failing line that names the setting");
      }
   }

   // ---- M15d.3-5: the command ---------------------------------------------------------------------

   private static class FakeSource implements CommandSource {
      private final Set<String> permissions;
      final List<Component> messages = new ArrayList<>();

      FakeSource(String... permissions) {
         this.permissions = Set.of(permissions);
      }

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.fromBoolean(this.permissions.contains(permission));
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      String plain() {
         StringBuilder out = new StringBuilder();
         for (Component message : this.messages) out.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         return out.toString();
      }

      boolean click(ClickEvent.Action action) {
         for (Component message : this.messages) {
            if (hasClick(message, action)) return true;
         }
         return false;
      }

      private static boolean hasClick(Component component, ClickEvent.Action action) {
         ClickEvent click = component.clickEvent();
         if (click != null && click.action() == action) return true;
         for (Component child : component.children()) if (hasClick(child, action)) return true;
         return false;
      }
   }

   private static final class FakeConsole extends FakeSource implements ConsoleCommandSource {
      FakeConsole(String... permissions) {
         super(permissions);
      }
   }

   private static int run(CommandDispatcher<CommandSource> dispatcher, FakeSource source, String command) {
      try {
         return dispatcher.execute(command, source);
      } catch (Exception e) {
         return -1;
      }
   }

   private static CommandDispatcher<CommandSource> dispatcher(WebServer server) {
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(new WebCommand(server).build());
      return dispatcher;
   }

   private static void commands() throws Exception {
      try (ServerSocket taken = new ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"));
           Fixture busy = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", taken.getLocalPort(), "", false, List.of()), false)) {
         CommandDispatcher<CommandSource> d = dispatcher(busy.server);
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor start") == 0, "starting on a busy port reports failure");
         check(admin.plain().contains("could not start") && admin.plain().contains("already used by another program") && admin.plain().contains("editor.web.port"),
            "the reply names the cause and the setting, not a generic line");
      }

      try (Fixture f = new Fixture(600_000L, 8L * 60 * 60 * 1000, full(true, "127.0.0.1", 0, "", false, List.of()), false)) {
         CommandDispatcher<CommandSource> d = dispatcher(f.server);
         FakeSource player = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, player, "weditor start") == 1, "an editor can start the web editor");
         String out = player.plain();
         check(out.contains("[Copy link]") && player.click(ClickEvent.Action.COPY_TO_CLIPBOARD) && player.click(ClickEvent.Action.OPEN_URL), "a player gets a clickable link and a copy button");
         check(out.contains("works once and expires in 5m 0s") && !out.contains("valid a few minutes"), "the real validity is stated");
         java.util.regex.Matcher link = java.util.regex.Pattern.compile("#pair=([A-Za-z0-9_-]+)").matcher(out);
         String token = link.find() ? link.group(1) : "";

         FakeSource checker = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, checker, "weditor check") == 1 && checker.plain().contains("Web editor connection check") && checker.plain().contains("OK  The web editor is switched on."), "check prints the checklist");
         check(!token.isEmpty() && !checker.plain().contains(token), "the checklist never prints the pairing token");
         FakeSource browseOnly = new FakeSource(EditorPermission.BROWSE);
         check(run(d, browseOnly, "weditor check") == 0 && browseOnly.plain().contains(EditorPermission.EDIT), "check needs the permission to open the listener");

         FakeSource status = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, status, "weditor status") == 1 && status.plain().contains("weditor check") && status.click(ClickEvent.Action.RUN_COMMAND), "status points to the check and gives a player a [Check] button");
         FakeConsole consoleStatus = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, consoleStatus, "weditor status") == 1 && !consoleStatus.click(ClickEvent.Action.RUN_COMMAND), "the console gets no click events");

         FakeConsole console = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, console, "weditor start") == 1 && !console.click(ClickEvent.Action.COPY_TO_CLIPBOARD) && console.plain().contains("#pair="), "the console gets the plain URL and no copy button");
      }
   }

   // ---- fixture plumbing (same shape as M10eCheck) -------------------------------------------------

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (var listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile).sorted().toList()) {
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
}
