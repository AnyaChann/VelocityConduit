import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditOp;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M13F Gate B pure-logic checks: one logical form save is one atomic Draft batch. A batch increments the revision
 * exactly once, rotates the cancel token once and invalidates validation once; a rejected operation leaves the Draft
 * untouched; a semantic no-op does not advance the revision; a parser-invalid result still commits as one revision.
 * Design: docs/M13F_EDITOR_CORE_DESIGN.md, Gate B and section 9.3.
 */
public class M13GateBCheck {
   private static int passed;
   private static int failed;

   private static final String TRIGGERS = """
      welcome:
        on: join
        actions:
          - type: message
            message: "Welcome!"
      tick:
        on: interval
        every: 5m
        scope: proxy
        actions:
          - type: message
            message: "tick"
      """;

   private static final String COMMANDS = """
      alpha:
        type: message_self
        command: /alpha
        message: old
        enabled: true
      """;

   public static void main(String[] args) throws Exception {
      section("DraftSession.editBatch: one revision, one token rotation, one invalidation", M13GateBCheck::batchCommitsOnce);
      section("DraftSession.editBatch: a rejected operation changes nothing", M13GateBCheck::rejectedBatchChangesNothing);
      section("DraftSession.editBatch: a semantic no-op does not advance the revision", M13GateBCheck::noOpBatch);
      section("TriggerEditor.setSettings: event/scope transition is one revision", M13GateBCheck::triggerSettingsOnce);
      section("EditorBrowser.applyCommandForm: a whole-form save is one revision", M13GateBCheck::commandFormOnce);
      section("a parser-invalid batch commits as one revision and stays editable", M13GateBCheck::invalidBatchStaysEditable);

      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void batchCommitsOnce() throws Exception {
      Fixture f = fixture();
      DraftSession session = f.browser.trigger(f.editor, "welcome").session();
      session.markValidated(f.now());
      int revision = session.revision();
      int operations = session.operations().size();
      UUID token = session.cancelToken();

      boolean changed = session.editBatch(List.of(EditOp.set("welcome.x-a", 1), EditOp.set("welcome.x-b", 2)), f.now());

      check(changed, "a changing batch reports a commit");
      check(session.revision() == revision + 1, "two operations advance the revision exactly once");
      check(session.operations().size() == operations + 2, "both operations are recorded");
      check(!session.cancelToken().equals(token), "the cancel token is rotated");
      check(session.state() == DraftSession.State.EDITING, "the earlier validation is invalidated");
      check(session.document().getInt("welcome.x-a") == 1 && session.document().getInt("welcome.x-b") == 2, "every operation was applied");
   }

   private static void rejectedBatchChangesNothing() throws Exception {
      Fixture f = fixture();
      DraftSession session = f.browser.trigger(f.editor, "welcome").session();
      session.markValidated(f.now());
      int revision = session.revision();
      int operations = session.operations().size();
      UUID token = session.cancelToken();
      String dump = session.document().dump();

      boolean threw = false;
      try {
         session.editBatch(List.of(EditOp.set("welcome.x-c", 3), new EditOp(null, "welcome.x-d", null)), f.now());
      } catch (RuntimeException expected) {
         threw = true;
      }

      check(threw, "a malformed operation in the middle of the batch is rejected");
      check(session.document().dump().equals(dump), "the draft document is unchanged, including the earlier valid operation");
      check(session.revision() == revision, "the revision is unchanged");
      check(session.operations().size() == operations, "the operation history is unchanged");
      check(session.cancelToken().equals(token), "the cancel token is unchanged");
      check(session.state() == DraftSession.State.VALIDATED, "the validation state is unchanged");
   }

   private static void noOpBatch() throws Exception {
      Fixture f = fixture();
      DraftSession session = f.browser.trigger(f.editor, "welcome").session();
      check(session.editBatch(List.of(EditOp.set("welcome.x-a", 1)), f.now()), "the first write changes the draft");
      session.markValidated(f.now());
      int revision = session.revision();
      int operations = session.operations().size();
      UUID token = session.cancelToken();

      check(!session.editBatch(List.of(EditOp.set("welcome.x-a", 1)), f.now()), "re-writing the same value is a no-op");
      check(!session.editBatch(List.of(), f.now()), "an empty batch is a no-op");
      check(session.revision() == revision, "a no-op does not advance the revision");
      check(session.operations().size() == operations, "a no-op records nothing");
      check(session.cancelToken().equals(token), "a no-op keeps the cancel token");
      check(session.state() == DraftSession.State.VALIDATED, "a no-op keeps the validation");
   }

   private static void triggerSettingsOnce() throws Exception {
      Fixture f = fixture();
      TriggerEditor tick = f.browser.trigger(f.editor, "tick");
      DraftSession session = tick.session();
      int revision = session.revision();
      int operations = session.operations().size();

      EditorBrowser.Operation operation = tick.setSettings(List.of("join"), "");

      check(session.operations().size() - operations >= 2, "the event/scope transition emits several operations");
      check(operation.session().revision() == revision + 1, "the whole settings save is one revision");
   }

   private static void commandFormOnce() throws Exception {
      Fixture f = fixture();
      Map<String, Object> first = new LinkedHashMap<>();
      first.put("message", "a");
      EditorBrowser.Operation opened = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "alpha", "message_self", first);
      DraftSession session = opened.session();
      int revision = session.revision();
      int operations = session.operations().size();

      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("message", "b");
      fields.put("sound", "ui.toast.in");
      EditorBrowser.Operation operation = f.browser.applyCommandForm(f.editor, DraftTarget.Kind.COMMAND, "alpha", "message_self", fields);

      check(operation.session() == session, "the second form save reuses the same draft");
      check(session.operations().size() - operations >= 2, "the whole-form save emits several operations");
      check(session.revision() == revision + 1, "the whole-form save is one revision");
   }

   private static void invalidBatchStaysEditable() throws Exception {
      Fixture f = fixture();
      TriggerEditor welcome = f.browser.trigger(f.editor, "welcome");
      DraftSession session = welcome.session();
      int revision = session.revision();

      // An interval trigger without 'every' is a parser error, not a malformed operation.
      EditorBrowser.Operation operation = welcome.setSettings(List.of("interval"), "");

      check(!operation.validation().ok(), "the resulting draft has parser diagnostics");
      check(session.revision() == revision + 1, "the parser-invalid batch still commits as exactly one revision");
      int afterInvalid = session.revision();
      check(session.editBatch(List.of(EditOp.set("welcome.every", "10m")), f.now()), "the draft stays editable so the user can correct it");
      check(session.revision() == afterInvalid + 1, "the correction is the next revision");
   }

   // ---- fixture ----

   private record Fixture(EditorBrowser browser, Actor editor, AtomicLong clock) {
      long now() {
         return this.clock.incrementAndGet();
      }
   }

   private static Fixture fixture() throws Exception {
      Path dir = Files.createTempDirectory("m13f-gate-b");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      write(dir.resolve("triggers/editor-manual.yml"), TRIGGERS);
      write(dir.resolve("commands/_editor.yml"), COMMANDS);
      EditorService service = service(dir);
      return new Fixture(browser(dir, service), actor(EditorPermission.BROWSE, EditorPermission.EDIT), new AtomicLong(System.currentTimeMillis()));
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

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static void write(Path file, String text) throws Exception {
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String root = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(root) ? document.getSection(root) : document;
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

   private static EditorService service(Path dir) {
      return new EditorService(
         dir,
         () -> {
            try {
               return context(dir);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         },
         () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems())
      );
   }

   private static EditorBrowser browser(Path dir, EditorService service) {
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      return new EditorBrowser(service, catalog);
   }
}
