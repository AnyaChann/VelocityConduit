import com.velocitypowered.api.proxy.Player;
import com.bachcter.velocityconduit.actions.ActionSequence;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.integration.VeloAuthBridge;
import com.bachcter.velocityconduit.state.JsonStateStore;
import com.bachcter.velocityconduit.state.StateStore;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerManager;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;

/**
 * M5 end to end without a proxy: veloauth_auth_success through the real TriggerManager, TriggerFactory and JsonStateStore
 * (the report that waits for the player to reach the server it names, first_join knowledge, conditions, once,
 * chains, the load warning) and the reflection bridge to VeloAuth's event, with stand-in event classes. Driven with
 * the fake players and the virtual clock of {@link M1Runtime}. Runs on Adventure 4.x and 5.x like M1Runtime. Prints one
 * line per failed check, exit code 1 on failure.
 */
public class M5Runtime {
   private static final ChainSettings DEFAULTS = ChainSettings.DEFAULTS;
   private static long wall;
   private static final List<String> storeErrors = new ArrayList<>();
   private static final List<String> managerErrors = new ArrayList<>();
   private static final List<Runnable> storeTasks = new ArrayList<>();
   private static final ActionSequence.Scheduler storeScheduler = (delay, task) -> storeTasks.add(task);
   private static Player steve;
   private static Player alex;

   // Stand-ins for VeloAuth's event: public, so reflection can call them from another package, like the real one.
   public static class FakeEvent {
      private final Player player;
      private final String method;
      private final String server;

      public FakeEvent(Player player, String method, String server) {
         this.player = player;
         this.method = method;
         this.server = server;
      }

      public Player getPlayer() {
         return this.player;
      }

      public String getMethod() {
         return this.method;
      }

      public String getServerName() {
         return this.server;
      }
   }

   /** An older VeloAuth event without getServerName(). */
   public static class NoServerEvent {
      private final Player player;

      public NoServerEvent(Player player) {
         this.player = player;
      }

      public Player getPlayer() {
         return this.player;
      }

      public String getMethod() {
         return "login";
      }
   }

   public static class ThrowingEvent {
      public Player getPlayer() {
         return steve;
      }

      public String getMethod() {
         throw new IllegalStateException("broken getter");
      }
   }

   public static class NoMethodEvent {
      public Player getPlayer() {
         return steve;
      }
   }

   public static class WrongTypeEvent {
      public String getPlayer() {
         return "Steve";
      }

      public String getMethod() {
         return "login";
      }
   }

   public static void main(String[] args) {
      Path directory = null;
      try {
         System.out.println("Adventure on the classpath: " + M1Runtime.jarOf(Component.class));
         M1Runtime.installFakePlugin();
         M1Runtime.online.clear();
         steve = M1Runtime.newPlayer("Steve", id(1));
         alex = M1Runtime.newPlayer("Alex", id(2));
         directory = Files.createTempDirectory("m5runtime");
         Path dir = directory;
         immediate(dir);
         waitsForTheServer(dir);
         arrivalBeforeTheReport(dir);
         otherServerKeepsWaiting(dir);
         droppedWhenThePlayerLeaves(dir);
         droppedAfterThirtySeconds(dir);
         newerReportReplacesOlder(dir);
         conditionsAndOnce(dir);
         chainsAndOtherEvents(dir);
         loadWarning(dir);
         bridge(dir);
         check(managerErrors.isEmpty(), "no unexpected manager errors " + managerErrors);
         check(storeErrors.isEmpty(), "no unexpected store errors " + storeErrors);
      } catch (Throwable t) {
         t.printStackTrace(System.out);
         M1Runtime.failed++;
      } finally {
         deleteRecursively(directory);
      }

      System.out.println("\n" + M1Runtime.passed + " passed, " + M1Runtime.failed + " failed");
      System.exit(M1Runtime.failed == 0 ? 0 : 1);
   }

   private static final String WELCOME = "%player_name% %auth_method% %server_name% first=%first_join% %trigger%";

   // ---------------------------------------------------------------- when it runs

   private static void immediate(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "immediate");
      apply(manager, triggers(block("a", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("lobby");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "LOGIN", null);
      M1Runtime.runClock();
      M1Runtime.expect("no server named: runs at once, method lower-cased, the event name and the current server in the placeholders",
         "t=0 message:Steve login lobby first=false veloauth_auth_success");

      // M17i: one login per visit, so each report below is a new visit
      manager.disconnected(steve);
      start("lobby");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "session", "  ");
      M1Runtime.runClock();
      M1Runtime.expect("a blank server name counts as none", "t=0 message:Steve session lobby first=false veloauth_auth_success");

      manager.disconnected(steve);
      start("lobby");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, null, null);
      M1Runtime.runClock();
      M1Runtime.expect("a missing method is an empty %auth_method%", "t=0 message:Steve  lobby first=false veloauth_auth_success");
      expectErrors("immediate: no problems");
   }

   private static void waitsForTheServer(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "waits");
      apply(manager, triggers(
         block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME)),
         block("switch", "on: server_switch", "actions:", m("switch to %server_name%"))
      ));

      // limbo: the player joined on the auth server, VeloAuth reports before Velocity finished the move to the backend
      start("auth");
      manager.connected(steve, null);
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "register", "survival");
      // no runClock() between the report and the arrival: it would also run the 30 second expiry (see droppedAfterThirtySeconds)
      M1Runtime.expect("the report names a server the player is not on: nothing runs yet");

      M1Runtime.currentServer = "survival";
      manager.connected(steve, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("it runs once the player arrives, after the server_switch triggers, seeing the new server and the first join",
         "t=0 message:switch to survival", "t=0 message:Steve register survival first=true veloauth_auth_success");

      M1Runtime.reset(true);
      M1Runtime.currentServer = "survival";
      manager.connected(steve, "survival");
      M1Runtime.runClock();
      M1Runtime.expect("it ran once: later connects do not run it again", "t=0 message:switch to survival");

      start("auth");
      manager.authenticated(alex, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "totp", "Survival");
      M1Runtime.currentServer = "survival";
      manager.connected(alex, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("the server name is compared ignoring case", "t=0 message:switch to survival", "t=0 message:Alex totp survival first=false veloauth_auth_success");
      expectErrors("waiting: no problems");
   }

   private static void arrivalBeforeTheReport(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "before");
      apply(manager, triggers(block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("survival");
      manager.connected(steve, null);
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "session", "survival");
      M1Runtime.runClock();
      M1Runtime.expect("the player is already on the named server (in-place mode): runs at once, first join known from the connect",
         "t=0 message:Steve session survival first=true veloauth_auth_success");

      manager.connected(steve, "survival");
      M1Runtime.runClock();
      M1Runtime.expect("and nothing is left waiting", "t=0 message:Steve session survival first=true veloauth_auth_success");
      expectErrors("arrival first: no problems");
   }

   private static void otherServerKeepsWaiting(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "other");
      apply(manager, triggers(block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("auth");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", "survival");
      M1Runtime.currentServer = "lobby";
      manager.connected(steve, "auth");
      M1Runtime.expect("arriving on a different server does not run it");

      M1Runtime.currentServer = "survival";
      manager.connected(steve, "lobby");
      M1Runtime.runClock();
      M1Runtime.expect("it runs when the player reaches the server it named", "t=0 message:Steve login survival first=false veloauth_auth_success");
   }

   private static void droppedWhenThePlayerLeaves(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "leaves");
      apply(manager, triggers(block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("auth");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", "survival");
      manager.disconnected(steve);
      M1Runtime.currentServer = "survival";
      manager.connected(steve, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("a report is dropped when its player disconnects (a new connection needs a new report)");
   }

   private static void droppedAfterThirtySeconds(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "expires");
      apply(manager, triggers(block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("auth");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", "survival");
      M1Runtime.runClock();
      check(M1Runtime.now >= 30_000L, "the clock reached the 30 second expiry (now=" + M1Runtime.now + ")");
      M1Runtime.currentServer = "survival";
      manager.connected(steve, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("a report whose player never arrived is dropped after 30 seconds, not run much later by chance");
   }

   private static void newerReportReplacesOlder(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "replaces");
      apply(manager, triggers(block("welcome", "on: veloauth_auth_success", "actions:", m(WELCOME))));

      start("auth");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", "survival");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "totp", "survival");
      M1Runtime.currentServer = "survival";
      manager.connected(steve, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("two reports before the arrival: only the newer one runs, once", "t=0 message:Steve totp survival first=false veloauth_auth_success");
   }
   // ---------------------------------------------------------------- conditions, once, chains, other events

   private static void conditionsAndOnce(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "conditions");
      apply(manager, triggers(
         block("typed", "on: veloauth_auth_success", "conditions:", "  - auth_method: [login, register]", "actions:", m("typed %auth_method%")),
         block("not-session", "on: veloauth_auth_success", "conditions:", "  - not:", "      - auth_method: session", "actions:", m("not-session")),
         block("lobby-only", "on: veloauth_auth_success", "conditions:", "  - server: lobby", "actions:", m("lobby-only")),
         block("one", "on: veloauth_auth_success", "once: true", "actions:", m("once"))
      ));

      start("lobby");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", null);
      M1Runtime.runClock();
      M1Runtime.expect("auth_method, not and server conditions pass for a login on the lobby, and once runs",
         "t=0 message:typed login", "t=0 message:not-session", "t=0 message:lobby-only", "t=0 message:once");

      start("survival");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "session", null);
      M1Runtime.runClock();
      M1Runtime.expect("a session on survival passes none of them, and once is used up");

      start("lobby");
      manager.authenticated(alex, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "register", null);
      M1Runtime.runClock();
      M1Runtime.expect("another player has their own once", "t=0 message:typed register", "t=0 message:not-session", "t=0 message:lobby-only", "t=0 message:once");
      expectErrors("conditions: no problems");
   }

   private static void chainsAndOtherEvents(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "chains");
      apply(manager, triggers(
         block("a", "on: veloauth_auth_success", "actions:", m("a %auth_method%"), "then: [b]"),
         block("b", "on: chain", "conditions:", "  - auth_method: login", "actions:", m("b %auth_method% %trigger%")),
         block("j", "on: join", "actions:", m("join [%auth_method%]")),
         block("jx", "on: [join, chain]", "conditions:", "  - auth_method: login", "actions:", m("never"))
      ));

      start("lobby");
      manager.authenticated(steve, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "login", null);
      M1Runtime.runClock();
      M1Runtime.expect("a chain started by auth_success inherits the method and the event name", "t=0 message:a login", "t=0 message:b login veloauth_auth_success");

      start("lobby");
      manager.authenticated(alex, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, "session", null);
      M1Runtime.runClock();
      M1Runtime.expect("the called trigger's own condition sees the method: b does not start for a session", "t=0 message:a session");
      managerErrors.clear();

      start("lobby");
      manager.connected(alex, null);
      M1Runtime.runClock();
      M1Runtime.expect("another event has an empty method: %auth_method% is empty and an auth_method condition never passes", "t=0 message:join []");
   }

   private static void loadWarning(Path dir) throws Exception {
      TriggerManager manager = newManager(dir, "warning");
      String yaml = triggers(block("a", "on: veloauth_auth_success", "actions:", m("x")), block("b", "on: join", "actions:", m("y")));
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      List<ConfigManager.Source> sources = List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers")));

      Problems without = new Problems();
      TriggerSet set = manager.parse(sources, without);
      check(set.all().size() == 2 && without.errors() == 0, "a veloauth_auth_success trigger is valid without VeloAuth " + without.entries());
      // VeloAuth's login event belongs to VeloAuth: while VeloAuth is not active the trigger loads, stays editable and
      // warns once; the other login events (the command's, online mode's) need nothing and never warn
      check(without.warnings() == 1, "and loading warns once that VeloAuth is missing " + without.entries());
      for (String state : new String[] {"ABSENT", "INCOMPATIBLE", "FAILED", "DISABLED", "ACTIVE"}) {
         manager.integrations(id -> java.util.Optional.of(new com.bachcter.velocityconduit.integration.IntegrationReport(
            id, "VeloAuth", com.bachcter.velocityconduit.integration.Integration.Kind.PLUGIN, com.bachcter.velocityconduit.integration.IntegrationState.valueOf(state), "", "", 0, "")));
         Problems each = new Problems();
         manager.parse(sources, each);
         check(each.size() == ("ACTIVE".equals(state) ? 0 : 1), "VeloAuth " + state + ": " + ("ACTIVE".equals(state) ? "no warning" : "one warning") + " for veloauth_auth_success " + each.entries());
      }

      String others = triggers(block("a", "on: [external_auth_success, online_mode_auth_success]", "actions:", m("x")));
      YamlDocument otherDocument = YamlDocument.create(new ByteArrayInputStream(others.getBytes(StandardCharsets.UTF_8)));
      Problems none = new Problems();
      manager.integrations(id -> java.util.Optional.empty());
      manager.parse(List.of(new ConfigManager.Source("triggers/other.yml", otherDocument.getSection("triggers"))), none);
      check(none.size() == 0, "the command's and online mode's login events load without any warning whatever VeloAuth's state " + none.entries());

      Problems old = new Problems();
      YamlDocument oldDocument = YamlDocument.create(new ByteArrayInputStream(triggers(block("a", "on: auth_success", "actions:", m("x"))).getBytes(StandardCharsets.UTF_8)));
      manager.parse(List.of(new ConfigManager.Source("triggers/old.yml", oldDocument.getSection("triggers"))), old);
      check(old.errors() == 1 && old.entries().toString().contains("veloauth_auth_success") && old.entries().toString().contains("external_auth_success"),
         "the removed auth_success is an error that names its replacements " + old.entries());
   }

   // ---------------------------------------------------------------- the reflection bridge

   private static void bridge(Path dir) throws Exception {
      List<String> calls = new ArrayList<>();
      List<String> errors = new ArrayList<>();
      VeloAuthBridge.Listener record = (player, method, server) -> calls.add(player.getUsername() + "|" + method + "|" + server);

      VeloAuthBridge full = VeloAuthBridge.create(FakeEvent.class, record, (message, error) -> errors.add(message));
      full.handle(new FakeEvent(steve, "session", "lobby"));
      check(calls.equals(List.of("Steve|session|lobby")), "the bridge reads player, method and server name from the event " + calls);

      calls.clear();
      full.handle("not an event");
      full.handle(null);
      check(calls.isEmpty() && errors.isEmpty(), "anything that is not the event is ignored quietly");

      calls.clear();
      VeloAuthBridge.create(NoServerEvent.class, record, (message, error) -> errors.add(message)).handle(new NoServerEvent(alex));
      check(calls.equals(List.of("Alex|login|null")) && errors.isEmpty(), "an event without getServerName() reports no server " + calls);

      calls.clear();
      VeloAuthBridge throwing = VeloAuthBridge.create(ThrowingEvent.class, record, (message, error) -> errors.add(message + ": " + error));
      throwing.handle(new ThrowingEvent());
      check(calls.isEmpty() && errors.size() == 1 && errors.get(0).contains("broken getter"), "a getter that throws is reported with its own message, not thrown " + errors);

      errors.clear();
      VeloAuthBridge failing = VeloAuthBridge.create(FakeEvent.class, (player, method, server) -> {
         throw new IllegalStateException("listener broke");
      }, (message, error) -> errors.add(message + ": " + error));
      failing.handle(new FakeEvent(steve, "login", null));
      check(errors.size() == 1 && errors.get(0).contains("listener broke"), "a listener that throws is reported, not thrown " + errors);

      expectBad("no getMethod()", NoMethodEvent.class, "getMethod");
      expectBad("getPlayer() that is not a Player", WrongTypeEvent.class, "getPlayer");

      check(VeloAuthBridge.PLUGIN_ID.equals("veloauth") && VeloAuthBridge.EVENT_CLASS.equals("net.rafalohaki.veloauth.api.event.PlayerAuthenticatedEvent"),
         "the plugin id and event class name are the ones VeloAuth uses");

      // the whole way: event -> bridge -> manager -> trigger
      TriggerManager manager = newManager(dir, "bridge");
      apply(manager, triggers(block("a", "on: veloauth_auth_success", "actions:", m(WELCOME))));
      VeloAuthBridge live = VeloAuthBridge.create(FakeEvent.class, (player, method, server) -> manager.authenticated(player, com.bachcter.velocityconduit.triggers.TriggerType.VELOAUTH_AUTH_SUCCESS, method, server), (message, error) -> errors.add(message));
      start("auth");
      live.handle(new FakeEvent(steve, "premium", "lobby"));
      M1Runtime.currentServer = "lobby";
      manager.connected(steve, "auth");
      M1Runtime.runClock();
      M1Runtime.expect("event to trigger: the report waits for the lobby, then the trigger runs", "t=0 message:Steve premium lobby first=false veloauth_auth_success");
   }

   private static void expectBad(String name, Class<?> type, String fragment) {
      try {
         VeloAuthBridge.create(type, (player, method, server) -> {
         }, (message, error) -> {
         });
         check(false, name + ": expected an IllegalArgumentException");
      } catch (IllegalArgumentException e) {
         check(e.getMessage().contains(fragment), name + ": rejected, naming " + fragment + " (" + e.getMessage() + ")");
      }
   }

   // ---------------------------------------------------------------- helpers (as in M4Runtime)

   private static UUID id(long n) {
      return new UUID(0L, n);
   }

   private static TriggerManager newManager(Path dir, String name) {
      wall = 1_000_000L;
      StateStore store = JsonStateStore.open(dir.resolve(name + ".json"), storeScheduler, (message, error) -> storeErrors.add(message), () -> wall);
      return new TriggerManager(store, (message, error) -> managerErrors.add(message));
   }

   private static String m(String text) {
      return "  - type: message\n    message: \"" + text + "\"";
   }

   private static String block(String name, String... lines) {
      StringBuilder yaml = new StringBuilder("  " + name + ":\n");
      for (String line : lines) {
         for (String part : line.split("\n")) {
            yaml.append("    ").append(part).append('\n');
         }
      }

      return yaml.toString();
   }

   private static String triggers(String... blocks) {
      return "triggers:\n" + String.join("", blocks);
   }

   private static void start(String server) {
      M1Runtime.reset(true);
      M1Runtime.currentServer = server;
   }

   private static TriggerSet apply(TriggerManager manager, String yaml) throws Exception {
      YamlDocument document = YamlDocument.create(new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
      Problems problems = new Problems();
      TriggerSet set = TriggerFactory.parse(List.of(new ConfigManager.Source("triggers/test.yml", document.getSection("triggers"))), problems, DEFAULTS);
      if (problems.hasErrors()) {
         throw new IllegalStateException("test triggers have errors: " + problems.entries() + "\n" + yaml);
      }

      manager.apply(set, DEFAULTS);
      return set;
   }

   private static void expectErrors(String name, String... fragments) {
      boolean ok = managerErrors.size() == fragments.length;
      for (int i = 0; ok && i < fragments.length; i++) {
         for (String piece : fragments[i].split("\\|")) {
            ok &= managerErrors.get(i).contains(piece);
         }
      }

      check(ok, name + (ok ? "" : "\n          expected: " + List.of(fragments) + "\n          actual:   " + managerErrors));
      managerErrors.clear();
   }

   private static void check(boolean condition, String name) {
      M1Runtime.check(condition, name);
   }

   private static void deleteRecursively(Path root) {
      if (root == null) {
         return;
      }

      try (Stream<Path> walk = Files.walk(root)) {
         walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
      } catch (Exception ignored) {
      }
   }
}