import com.mojang.brigadier.CommandDispatcher;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftSessionManager;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunContext;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * M9-F2 S3 pure-logic checks: the editor integration of the contextual dry run. No proxy, no Velocity runtime, no
 * action ever executed.
 *
 * <p>Covers the S3 acceptance criteria: the {@code editor dryrun} entry point requires only the existing editor
 * (browse) permission and refuses an actor without it; it reads hypothetical facts from chat and labels them apart
 * from live state; it writes no file, mutates no draft and reads no state; and its output is bounded. The command
 * layer is driven through a real Brigadier dispatcher with a recording {@link CommandSource} and a counting
 * {@link ProxyServer} to prove that a dry run never sends an action's message and never touches the proxy.
 */
public class M9cCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("fact input parses hypothetical context and rejects bad input", M9cCheck::factInput);
      section("the editor dry run needs the browse permission", M9cCheck::requiresBrowse);
      section("no open draft is a clean refusal", M9cCheck::noDraft);
      section("the dry-run view labels facts HYPOTHETICAL and predicts the path", M9cCheck::viewLabelsAndTraces);
      section("the editor dry run writes no file and mutates no draft", M9cCheck::noSideEffects);
      section("the command layer never executes an action (proxy untouched)", M9cCheck::commandNeverExecutes);
      section("missing permission is denied at the command layer", M9cCheck::commandDenied);
      section("the rendered trace is bounded to a line limit", M9cCheck::outputLimit);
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

   // ---- fact input -------------------------------------------------------------------------------------

   private static void factInput() {
      DryRunInput.Result ok = DryRunInput.parse("server Lobby player Admin permission vc.welcome auth code online 7 firstjoin true");
      check(ok.ok(), "a complete fact list parses without problems");
      check("lobby".equals(ok.context().server()), "the server fact is lower-cased");
      check("Admin".equals(ok.context().playerName()), "the player name is kept");
      check(ok.context().hasPermission("vc.welcome"), "the permission fact is recorded");
      check("code".equals(ok.context().authMethod()), "the auth method is recorded");
      check(Integer.valueOf(7).equals(ok.context().onlinePlayers()), "the online count is recorded");
      check(Boolean.TRUE.equals(ok.context().firstJoin()), "the first_join fact is recorded");

      DryRunInput.Result empty = DryRunInput.parse("");
      check(empty.ok() && !empty.context().hasServer() && !empty.context().hasPlayerName(), "empty input leaves every fact absent");

      DryRunInput.Result none = DryRunInput.parse("permission none");
      check(none.ok() && none.context().hasPermissions() && !none.context().hasPermission("vc.x"), "permission none marks the fact as known-to-be-empty");

      // 'chain' is a valid trigger type, so the grammar accepts `event chain`; the trace (not the parser) reports that
      // it is not an event-start. R5: the input must stay accepted here while DryRun marks it NOT_SIMULATED.
      DryRunInput.Result chain = DryRunInput.parse("event chain");
      check(chain.ok() && "chain".equals(chain.context().event()), "event chain is accepted by the fact grammar (reported by the trace, not the parser)");

      check(!DryRunInput.parse("online nope").ok(), "a non-numeric online count is a problem");
      check(!DryRunInput.parse("firstjoin maybe").ok(), "a non-boolean first_join is a problem");
      check(!DryRunInput.parse("weather sunny").ok(), "an unknown fact is a problem");
      check(!DryRunInput.parse("server").ok(), "a fact with no value is a problem");
   }

   // ---- permission / no draft --------------------------------------------------------------------------

   private static void requiresBrowse() throws Exception {
      Path dir = fresh();
      Fixture fixture = fixture(dir, "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n");
      try {
         fixture.browser.dryRun(new Actor(UUID.randomUUID(), Set.of()), DryRunContext.empty());
         check(false, "an actor without the browse permission is refused");
      } catch (EditorService.EditorPermissionException expected) {
         check(expected.getMessage().contains(EditorPermission.BROWSE), "the refusal names the browse permission");
      }
   }

   private static void noDraft() throws Exception {
      Path dir = fresh();
      Fixture fixture = fixture(dir, "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n");
      EditorBrowser.View view = fixture.browser.dryRun(new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE)), DryRunContext.empty());
      check(view instanceof EditorBrowser.Failure, "no open draft yields a Failure view, not a trace");
   }

   // ---- view -------------------------------------------------------------------------------------------

   private static void viewLabelsAndTraces() throws Exception {
      Path dir = fresh();
      Fixture fixture = consoleFixture(dir, triggerText());
      DraftSession session = fixture.open();
      DryRunContext facts = DryRunInput.parse("event join server lobby player Admin permission vc.welcome").context();

      EditorBrowser.View view = fixture.browser.dryRun(fixture.actor, facts);
      check(view instanceof EditorBrowser.DryRunView, "an open draft yields a DryRunView");

      EditorBrowser.DryRunView rendered = (EditorBrowser.DryRunView)view;
      String described = String.join("\n", rendered.context().describe());
      check(described.contains("server: lobby (HYPOTHETICAL)"), "a supplied fact is labelled HYPOTHETICAL");
      check(described.contains("online_players: (absent)"), "an unsupplied fact is shown as absent, never guessed");

      String trace = String.join("\n", rendered.trace().render());
      check(rendered.trace().matched(), "the server=lobby fact makes the root condition PASS");
      check(trace.contains("[WOULD_EXECUTE] 1. message"), "the message action is predicted (would execute)");
      check(trace.contains("[NOT_SIMULATED] 2. player_command (backend)"), "the backend command is not simulated");

      // The same trigger for a different fact fails and traces no action.
      EditorBrowser.DryRunView other = (EditorBrowser.DryRunView)fixture.browser.dryRun(fixture.actor, DryRunInput.parse("event join server survival").context());
      check(other.trace().match() == com.bachcter.velocityconduit.editor.DryRun.State.FAIL, "a wrong fact FAILs the match");
      check(String.join("\n", other.trace().render()).contains("not reached"), "a FAILed match reaches no action");
      session.close();
   }

   // ---- no side effects --------------------------------------------------------------------------------

   private static void noSideEffects() throws Exception {
      Path dir = fresh();
      Path file = dir.resolve("triggers/_editor.yml");
      Fixture fixture = consoleFixture(dir, triggerText());
      DraftSession session = fixture.open();

      byte[] fileBefore = Files.readAllBytes(file);
      int revisionBefore = session.revision();
      DraftSession.State stateBefore = session.state();
      String documentBefore = session.document().dump();

      fixture.browser.dryRun(fixture.actor, DryRunInput.parse("server lobby").context());

      check(java.util.Arrays.equals(fileBefore, Files.readAllBytes(file)), "the managed file is byte-for-byte unchanged");
      check(session.revision() == revisionBefore, "the draft revision is unchanged");
      check(session.state() == stateBefore, "the draft state is unchanged");
      check(session.document().dump().equals(documentBefore), "the draft document is unchanged");
      session.close();
   }

   // ---- command layer ----------------------------------------------------------------------------------

   private static void commandNeverExecutes() throws Exception {
      Path dir = fresh();
      Path file = dir.resolve("triggers/_editor.yml");
      Fixture fixture = consoleFixture(dir, triggerText());
      fixture.open();
      byte[] before = Files.readAllBytes(file);

      CountingProxy proxy = new CountingProxy();
      RecordingSource source = new RecordingSource(Set.of(EditorPermission.BROWSE));
      CommandDispatcher<CommandSource> dispatcher = dispatcher(fixture.browser, proxy.proxy);
      dispatcher.execute("editor dryrun event join server lobby player Admin", source.source());

      String output = source.text();
      check(output.contains("Dry run of 'welcome'"), "the command renders the dry-run header");
      check(output.contains("(HYPOTHETICAL)"), "the rendered facts are labelled hypothetical");
      check(output.contains("trace (predicted, not observed)"), "the trace is rendered apart from live state");
      check(output.contains("[WOULD_EXECUTE] 1. message"), "the predicted message action is shown, not sent");
      check(proxy.calls.get() == 0, "no action touched the proxy (nothing executed)");
      check(java.util.Arrays.equals(before, Files.readAllBytes(file)), "the command wrote no file");
   }

   private static void commandDenied() throws Exception {
      Path dir = fresh();
      Fixture fixture = consoleFixture(dir, triggerText());
      fixture.open();
      RecordingSource source = new RecordingSource(Set.of());
      CommandDispatcher<CommandSource> dispatcher = dispatcher(fixture.browser, new CountingProxy().proxy);
      boolean executed;
      try {
         dispatcher.execute("editor dryrun server lobby", source.source());
         executed = true;
      } catch (com.mojang.brigadier.exceptions.CommandSyntaxException denied) {
         executed = false;
      }

      check(!executed, "a source without the browse permission cannot run the dry-run command");
      check(!source.text().contains("Dry run"), "the denied source receives no trace");
   }

   private static void outputLimit() throws Exception {
      Path dir = fresh();
      StringBuilder text = new StringBuilder("welcome:\n  on: join\n  enabled: true\n  actions:\n");
      for (int i = 0; i < 60; i++) {
         text.append("    - type: message\n      message: line-").append(i).append("\n");
      }

      Fixture fixture = consoleFixture(dir, text.toString());
      fixture.open();
      RecordingSource source = new RecordingSource(Set.of(EditorPermission.BROWSE));
      dispatcher(fixture.browser, new CountingProxy().proxy).execute("editor dryrun event join", source.source());
      check(source.text().contains("..."), "a long trace is elided with an ellipsis");
      check(source.components.size() < 60, "the rendered output stays bounded");
   }

   // ---- harness ----------------------------------------------------------------------------------------

   private static final class Fixture {
      final Path dir;
      final EditorService service;
      final EditorBrowser browser;
      final Actor actor;
      private final DraftTarget target;

      Fixture(Path dir, String text, UUID actorId) throws Exception {
         this.dir = dir;
         this.actor = new Actor(actorId, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
         this.service = new EditorService(dir, () -> new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS),
            new DraftSessionManager(60_000, () -> 1_000L), null);
         this.browser = new EditorBrowser(this.service, () -> null);
         this.target = new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml"));
         Files.writeString(dir.resolve("triggers/_editor.yml"), text, StandardCharsets.UTF_8);
      }

      DraftSession open() throws Exception {
         return this.service.open(this.actor, this.target);
      }
   }

   private static Fixture fixture(Path dir, String text) throws Exception {
      return new Fixture(dir, text, UUID.randomUUID());
   }

   /** A fixture whose draft belongs to the console identity, which is what a non-player command source maps to. */
   private static Fixture consoleFixture(Path dir, String text) throws Exception {
      return new Fixture(dir, text, new UUID(0L, 0L));
   }

   private static String triggerText() {
      return "welcome:\n  on: join\n  enabled: true\n  conditions:\n    - server: lobby\n  actions:\n"
         + "    - type: message\n      message: hi\n"
         + "    - type: player_command\n      command: say hi\n      runs-on: backend\n";
   }

   private static CommandDispatcher<CommandSource> dispatcher(EditorBrowser browser, ProxyServer proxy) {
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(new EditorCommand(browser, proxy).build());
      return dispatcher;
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m9c-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      return dir;
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   /** A {@link CommandSource} proxy that records rendered messages and answers permission checks from a set. */
   private static final class RecordingSource implements InvocationHandler {
      private final Set<String> permissions;
      private final CommandSource proxy;
      final List<Component> components = new ArrayList<>();

      RecordingSource(Set<String> permissions) {
         this.permissions = permissions;
         this.proxy = (CommandSource)Proxy.newProxyInstance(
            CommandSource.class.getClassLoader(), new Class<?>[]{CommandSource.class}, this
         );
      }

      CommandSource source() {
         return this.proxy;
      }

      String text() {
         StringBuilder out = new StringBuilder();
         for (Component component : this.components) {
            out.append(PlainTextComponentSerializer.plainText().serialize(component)).append('\n');
         }

         return out.toString();
      }

      @Override
      public Object invoke(Object proxy, Method method, Object[] args) {
         String name = method.getName();
         if (name.equals("sendMessage") && args != null && args.length >= 1 && args[0] instanceof Component component) {
            this.components.add(component);
            return null;
         }

         if (name.equals("hasPermission") && args != null && args.length == 1) {
            return this.permissions.contains(String.valueOf(args[0]));
         }

         if (name.equals("equals")) {
            return proxy == args[0];
         }

         if (name.equals("hashCode")) {
            return System.identityHashCode(proxy);
         }

         if (name.equals("toString")) {
            return "RecordingSource";
         }

         return defaultFor(method.getReturnType());
      }
   }

   /** A {@link ProxyServer} proxy that counts every call; a dry run must never invoke it. */
   private static final class CountingProxy implements InvocationHandler {
      final AtomicInteger calls = new AtomicInteger();
      final ProxyServer proxy = (ProxyServer)Proxy.newProxyInstance(
         ProxyServer.class.getClassLoader(), new Class<?>[]{ProxyServer.class}, this
      );

      @Override
      public Object invoke(Object proxy, Method method, Object[] args) {
         this.calls.incrementAndGet();
         return defaultFor(method.getReturnType());
      }
   }

   private static Object defaultFor(Class<?> type) {
      if (!type.isPrimitive()) {
         return null;
      }

      if (type == boolean.class) {
         return false;
      }

      if (type == int.class) {
         return 0;
      }

      if (type == long.class) {
         return 0L;
      }

      if (type == double.class) {
         return 0.0d;
      }

      if (type == float.class) {
         return 0.0f;
      }

      if (type == short.class) {
         return (short)0;
      }

      if (type == byte.class) {
         return (byte)0;
      }

      if (type == char.class) {
         return (char)0;
      }

      return null;
   }
}
