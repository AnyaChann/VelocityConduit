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
import com.bachcter.velocityconduit.web.Json;
import com.bachcter.velocityconduit.web.RelayCrypto;
import com.bachcter.velocityconduit.web.RelayTunnel;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M26a: Weditor through a relay channel, with no listener (docs/M26_RELAY_MODE_SCOPE.md). This check plays the browser
 * and the relay in memory: it seals requests with the channel key, hands the frames to {@link RelayTunnel} as the relay
 * would, and opens the answers. It proves that the page and the API answer through the tunnel exactly as on the
 * listener (sign-in, cookie, CSRF), and that a frame which is altered, replayed, reflected or from another channel is
 * dropped without an answer.
 */
public final class RelayTunnelCheck {
   private static int passed;
   private static int failed;
   private static final String RELAY = "https://relay.example.test";

   public static void main(String[] args) throws Exception {
      if (args.length == 2 && args[0].equals("host")) {
         host(args[1]);
         return;
      }
      section("crypto: sealed frames open only with the same key, channel and direction", RelayTunnelCheck::crypto);
      section("config: editor.web.relay", RelayTunnelCheck::config);
      section("tunnel: the page and the API through the channel", RelayTunnelCheck::tunnel);
      section("tunnel: altered, replayed, reflected and foreign frames", RelayTunnelCheck::refusals);
      section("tunnel: a large answer comes in parts", RelayTunnelCheck::parts);
      section("lifecycle: open without a listener, stop closes the channel", RelayTunnelCheck::lifecycle);
      section("command: weditor relay without a relay", RelayTunnelCheck::command);
      section("mode: what /velocityconduit weditor opens", RelayTunnelCheck::mode);
      System.out.println();
      System.out.println("RelayTunnelCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- sections -------------------------------------------------------------------------------------

   private static void crypto() {
      byte[] key = RelayCrypto.newKey();
      RelayCrypto one = new RelayCrypto(key, "chan-a");
      byte[] plain = "hello".getBytes(StandardCharsets.UTF_8);
      byte[] sealed = one.seal(plain, RelayCrypto.TO_HOST);
      check(Arrays.equals(plain, one.open(sealed, 0, sealed.length, RelayCrypto.TO_HOST)), "a frame opens with its key, channel and direction");
      check(one.open(sealed, 0, sealed.length, RelayCrypto.TO_CLIENT) == null, "the other direction does not open it (no reflection)");
      check(new RelayCrypto(key, "chan-b").open(sealed, 0, sealed.length, RelayCrypto.TO_HOST) == null, "another channel does not open it");
      check(new RelayCrypto(RelayCrypto.newKey(), "chan-a").open(sealed, 0, sealed.length, RelayCrypto.TO_HOST) == null, "another key does not open it");
      byte[] altered = sealed.clone();
      altered[altered.length - 1] ^= 1;
      check(one.open(altered, 0, altered.length, RelayCrypto.TO_HOST) == null, "one changed bit and it does not open");
      byte[] again = one.seal(plain, RelayCrypto.TO_HOST);
      check(!Arrays.equals(Arrays.copyOf(sealed, 12), Arrays.copyOf(again, 12)), "every frame has its own IV");
      boolean refused;
      try {
         new RelayCrypto(new byte[16], "x");
         refused = false;
      } catch (IllegalArgumentException e) {
         refused = true;
      }
      check(refused, "a key that is not 32 bytes is refused");
   }

   private static void config() throws Exception {
      check(WebConfig.defaults().relayEnabled(), "relay is on by default");
      check(WebConfig.parse(yaml("editor:\n  web:\n    enabled: true\n"), new Problems()).relayUrl().equals(WebConfig.DEFAULT_RELAY_URL),
         "without a relay section the default relay is used");
      Problems problems = new Problems();
      WebConfig own = WebConfig.parse(yaml("editor:\n  web:\n    relay:\n      url: \"https://relay.example.com/\"\n"), problems);
      check(own.relayUrl().equals("https://relay.example.com") && own.relayConfigured() && problems.entries().isEmpty(),
         "an https relay URL is used, its trailing slash dropped: " + own.relayUrl());
      check(WebConfig.parse(yaml("editor:\n  web:\n    relay:\n      url: \"http://127.0.0.1:8787\"\n"), new Problems()).relayUrl().equals("http://127.0.0.1:8787"),
         "plain http only for a relay on this machine");
      for (String bad : List.of("http://relay.example.com", "https://relay.example.com/path", "https://relay.example.com/?x=1", "relay.example.com")) {
         Problems warned = new Problems();
         WebConfig config = WebConfig.parse(yaml("editor:\n  web:\n    relay:\n      url: \"" + bad + "\"\n"), warned);
         check(config.relayUrl().isEmpty() && !warned.entries().isEmpty() && warned.entries().get(0).toString().contains("editor.web.relay.url"),
            "refused with a warning: " + bad);
      }
      WebConfig off = WebConfig.parse(yaml("editor:\n  web:\n    relay:\n      enabled: false\n      url: \"https://relay.example.com\"\n"), new Problems());
      check(!off.relayEnabled() && !off.relayConfigured(), "relay.enabled: false turns it off");
      Problems notSection = new Problems();
      WebConfig scalar = WebConfig.parse(yaml("editor:\n  web:\n    relay: yes\n"), notSection);
      check(scalar.relayEnabled() && !notSection.entries().isEmpty(), "relay as a plain value warns and keeps the defaults");
   }

   private static void tunnel() throws Exception {
      try (Fixture f = new Fixture()) {
         Response page = f.client.request("GET", "/", null, null);
         check(page.status == 200 && page.header("Content-Type").startsWith("text/html") && page.text().contains("/js/core.js"),
            "GET / answers Weditor's page");
         Response script = f.client.request("GET", "/js/core.js", null, null);
         check(script.status == 200 && script.text().contains("function api("), "a page script comes through the tunnel");
         check(f.client.request("GET", "/api/health", null, null).status == 200, "the health route answers");
         check(f.client.request("GET", "/api/commands", null, null).status == 401, "the API needs a session, as on the listener");

         String link = f.server.startRelayPairing(f.editor);
         check(link.startsWith(RELAY + "/#r=" + f.channel + ".") && link.contains("&pair="), "the link is the relay page with the channel, key and pairing token: " + link.replaceAll("pair=.*", "pair=…"));
         String key = link.substring(link.indexOf('.', link.indexOf("#r=")) + 1, link.indexOf("&pair="));
         check(key.equals(RelayCrypto.base64Url(f.key)), "the key in the link is the channel key");
         String token = link.substring(link.indexOf("&pair=") + 6);

         Response redeemed = f.client.request("POST", "/api/session/redeem", Map.of("Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         check(redeemed.status == 200 && redeemed.header("Set-Cookie").startsWith(WebSessions.COOKIE + "="), "the pairing token signs in through the tunnel and sets the cookie");
         String cookie = redeemed.header("Set-Cookie").split(";")[0];
         String csrf = field(redeemed.text(), "csrfToken");
         Response again = f.client.request("POST", "/api/session/redeem", Map.of("Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         check(again.status == 401, "the pairing token works once");

         Response listing = f.client.request("GET", "/api/commands", Map.of("Cookie", cookie), null);
         check(listing.status == 200 && listing.text().contains("builtin"), "with the cookie the API answers: the commands are listed");
         Response session = f.client.request("GET", "/api/session", Map.of("Cookie", cookie), null);
         check(session.status == 200 && session.text().contains("\"connection\":{\"via\":\"relay\",\"address\":\"" + RELAY + "\"}")
            && session.text().contains("\"signedInAgoMs\":") && session.text().contains("\"maxLifetimeMs\":"),
            "the session says it came through the relay, and when it signed in (the Configs tab's Sign-in section)");
         Response noCsrf = f.client.request("POST", "/api/session/extend", Map.of("Cookie", cookie, "Content-Type", "application/json"), "{}");
         check(noCsrf.status == 403, "a change without the CSRF token is refused, as on the listener");
         Response withCsrf = f.client.request("POST", "/api/session/extend", Map.of("Cookie", cookie, "Content-Type", "application/json", "X-CSRF-Token", csrf), "{}");
         check(withCsrf.status == 200, "with the CSRF token it is accepted");
         Response evilHost = f.client.request("GET", "/api/commands", Map.of("Cookie", cookie, "Host", "evil.example", "Origin", "https://evil.example"), null);
         check(evilHost.status == 200, "Host and Origin do not apply in the tunnel (no socket to rebind, no other page on the channel)");
         check(f.server.running() && !f.server.listening(), "Weditor is open with no listener");
      }
   }

   private static void refusals() throws Exception {
      try (Fixture f = new Fixture()) {
         byte[] frame = f.client.frame("GET", "/api/health", null, null);
         f.tunnel.onFrame(frame);
         check(f.client.next() != null, "a sealed request is answered");
         f.tunnel.onFrame(frame);
         check(f.client.none(), "the same frame again (replay) is dropped");
         byte[] older = f.client.frameWithSeq("GET", "/api/health", 0);
         f.tunnel.onFrame(older);
         check(f.client.none(), "an older seq of the same page load is dropped");
         byte[] altered = f.client.frame("GET", "/api/health", null, null);
         altered[altered.length - 3] ^= 0x10;
         f.tunnel.onFrame(altered);
         check(f.client.none(), "an altered frame is dropped");

         f.tunnel.onFrame(f.client.frame("GET", "/api/health", null, null));
         byte[] answer = f.client.rawNext();
         byte[] reflected = new byte[1 + answer.length];
         reflected[0] = 1;
         System.arraycopy(answer, 0, reflected, 1, answer.length);
         f.tunnel.onFrame(reflected);
         check(f.client.none(), "an answer sent back to the plugin (reflection) is dropped");

         Client stranger = new Client(new RelayCrypto(RelayCrypto.newKey(), f.channel), f.sent);
         f.tunnel.onFrame(stranger.frame("GET", "/api/health", null, null));
         check(f.client.none(), "a frame sealed with another key is dropped");
         f.tunnel.onFrame(new byte[] {2, 0, 0});
         f.tunnel.onFrame(new byte[0]);
         check(f.client.none(), "a control or short frame starts nothing");
         byte[] json = f.client.sealedJson("{\"t\":\"req\",\"id\":1,\"conn\":\"c\",\"seq\":99,\"method\":\"GET\",\"path\":\"//evil.example/x\"}");
         f.tunnel.onFrame(json);
         check(f.client.none(), "a path that is not a local path is dropped");
      }
   }

   private static void parts() throws Exception {
      try (Fixture f = new Fixture()) {
         byte[] body = new byte[600 * 1024 + 7];
         for (int i = 0; i < body.length; i++) body[i] = (byte) (i * 31);
         f.tunnel.respond(f.client.id, 42, 200, Map.of("Content-Type", "application/octet-stream"), body);
         List<Map<?, ?>> parts = new ArrayList<>();
         for (int i = 0; i < 3; i++) parts.add(f.client.message(f.client.rawNext()));
         check(f.client.none(), "a 600 KiB body comes in 3 frames");
         check(parts.get(0).get("status") != null && parts.get(1).get("status") == null, "the status and headers come with the first part");
         check(Boolean.FALSE.equals(parts.get(1).get("last")) && Boolean.TRUE.equals(parts.get(2).get("last")), "the last part says so");
         ByteArrayOutputStream joined = new ByteArrayOutputStream();
         for (Map<?, ?> part : parts) joined.writeBytes(Base64.getDecoder().decode((String) part.get("body")));
         check(Arrays.equals(body, joined.toByteArray()), "the parts join back into the same bytes");
      }
   }

   private static void lifecycle() throws Exception {
      try (Fixture f = new Fixture()) {
         check(f.server.relayOpen() && f.server.running() && !f.server.listening(), "a relay channel opens Weditor without a listener");
         String link = f.server.startRelayPairing(f.editor);
         String token = link.substring(link.indexOf("&pair=") + 6);
         Response redeemed = f.client.request("POST", "/api/session/redeem", Map.of("Content-Type", "application/json"), "{\"pairingToken\":\"" + token + "\"}");
         String cookie = redeemed.header("Set-Cookie").split(";")[0];
         check(f.server.start() && f.server.listening() && f.server.relayOpen(), "the listener can open beside the channel");
         check(f.client.request("GET", "/api/commands", Map.of("Cookie", cookie), null).status == 200, "and the relay session goes on");
         f.server.stop();
         check(!f.server.running() && !f.server.relayOpen() && !f.tunnel.isOpen(), "stop closes the listener and the channel");
         check(f.server.startRelayPairing(f.editor) == null, "no relay link once it is closed");
      }
   }

   private static void command() throws Exception {
      WebConfig noUrl = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 1_800_000L, false, List.of(), false, false, false, List.of(), true, "");
      try (Fixture f = new Fixture(noUrl, false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor relay") == 0 && admin.plain().contains("editor.web.relay.url"), "with no relay URL it says which setting to fill: " + admin.plain().trim());
         check(!f.server.running(), "and nothing is opened");
         FakeSource viewer = new FakeSource(EditorPermission.BROWSE);
         check(run(d, viewer, "weditor relay") == 0 && viewer.plain().contains(EditorPermission.EDIT), "browsing alone may not open it");
      }
      WebConfig off = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 1_800_000L, false, List.of(), false, false, false, List.of(), false, RELAY);
      try (Fixture f = new Fixture(off, false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor relay") == 0 && admin.plain().contains("editor.web.relay.enabled"), "with the relay off it says how to turn it on");
         d.register(new WebCommand(f.server).build());
         FakeSource status = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         run(d, status, "weditor status");
         check(status.plain().contains("listener=off") && status.plain().contains("relay=off"), "status says whether the listener and a relay are open");
      }
   }

   private static WebConfig modeConfig(String relayUrl, String mode) {
      return new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 1_800_000L, false, List.of(), false, false, false, List.of(), true, relayUrl, mode);
   }

   private static void mode() throws Exception {
      check(WebConfig.defaults().mode().equals(WebConfig.MODE_RELAY), "Weditor opens through the relay by default");
      check(WebConfig.parse(yaml("editor:\n  web:\n    mode: local\n"), new Problems()).mode().equals(WebConfig.MODE_LOCAL), "mode: local is read");
      Problems warned = new Problems();
      WebConfig bad = WebConfig.parse(yaml("editor:\n  web:\n    mode: tunnel\n"), warned);
      check(bad.mode().equals(WebConfig.MODE_RELAY) && !warned.entries().isEmpty() && warned.entries().get(0).toString().contains("editor.web.mode"),
         "an unknown mode warns and keeps relay");

      try (Fixture f = new Fixture(modeConfig("", WebConfig.MODE_RELAY), false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor") == 0 && admin.plain().contains("editor.web.relay.url"), "/velocityconduit weditor goes to the relay, and says why it cannot");
         check(admin.plain().contains("/velocityconduit weditor mode local") && !f.server.listening(), "it names the local way and does not open a port on its own");
         FakeSource start = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, start, "weditor start") == 0 && start.plain().contains("editor.web.relay.url"), "weditor start does the same");
         FakeSource local = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, local, "weditor mode local") == 1 && f.server.listening() && local.plain().contains("http://127.0.0.1:"), "weditor mode local opens the listener and gives its link");
         FakeSource show = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, show, "weditor mode") == 1 && show.plain().contains("relay") && show.plain().contains("relay, local"), "weditor mode says which way weditor opens, and the choices");
         FakeSource unknown = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, unknown, "weditor mode tunnel") == 0 && unknown.plain().contains("'tunnel'"), "an unknown mode is named");
         FakeSource status = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         run(d, status, "weditor status");
         check(status.plain().contains("mode=relay") && status.plain().contains("listener=on"), "status shows the mode");
         FakeSource viewer = new FakeSource(EditorPermission.BROWSE);
         check(run(d, viewer, "weditor mode local") == 0 && viewer.plain().contains(EditorPermission.EDIT), "choosing a mode needs the edit permission too");
      }
      try (Fixture f = new Fixture(modeConfig("", WebConfig.MODE_LOCAL), false)) {
         CommandDispatcher<CommandSource> d = new CommandDispatcher<>();
         d.register(new WebCommand(f.server).build());
         FakeSource admin = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, admin, "weditor") == 1 && f.server.listening() && !f.server.relayOpen(), "with mode: local, /velocityconduit weditor opens the listener as before");
         FakeSource relay = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, relay, "weditor relay") == 0 && relay.plain().contains("editor.web.relay.url"), "weditor relay (1.4.0) still goes to the relay");
      }
   }

   /**
    * M26c: a plugin web server with no listener, connected to the relay at {@code relayUrl} over a real WebSocket, for
    * web-relay-acceptance.cjs. Prints {@code LINK <url>} once the channel is open; on a line "link" on stdin it prints a
    * fresh one, on "stop" (or the end of stdin) it stops.
    */
   private static void host(String relayUrl) throws Exception {
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 1_800_000L, false, List.of(), false, false, false, List.of(), true, relayUrl);
      try (Fixture f = new Fixture(config, false)) {
         if (!f.server.startRelay()) {
            System.out.println("FAILED " + f.server.lastStartFailure().english());
            System.exit(1);
         }
         System.out.println("LINK " + f.server.startRelayPairing(f.editor));
         System.out.flush();
         java.io.BufferedReader in = new java.io.BufferedReader(new java.io.InputStreamReader(System.in, StandardCharsets.UTF_8));
         String line;
         while ((line = in.readLine()) != null) {
            if (line.trim().equals("link")) {
               System.out.println("LINK " + f.server.startRelayPairing(f.editor));
               System.out.flush();
            } else if (line.trim().equals("stop")) {
               break;
            }
         }
      }
      System.exit(0);
   }

   // ---- plumbing -------------------------------------------------------------------------------------

   private static final class Fixture implements AutoCloseable {
      final WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      final WebServer server;
      final Actor editor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      final String channel = RelayCrypto.newId(16);
      final byte[] key = RelayCrypto.newKey();
      final LinkedBlockingQueue<byte[]> sent = new LinkedBlockingQueue<>();
      final RelayTunnel tunnel;
      final Client client;

      Fixture() throws Exception {
         this(new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 1_800_000L, false, List.of(), false, false, false, List.of(), true, RELAY), true);
      }

      Fixture(WebConfig config, boolean open) throws Exception {
         Path dir = Files.createTempDirectory("relay-check");
         Files.createDirectories(dir.resolve("commands"));
         Files.createDirectories(dir.resolve("triggers"));
         Files.writeString(dir.resolve("commands/default.yaml"), "builtin:\n  type: sequence\n  command: builtin\n  actions:\n    - type: message\n      message: hi\n", StandardCharsets.UTF_8);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.editor.id(), this.editor);
         this.server = new WebServer(browser(dir), this.sessions, actors::get, () -> config, m -> { }, m -> { });
         this.tunnel = this.server.newRelayTunnel(RELAY, this.channel, RelayCrypto.newId(24), this.key);
         this.client = new Client(new RelayCrypto(this.key, this.channel), this.sent);
         this.client.tunnel = this.tunnel;
         if (open) {
            this.tunnel.openWith(this.sent::add);
            this.server.useRelay(this.tunnel, config);
         }
      }

      @Override
      public void close() {
         this.server.stop();
         this.tunnel.close();
      }
   }

   /** The browser's side of the channel: seals requests, opens answers. */
   private static final class Client {
      final RelayCrypto crypto;
      final LinkedBlockingQueue<byte[]> sent;
      final byte[] id = RelayCrypto.newId(12).substring(0, 16).getBytes(StandardCharsets.US_ASCII);
      final String conn = RelayCrypto.newId(12);
      RelayTunnel tunnel;
      long seq = 1;
      long nextId = 1;

      Client(RelayCrypto crypto, LinkedBlockingQueue<byte[]> sent) {
         this.crypto = crypto;
         this.sent = sent;
      }

      byte[] frame(String method, String path, Map<String, String> headers, String body) {
         return this.frameWithSeq(method, path, this.seq++, headers, body);
      }

      byte[] frameWithSeq(String method, String path, long seq) {
         return this.frameWithSeq(method, path, seq, null, null);
      }

      byte[] frameWithSeq(String method, String path, long seq, Map<String, String> headers, String body) {
         Map<String, Object> request = new LinkedHashMap<>();
         request.put("t", "req");
         request.put("id", this.nextId++);
         request.put("conn", this.conn);
         request.put("seq", seq);
         request.put("method", method);
         request.put("path", path);
         request.put("headers", headers == null ? Map.of() : headers);
         request.put("body", body == null ? "" : Base64.getEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8)));
         return this.sealedJson(Json.write(request));
      }

      byte[] sealedJson(String json) {
         byte[] sealed = this.crypto.seal(json.getBytes(StandardCharsets.UTF_8), RelayCrypto.TO_HOST);
         byte[] frame = new byte[1 + 16 + sealed.length];
         frame[0] = 1;
         System.arraycopy(this.id, 0, frame, 1, 16);
         System.arraycopy(sealed, 0, frame, 17, sealed.length);
         return frame;
      }

      Response request(String method, String path, Map<String, String> headers, String body) throws Exception {
         this.tunnel.onFrame(this.frame(method, path, headers, body));
         Response response = null;
         ByteArrayOutputStream joined = new ByteArrayOutputStream();
         while (true) {
            byte[] raw = this.rawNext();
            if (raw == null) {
               throw new IllegalStateException("no answer to " + method + " " + path);
            }
            Map<?, ?> part = this.message(raw);
            if (response == null) {
               response = new Response(((Number) part.get("status")).intValue(), (Map<?, ?>) part.get("headers"));
            }
            joined.writeBytes(Base64.getDecoder().decode((String) part.get("body")));
            if (Boolean.TRUE.equals(part.get("last"))) {
               response.body = joined.toByteArray();
               return response;
            }
         }
      }

      /** The next frame to this client, without the 16-byte client prefix, or null after 5 s. */
      byte[] rawNext() throws InterruptedException {
         byte[] frame = this.sent.poll(5, TimeUnit.SECONDS);
         if (frame == null) {
            return null;
         }
         if (!Arrays.equals(Arrays.copyOf(frame, 16), this.id)) {
            check(false, "an answer is addressed to the client that asked");
         }
         return Arrays.copyOfRange(frame, 16, frame.length);
      }

      Map<?, ?> message(byte[] payload) {
         byte[] plain = this.crypto.open(payload, 0, payload.length, RelayCrypto.TO_CLIENT);
         return (Map<?, ?>) Json.read(new String(plain, StandardCharsets.UTF_8));
      }

      Object next() throws InterruptedException {
         return this.rawNext();
      }

      /** True when nothing more arrives within half a second. */
      boolean none() throws InterruptedException {
         return this.sent.poll(500, TimeUnit.MILLISECONDS) == null;
      }
   }

   private static final class Response {
      final int status;
      final Map<?, ?> headers;
      byte[] body = new byte[0];

      Response(int status, Map<?, ?> headers) {
         this.status = status;
         this.headers = headers == null ? Map.of() : headers;
      }

      String header(String name) {
         for (Map.Entry<?, ?> entry : this.headers.entrySet()) {
            if (String.valueOf(entry.getKey()).equalsIgnoreCase(name)) {
               Object value = entry.getValue();
               return value instanceof List<?> list ? String.valueOf(list.get(0)) : String.valueOf(value);
            }
         }
         return "";
      }

      String text() {
         return new String(this.body, StandardCharsets.UTF_8);
      }
   }

   private static Section yaml(String text) throws Exception {
      return YamlDocument.create(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)));
   }

   private static String field(String json, String key) {
      String needle = "\"" + key + "\":\"";
      int start = json.indexOf(needle);
      return start < 0 ? null : json.substring(start + needle.length(), json.indexOf('"', start + needle.length()));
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
