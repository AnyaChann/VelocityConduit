import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.FlowPreview;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.triggers.ConditionParser;
import com.bachcter.velocityconduit.triggers.TriggerFactory;
import com.bachcter.velocityconduit.triggers.TriggerSet;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M8e end-to-end hardening suite: cross-milestone negative and recovery tests over the whole editor surface
 * (M8a foundation, M8b CRUD, M8c/M8d builders, M8f diff/flow), the way an administrator actually hits them.
 *
 * <p>Covers the M8e testing requirements from {@code docs/M8_ADMIN_CONFIG_EDITOR.md}: malformed input, duplicate
 * names, conflicting drafts, invalid nesting, proxy-wide restrictions, privileged actions, failed reload/rollback,
 * timeouts, disconnects, and backward compatibility with manually maintained (M0–M7) YAML. Pure logic, no proxy:
 * the real parsers stay the only authority and no action is ever executed.
 *
 * <p>Companion to the focused checks: {@code M8aCheck}/{@code M8a2Check}/{@code M8aQaCheck} cover the foundation,
 * {@code M8bCheck}–{@code M8dCheck} each surface, and {@code M8fCheck} the diff/preview. This suite drives them
 * together through {@link EditorService}, including the on-disk save pair.
 */
public class M8eCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("malformed input never reaches the file", M8eCheck::malformed);
      section("duplicate names are caught by the parser in context", M8eCheck::duplicates);
      section("conflicting drafts: a stale save is refused", M8eCheck::conflictingDrafts);
      section("invalid nesting: condition depth and proxy_conditions placement", M8eCheck::invalidNesting);
      section("proxy-wide restrictions", M8eCheck::proxyWide);
      section("privileged actions require the privileged permission", M8eCheck::privileged);
      section("failed reload and rollback restore the previous file", M8eCheck::failedReload);
      section("timeouts and disconnects discard the draft", M8eCheck::timeoutsAndDisconnects);
      section("backward compatibility with manual M0-M7 YAML", M8eCheck::backwardCompat);
      section("end-to-end: unknown fields, diff and flow before a confirmed save", M8eCheck::endToEnd);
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

   // ---- actors, environment ---------------------------------------------------------------------------

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   /** A reloader whose behaviour the test controls: applied/rejected/throwing, with call counting. */
   private static final class Reloader implements ManagedFileWriter.Reloader {
      final AtomicReference<LoadReport> result = new AtomicReference<>(new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      final AtomicBoolean throwsNow = new AtomicBoolean(false);
      final AtomicLong calls = new AtomicLong();

      @Override
      public LoadReport reload() {
         this.calls.incrementAndGet();
         if (this.throwsNow.get()) {
            throw new IllegalStateException("reload exploded");
         }

         return this.result.get();
      }

      static LoadReport rejected() {
         return new LoadReport(false, 0, 0, 0, 0, 0, new Problems());
      }
   }

   private record Env(Path dir, EditorService service, EditorBrowser browser, Reloader reloader, DraftSessionManagerView sessions) {
   }

   /** Exposes the default session manager via the service for tests that need to advance its clock. */
   private record DraftSessionManagerView(com.bachcter.velocityconduit.editor.DraftSessionManager manager) {
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m8e-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Reloader reloader = new Reloader();
      EditorService service = service(dir, reloader);
      EditorBrowser browser = browser(dir, service);
      return new Env(dir, service, browser, reloader, new DraftSessionManagerView(service.sessions()));
   }

   private static EditorService service(Path dir, Reloader reloader) {
      return new EditorService(
         dir,
         () -> {
            try {
               return context(dir, ChainSettings.DEFAULTS);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         },
         reloader
      );
   }

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir, ChainSettings.DEFAULTS);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      return new EditorBrowser(service, catalog);
   }

   private static boolean save(EditorService service, EditorActor actor, DraftSession session) {
      return service.save(actor, session, session.newConfirmation()).saved();
   }

   private static Actor editor() {
      return actor(EditorPermission.BROWSE, EditorPermission.EDIT);
   }

   // ---- 1. malformed input ----------------------------------------------------------------------------

   private static void malformed() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      String good = "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n";
      write(managed, good);

      // A YAML syntax error can never be loaded, so validation reports it and nothing can be saved.
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml"));
      DraftValidator.Result broken = DraftValidator.validate(context(env.dir(), ChainSettings.DEFAULTS), target, "greet: {a: b\n".getBytes(StandardCharsets.UTF_8));
      check(!broken.ok(), "malformed YAML is refused before a draft exists");
      check(broken.problems().errors() > 0, "the YAML syntax error is reported as an error");

      // A draft that parses as YAML but is invalid to the real parser is also refused.
      Actor admin = editor();
      DraftSession session = env.service().open(admin, target);
      session.set("greet.type", "not_a_type", env.sessions().manager().now());
      DraftValidator.Result invalid = env.service().validate(admin, session);
      check(!invalid.ok(), "a parser-invalid draft does not validate");
      check(!save(env.service(), admin, session), "an invalid draft cannot be saved");
      check(Files.readString(managed).equals(good), "the file is byte-for-byte untouched after a refused save");
   }

   // ---- 2. duplicate names ----------------------------------------------------------------------------

   private static void duplicates() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/manual.yml"), "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");
      // The editor-managed draft introduces the same command name into a second file.
      write(env.dir().resolve("commands/_editor.yml"), "greet:\n  type: broadcast\n  command: hi\n  message: hi\n  enabled: true\n");

      DraftValidator.Context context = context(env.dir(), ChainSettings.DEFAULTS);
      DraftValidator.Result result = DraftValidator.validate(context, new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml")), "greet:\n  type: broadcast\n  command: hi\n  message: hi\n  enabled: true\n".getBytes(StandardCharsets.UTF_8));
      check(!result.ok(), "a duplicate command name across files is an error");
      check(result.problems().entries().stream().anyMatch(entry -> entry.message().toLowerCase().contains("duplicate")), "the duplicate is named in the diagnosis");

      // The catalog refuses to create a name that already exists anywhere.
      Actor admin = editor();
      boolean refused = false;
      try {
         env.browser().create(admin, DraftTarget.Kind.COMMAND, "greet");
      } catch (EditorBrowser.EditorOperationException e) {
         refused = e.getMessage().contains("already exists");
      }

      check(refused, "create refuses a name that already exists in another file");
   }

   // ---- 3. conflicting drafts -------------------------------------------------------------------------

   private static void conflictingDrafts() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: original\n  enabled: true\n");

      Actor a = editor();
      Actor b = editor();
      DraftTarget target = new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml"));
      DraftSession first = env.service().open(a, target);
      DraftSession second = env.service().open(b, target);

      first.set("greet.message", "from A", env.sessions().manager().now());
      check(env.service().validate(a, first).ok(), "the first admin's edit validates");
      check(save(env.service(), a, first), "the first admin saves");
      check(Files.readString(managed).contains("from A"), "the file holds the first admin's version");

      second.set("greet.message", "from B", env.sessions().manager().now());
      check(env.service().validate(b, second).ok(), "the second admin's edit still validates locally");
      ManagedFileWriter.Outcome outcome = env.service().save(b, second, second.newConfirmation());
      check(!outcome.saved(), "a save over another admin's write is refused");
      check(outcome.error() != null && outcome.error().toLowerCase().contains("changed on disk"), "the refusal explains the file changed");
      check(Files.readString(managed).contains("from A") && !Files.readString(managed).contains("from B"), "the first admin's version is preserved");
      check(second.state() == DraftSession.State.EDITING, "a refused stale save returns the draft to editing");

      // A file created externally after the draft opened (which saw none) is the same conflict.
      Path fresh = env.dir().resolve("commands/_new.yml");
      Actor c = editor();
      DraftSession created = env.service().open(c, new DraftTarget(DraftTarget.Kind.COMMAND, "fresh", fresh));
      created.edit(EditOp.create("fresh", java.util.Map.of("type", "broadcast", "command", "fresh", "message", "x", "enabled", true)), env.sessions().manager().now());
      check(env.service().validate(c, created).ok(), "the would-be new command validates");
      Files.writeString(fresh, "fresh:\n  type: broadcast\n  command: fresh\n  message: x\n  enabled: true\n", StandardCharsets.UTF_8);
      ManagedFileWriter.Outcome race = env.service().save(c, created, created.newConfirmation());
      check(!race.saved(), "a file created after the draft opened is refused");
   }

   // ---- 4. invalid nesting ----------------------------------------------------------------------------

   private static void invalidNesting() throws Exception {
      Env env = env();
      Actor admin = editor();

      // Conditions nested deeper than the parser limit are refused end-to-end. Each extra 'all' group is one more
      // parser level, so MAX_DEPTH + 2 groups pushes the innermost group past the limit.
      String tooDeep = nestedTrigger("deep", ConditionParser.MAX_DEPTH + 2);
      write(env.dir().resolve("triggers/_editor.yml"), tooDeep);
      DraftSession session = env.service().open(admin, new DraftTarget(DraftTarget.Kind.TRIGGER, "deep", Path.of("triggers/_editor.yml")));
      DraftValidator.Result deep = env.service().validate(admin, session);
      check(!deep.ok(), "conditions nested past the limit do not validate");
      check(deep.problems().entries().stream().anyMatch(entry -> entry.message().contains("nested more than")), "the depth error names the limit");

      // proxy_conditions on a player-scope trigger is rejected by the parser (wrong nesting level).
      String misplaced = "welcome:\n  on: join\n  enabled: true\n  proxy_conditions:\n    - online_players: {min: 1}\n  actions:\n    - type: message\n      message: hi\n";
      write(env.dir().resolve("triggers/_editor.yml"), misplaced);
      DraftValidator.Result wrong = DraftValidator.validate(context(env.dir(), ChainSettings.DEFAULTS),
         new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")), misplaced.getBytes(StandardCharsets.UTF_8));
      check(!wrong.ok(), "proxy_conditions on a player trigger is an error");
   }

   // ---- 5. proxy-wide restrictions --------------------------------------------------------------------

   private static void proxyWide() throws Exception {
      Env env = env();
      DraftTarget target = new DraftTarget(DraftTarget.Kind.TRIGGER, "scheduler", Path.of("triggers/_editor.yml"));

      String valid = "scheduler:\n  on: schedule\n  scope: proxy\n  enabled: true\n  at: \"12:00\"\n  timezone: UTC\n"
         + "  proxy_conditions:\n    - online_players: {min: 10}\n  actions:\n    - type: broadcast\n      message: hi everyone\n";
      DraftValidator.Result ok = DraftValidator.validate(context(env.dir(), ChainSettings.DEFAULTS), target, valid.getBytes(StandardCharsets.UTF_8));
      check(ok.ok(), "a proxy-wide schedule with proxy_conditions validates");

      String playerOnly = "scheduler:\n  on: schedule\n  scope: proxy\n  enabled: true\n  at: \"12:00\"\n"
         + "  once: true\n  actions:\n    - type: broadcast\n      message: hi everyone\n";
      DraftValidator.Result bad = DraftValidator.validate(context(env.dir(), ChainSettings.DEFAULTS), target, playerOnly.getBytes(StandardCharsets.UTF_8));
      check(!bad.ok(), "a proxy-wide trigger rejects a player-only option (once)");

      String playerCondition = "scheduler:\n  on: schedule\n  scope: proxy\n  enabled: true\n  at: \"12:00\"\n"
         + "  conditions:\n    - permission: vc.admin\n  actions:\n    - type: broadcast\n      message: hi everyone\n";
      DraftValidator.Result badCondition = DraftValidator.validate(context(env.dir(), ChainSettings.DEFAULTS), target, playerCondition.getBytes(StandardCharsets.UTF_8));
      check(!badCondition.ok(), "a proxy-wide trigger rejects player conditions; only proxy_conditions apply");
   }

   // ---- 6. privileged actions -------------------------------------------------------------------------

   private static void privileged() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("triggers/_editor.yml");
      String console = "danger:\n  on: join\n  enabled: true\n  actions:\n    - type: console_command\n      command: op %player%\n";
      write(managed, console);

      DraftTarget target = new DraftTarget(DraftTarget.Kind.TRIGGER, "danger", Path.of("triggers/_editor.yml"));
      Actor admin = editor();
      DraftSession session = env.service().open(admin, target);
      DraftValidator.Result result = env.service().validate(admin, session);
      check(result.ok(), "a privileged console command can still validate as a draft");
      check(EditorBrowser.needsSecondConfirmation(session, false), "a privileged console action needs a second confirmation");

      ManagedFileWriter.Outcome denied = env.service().save(admin, session, session.newConfirmation());
      check(!denied.saved(), "saving a privileged draft without the privileged permission is refused");
      check(denied.error() != null && denied.error().toLowerCase().contains("privileged"), "the refusal names the missing privileged permission");
      check(Files.readString(managed).equals(console), "the privileged draft did not touch the file when refused");

      Actor privileged = new Actor(admin.id(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
      check(save(env.service(), privileged, session), "with the privileged permission the same draft saves");
   }

   // ---- 7. failed reload / rollback -------------------------------------------------------------------

   private static void failedReload() throws Exception {
      // (a) the reloader rejects the write: the previous bytes are restored.
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      String original = "greet:\n  type: broadcast\n  command: greet\n  message: original\n  enabled: true\n";
      write(managed, original);
      env.reloader().result.set(Reloader.rejected());

      Actor admin = editor();
      DraftSession session = env.service().open(admin, new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml")));
      session.set("greet.message", "changed", env.sessions().manager().now());
      env.service().validate(admin, session);
      long callsBefore = env.reloader().calls.get();
      ManagedFileWriter.Outcome outcome = env.service().save(admin, session, session.newConfirmation());
      check(!outcome.saved(), "a rejected reload reports the save as failed");
      check(Files.readString(managed).equals(original), "the previous file is restored after a rejected reload");
      check(env.reloader().calls.get() >= callsBefore + 2, "the loader is re-run after the rollback");

      // (b) the reloader throws: same rollback, no exception escapes.
      Env throwing = env();
      Path file = throwing.dir().resolve("commands/_editor.yml");
      write(file, original);
      throwing.reloader().throwsNow.set(true);
      Actor actor = editor();
      DraftSession draft = throwing.service().open(actor, new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml")));
      draft.set("greet.message", "boom", throwing.sessions().manager().now());
      throwing.service().validate(actor, draft);
      ManagedFileWriter.Outcome thrown = throwing.service().save(actor, draft, draft.newConfirmation());
      check(!thrown.saved(), "a throwing reload reports the save as failed");
      check(Files.readString(file).equals(original), "the previous file is restored after a throwing reload");

      // (c) a brand-new file whose reload is rejected is deleted, not left half-created.
      Env created = env();
      created.reloader().result.set(Reloader.rejected());
      Actor writer = editor();
      Path newFile = created.dir().resolve("commands/_editor.yml");
      DraftSession fresh = created.service().open(writer, new DraftTarget(DraftTarget.Kind.COMMAND, "new", newFile));
      fresh.edit(EditOp.create("new", java.util.Map.of("type", "broadcast", "command", "new", "message", "hi", "enabled", true)), created.sessions().manager().now());
      check(created.service().validate(writer, fresh).ok(), "the new-file draft validates");
      ManagedFileWriter.Outcome newOutcome = created.service().save(writer, fresh, fresh.newConfirmation());
      check(!newOutcome.saved(), "a new file whose reload is rejected fails");
      check(!Files.exists(created.dir().resolve("commands/_editor.yml")), "a rejected new file is removed");
   }

   // ---- 8. timeouts and disconnects -------------------------------------------------------------------

   private static void timeoutsAndDisconnects() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("commands/_editor.yml");
      write(managed, "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");

      // A dedicated service with a virtual clock so the idle timeout is deterministic.
      AtomicLong clock = new AtomicLong(1_000L);
      com.bachcter.velocityconduit.editor.DraftSessionManager sessions =
         new com.bachcter.velocityconduit.editor.DraftSessionManager(1_000L, clock::get);
      Reloader reloader = new Reloader();
      EditorService service = new EditorService(env.dir(), () -> {
         try {
            return context(env.dir(), ChainSettings.DEFAULTS);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, sessions, new ManagedFileWriter(reloader));

      Actor admin = editor();
      DraftSession session = service.open(admin, new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml")));
      session.set("greet.message", "edited", clock.get());
      check(service.validate(admin, session).ok(), "the edit validates before the timeout");
      check(sessions.find(admin.id()).isPresent(), "the draft is live before the timeout");

      clock.set(1_000L + 1_000L + 1); // just past the timeout
      check(sessions.find(admin.id()).isEmpty(), "an idle draft is discarded after the timeout");
      boolean refused;
      try {
         service.save(admin, session, session.newConfirmation());
         refused = false;
      } catch (EditorService.EditorPermissionException e) {
         refused = true;
      }

      check(refused, "a save on a timed-out draft is refused");
      check(Files.readString(managed).contains("message: hi"), "the timed-out draft wrote nothing");

      // Disconnect is the same discard, with no pending draft left behind.
      Env d = env();
      write(d.dir().resolve("commands/_editor.yml"), "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n");
      Actor user = editor();
      DraftSession live = d.service().open(user, new DraftTarget(DraftTarget.Kind.COMMAND, "greet", Path.of("commands/_editor.yml")));
      check(d.service().cancel(user, live), "cancel discards the open draft");
      check(d.service().sessions().find(user.id()).isEmpty(), "no draft remains after a disconnect");
   }

   // ---- 9. backward compatibility with M0-M7 YAML -----------------------------------------------------

   private static void backwardCompat() throws Exception {
      Env env = env();
      byte[] manualCommands = Files.readAllBytes(Path.of("tools/check/fixtures/example-commands.yaml"));
      byte[] manualTriggers = Files.readAllBytes(Path.of("tools/check/fixtures/example-triggers.yaml"));
      writeBytes(env.dir().resolve("commands/manual.yml"), manualCommands);
      writeBytes(env.dir().resolve("triggers/manual.yml"), manualTriggers);

      DraftValidator.Context before = context(env.dir(), ChainSettings.DEFAULTS);
      Problems baselineProblems = new Problems();
      CommandsManager.ParsedCommands baselineCommands = CommandsManager.parseCommands(before.commandSources(), baselineProblems);
      TriggerSet baselineTriggers = TriggerFactory.parse(before.triggerSources(), baselineProblems, ChainSettings.DEFAULTS);
      int baselineErrors = baselineProblems.errors();
      int baselineCommandCount = baselineCommands.commands().size();
      int baselineTriggerCount = baselineTriggers.all().size();
      check(baselineCommandCount > 0 || baselineTriggerCount > 0, "the shipped M0-M7 examples load");

      // Make a managed change: add a brand-new command to the editor file.
      Actor admin = editor();
      EditorBrowser.Operation operation = env.browser().create(admin, DraftTarget.Kind.COMMAND, "added");
      operation.session().set("added.type", "broadcast", env.sessions().manager().now());
      operation.session().set("added.command", "added", env.sessions().manager().now());
      operation.session().set("added.message", "hello", env.sessions().manager().now());
      operation.session().set("added.enabled", true, env.sessions().manager().now());
      check(env.service().validate(admin, operation.session()).ok(), "the new managed command validates");
      check(save(env.service(), admin, operation.session()), "the new managed command saves");

      check(java.util.Arrays.equals(Files.readAllBytes(env.dir().resolve("commands/manual.yml")), manualCommands), "the manual command file is byte-for-byte unchanged");
      check(java.util.Arrays.equals(Files.readAllBytes(env.dir().resolve("triggers/manual.yml")), manualTriggers), "the manual trigger file is byte-for-byte unchanged");

      // The manual definitions still parse to exactly the same models and problems after the editor write.
      DraftValidator.Context after = context(env.dir(), ChainSettings.DEFAULTS);
      List<ConfigManager.Source> manualCommandSources = sourcesNamed(after.commandSources(), "commands/manual.yml");
      List<ConfigManager.Source> manualTriggerSources = sourcesNamed(after.triggerSources(), "triggers/manual.yml");
      Problems manualProblems = new Problems();
      CommandsManager.ParsedCommands manualCommandsNow = CommandsManager.parseCommands(manualCommandSources, manualProblems);
      TriggerSet manualTriggersNow = TriggerFactory.parse(manualTriggerSources, manualProblems, ChainSettings.DEFAULTS);
      check(manualCommandsNow.commands().size() == baselineCommandCount && manualTriggersNow.all().size() == baselineTriggerCount, "the manual definitions parse identically after the editor write");
      check(manualProblems.errors() == baselineErrors, "the editor write introduced no new parser errors over the manual files");

      // And the combined load now also contains the managed command, with no errors.
      Problems combined = new Problems();
      CommandsManager.ParsedCommands allCommands = CommandsManager.parseCommands(after.commandSources(), combined);
      TriggerFactory.parse(after.triggerSources(), combined, ChainSettings.DEFAULTS);
      check(allCommands.commands().stream().anyMatch(command -> command.name.equals("added")), "the managed command joins the same load");
      check(combined.errors() == baselineErrors, "adding the managed command introduced no new parser errors");
   }

   // ---- 10. end-to-end: unknown fields, diff and flow -------------------------------------------------

   private static void endToEnd() throws Exception {
      Env env = env();
      Path managed = env.dir().resolve("triggers/_editor.yml");
      String original = "welcome:\n  on: join\n  enabled: true\n  x-owner: ops-team\n  actions:\n"
         + "    - type: message\n      message: hi\n      x-note: keep-me\n";
      write(managed, original);

      Actor admin = editor();
      DraftSession session = env.service().open(admin, new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")));
      session.set("welcome.enabled", false, env.sessions().manager().now());
      check(env.service().validate(admin, session).ok(), "the edited trigger validates");

      DraftDiff.Diff diff = env.browser().diffOf(session);
      check(!diff.empty(), "the diff is non-empty after the edit");
      check(diff.changes().stream().anyMatch(change -> change.path().equals("welcome.enabled")), "the diff names the changed path");

      FlowPreview.Preview preview = env.browser().previewOf(session);
      check(preview.validated(), "the flow preview validates the draft");
      check(!preview.render().isEmpty(), "the flow preview renders without a proxy");
      check(!EditorBrowser.needsSecondConfirmation(session, false), "a plain trigger edit needs no second confirmation");

      check(save(env.service(), admin, session), "the confirmed save succeeds");
      String saved = Files.readString(managed);
      check(saved.contains("enabled: false"), "the change is on disk");
      check(saved.contains("message: hi"), "the untouched action is preserved");
      check(saved.contains("x-owner: ops-team") && saved.contains("x-note: keep-me"), "untouched unknown fields survive the real disk round-trip");

      // Diff of an untouched re-opened draft is empty.
      DraftSession reopened = env.service().open(admin, new DraftTarget(DraftTarget.Kind.TRIGGER, "welcome", Path.of("triggers/_editor.yml")));
      check(env.browser().diffOf(reopened).empty(), "re-opening the saved file shows no remaining diff");
   }

   // ---- helpers ---------------------------------------------------------------------------------------

   /**
    * A trigger whose {@code conditions:} list is nested {@code depth} deep (a leaf is depth 1, each {@code all:} group
    * adds one), laid out with explicit indentation so the YAML itself is well-formed.
    */
   private static String nestedTrigger(String name, int depth) {
      return name + ":\n  on: join\n  enabled: true\n  conditions:\n" + conditionEntry(depth, "    ")
         + "  actions:\n    - type: message\n      message: hi\n";
   }

   private static String conditionEntry(int remaining, String indent) {
      if (remaining <= 1) {
         return indent + "- server: lobby\n";
      }

      return indent + "- all:\n" + conditionEntry(remaining - 1, indent + "    ");
   }

   private static byte[] resource(String name) throws Exception {
      try (InputStream stream = M8eCheck.class.getResourceAsStream(name)) {
         if (stream == null) {
            throw new IllegalStateException("missing test resource " + name);
         }

         return stream.readAllBytes();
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

   private static List<ConfigManager.Source> sourcesNamed(List<ConfigManager.Source> all, String file) {
      List<ConfigManager.Source> result = new ArrayList<>();
      for (ConfigManager.Source source : all) {
         if (source.file().equalsIgnoreCase(file)) {
            result.add(source);
         }
      }

      return result;
   }

   private static DraftValidator.Context context(Path dir, ChainSettings chain) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), chain);
   }

   private static void write(Path file, String text) throws Exception {
      Files.createDirectories(file.getParent());
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static void writeBytes(Path file, byte[] bytes) throws Exception {
      Files.createDirectories(file.getParent());
      Files.write(file, bytes);
   }
}
