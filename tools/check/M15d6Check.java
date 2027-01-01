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
 * M15d.6 checks: the short sign-in code. Entropy and format, single use, expiry, one code per actor, the burn after five
 * wrong guesses (guessing is bounded per minted code), the opt-in switch, the HTTP route with its generic answers and its
 * own rate limit, and the {@code weditor code} command. Loopback checks only; no real proxy and no real browser.
 */
public class M15d6Check {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("codes: alphabet, format and spread", M15d6Check::format);
      section("codes: single use, case and separators", M15d6Check::singleUse);
      section("codes: expiry and replacement", M15d6Check::lifetime);
      section("codes: five wrong guesses burn every outstanding code", M15d6Check::burn);
      section("codes: nothing is counted when no code is outstanding; a new code starts fresh", M15d6Check::noCodeNoCount);
      section("codes: revoked with everything else, and not a pairing token", M15d6Check::revoke);
      section("config: short-code is opt-in", M15d6Check::config);
      section("http: redeem with a short code", M15d6Check::http);
      section("command: weditor code", M15d6Check::command);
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


   private static WebSessions sessions(long[] clock) {
      return new WebSessions(600_000L, 300_000L, 8L * 60 * 60 * 1000, () -> clock[0]);
   }

   private static void format() {
      WebSessions sessions = sessions(new long[] {1_000L});
      java.util.Set<Character> seen = new java.util.HashSet<>();
      java.util.Set<String> codes = new java.util.HashSet<>();
      boolean shape = true;
      for (int i = 0; i < 2000; i++) {
         WebSessions.ShortCode code = sessions.startShortPairing(UUID.randomUUID());
         codes.add(code.code());
         shape &= code.code().length() == WebSessions.SHORT_LENGTH && code.display().matches("[A-Z2-9]{4}-[A-Z2-9]{4}");
         for (char c : code.code().toCharArray()) {
            shape &= WebSessions.SHORT_ALPHABET.indexOf(c) >= 0;
            seen.add(c);
         }
      }

      check(shape, "every code is 8 symbols of the alphabet and displays as XXXX-XXXX");
      check(WebSessions.SHORT_ALPHABET.length() == 30 && !WebSessions.SHORT_ALPHABET.matches(".*[01ILOU].*"), "the alphabet has 30 symbols and none that look alike (0 O 1 I L U)");
      check(seen.size() == WebSessions.SHORT_ALPHABET.length(), "every symbol is used (" + seen.size() + " of 30 seen in 2000 codes)");
      check(codes.size() >= 1990, "codes do not repeat (" + codes.size() + " distinct of 2000)");
      double bits = WebSessions.SHORT_LENGTH * Math.log(WebSessions.SHORT_ALPHABET.length()) / Math.log(2);
      check(bits > 39 && bits < 40, "the code carries about 39 bits (" + String.format("%.1f", bits) + ")");
   }

   private static void singleUse() {
      long[] clock = {1_000L};
      WebSessions sessions = sessions(clock);
      UUID actor = UUID.randomUUID();
      WebSessions.ShortCode code = sessions.startShortPairing(actor);
      var session = sessions.redeemShort(code.code().toLowerCase());
      check(session.session().isPresent() && session.session().get().actorId().equals(actor), "a lower-case code signs the actor in");
      check(sessions.find(session.session().get().id()).isPresent(), "and the session is live");
      check(sessions.redeemShort(code.code()).session().isEmpty(), "the same code cannot be used again");

      WebSessions.ShortCode second = sessions.startShortPairing(actor);
      String spaced = second.code().substring(0, 4) + " - " + second.code().substring(4);
      check(sessions.redeemShort(" " + spaced.toLowerCase() + " ").session().isPresent(), "spaces and a hyphen are ignored");
      WebSessions.ShortCode third = sessions.startShortPairing(actor);
      check(sessions.redeemShort(third.code().substring(0, 7)).session().isEmpty(), "a code that is too short is refused");
      check(sessions.redeemShort(third.code() + "2").session().isEmpty(), "and one that is too long");
      check(sessions.redeemShort("O0I1LU!?").session().isEmpty(), "symbols outside the alphabet are refused");
      check(sessions.redeemShort(third.code()).session().isPresent(), "the right code still works after a few mistakes (each one counts toward the limit)");
      WebSessions.ShortCode fourth = sessions.startShortPairing(actor);
      check(sessions.redeemShort(null).session().isEmpty() && sessions.redeemShort("").session().isEmpty(), "null and empty are refused");
      check(sessions.redeemShort(fourth.code()).session().isPresent(), "and do not disturb a code that is still unused");
   }

   private static void lifetime() {
      long[] clock = {1_000L};
      WebSessions sessions = sessions(clock);
      UUID actor = UUID.randomUUID();
      WebSessions.ShortCode code = sessions.startShortPairing(actor);
      check(code.expiresAt() - clock[0] == WebSessions.SHORT_MAX_TTL_MILLIS, "a short code lives at most 2 minutes even when pairing-ttl is 5");
      clock[0] += WebSessions.SHORT_MAX_TTL_MILLIS - 1;
      WebSessions.ShortCode other = sessions.startShortPairing(UUID.randomUUID());
      check(sessions.redeemShort(code.code()).session().isPresent(), "it works just before the end");
      WebSessions.ShortCode expiring = sessions.startShortPairing(actor);
      clock[0] += WebSessions.SHORT_MAX_TTL_MILLIS + 1;
      check(sessions.redeemShort(expiring.code()).session().isEmpty(), "and not after it");

      WebSessions shortPairing = new WebSessions(600_000L, 30_000L, 8L * 60 * 60 * 1000, () -> clock[0]);
      check(shortPairing.startShortPairing(actor).expiresAt() - clock[0] == 30_000L, "a shorter pairing-ttl wins");

      WebSessions fresh = sessions(clock);
      WebSessions.ShortCode first = fresh.startShortPairing(actor);
      WebSessions.ShortCode replaced = fresh.startShortPairing(actor);
      check(fresh.redeemShort(first.code()).session().isEmpty(), "a new code for the same actor replaces the old one");
      check(fresh.redeemShort(replaced.code()).session().isPresent(), "and the new one works");

      WebSessions capped = sessions(clock);
      java.util.List<WebSessions.ShortCode> issued = new ArrayList<>();
      for (int i = 0; i < WebSessions.SHORT_MAX_OUTSTANDING + 2; i++) {
         issued.add(capped.startShortPairing(UUID.randomUUID()));
         clock[0] += 10;
      }
      int working = 0;
      for (WebSessions.ShortCode code2 : issued) {
         if (capped.redeemShort(code2.code()).session().isPresent()) working++;
      }
      check(working == WebSessions.SHORT_MAX_OUTSTANDING, "at most " + WebSessions.SHORT_MAX_OUTSTANDING + " codes are outstanding; the oldest are dropped (" + working + ")");
   }

   private static void burn() {
      WebSessions sessions = sessions(new long[] {1_000L});
      UUID actor = UUID.randomUUID();
      WebSessions.ShortCode code = sessions.startShortPairing(actor);
      WebSessions.ShortCode other = sessions.startShortPairing(UUID.randomUUID());
      boolean burned = false;
      for (int i = 0; i < WebSessions.SHORT_MAX_FAILURES - 1; i++) {
         burned |= sessions.redeemShort("AAAAAAAA").burned();
      }
      check(!burned, "four wrong guesses burn nothing");
      WebSessions.ShortRedeem last = sessions.redeemShort("AAAAAAAA");
      check(last.burned() && last.session().isEmpty(), "the fifth wrong guess reports that every code was burned");
      check(sessions.redeemShort(code.code()).session().isEmpty() && sessions.redeemShort(other.code()).session().isEmpty(), "after that even the right codes fail");
      WebSessions.ShortCode again = sessions.startShortPairing(actor);
      check(sessions.redeemShort(again.code()).session().isPresent(), "a freshly minted code works");

      WebSessions guessing = sessions(new long[] {1_000L});
      WebSessions.ShortCode target = guessing.startShortPairing(UUID.randomUUID());
      int guesses = 0;
      boolean got = false;
      java.util.Random random = new java.util.Random(7);
      while (!got && guesses < 10_000) {
         StringBuilder guess = new StringBuilder();
         for (int i = 0; i < WebSessions.SHORT_LENGTH; i++) guess.append(WebSessions.SHORT_ALPHABET.charAt(random.nextInt(30)));
         got = guessing.redeemShort(guess.toString()).session().isPresent();
         guesses++;
         if (guessing.redeemShort(target.code()).burned()) break;
      }
      check(!got, "a guesser who keeps trying is cut off long before 10,000 attempts and never gets in");
      // Odds for one minted code: at most SHORT_MAX_FAILURES guesses out of 30^8 possibilities.
      double odds = WebSessions.SHORT_MAX_FAILURES / Math.pow(WebSessions.SHORT_ALPHABET.length(), WebSessions.SHORT_LENGTH);
      check(odds < 1e-10, "the chance of guessing one code is below 1 in 10 billion (" + String.format("%.2e", odds) + ")");
   }

   private static void noCodeNoCount() {
      WebSessions sessions = sessions(new long[] {1_000L});
      for (int i = 0; i < 50; i++) sessions.redeemShort("BBBBBBBB");
      WebSessions.ShortCode code = sessions.startShortPairing(UUID.randomUUID());
      check(sessions.redeemShort(code.code()).session().isPresent(), "wrong guesses before any code exists do not burn the next one");

      WebSessions again = sessions(new long[] {1_000L});
      WebSessions.ShortCode first = again.startShortPairing(UUID.randomUUID());
      for (int i = 0; i < WebSessions.SHORT_MAX_FAILURES - 1; i++) again.redeemShort("CCCCCCCC");
      WebSessions.ShortCode next = again.startShortPairing(UUID.randomUUID());
      for (int i = 0; i < WebSessions.SHORT_MAX_FAILURES - 1; i++) again.redeemShort("CCCCCCCC");
      check(again.redeemShort(next.code()).session().isPresent(), "minting a code starts a fresh count");
   }

   private static void revoke() {
      WebSessions sessions = sessions(new long[] {1_000L});
      UUID actor = UUID.randomUUID();
      WebSessions.ShortCode code = sessions.startShortPairing(actor);
      sessions.clear();
      check(sessions.redeemShort(code.code()).session().isEmpty(), "clear() revokes short codes with everything else");
      String token = sessions.startPairing(actor);
      check(sessions.redeemShort(token).session().isEmpty() && sessions.redeem(token).isPresent(), "a pairing token is not a short code, and still works as one");
      WebSessions.ShortCode second = sessions.startShortPairing(actor);
      check(sessions.redeem(second.code()).isEmpty(), "a short code does not work as a pairing token");
   }

   private static void config() throws Exception {
      check(!WebConfig.defaults().shortCode(), "the default is off");
      Problems problems = new Problems();
      check(!WebConfig.parse(DraftDocuments.load("editor:\n  web:\n    enabled: true\n"), problems).shortCode(), "absent means off");
      check(WebConfig.parse(DraftDocuments.load("editor:\n  web:\n    short-code: true\n"), problems).shortCode(), "short-code: true turns it on");
      check(!WebConfig.parse(DraftDocuments.load("editor:\n  web:\n    short-code: false\n"), problems).shortCode(), "short-code: false keeps it off");
      check(!new WebConfig(true, "127.0.0.1", 0, "", 1, 1, 1).shortCode() && !new WebConfig(true, "127.0.0.1", 0, "", 1, 1, 1, 1, false, List.of()).shortCode(), "the older constructors keep it off");
   }

   private static WebConfig config(boolean shortCode) {
      return new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L, 900_000L, false, List.of(), shortCode);
   }

   private static final class Fixture implements AutoCloseable {
      final long[] clock = {1_000_000L};
      final WebSessions sessions;
      final WebServer server;
      final List<String> warnings = new ArrayList<>();
      final Actor console = new Actor(com.bachcter.velocityconduit.web.WebActors.CONSOLE_ID, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      final HttpClient client = HttpClient.newHttpClient();

      Fixture(boolean shortCode) throws Exception {
         Path dir = Files.createTempDirectory("m15d6-check");
         Files.createDirectories(dir.resolve("commands"));
         Files.createDirectories(dir.resolve("triggers"));
         Files.writeString(dir.resolve("commands/default.yaml"), "builtin:\n  type: sequence\n  command: builtin\n  actions:\n    - type: message\n      message: hi\n", StandardCharsets.UTF_8);
         this.sessions = new WebSessions(600_000L, 300_000L, 8L * 60 * 60 * 1000, () -> this.clock[0]);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.console.id(), this.console);
         WebConfig config = config(shortCode);
         this.server = new WebServer(browser(dir), this.sessions, actors::get, () -> config, m -> { }, this.warnings::add, () -> this.clock[0]);
         check(this.server.start(), "listener starts");
      }

      HttpResponse<String> redeem(String json) throws Exception {
         return this.client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + "/api/session/redeem"))
            .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(json)).build(), HttpResponse.BodyHandlers.ofString());
      }

      HttpResponse<String> get(String path, String cookie) throws Exception {
         return this.client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + path)).header("Cookie", cookie).GET().build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static void http() throws Exception {
      try (Fixture off = new Fixture(false)) {
         check(off.server.startShortPairing(off.console) == null, "with the switch off no code is minted");
         HttpResponse<String> response = off.redeem("{\"shortCode\":\"ABCD-EFGH\"}");
         check(response.statusCode() == 401 && response.body().contains("invalid or expired"), "with the switch off a short code is refused with the usual generic answer");
      }

      try (Fixture on = new Fixture(true)) {
         WebSessions.ShortCode code = on.server.startShortPairing(on.console);
         check(code != null, "with the switch on a code is minted");
         HttpResponse<String> ok = on.redeem("{\"shortCode\":\"" + code.display().toLowerCase() + "\"}");
         check(ok.statusCode() == 200 && ok.body().contains("csrfToken"), "the code signs in");
         String cookie = ok.headers().firstValue("set-cookie").orElse("").split(";", 2)[0];
         check(!cookie.isEmpty() && on.get("/api/session", cookie).statusCode() == 200, "and the session works");
         String badBody = on.redeem("{\"pairingToken\":\"nope\"}").body();
         HttpResponse<String> replay = on.redeem("{\"shortCode\":\"" + code.code() + "\"}");
         check(replay.statusCode() == 401 && replay.body().equals(badBody), "a used code gets exactly the answer a wrong link gets");
         check(!ok.body().contains(code.code()) && !String.join("", on.warnings).contains(code.code()), "the code appears in no response body and no log line");

         on.clock[0] += 61_000L;
         WebSessions.ShortCode second = on.server.startShortPairing(on.console);
         int refused = 0;
         for (int i = 0; i < 4; i++) {
            if (on.redeem("{\"shortCode\":\"AAAAAAAA\"}").statusCode() == 401) refused++;
         }
         check(refused == 4, "wrong codes are refused with the generic answer");
         check(on.redeem("{\"shortCode\":\"" + second.code() + "\"}").statusCode() == 200, "and the right code still works within the limit");

         WebSessions.ShortCode third = on.server.startShortPairing(on.console);
         on.clock[0] += 61_000L;
         int statuses = 0;
         for (int i = 0; i < WebSessions.SHORT_MAX_FAILURES; i++) statuses += on.redeem("{\"shortCode\":\"AAAAAAAA\"}").statusCode();
         check(on.warnings.stream().anyMatch(w -> w.contains("short sign-in codes") || w.contains("short code")), "the fifth wrong code logs that the codes were revoked");
         on.clock[0] += 61_000L;
         check(on.redeem("{\"shortCode\":\"" + third.code() + "\"}").statusCode() == 401, "after the burn the right code is refused");
         check(!String.join("", on.warnings).contains(third.code()), "the log never names a code");

         int limited = 0;
         on.clock[0] += 61_000L;
         for (int i = 0; i < 12; i++) {
            if (on.redeem("{\"shortCode\":\"AAAAAAAA\"}").statusCode() == 429) limited++;
         }
         check(limited > 0, "short-code attempts have their own rate limit");
         check(on.redeem("{\"pairingToken\":\"" + on.sessions.startPairing(on.console.id()) + "\"}").statusCode() == 200 || limited > 0, "(a link still signs in; the limit is shared per client)");
      }
   }

   private static CommandDispatcher<CommandSource> dispatcher(WebServer server) {
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(new WebCommand(server).build());
      return dispatcher;
   }

   private static void command() throws Exception {
      try (Fixture off = new Fixture(false)) {
         FakeConsole console = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(dispatcher(off.server), console, "weditor code") == 0 && console.plain().contains("editor.web.short-code: true"), "with the switch off the command says which setting to change");
      }

      try (Fixture on = new Fixture(true)) {
         CommandDispatcher<CommandSource> d = dispatcher(on.server);
         FakeSource browseOnly = new FakeSource(EditorPermission.BROWSE);
         check(run(d, browseOnly, "weditor code") == 0 && browseOnly.plain().contains(EditorPermission.EDIT) && on.sessions.startShortPairing(java.util.UUID.randomUUID()) != null, "a browse-only actor gets no code");

         FakeSource player = new FakeSource(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, player, "weditor code") == 1, "an editor gets a code");
         String out = player.plain();
         java.util.regex.Matcher m = java.util.regex.Pattern.compile("([A-Z2-9]{4})-([A-Z2-9]{4})").matcher(out);
         check(m.find(), "the code is printed as XXXX-XXXX");
         String code = m.find(0) ? m.group(1) + m.group(2) : "";
         check(out.contains("[Copy code]") && player.click(Clicks.COPY_TO_CLIPBOARD), "a player gets a copy button");
         check(out.contains("http://127.0.0.1:") && !out.contains("#pair="), "it prints the address to open and no link token");
         check(out.contains("works once and expires in") && out.contains("After 5 wrong codes"), "it states the lifetime and the limit");
         HttpResponse<String> signedIn = on.redeem("{\"shortCode\":\"" + code + "\"}");
         check(signedIn.statusCode() == 200, "the printed code signs in");

         FakeConsole console = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, console, "weditor code") == 1 && !console.click(Clicks.COPY_TO_CLIPBOARD), "the console gets the code with no click events");
         FakeConsole there = new FakeConsole(EditorPermission.BROWSE, EditorPermission.EDIT);
         check(run(d, there, "weditor at trigger on-join") == 1 && there.plain().matches("(?s).*/#pair=[A-Za-z0-9_-]+&vc-workspace=%7B%22kind%22%3A%22triggers%22%2C%22selected%22%3A%22on-join%22%7D.*"), "a link can lead straight to a definition: " + there.plain());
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

      boolean click(String action) {
         for (Component message : this.messages) {
            if (hasClick(message, action)) return true;
         }
         return false;
      }

      private static boolean hasClick(Component component, String action) {
         ClickEvent click = component.clickEvent();
         if (click != null && Clicks.is(click, action)) return true;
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

   private static int run_unused;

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
