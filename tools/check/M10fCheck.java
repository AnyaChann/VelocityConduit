import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDiff;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftRoutes;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.TriggerEditor;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M10 fix F1 regression: the web editor must edit the shipped {@code commands/default.yaml} and
 * {@code triggers/default.yaml} definitions, which nest their definitions under a {@code commands:}/{@code triggers:}
 * wrapper. Before the fix the draft routes looked the definition up at the YAML root, so a command action edit failed
 * with "typed but not command" and a trigger edit wrote a bogus root entry with validation errors.
 *
 * <p>This check copies the real shipped resources into a temp data directory and drives the same {@link EditorBrowser}
 * draft routes the web layer calls. No proxy and no Velocity runtime.
 */
public class M10fCheck {
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("shipped command default: field/form routes resolve the commands: wrapper", M10fCheck::commandForm);
      section("shipped command default: action list routes resolve the commands: wrapper", M10fCheck::commandActions);
      section("shipped trigger default: action list routes resolve the triggers: wrapper", M10fCheck::triggerActions);
      section("shipped trigger default: the guided trigger editor resolves the triggers: wrapper", M10fCheck::triggerEditor);
      section("shipped defaults: an edit never creates a bogus root definition", M10fCheck::noBogusRoot);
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

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   // ---- checks -------------------------------------------------------------------------------------

   private static void commandForm() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.View form = browser.draftCommandForm(editor, DraftTarget.Kind.COMMAND, "alert");
      check(form instanceof EditorBrowser.CommandForm, "the wrapped default command renders a guided form");
      check(((EditorBrowser.CommandForm)form).type().equals("broadcast"), "the form reads the type from commands.alert");

      EditorBrowser.Operation field = browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alert", "message", "hello");
      check(field.validation().ok(), "editing a wrapped default command's field validates (was HTTP 400)");
      DraftSession session = live(browser, editor);
      Section section = DraftRoutes.section(session.document(), DraftTarget.Kind.COMMAND, "alert");
      check(section != null && "hello".equals(String.valueOf(section.get("message"))), "the value landed in commands.alert");
      check(!session.document().isSection("alert"), "no bogus root 'alert' section is created");
      check(session.document().isSection("commands"), "the draft keeps its 'commands:' wrapper");

      EditorBrowser.Operation whole = browser.applyCommandForm(
         editor, DraftTarget.Kind.COMMAND, "alert", "message_self", Map.of("message", "bye")
      );
      check(whole.validation().ok(), "a whole-form edit on the wrapped default validates");
      DraftSession after = live(browser, editor);
      String type = String.valueOf(DraftRoutes.section(after.document(), DraftTarget.Kind.COMMAND, "alert").get("type"));
      check(type.equals("message_self"), "the whole-form edit changed commands.alert.type");
   }

   private static void commandActions() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.View list = browser.draftActionList(editor, DraftTarget.Kind.COMMAND, "welcomedemo");
      check(list instanceof EditorBrowser.ActionList, "the wrapped sequence renders its action list");

      EditorBrowser.Operation add = browser.addAction(
         editor, DraftTarget.Kind.COMMAND, "welcomedemo", "delay", Map.of("delay", "1s")
      );
      check(add.validation().ok(), "adding an action to the wrapped sequence validates (was HTTP 400 'typed but not')");

      DraftSession session = live(browser, editor);
      List<Map<String, Object>> actions = ActionLists.read(
         session.document(), DraftRoutes.definition(session.document(), DraftTarget.Kind.COMMAND, "welcomedemo") + ".actions"
      );
      check(!actions.isEmpty(), "the new action is under commands.welcomedemo.actions");
      check(!session.document().isSection("welcomedemo"), "no bogus root 'welcomedemo' section is created");
   }

   private static void triggerActions() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation add = browser.addAction(
         editor, DraftTarget.Kind.TRIGGER, "announcement", "broadcast", Map.of("message", "hi")
      );
      check(add.validation().ok(), "adding an action to the wrapped proxy trigger validates (was a root entry + errors)");

      DraftSession session = live(browser, editor);
      Section section = DraftRoutes.section(session.document(), DraftTarget.Kind.TRIGGER, "announcement");
      check(section != null, "the trigger resolves to triggers.announcement");
      check(!session.document().isSection("announcement"), "no bogus root 'announcement' section is created");

      DraftDiff.Diff diff = browser.diffOf(session);
      boolean bogusRoot = false;
      for (DraftDiff.Change change : diff.changes()) {
         if (change.path().equals("announcement") || change.path().startsWith("announcement.")) {
            bogusRoot = true;
         }
      }

      check(!bogusRoot, "the draft diff does not report the bogus root 'announcement' entry");
      check(session.document().isSection("triggers"), "the draft keeps its 'triggers:' wrapper");
   }

   private static void triggerEditor() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      TriggerEditor trigger = browser.trigger(editor, "reminder");
      check(trigger.events().contains("interval"), "the guided trigger editor reads the event from triggers.reminder");

      EditorBrowser.Operation set = trigger.setEvery("15m");
      check(set.validation().ok(), "setting a field on the wrapped default trigger validates");
      DraftSession session = live(browser, editor);
      Section section = DraftRoutes.section(session.document(), DraftTarget.Kind.TRIGGER, "reminder");
      check(section != null && "15m".equals(String.valueOf(section.get("every"))), "the field landed in triggers.reminder");
      check(!session.document().isSection("reminder"), "no bogus root 'reminder' section is created");
   }

   private static void noBogusRoot() throws Exception {
      Path dir = fixture();
      EditorBrowser browser = browser(dir);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      browser.setCommandField(editor, DraftTarget.Kind.COMMAND, "alert", "message", "x");
      DraftSession session = live(browser, editor);
      YamlDocument document = session.document();
      check(document.isSection("commands"), "the command draft root is the 'commands:' wrapper");
      for (String key : document.getRoutesAsStrings(false)) {
         check(key.equals("commands"), "the command draft has no root key other than 'commands' (found '" + key + "')");
      }

      // M13F F2: switching targets over unsaved edits needs an explicit Discard.
      browser.cancel(editor);
      browser.addAction(editor, DraftTarget.Kind.TRIGGER, "announcement", "broadcast", Map.of("message", "y"));
      DraftSession trigger = live(browser, editor);
      check(trigger.document().isSection("triggers"), "the trigger draft root is the 'triggers:' wrapper");
   }

   // ---- helpers ------------------------------------------------------------------------------------

   private static DraftSession live(EditorBrowser browser, EditorActor editor) {
      return browser.service().sessions().find(editor.id()).orElseThrow();
   }

   private static String resource(String path) throws Exception {
      try (InputStream in = M10fCheck.class.getResourceAsStream(path)) {
         if (in == null) {
            throw new IllegalStateException("missing classpath resource " + path);
         }

         return new String(in.readAllBytes(), StandardCharsets.UTF_8);
      }
   }

   private static Path fixture() throws Exception {
      Path dir = Files.createTempDirectory("m10f-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/default.yaml"), Files.readString(Path.of("tools/check/fixtures/example-commands.yaml"), StandardCharsets.UTF_8), StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/default.yaml"), Files.readString(Path.of("tools/check/fixtures/example-triggers.yaml"), StandardCharsets.UTF_8), StandardCharsets.UTF_8);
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

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static EditorService service(Path dir) {
      return new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
   }

   private static EditorBrowser browser(Path dir) {
      EditorService service = service(dir);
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
