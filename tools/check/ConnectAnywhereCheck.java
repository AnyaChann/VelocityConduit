import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.WebCommand;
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
import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * Weditor can be reached in the usual hosting setups (feat/connect-anywhere):
 * <ul>
 *   <li>a port forward to another local port (ssh -L 8080:127.0.0.1:38123, docker -p 127.0.0.1:8080:38123): a loopback
 *       Host with any port is served, and its own origin is the only one accepted for signed-in calls;</li>
 *   <li>a trusted LAN or VPN without HTTPS: {@code allow-lan-http} no longer needs a public base URL, accepts only private
 *       addresses and the {@code lan-hosts} names, and prints a reachable address instead of localhost;</li>
 *   <li>a hosting panel: an {@code http://IP:port} public base URL works with {@code allow-insecure-http}, and the
 *       console, the check, the chat and the page say the connection is not encrypted.</li>
 * </ul>
 */
public final class ConnectAnywhereCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("config: which setups start", ConnectAnywhereCheck::refusals);
      section("config: the printed address", ConnectAnywhereCheck::printedAddress);
      section("config: private addresses and the preferred one", ConnectAnywhereCheck::privateAddresses);
      section("config: reading allow-insecure-http and lan-hosts", ConnectAnywhereCheck::parsing);
      section("server: a port forward to another local port", ConnectAnywhereCheck::forwardedPort);
      section("server: lan-hosts names on the LAN path", ConnectAnywhereCheck::lanHosts);
      section("server: a hosting panel's http IP and port", ConnectAnywhereCheck::panel);
      section("check and chat: the hints and the unencrypted warning", ConnectAnywhereCheck::hints);
      section("server: security headers (M27d)", ConnectAnywhereCheck::securityHeaders);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- WebConfig ------------------------------------------------------------------------------------

   private static WebConfig web(String bind, int port, String publicUrl, boolean lan, boolean container, boolean insecure, List<String> lanHosts) {
      return new WebConfig(true, bind, port, publicUrl, 600_000L, 300_000L, 300_000L, 900_000L, lan, List.of(), false, container, insecure, lanHosts);
   }

   private static String refusal(WebConfig config) {
      return config.refusal() == null ? null : config.refusal().english();
   }

   private static void refusals() {
      check(refusal(web("127.0.0.1", 38123, "", false, false, false, List.of())) == null, "loopback starts with nothing else set");
      String noAddress = refusal(web("0.0.0.0", 38123, "", false, false, false, List.of()));
      check(noAddress != null && noAddress.contains("allow-lan-http") && noAddress.contains("allow-insecure-http") && noAddress.contains("https"),
         "a wildcard bind with no way in is refused, and the reason names all three ways: " + noAddress);
      check(refusal(web("0.0.0.0", 38123, "", true, false, false, List.of())) == null, "a trusted LAN/VPN (allow-lan-http) starts without a public URL");
      check(refusal(web("192.168.1.10", 38123, "", true, false, false, List.of())) == null, "so does a bind to this machine's LAN address");
      String http = refusal(web("0.0.0.0", 25570, "http://203.0.113.5:25570", false, false, false, List.of()));
      check(http != null && http.contains("allow-insecure-http"), "an http public URL is refused unless opted into, and says how: " + http);
      check(refusal(web("0.0.0.0", 25570, "http://203.0.113.5:25570", false, false, true, List.of())) == null, "with allow-insecure-http an http public URL starts");
      check(refusal(web("0.0.0.0", 25570, "http://203.0.113.5:25570", false, true, false, List.of())) != null, "inside a container too, an http public URL needs the opt-in");
      check(refusal(web("0.0.0.0", 25570, "http://203.0.113.5:25570", false, true, true, List.of())) == null, "a panel (container) with the opt-in starts");
      check(refusal(web("0.0.0.0", 443, "https://editor.example.test", false, false, false, List.of())) == null, "an https public URL starts as before");
      check(refusal(web("0.0.0.0", 38123, "", false, true, false, List.of())) == null, "bind: auto in a container starts as before");
   }

   private static void printedAddress() {
      check(web("127.0.0.1", 38123, "", false, false, false, List.of()).baseUrl().equals("http://127.0.0.1:38123"), "loopback prints the loopback address");
      check(web("0.0.0.0", 38123, "", true, false, false, List.of("mypc.local", "pc.tailnet.ts.net")).baseUrl().equals("http://mypc.local:38123"),
         "on the LAN path the first lan-hosts name is printed");
      check(web("0.0.0.0", 38123, "", false, true, true, List.of("mypc.local")).baseUrl().equals("http://localhost:38123"),
         "a container never prints a LAN name or its own address (they are not where a browser goes)");
      check(web("0.0.0.0", 38123, "", false, false, false, List.of("mypc.local")).baseUrl().equals("http://localhost:38123"),
         "lan-hosts are not used without allow-lan-http");
      String lan = web("0.0.0.0", 38123, "", true, false, false, List.of()).baseUrl();
      List<String> mine = WebConfig.privateIpv4Addresses();
      String expected = WebConfig.preferredLanAddress(mine);
      check(lan.equals("http://" + (expected == null ? "localhost" : expected) + ":38123"),
         "a wildcard bind on the LAN path prints this machine's preferred private address (" + lan + ", candidates " + mine + ")");
      check(web("0.0.0.0", 25570, "http://203.0.113.5:25570/", false, true, true, List.of()).baseUrl().equals("http://203.0.113.5:25570"), "a public URL wins and loses its slash");
      check(web("::1", 38123, "", false, false, false, List.of()).baseUrl().equals("http://[::1]:38123"), "an IPv6 bind is printed in brackets");

      check(!web("127.0.0.1", 38123, "", false, false, false, List.of()).cleartextRemote(), "loopback is not cleartext to another machine");
      check(!web("0.0.0.0", 443, "https://editor.example.test", false, false, false, List.of()).cleartextRemote(), "https is not cleartext");
      check(web("0.0.0.0", 25570, "http://203.0.113.5:25570", false, true, true, List.of()).cleartextRemote(), "a panel's http address is cleartext");
      check(web("0.0.0.0", 38123, "", true, false, false, List.of("mypc.local")).cleartextRemote(), "a LAN name over http is cleartext");
      check(!web("0.0.0.0", 38123, "", false, true, false, List.of()).cleartextRemote(), "a container's printed localhost is not");
   }

   private static void privateAddresses() throws Exception {
      for (String address : List.of("192.168.1.10", "10.1.2.3", "172.16.0.1", "172.31.255.1", "100.64.0.1", "100.127.255.1", "169.254.10.1")) {
         check(WebConfig.isPrivateIpv4(InetAddress.getByName(address)), address + " is private");
      }
      for (String address : List.of("8.8.8.8", "203.0.113.5", "100.128.0.1", "172.32.0.1", "127.0.0.1", "0.0.0.0", "::1")) {
         check(!WebConfig.isPrivateIpv4(InetAddress.getByName(address)), address + " is not accepted on the LAN path");
      }
      check("192.168.1.10".equals(WebConfig.preferredLanAddress(List.of("172.17.0.1", "100.101.2.3", "192.168.1.10", "10.0.0.5"))), "a home network beats a container bridge and a VPN");
      check("10.0.0.5".equals(WebConfig.preferredLanAddress(List.of("172.17.0.1", "100.101.2.3", "10.0.0.5"))), "then 10.x");
      check("172.17.0.1".equals(WebConfig.preferredLanAddress(List.of("100.101.2.3", "172.17.0.1"))), "then 172.16-31.x");
      check("100.101.2.3".equals(WebConfig.preferredLanAddress(List.of("169.254.1.1", "100.101.2.3"))), "then a VPN, then link-local");
      check(WebConfig.preferredLanAddress(List.of()) == null, "none when there is none");
      check(WebConfig.privateIpv4Addresses().stream().allMatch(a -> {
         try { return WebConfig.isPrivateIpv4(InetAddress.getByName(a)); } catch (Exception e) { return false; }
      }), "this machine's listed addresses are all private");
   }

   private static void parsing() throws Exception {
      Problems problems = new Problems();
      Section root = DraftDocuments.load(("""
         editor:
           web:
             enabled: true
             bind: 0.0.0.0
             allow-lan-http: true
             allow-insecure-http: true
             lan-hosts: [MyPC.local, "http://x.example", "pc:8080", ok-name, "", mypc.local, -bad]
         """).getBytes(StandardCharsets.UTF_8));
      WebConfig config = WebConfig.parse(root, problems);
      check(config.allowInsecureHttp(), "allow-insecure-http is read");
      check(config.lanHosts().equals(List.of("mypc.local", "ok-name")), "lan-hosts keeps valid names, lower-cased, once: " + config.lanHosts());
      check(problems.entries().size() == 3, "each bad name is a warning: " + problems.entries());
      check(problems.entries().toString().contains("without http:// or a port"), "the warning says what a name looks like");

      Problems scalar = new Problems();
      WebConfig notList = WebConfig.parse(DraftDocuments.load("editor:\n  web:\n    lan-hosts: mypc.local\n".getBytes(StandardCharsets.UTF_8)), scalar);
      check(notList.lanHosts().isEmpty() && scalar.entries().toString().contains("list of host names"), "a non-list lan-hosts is ignored with a warning");

      WebConfig defaults = WebConfig.parse(DraftDocuments.load("editor:\n  web:\n    enabled: true\n".getBytes(StandardCharsets.UTF_8)), new Problems());
      check(!defaults.allowInsecureHttp() && defaults.lanHosts().isEmpty(), "both are off by default");

      String shipped = new String(Files.readAllBytes(Path.of("src/main/resources/config.yaml")), StandardCharsets.UTF_8);
      WebConfig template = WebConfig.parse(DraftDocuments.load(shipped.getBytes(StandardCharsets.UTF_8)), new Problems());
      check(shipped.contains("allow-insecure-http: false") && shipped.contains("lan-hosts: []") && !template.allowInsecureHttp() && template.lanHosts().isEmpty(),
         "the shipped config.yaml documents both, switched off");
   }

   // ---- the listener ---------------------------------------------------------------------------------

   private static void forwardedPort() throws Exception {
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "", false, false, false, List.of()))) {
         for (String host : List.of("localhost:8080", "127.0.0.1:8080", "[::1]:8080", "LOCALHOST:18123", "127.0.0.2:8080")) {
            check(f.raw("GET /api/health", host, Map.of(), null).startsWith("HTTP/1.1 200"), "Host " + host + " (a forwarded port) is served");
         }
         for (String host : List.of("evil.example:8080", "localhost", "127.0.0.1", "localhost:0", "localhost:99999", "localhost.evil.example:8080", "127.0.0.1.evil.example:8080", "[::1]")) {
            check(f.raw("GET /api/health", host, Map.of(), null).startsWith("HTTP/1.1 400"), "Host " + host + " is still refused");
         }

         String token = f.sessions.startPairing(f.editor.id());
         String redeem = f.raw("POST /api/session/redeem", "localhost:8080",
            Map.of("Origin", "http://localhost:8080", "Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         check(redeem.startsWith("HTTP/1.1 200"), "a link opened through the forward signs in");
         String cookie = header(redeem, "Set-Cookie");
         check(cookie != null && !cookie.contains("Secure"), "the cookie is not Secure on plain-http loopback (it would be dropped)");
         String session = cookie == null ? "" : cookie.split(";", 2)[0];
         String csrf = field(redeem, "csrfToken");

         check(f.raw("GET /api/session", "localhost:8080", Map.of("Cookie", session, "Origin", "http://localhost:8080"), null).startsWith("HTTP/1.1 200"),
            "a signed-in call from the forwarded page's own origin is served");
         check(f.raw("GET /api/session", "localhost:8080", Map.of("Cookie", session, "Origin", "http://localhost:3000"), null).startsWith("HTTP/1.1 403"),
            "another page on this machine (another port) is refused");
         check(f.raw("GET /api/session", "localhost:8080", Map.of("Cookie", session, "Origin", "http://evil.example:8080"), null).startsWith("HTTP/1.1 403"),
            "a foreign origin is refused");
         check(f.raw("POST /api/session/extend", "localhost:8080", Map.of("Cookie", session, "Origin", "http://localhost:3000", "X-CSRF-Token", csrf == null ? "" : csrf,
            "Content-Type", "application/json"), "{}").startsWith("HTTP/1.1 403"), "a state-changing call from another local port is refused even with the token");
         check(f.raw("POST /api/session/extend", "localhost:8080", Map.of("Cookie", session, "Origin", "http://localhost:8080", "X-CSRF-Token", csrf == null ? "" : csrf,
            "Content-Type", "application/json"), "{}").startsWith("HTTP/1.1 200"), "and accepted from the forwarded page itself");
      }
   }

   private static void lanHosts() throws Exception {
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "", true, false, false, List.of("mypc.local")))) {
         int port = f.server.port();
         check(f.raw("GET /api/health", "mypc.local:" + port, Map.of(), null).startsWith("HTTP/1.1 200"), "a lan-hosts name is served");
         check(f.raw("GET /api/health", "other.local:" + port, Map.of(), null).startsWith("HTTP/1.1 400"), "an unlisted name is refused");
         String token = f.sessions.startPairing(f.editor.id());
         String redeem = f.raw("POST /api/session/redeem", "mypc.local:" + port,
            Map.of("Origin", "http://mypc.local:" + port, "Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         check(redeem.startsWith("HTTP/1.1 200"), "a link opened at the name signs in");
         String session = String.valueOf(header(redeem, "Set-Cookie")).split(";", 2)[0];
         check(f.raw("GET /api/session", "mypc.local:" + port, Map.of("Cookie", session, "Origin", "http://mypc.local:" + port), null).startsWith("HTTP/1.1 200"),
            "and its origin is accepted");
         for (String address : WebConfig.privateIpv4Addresses()) {
            check(f.raw("GET /api/health", address + ":" + port, Map.of(), null).startsWith("HTTP/1.1 200"), "this machine's private address " + address + " is served");
         }
      }
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "https://editor.example.test", false, false, false, List.of("mypc.local")))) {
         check(f.raw("GET /api/health", "mypc.local:" + f.server.port(), Map.of(), null).startsWith("HTTP/1.1 400"), "without allow-lan-http a lan-hosts name is refused");
      }
   }

   private static void panel() throws Exception {
      List<String> warnings = new ArrayList<>();
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "http://203.0.113.5:25570", false, true, true, List.of()), warnings)) {
         check(warnings.stream().anyMatch(line -> line.contains("plain http") && line.contains("http://203.0.113.5:25570")),
            "starting it warns in the console that the address is not encrypted: " + warnings);
         check(f.raw("GET /api/health", "203.0.113.5:25570", Map.of(), null).startsWith("HTTP/1.1 200"), "the panel's IP and port are served");
         check(f.raw("GET /api/health", "198.51.100.7:25570", Map.of(), null).startsWith("HTTP/1.1 400"), "another address is refused");
         String token = f.sessions.startPairing(f.editor.id());
         String redeem = f.raw("POST /api/session/redeem", "203.0.113.5:25570",
            Map.of("Origin", "http://203.0.113.5:25570", "Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         check(redeem.startsWith("HTTP/1.1 200"), "the link from the panel signs in");
         String cookie = header(redeem, "Set-Cookie");
         check(cookie != null && !cookie.contains("Secure") && cookie.contains("HttpOnly") && cookie.contains("SameSite=Strict"),
            "the cookie is HttpOnly and SameSite=Strict, and not Secure (it would be dropped on http)");
         String session = String.valueOf(cookie).split(";", 2)[0];
         check(f.raw("GET /api/session", "203.0.113.5:25570", Map.of("Cookie", session, "Origin", "http://203.0.113.5:25570"), null).startsWith("HTTP/1.1 200"),
            "signed-in calls from the panel address work");
         check(f.raw("GET /api/session", "203.0.113.5:25570", Map.of("Cookie", session, "Origin", "http://evil.example"), null).startsWith("HTTP/1.1 403"),
            "a foreign origin is still refused");
      }
      List<String> quiet = new ArrayList<>();
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "", false, false, false, List.of()), quiet)) {
         check(quiet.stream().noneMatch(line -> line.contains("plain http")), "loopback starts without the warning");
      }
   }

   private static void securityHeaders() throws Exception {
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "", false, false, false, List.of()))) {
         String local = f.raw("GET /api/health", "127.0.0.1:" + f.server.port(), Map.of(), null);
         check(String.valueOf(header(local, "Permissions-Policy")).contains("camera=()") && String.valueOf(header(local, "Permissions-Policy")).contains("geolocation=()"),
            "no device or sensor access (Permissions-Policy)");
         check("same-origin".equals(header(local, "Cross-Origin-Opener-Policy")) && "same-origin".equals(header(local, "Cross-Origin-Resource-Policy")),
            "no other site keeps a window handle on Weditor or embeds its answers (COOP, CORP)");
         check(header(local, "Strict-Transport-Security") == null, "no HSTS on a local http address");
      }
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "https://mc.example.com", false, false, false, List.of()))) {
         String viaProxy = f.raw("GET /api/health", "mc.example.com", Map.of(), null);
         check("max-age=31536000".equals(header(viaProxy, "Strict-Transport-Security")), "over the public https address the browser is told to stay on https (HSTS): " + header(viaProxy, "Strict-Transport-Security"));
         String direct = f.raw("GET /api/health", "127.0.0.1:" + f.server.port(), Map.of(), null);
         check(header(direct, "Strict-Transport-Security") == null, "but not on the loopback address of the same listener");
      }
   }

   private static void hints() throws Exception {
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "", false, false, false, List.of()), null, false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("ssh -L") && text.contains("any free local port") && text.contains("allow-lan-http"), "loopback-only explains SSH (any port) and the LAN option");
      }
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "", false, true, false, List.of()), null, false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("hosting panel") && text.contains("allow-insecure-http"), "a container without a public URL gets the hosting panel steps");
      }
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "http://203.0.113.5:25570", false, true, true, List.of()), null, false)) {
         List<WebServer.Check> rows = f.server.diagnose();
         check(rows.stream().anyMatch(row -> row.level() == WebServer.CheckLevel.WARN && row.text().english().contains("plain http on the Internet")),
            "a panel's http address is a warning in the check");
         check(!joined(rows).contains("hosting panel (Pterodactyl"), "and the setup steps are not repeated once it is set");
      }
      try (Fixture f = new Fixture(web("0.0.0.0", 0, "", true, false, false, List.of("mypc.local", "pc.tailnet.ts.net")), null, false)) {
         String text = joined(f.server.diagnose());
         check(text.contains("Also reachable at:") && text.contains("http://pc.tailnet.ts.net:0") && !text.contains("Also reachable at: http://mypc.local"),
            "the LAN path lists the other addresses, not the printed one: " + text);
         check(text.contains("WARN") && text.contains("network you trust"), "and says plain http is for a network you trust");
      }

      try (Fixture f = new Fixture(web("0.0.0.0", 0, "http://203.0.113.5:25570", false, true, true, List.of()), null, false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor start") == 1, "the panel setup starts from the command");
         String out = admin.plain();
         check(out.contains("http://203.0.113.5:25570/#pair=") && out.contains("not encrypted"), "the link is the panel address, with the unencrypted note in chat");
      }
      try (Fixture f = new Fixture(web("127.0.0.1", 0, "", false, false, false, List.of()), null, false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor start") == 1 && !admin.plain().contains("not encrypted"), "loopback shows no such note");
      }
   }

   // ---- plumbing -------------------------------------------------------------------------------------

   private static final class Fixture implements AutoCloseable {
      final WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      final WebServer server;
      final Actor editor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));

      Fixture(WebConfig config) throws Exception {
         this(config, null, true);
      }

      Fixture(WebConfig config, List<String> warnings) throws Exception {
         this(config, warnings, true);
      }

      Fixture(WebConfig config, List<String> warnings, boolean start) throws Exception {
         Path dir = Files.createTempDirectory("connect-check");
         Files.createDirectories(dir.resolve("commands"));
         Files.createDirectories(dir.resolve("triggers"));
         Files.writeString(dir.resolve("commands/default.yaml"), "builtin:\n  type: sequence\n  command: builtin\n  actions:\n    - type: message\n      message: hi\n", StandardCharsets.UTF_8);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.editor.id(), this.editor);
         this.server = new WebServer(browser(dir), this.sessions, actors::get, () -> config, m -> { }, m -> { if (warnings != null) warnings.add(m); });
         if (start && !this.server.start()) {
            throw new IllegalStateException("the listener did not start for " + config);
         }
      }

      /** A raw HTTP/1.1 request over a socket, so the Host and Origin headers are exactly what is sent. */
      String raw(String requestLine, String host, Map<String, String> headers, String body) throws Exception {
         try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", this.server.port()), 5_000);
            socket.setSoTimeout(5_000);
            OutputStream out = socket.getOutputStream();
            String payload = body == null ? "" : body;
            StringBuilder request = new StringBuilder(requestLine + " HTTP/1.1\r\nHost: " + host + "\r\n");
            new LinkedHashMap<>(headers).forEach((name, value) -> request.append(name).append(": ").append(value).append("\r\n"));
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

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static String header(String response, String name) {
      for (String line : response.split("\n")) {
         int colon = line.indexOf(':');
         if (colon > 0 && line.substring(0, colon).equalsIgnoreCase(name)) {
            return line.substring(colon + 1).trim();
         }
      }
      return null;
   }

   private static String field(String response, String key) {
      String needle = "\"" + key + "\":\"";
      int start = response.indexOf(needle);
      return start < 0 ? null : response.substring(start + needle.length(), response.indexOf('"', start + needle.length()));
   }

   private static String joined(List<WebServer.Check> rows) {
      StringBuilder out = new StringBuilder();
      for (WebServer.Check row : rows) out.append(row.level()).append(' ').append(row.text().english()).append('\n');
      return out.toString();
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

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
   }

   private static int run(CommandDispatcher<CommandSource> dispatcher, FakeSource source, String command) {
      try {
         return dispatcher.execute(command, source);
      } catch (Exception e) {
         return -1;
      }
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
}
