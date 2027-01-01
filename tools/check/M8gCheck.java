import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.OperationRegistry;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.LoadReport;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.event.ClickEvent;

/**
 * M8 hardening suite for GitHub issue #7 items 1 and 4.
 *
 * <p>Item 1 ("bind confirmation and cancellation controls to the exact operation"): the tests drive the real
 * Brigadier command tree, capture the clickable components the chat adapter renders, execute the captured
 * {@code /velocityconduit editor confirm <token>} / {@code cancel <token>} commands through a
 * {@link CommandDispatcher}, and check that stale, replayed, foreign and forged callbacks are refused. This exercises
 * the chat-adapter and command path, not only {@code EditorBrowser} method calls.
 *
 * <p>Item 4 ("audit and harden concurrency/session state"): the tests race the operation registry, the atomic
 * {@code DraftSession} save start and the {@code DraftSessionManager} lifecycle from several threads (deterministic
 * barrier races plus stress runs) and assert that no stale or foreign operation can mutate another session.
 *
 * <p>Pure logic, no proxy: the "player" is a dynamic proxy and the "proxy" is a no-op proxy. No action is ever run.
 */
public class M8gCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("confirm/cancel require the rendered operation token (Brigadier/chat adapter)", M8gCheck::tokenRequired);
      section("rendered buttons carry a unique unguessable token", M8gCheck::buttonsAreBound);
      section("a stale confirm cannot save a newer operation", M8gCheck::staleConfirm);
      section("a replayed confirm is a no-op", M8gCheck::replayedConfirm);
      section("the second confirmation is bound to the same operation", M8gCheck::twoStepBinding);
      section("a stale cancel cannot discard a newer draft", M8gCheck::staleCancel);
      section("another admin's token is refused", M8gCheck::foreignToken);
      section("permissions and ownership are re-checked on every callback", M8gCheck::permissionRecheck);
      section("the privileged permission is re-checked on the final confirm", M8gCheck::privilegedRecheck);
      section("registry: revision change, close and replace invalidate the token", M8gCheck::registryInvalidation);
      section("deterministic races: one winner per operation", M8gCheck::deterministicRaces);
      section("a timeout sweep or disconnect never closes an in-flight save", M8gCheck::saveNotSweptOrDisconnected);
      section("stress: session lifecycle under concurrent churn", M8gCheck::stressSessions);
      section("stress: concurrent confirm of one token saves exactly once", M8gCheck::stressConfirm);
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

   // ---- environment -----------------------------------------------------------------------------------

   private record Env(Path dir, EditorService service, EditorBrowser browser, Reloader reloader, Chat chat) {
   }

   /** A reloader whose result the test controls, counting the reloads (one per successful save attempt). */
   private static final class Reloader implements com.bachcter.velocityconduit.editor.ManagedFileWriter.Reloader {
      final AtomicLong calls = new AtomicLong();

      @Override
      public LoadReport reload() {
         this.calls.incrementAndGet();
         return new LoadReport(true, 0, 0, 0, 0, 0, new Problems());
      }
   }

   /** The live Brigadier command tree plus the fake player that receives the rendered components. */
   private static final class Chat {
      final CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      final FakeSource source;

      Chat(EditorBrowser browser, ProxyServer proxy, FakeSource source) {
         this.source = source;
         LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.literal("velocityconduit");
         root.then(new EditorCommand(browser, proxy).build());
         this.dispatcher.register(root);
      }

      void run(String command) throws Exception {
         this.runAs(command, this.source);
      }

      void runAs(String command, FakeSource as) throws Exception {
         as.messages.clear();
         this.dispatcher.execute(command.startsWith("/") ? command.substring(1) : command, as.proxy);
      }
   }

   /** A dynamic-proxy player whose permissions are mutable and whose rendered components are captured. */
   private static final class FakeSource {
      final UUID id;
      final List<Component> messages = new CopyOnWriteArrayList<>();
      final Set<String> permissions = ConcurrentHashMap.newKeySet();
      final CommandSource proxy;

      FakeSource(UUID id, String... permissions) {
         this.id = id;
         this.permissions.addAll(Set.of(permissions));
         this.proxy = (CommandSource)Proxy.newProxyInstance(
            M8gCheck.class.getClassLoader(),
            new Class<?>[]{Player.class},
            (proxy, method, args) -> {
               switch (method.getName()) {
                  case "getUniqueId":
                     return id;
                  case "getUsername":
                     return "admin-" + id.toString().substring(0, 8);
                  case "hasPermission":
                     return this.permissions.contains((String)args[0]);
                  case "getPermissionValue":
                     return this.permissions.contains((String)args[0]) ? Tristate.TRUE : Tristate.UNDEFINED;
                  case "sendMessage":
                     if (args != null && args.length == 1 && args[0] instanceof Component component) {
                        this.messages.add(component);
                     }
                     return null;
                  default:
                     return neutral(method.getReturnType());
               }
            }
         );
      }

      String text() {
         StringBuilder builder = new StringBuilder();
         for (Component message : this.messages) {
            append(message, builder);
            builder.append('\n');
         }

         return builder.toString();
      }

      List<String> clickCommands() {
         List<String> commands = new ArrayList<>();
         for (Component message : this.messages) {
            collectClicks(message, commands);
         }

         return commands;
      }
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m8g-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Reloader reloader = new Reloader();
      EditorService service = new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, reloader);
      EditorBrowser browser = new EditorBrowser(service, () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      });
      FakeSource source = new FakeSource(UUID.randomUUID(), EditorPermission.BROWSE, EditorPermission.EDIT);
      Chat chat = new Chat(browser, newProxy(), source);
      return new Env(dir, service, browser, reloader, chat);
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static ProxyServer newProxy() {
      return (ProxyServer)Proxy.newProxyInstance(
         M8gCheck.class.getClassLoader(), new Class<?>[]{ProxyServer.class}, (proxy, method, args) -> neutral(method.getReturnType())
      );
   }

   // ---- 1. token required -----------------------------------------------------------------------------

   private static void tokenRequired() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String rendered = env.chat().source.text();
      check(rendered.contains("[Save]") && rendered.contains("[Drop]") && rendered.contains("1 change"), "the change waits on the page, to be saved or dropped");
      check(env.reloader().calls.get() == 0, "nothing is written before a confirm");

      // The rendered [Confirm] button carries the token.
      String confirm = firstClick(env.chat(), "confirm");
      check(confirm != null, "a [Confirm] button with a token was rendered");

      env.chat().run("velocityconduit editor confirm");
      check(env.chat().source.text().toLowerCase().contains("needs the token"), "a bare confirm without a token is refused");
      check(Files.readString(managed).contains("enabled: true"), "the file is untouched by the tokenless confirm");
      env.chat().run(confirm);
      check(Files.readString(managed).contains("enabled: false"), "the token-bound confirm saved the change");
   }

   // ---- 2. buttons are bound --------------------------------------------------------------------------

   private static void buttonsAreBound() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String confirmA = firstClick(env.chat(), "confirm");
      String cancelA = firstClick(env.chat(), "cancel");
      check(confirmA != null && confirmA.startsWith("/velocityconduit editor confirm "), "the [Confirm] button runs the confirm route with a token");
      check(cancelA != null && cancelA.startsWith("/velocityconduit editor cancel "), "the [Cancel] button runs the cancel route with a token");
      String tokenA = confirmA.substring(confirmA.lastIndexOf(' ') + 1);
      check(tokenA.matches("[A-Za-z0-9_-]{22}"), "the token is 22 URL-safe Base64 characters (128 random bits), short enough for console");
      check(cancelA.substring(cancelA.lastIndexOf(' ') + 1).matches("[a-f0-9-]{36}"), "cancel carries a token of its draft as well");

      // A second operation gets a different token, so the first is superseded.
      env.chat().run("velocityconduit editor set command greet message bye");
      String confirmB = firstClick(env.chat(), "confirm");
      String tokenB = confirmB.substring(confirmB.lastIndexOf(' ') + 1);
      check(!tokenA.equals(tokenB), "each operation renders a fresh token");
   }

   // ---- 3. stale confirm ------------------------------------------------------------------------------

   private static void staleConfirm() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\nwelcome:\n  type: broadcast\n  command: welcome\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String staleConfirm = firstClick(env.chat(), "confirm");

      // Another change of the same draft makes the button that was shown before it stale.
      env.chat().run("velocityconduit editor set command greet message hello");
      String freshConfirm = firstClick(env.chat(), "confirm");
      check(!staleConfirm.equals(freshConfirm), "the newer operation has a different token");

      env.chat().run(staleConfirm);
      check(env.chat().source.text().toLowerCase().contains("stale"), "a stale confirm is refused");
      check(Files.readString(managed).contains("greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true"), "the stale confirm saved nothing");

      // A change of another definition does not replace what is not saved yet: it is refused, and says what is waiting.
      env.chat().run("velocityconduit editor set command welcome enabled false");
      check(env.chat().source.text().contains("The changes of greet are not saved yet"), "a draft is not lost to another definition: " + env.chat().source.text());

      env.chat().run(firstClick(env.chat(), "confirm"));
      String saved = Files.readString(managed);
      check(saved.contains("message: hello") && saved.contains("enabled: false"), "the current operation's confirm saves");
   }

   // ---- 4. replay -------------------------------------------------------------------------------------

   private static void replayedConfirm() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String confirm = firstClick(env.chat(), "confirm");
      long before = env.reloader().calls.get();
      env.chat().run(confirm);
      long afterFirst = env.reloader().calls.get();
      check(afterFirst == before + 1, "the first confirm saves exactly once");

      env.chat().run(confirm);
      check(env.reloader().calls.get() == afterFirst, "replaying the same token does not save again");
      check(env.chat().source.text().toLowerCase().contains("nothing waiting") || env.chat().source.text().toLowerCase().contains("stale"), "the replay is reported as refused");
   }

   // ---- 5. two-step binding ---------------------------------------------------------------------------

   private static void twoStepBinding() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().source.permissions.add(EditorPermission.PRIVILEGED);
      write(managed, "greet:\n  type: console_command\n  command: /greet\n  enabled: false\n  to-run:\n    1:\n      executes-on: console\n      runs-on: velocity\n      command: say hi\n");
      env.chat().run("velocityconduit editor set command greet enabled true");
      String stepOne = firstClick(env.chat(), "confirm");
      String stepOneToken = stepOne.substring(stepOne.lastIndexOf(' ') + 1);

      env.chat().run(stepOne);
      check(env.chat().source.text().contains("runs commands as the console"), "what runs as the console asks a second time");
      String stepTwo = firstClick(env.chat(), "confirm");
      String stepTwoToken = stepTwo.substring(stepTwo.lastIndexOf(' ') + 1);
      check(!stepOneToken.equals(stepTwoToken), "advancing to step two rotates the token");
      check(Files.readString(managed).contains("enabled: false"), "nothing is saved at step one");

      // Replaying the step-one token must not act as the second confirmation.
      env.chat().run(stepOne);
      check(env.chat().source.text().toLowerCase().contains("stale"), "the step-one token is refused as the step-two confirm");
      check(Files.readString(managed).contains("enabled: false"), "the replayed step-one token did not save");

      env.chat().run(stepTwo);
      check(Files.readString(managed).contains("enabled: true"), "the step-two token saves the change");

      // M44b: a page asks once before it deletes; the same button a second time finds nothing to do.
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");
      env.chat().run("velocityconduit editor delete command greet");
      String asked = click(env.chat(), "confirm");
      check(asked != null && Files.readString(managed).contains("greet:"), "delete asks before it does anything");
      env.chat().run(asked);
      long reloads = env.reloader().calls.get();
      check(!Files.readString(managed).contains("greet:"), "and then deletes");
      env.chat().run(asked);
      check(env.reloader().calls.get() == reloads, "once");
   }

   // ---- 6. stale cancel -------------------------------------------------------------------------------

   private static void staleCancel() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\nwelcome:\n  type: broadcast\n  command: welcome\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String staleCancel = firstClick(env.chat(), "cancel");
      env.chat().run(staleCancel);
      UUID admin = env.chat().source.id;
      check(env.service().sessions().find(admin, DraftTarget.Kind.COMMAND).isEmpty(), "Drop discards the draft");

      env.chat().run("velocityconduit editor set command welcome enabled false");
      String freshCancel = firstClick(env.chat(), "cancel");
      check(!staleCancel.equals(freshCancel), "the newer operation renders a different cancel token");

      env.chat().run(staleCancel);
      check(env.service().sessions().find(admin, DraftTarget.Kind.COMMAND).isPresent(), "the newer draft was left untouched by the stale cancel");
      check(env.chat().source.text().contains("no operation waiting to be cancelled"), "the stale cancel is refused: " + env.chat().source.text());

      env.chat().run(freshCancel);
      check(env.service().sessions().find(admin, DraftTarget.Kind.COMMAND).isEmpty(), "the current cancel discards the draft");
   }

   // ---- 7. foreign token ------------------------------------------------------------------------------

   private static void foreignToken() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String confirm = firstClick(env.chat(), "confirm");

      Actor other = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      FakeSource foreign = new FakeSource(other.id(), EditorPermission.BROWSE, EditorPermission.EDIT);
      env.chat().runAs(confirm, foreign);
      check(foreign.text().toLowerCase().contains("nothing waiting"), "another admin's token finds no operation of their own");
      check(Files.readString(managed).contains("enabled: true"), "the foreign token did not save the first admin's operation");
   }

   // ---- 8. permission re-check ------------------------------------------------------------------------

   private static void permissionRecheck() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String confirm = firstClick(env.chat(), "confirm");

      // The admin loses the edit permission between rendering the button and pressing it.
      env.chat().source.permissions.remove(EditorPermission.EDIT);
      env.chat().run(confirm);
      check(env.chat().source.text().toLowerCase().contains("permission"), "the callback re-checks the edit permission");
      check(Files.readString(managed).contains("enabled: true"), "the permissionless callback did not save");
   }

   // ---- 9. privileged re-check ------------------------------------------------------------------------

   private static void privilegedRecheck() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      // The command itself is a privileged console_command, so any draft on it needs the privileged permission.
      write(
         managed,
         "secret:\n  type: console_command\n  command: /secret\n  enabled: false\n"
            + "  to-run:\n    1:\n      executes-on: console\n      runs-on: velocity\n      command: say hi\n"
      );

      // A privileged definition is switched through a reviewed draft; use the field-edit path to test the
      // permission re-check on the final confirmation.
      env.chat().run("velocityconduit editor set command secret enabled true");
      String stepOne = firstClick(env.chat(), "confirm");
      check(stepOne != null, "the reviewed privileged edit renders its first confirmation");
      if (stepOne == null) return;
      env.chat().run(stepOne);
      String stepTwo = firstClick(env.chat(), "confirm");
      check(stepTwo != null, "the privileged edit renders a final confirmation");
      if (stepTwo == null) return;

      env.chat().run(stepTwo);
      check(env.chat().source.text().toLowerCase().contains("privileged"), "the final confirm re-checks the privileged permission");
      check(Files.readString(managed).contains("enabled: false"), "a privileged draft is not saved without the permission");

      // Granting the permission and redoing the operation lets the save through.
      env.chat().source.permissions.add(EditorPermission.PRIVILEGED);
      env.chat().run("velocityconduit editor set command secret enabled true");
      String stepOneAgain = firstClick(env.chat(), "confirm");
      check(stepOneAgain != null, "the privileged admin gets the first confirmation");
      if (stepOneAgain == null) return;
      env.chat().run(stepOneAgain);
      String stepTwoAgain = firstClick(env.chat(), "confirm");
      check(stepTwoAgain != null, "the privileged admin gets the final confirmation");
      if (stepTwoAgain == null) return;
      env.chat().run(stepTwoAgain);
      check(Files.readString(managed).contains("enabled: true"), "the privileged admin can save the same change");

      // editor disable / enable on a privileged definition: the same reviewed two-step confirmation, both directions.
      for (boolean on : new boolean[] {false, true}) {
         String before = Files.readString(managed);
         env.chat().run("velocityconduit editor " + (on ? "enable" : "disable") + " command secret");
         check(Files.readString(managed).equals(before), "editor " + (on ? "enable" : "disable") + " on console actions writes nothing at once");
         String first = firstClick(env.chat(), "confirm");
         check(first != null, "editor " + (on ? "enable" : "disable") + " on console actions asks for the reviewed confirmation");
         if (first == null) return;
         env.chat().run(first);
         String second = firstClick(env.chat(), "confirm");
         check(second != null, "editor " + (on ? "enable" : "disable") + " on console actions asks for the second confirmation");
         if (second == null) return;
         env.chat().run(second);
         check(Files.readString(managed).contains("enabled: " + on), "confirming editor " + (on ? "enable" : "disable") + " switches it");
      }
   }

   // ---- 10. registry invalidation ---------------------------------------------------------------------

   private static void registryInvalidation() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml"));
      Actor admin = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      // Revision change invalidates the token.
      DraftSession session = env.service().open(admin, target);
      env.service().validate(admin, session);
      OperationRegistry registry = new OperationRegistry();
      OperationRegistry.Pending pending = registry.begin(admin.id(), session, session.newConfirmation(), "disable greet", false);
      session.set("greet.message", "changed", env.service().sessions().now());
      check(registry.confirm(admin.id(), pending.token().value()) instanceof OperationRegistry.Rejected, "a changed draft invalidates the pending token");
      check(registry.size() == 0, "the invalidated pending is discarded");

      // Replacement invalidates the earlier token.
      DraftSession again = env.service().open(admin, target);
      env.service().validate(admin, again);
      OperationRegistry registry2 = new OperationRegistry();
      OperationRegistry.Pending first = registry2.begin(admin.id(), again, again.newConfirmation(), "disable greet", false);
      OperationRegistry.Pending second = registry2.begin(admin.id(), again, again.newConfirmation(), "disable greet", false);
      check(registry2.confirm(admin.id(), first.token().value()) instanceof OperationRegistry.Rejected, "a replaced token is refused");
      check(registry2.confirm(admin.id(), second.token().value()) instanceof OperationRegistry.Confirmed, "the current token confirms");

      // Closing the session invalidates the token.
      DraftSession closing = env.service().open(admin, target);
      env.service().validate(admin, closing);
      OperationRegistry registry3 = new OperationRegistry();
      OperationRegistry.Pending doomed = registry3.begin(admin.id(), closing, closing.newConfirmation(), "disable greet", false);
      closing.close();
      OperationRegistry.Decision decision = registry3.confirm(admin.id(), doomed.token().value());
      check(decision instanceof OperationRegistry.Rejected rejected && rejected.invalidated(), "a closed (expired) draft invalidates the token");
   }

   // ---- 11. deterministic races -----------------------------------------------------------------------

   private static void deterministicRaces() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml"));
      Actor admin = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      // Two confirms of the same token race: exactly one wins.
      DraftSession session = env.service().open(admin, target);
      env.service().validate(admin, session);
      OperationRegistry registry = new OperationRegistry();
      OperationRegistry.Pending pending = registry.begin(admin.id(), session, session.newConfirmation(), "disable greet", false);
      AtomicInteger confirmed = new AtomicInteger();
      CountDownLatch start = new CountDownLatch(1);
      Runnable confirm = () -> {
         try {
            start.await();
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
         }

         if (registry.confirm(admin.id(), pending.token().value()) instanceof OperationRegistry.Confirmed) {
            confirmed.incrementAndGet();
         }
      };
      Thread one = new Thread(confirm);
      Thread two = new Thread(confirm);
      one.start();
      two.start();
      start.countDown();
      one.join();
      two.join();
      check(confirmed.get() == 1, "exactly one concurrent confirm wins the token");

      // Two atomic save starts on the same confirmation: exactly one OK.
      DraftSession second = env.service().open(admin, target);
      env.service().validate(admin, second);
      DraftSession.Confirmation confirmation = second.newConfirmation();
      AtomicInteger starts = new AtomicInteger();
      CountDownLatch start2 = new CountDownLatch(1);
      Runnable save = () -> {
         try {
            start2.await();
         } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
         }

         if (second.beginSave(confirmation, env.service().sessions().now()) == DraftSession.SaveStart.OK) {
            starts.incrementAndGet();
         }
      };
      Thread three = new Thread(save);
      Thread four = new Thread(save);
      three.start();
      four.start();
      start2.countDown();
      three.join();
      four.join();
      check(starts.get() == 1, "exactly one concurrent save start wins the confirmation");

      // Identity-checked discard never removes a newer session.
      DraftSession old = env.service().open(admin, target);
      DraftSession replacement = env.service().open(admin, target);
      check(!env.service().sessions().discard(admin.id(), old), "discard refuses a session that was already replaced");
      check(env.service().sessions().find(admin.id()).orElse(null) == replacement, "the newer session survives the stale discard");
   }

   // ---- 11b. save vs sweep/disconnect -----------------------------------------------------------------

   private static void saveNotSweptOrDisconnected() throws Exception {
      Path dir = Files.createTempDirectory("m8g-race");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      long[] clock = {1_000L};
      com.bachcter.velocityconduit.editor.DraftSessionManager manager = new com.bachcter.velocityconduit.editor.DraftSessionManager(
         60_000L, () -> clock[0]
      );
      UUID admin = UUID.randomUUID();
      DraftSession session = manager.open(admin, target(), sampleDocument(), null);
      session.markValidated(clock[0]);
      check(session.beginSave(session.newConfirmation(), clock[0]) == DraftSession.SaveStart.OK, "the save starts");

      // The clock jumps far past the timeout; the sweeper must leave the SAVING session alone.
      clock[0] += 10L * 60 * 1000;
      manager.sweep(clock[0]);
      check(session.state() == DraftSession.State.SAVING, "an idle sweep does not close an in-flight save");
      check(manager.find(admin).orElse(null) == session, "the saving session is still tracked");

      check(!manager.disconnect(admin), "a disconnect does not close an in-flight save");
      check(session.state() == DraftSession.State.SAVING, "the save survives the disconnect callback");

      // Once the writer finishes, the draft closes cleanly and the next sweep removes it.
      session.close();
      manager.sweep(clock[0]);
      check(manager.size() == 0, "the finished session is swept away");
   }

   // ---- 12. stress: sessions --------------------------------------------------------------------------

   private static void stressSessions() throws Exception {
      Path dir = Files.createTempDirectory("m8g-stress");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      // A long timeout so the stress run exercises the maps without relying on wall-clock expiry.
      DraftSessionManagerHarness harness = new DraftSessionManagerHarness();
      int threads = 8;
      int iterations = 400;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      CountDownLatch start = new CountDownLatch(1);
      AtomicInteger errors = new AtomicInteger();
      List<Thread> workers = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
         Thread worker = new Thread(() -> {
            try {
               start.await();
            } catch (InterruptedException e) {
               Thread.currentThread().interrupt();
               return;
            }

            for (int i = 0; i < iterations; i++) {
               UUID admin = harness.admins.get(i % 16);
               try {
                  switch (i % 5) {
                     case 0 -> harness.manager.open(admin, target(), harness.document(), null);
                     case 1 -> harness.manager.find(admin);
                     case 2 -> harness.manager.touch(admin);
                     case 3 -> harness.manager.disconnect(admin);
                     default -> harness.manager.sweep(harness.manager.now());
                  }
               } catch (Throwable error) {
                  errors.incrementAndGet();
               }
            }
         });
         workers.add(worker);
      }

      for (Thread worker : workers) {
         worker.start();
      }

      start.countDown();
      for (Thread worker : workers) {
         worker.join(TimeUnit.SECONDS.toMillis(30));
      }

      pool.shutdownNow();
      check(errors.get() == 0, "concurrent open/find/touch/disconnect/sweep raise no exceptions");
      check(harness.manager.size() <= 16, "the session map never grows past the number of admins");
      // After every draft is disconnected, nothing is left behind.
      harness.admins.forEach(harness.manager::disconnect);
      check(harness.manager.size() == 0, "all sessions are discarded cleanly");
   }

   private static final class DraftSessionManagerHarness {
      final com.bachcter.velocityconduit.editor.DraftSessionManager manager = new com.bachcter.velocityconduit.editor.DraftSessionManager(
         10L * 60 * 1000, System::currentTimeMillis
      );
      final List<UUID> admins = new ArrayList<>();

      DraftSessionManagerHarness() {
         for (int i = 0; i < 16; i++) {
            this.admins.add(UUID.randomUUID());
         }
      }

      YamlDocument document() {
         return sampleDocument();
      }
   }

   private static YamlDocument sampleDocument() {
      try {
         return DraftDocuments.load("greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n".getBytes(StandardCharsets.UTF_8));
      } catch (Exception e) {
         throw new RuntimeException(e);
      }
   }

   private static DraftTarget target() {
      return new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml"));
   }

   // ---- 13. stress: concurrent confirm -----------------------------------------------------------------

   private static void stressConfirm() throws Exception {
      // Enable/Disable intentionally bypasses Review & Confirm now. Use an explicit field edit here so this check
      // continues to exercise concurrent callbacks for a reviewable, token-bound save.
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      env.chat().run("velocityconduit editor set command greet enabled false");
      String confirm = firstClick(env.chat(), "confirm");

      int threads = 12;
      CountDownLatch start = new CountDownLatch(1);
      CountDownLatch done = new CountDownLatch(threads);
      AtomicInteger errors = new AtomicInteger();
      List<Thread> workers = new ArrayList<>();
      for (int t = 0; t < threads; t++) {
         Thread worker = new Thread(() -> {
            try {
               start.await();
               env.chat().run(confirm);
            } catch (Throwable error) {
               errors.incrementAndGet();
            } finally {
               done.countDown();
            }
         });
         workers.add(worker);
      }

      for (Thread worker : workers) {
         worker.start();
      }

      long before = env.reloader().calls.get();
      start.countDown();
      done.await(30, TimeUnit.SECONDS);
      for (Thread worker : workers) {
         worker.join();
      }

      check(errors.get() == 0, "concurrent confirm callbacks raise no exceptions");
      check(env.reloader().calls.get() - before == 1, "exactly one concurrent confirm saves (" + (env.reloader().calls.get() - before) + " saves)");
      check(Files.readString(managed).contains("enabled: false"), "the single winning save wrote the intended change");
   }

   // ---- helpers ---------------------------------------------------------------------------------------

   /** The first captured click command whose command starts with the editor route plus {@code action}. */
   /** What the first button that does this runs. M44b: a page leads to the confirmation by its Save, which opens the review. */
   private static String firstClick(Chat chat, String action) {
      String shown = click(chat, action);
      if (shown == null && action.equals("confirm") && chat.source.clickCommands().stream().anyMatch(command -> command.startsWith("/velocityconduit editor review "))) {
         try {
            chat.run("velocityconduit editor review");
         } catch (Exception e) {
            throw new IllegalStateException(e);
         }
         return click(chat, action);
      }

      return shown;
   }

   private static String click(Chat chat, String action) {
      String prefix = "/velocityconduit editor " + action + " ";
      for (String command : chat.source.clickCommands()) {
         if (command.startsWith(prefix)) {
            return command;
         }
      }

      return null;
   }

   private static void collectClicks(Component component, List<String> out) {
      ClickEvent click = component.clickEvent();
      if (click != null && Clicks.is(click, Clicks.RUN_COMMAND)) {
         out.add(Clicks.value(click));
      }

      for (Component child : component.children()) {
         collectClicks(child, out);
      }
   }

   private static void append(Component component, StringBuilder builder) {
      if (component instanceof TextComponent text) {
         builder.append(text.content());
      }

      for (Component child : component.children()) {
         append(child, builder);
      }
   }

   private static Object neutral(Class<?> type) {
      if (type == boolean.class) {
         return false;
      } else if (type == int.class) {
         return 0;
      } else if (type == long.class) {
         return 0L;
      } else if (type == double.class) {
         return 0.0;
      } else if (type == float.class) {
         return 0.0F;
      } else if (type == short.class) {
         return (short)0;
      } else if (type == byte.class) {
         return (byte)0;
      } else if (type == char.class) {
         return (char)0;
      } else {
         return type == Optional.class ? Optional.empty() : null;
      }
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      boolean commands = rel.startsWith("commands");
      Section definitions = document.contains(commands ? "commands" : "triggers")
         ? document.getSection(commands ? "commands" : "triggers")
         : document;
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

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static void write(Path file, String text) throws Exception {
      Files.createDirectories(file.getParent());
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }
}
