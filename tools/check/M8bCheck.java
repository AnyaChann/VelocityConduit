import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DefinitionEntry;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.Page;
import com.bachcter.velocityconduit.util.Problems;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M8b pure-logic checks: the permission-gated chat browser and basic CRUD on top of the M8a foundation. No proxy and
 * no Velocity runtime; the browser is deliberately free of Adventure/Velocity types so everything here is testable.
 *
 * Covers the M8b acceptance criteria: discover/inspect without files, permissions, name conflicts, create/copy/rename/
 * enable-disable/delete through drafts and a confirmed save, cancel abandoning the draft, and never touching
 * administrator-authored files. Design: docs/M8_ADMIN_CONFIG_EDITOR.md §8 (M8b).
 */
public class M8bCheck {
   private static int passed;
   private static int failed;

   private static final String MANUAL_COMMANDS = """
      greet:
        command: greet [message:greedy_string]
        type: broadcast
        message: "Hello %player%"
        x-owner: ops-team
        x-meta:
          ticket: 4711
      ping:
        command: ping
        type: broadcast
        message: "pong"
      """;

   private static final String MANUAL_TRIGGERS = """
      welcome:
        on: join
        actions:
          - type: message
            message: "Welcome!"
      """;

   public static void main(String[] args) throws Exception {
      section("catalog: listing, origin, search, pagination", M8bCheck::catalog);
      section("permissions gate browse and edit", M8bCheck::permissions);
      section("name-conflict detection", M8bCheck::conflicts);
      section("create: disabled placeholder, manual files untouched", M8bCheck::create);
      section("copy: deep copy, disabled, unknown fields kept", M8bCheck::copy);
      section("rename: managed only, conflicts refused", M8bCheck::rename);
      section("enable/disable: incomplete definition blocked", M8bCheck::enableDisable);
      section("delete: requires confirmation", M8bCheck::delete);
      section("cancel abandons the draft", M8bCheck::cancel);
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

   private static Actor actor(String... permissions) {
      return new Actor(UUID.randomUUID(), Set.of(permissions));
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m8b-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      write(dir.resolve("commands/editor-manual.yml"), MANUAL_COMMANDS);
      write(dir.resolve("triggers/editor-manual.yml"), MANUAL_TRIGGERS);
      return dir;
   }

   private static void write(Path file, String text) throws Exception {
      Files.writeString(file, text, StandardCharsets.UTF_8);
   }

   private static String read(Path dir, String rel) throws Exception {
      Path file = dir.resolve(rel);
      return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      Section definitions = document.contains(rel.startsWith("commands") ? "commands" : "triggers")
         ? document.getSection(rel.startsWith("commands") ? "commands" : "triggers")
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

   private static boolean save(EditorService service, EditorActor actor, EditorBrowser.Operation operation) {
      DraftSession.Confirmation confirmation = operation.session().newConfirmation();
      return service.save(actor, operation.session(), confirmation).saved();
   }

   private static void catalog() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         added:
           enabled: false
         """);
      EditorService service = service(dir);
      // An underscore filename is not proof of editor ownership. Register this fixture explicitly so the
      // managed-source assertion tests verified provenance instead of the old filename convention.
      boolean addedOwnershipVerified = false;
      try {
         service.sources().markEditor(DraftTarget.Kind.COMMAND, "_editor.yml");
         addedOwnershipVerified = true;
      } catch (java.io.IOException unavailableIdentity) {
         // Some filesystems do not expose a stable file key; the registry must fail closed in that case.
      }
      EditorBrowser browser = browser(dir, service);
      Actor read = actor(EditorPermission.BROWSE);

      EditorBrowser.Listing commands = (EditorBrowser.Listing)browser.listing(read, DraftTarget.Kind.COMMAND, "", 1, 2);
      check(commands.page().total() == 3, "three command definitions are listed");
      check(commands.page().items().size() == 2 && commands.page().pages() == 2, "page size 2 gives two pages");
      check(commands.page().hasNext() && !commands.page().hasPrevious(), "first page has next, no previous");

      Page<DefinitionEntry> second = ((EditorBrowser.Listing)browser.listing(read, DraftTarget.Kind.COMMAND, "", 2, 2)).page();
      check(!second.hasNext() && second.hasPrevious() && second.items().size() == 1, "second page has the last entry");

      DefinitionEntry greet = ((EditorBrowser.Detail)browser.detail(read, DraftTarget.Kind.COMMAND, "greet")).entry();
      check(!greet.managed() && greet.origin().equals("manual"), "manual definition reported as manual origin");
      DefinitionEntry added = ((EditorBrowser.Detail)browser.detail(read, DraftTarget.Kind.COMMAND, "added")).entry();
      if (addedOwnershipVerified) {
         check(added.managed() && added.origin().equals("editor") && !added.enabled(),
            "registered editor source reports a disabled definition as managed");
      } else {
         check(!added.managed() && added.origin().equals("manual") && !added.enabled(),
            "source without verifiable file identity stays manual and remains reported as disabled");
      }

      EditorBrowser.Listing search = (EditorBrowser.Listing)browser.listing(read, DraftTarget.Kind.COMMAND, "gre", 1, 8);
      check(search.page().total() == 1 && search.page().items().get(0).name().equals("greet"), "search filters by name");
      // M36e: the page shows types in words, so it sends the ids behind the words that match the search
      String greetType = greet.type();
      EditorBrowser.Listing byType = (EditorBrowser.Listing)browser.listing(read, DraftTarget.Kind.COMMAND, "no such text", java.util.List.of(greetType), 1, 8);
      check(byType.page().total() > 0 && byType.page().items().stream().allMatch(item -> item.type().equals(greetType)),
         "a search also finds the definitions of the types it names");
      check(((EditorBrowser.Listing)browser.listing(read, DraftTarget.Kind.COMMAND, "no such text", java.util.List.of("nothing"), 1, 8)).page().total() == 0,
         "a type nothing has finds nothing");
      check(new DefinitionEntry(DraftTarget.Kind.TRIGGER, "t", "triggers/t.yml", false, true, "join, server_switch", "").hasType(java.util.Set.of("server_switch")),
         "a trigger with several events is found by any of them");

      Actor editManual = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Detail detail = (EditorBrowser.Detail)browser.detail(editManual, DraftTarget.Kind.COMMAND, "greet");
      boolean owner = detail.extraFields().stream().anyMatch(field -> field.key().equals("x-owner"));
      check(owner && detail.canEditHere(), "detail preserves x-owner and allows editing the manual entry");
   }

   private static void permissions() throws Exception {
      Path dir = fresh();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor none = actor();

      boolean browseDenied = false;
      try {
         browser.listing(none, DraftTarget.Kind.COMMAND, "", 1, 8);
      } catch (EditorService.EditorPermissionException e) {
         browseDenied = true;
      }

      check(browseDenied, "listing without the browse permission is refused");

      boolean editDenied = false;
      Actor readOnly = actor(EditorPermission.BROWSE);
      try {
         browser.create(readOnly, DraftTarget.Kind.COMMAND, "nope");
      } catch (EditorService.EditorPermissionException e) {
         editDenied = true;
      }

      check(editDenied, "create without the edit permission is refused");
   }

   private static void conflicts() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         added:
           enabled: false
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      check(conflict(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "greet")).contains("already exists"), "create reports the existing name");
      check(conflict(() -> browser.create(editor, DraftTarget.Kind.COMMAND, "bad name")).contains("valid"), "create rejects an invalid name");
      check(conflict(() -> browser.rename(editor, DraftTarget.Kind.COMMAND, "added", "greet")).contains("already exists"), "rename refuses a taken name");

      boolean missing = conflict(() -> browser.rename(editor, DraftTarget.Kind.COMMAND, "ghost", "other")).contains("no command named 'ghost'");
      check(missing, "rename of an unknown name is refused");
   }

   private static String conflict(Runnable action) {
      try {
         action.run();
         return "";
      } catch (EditorBrowser.EditorOperationException e) {
         return e.getMessage();
      }
   }

   private static void create() throws Exception {
      Path dir = fresh();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      String manualBefore = read(dir, "commands/editor-manual.yml");

      EditorBrowser.Operation operation = browser.create(editor, DraftTarget.Kind.COMMAND, "alpha");
      check(operation.validation().ok(), "a new placeholder validates");
      check(save(service, editor, operation), "the placeholder saves");

      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("alpha:") && managed.contains("enabled: false"), "managed file gets a disabled alpha");
      check(read(dir, "commands/editor-manual.yml").equals(manualBefore), "the manual file is byte-for-byte unchanged");

      EditorBrowser.Operation pending = browser.create(editor, DraftTarget.Kind.COMMAND, "beta");
      ManagedFileWriter.Outcome withoutConfirm = service.save(editor, pending.session(), null);
      check(!withoutConfirm.saved(), "saving without a confirmation returns a failure instead of throwing");
   }

   private static void copy() throws Exception {
      Path dir = fresh();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      String manualBefore = read(dir, "commands/editor-manual.yml");

      EditorBrowser.Operation operation = browser.copy(editor, DraftTarget.Kind.COMMAND, "greet", "greet_copy");
      check(operation.validation().ok(), "copying a valid definition validates");
      check(save(service, editor, operation), "the copy saves");

      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("greet_copy:"), "the copy exists under the new name");
      check(managed.contains("x-owner") && managed.contains("ticket"), "unknown fields survive into the copy");
      check(managed.contains("enabled: false"), "the copy is created disabled");
      check(read(dir, "commands/editor-manual.yml").equals(manualBefore), "the copied-from manual file is unchanged");
   }

   private static void rename() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         added:
           enabled: false
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation operation = browser.rename(editor, DraftTarget.Kind.COMMAND, "added", "renamed");
      check(operation.validation().ok() && save(service, editor, operation), "renaming a managed definition saves");
      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("renamed:") && !managed.contains("added:"), "the old key is gone and the new one exists");

      // M36: a renamed definition keeps its place in the file instead of moving to the end
      write(dir.resolve("commands/order.yml"), """
         first:
           enabled: false
         middle:
           enabled: false
         last:
           enabled: false
         """);
      service = service(dir);
      browser = browser(dir, service);
      Actor orderer = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation inPlace = browser.rename(orderer, DraftTarget.Kind.COMMAND, "middle", "centre");
      check(inPlace.validation().ok() && save(service, orderer, inPlace), "renaming the middle definition of three saves");
      String ordered = read(dir, "commands/order.yml");
      check(ordered.indexOf("first:") < ordered.indexOf("centre:") && ordered.indexOf("centre:") < ordered.indexOf("last:") && !ordered.contains("middle:"),
         "a renamed definition keeps its place between its neighbours: " + ordered.replace('\n', '|'));

      Actor manualRenamer = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation manualRename = browser.rename(manualRenamer, DraftTarget.Kind.COMMAND, "greet", "greet2");
      check(manualRename.validation().ok()
            && manualRename.session().target().sourceName().equals("commands/editor-manual.yml"),
         "renaming a manual definition stages changes against the original YAML file");
      Actor manualDeleter = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation manualDelete = browser.delete(manualDeleter, DraftTarget.Kind.COMMAND, "greet");
      check(manualDelete.validation().ok()
            && manualDelete.session().target().sourceName().equals("commands/editor-manual.yml"),
         "deleting a manual definition is allowed in a detached draft");
      Actor manualEnabler = actor(EditorPermission.BROWSE, EditorPermission.EDIT);
      EditorBrowser.Operation manualDisable = browser.setEnabled(manualEnabler, DraftTarget.Kind.COMMAND, "greet", false);
      check(manualDisable.validation().ok()
            && manualDisable.session().target().sourceName().equals("commands/editor-manual.yml"),
         "manual definitions can be enabled or disabled in a detached draft");
   }

   private static void enableDisable() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         added:
           enabled: false
         """);
      write(dir.resolve("triggers/_editor.yml"), """
         later:
           enabled: false
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation disable = browser.setEnabled(editor, DraftTarget.Kind.COMMAND, "added", false);
      check(disable.validation().ok() && save(service, editor, disable), "disabling an already-disabled definition still saves cleanly");

      String triggersBefore = read(dir, "triggers/_editor.yml");
      EditorBrowser.Operation enable = browser.setEnabled(editor, DraftTarget.Kind.TRIGGER, "later", true);
      check(!enable.validation().ok(), "enabling an incomplete trigger fails validation");
      boolean missingOn = enable.validation().feedback().stream().anyMatch(row -> row.isError() && row.detail().contains("'on'"));
      check(missingOn, "the feedback names the missing 'on' field");
      check(read(dir, "triggers/_editor.yml").equals(triggersBefore), "a failed enable leaves the file untouched");
   }

   private static void delete() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         added:
           enabled: false
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      EditorBrowser.Operation operation = browser.delete(editor, DraftTarget.Kind.COMMAND, "added");
      check(operation.validation().ok(), "deleting validates");

      ManagedFileWriter.Outcome withoutConfirm = service.save(editor, operation.session(), null);
      check(!withoutConfirm.saved() && !read(dir, "commands/_editor.yml").isEmpty(), "a delete without confirmation is refused");

      DraftSession.Confirmation confirmation = operation.session().newConfirmation();
      ManagedFileWriter.Outcome saved = service.save(editor, operation.session(), confirmation);
      check(saved.saved() && !read(dir, "commands/_editor.yml").contains("added:"), "a confirmed delete removes the definition");
   }

   private static void cancel() throws Exception {
      Path dir = fresh();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor editor = actor(EditorPermission.BROWSE, EditorPermission.EDIT);

      browser.create(editor, DraftTarget.Kind.COMMAND, "ghost");
      check(browser.currentDraft(editor).isPresent(), "the draft is open");
      check(browser.cancel(editor), "cancel discards the draft");
      check(browser.currentDraft(editor).isEmpty(), "no draft remains after cancel");
      check(!Files.exists(dir.resolve("commands/_editor.yml")), "cancel writes nothing to disk");
   }
}
