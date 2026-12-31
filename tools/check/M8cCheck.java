import com.bachcter.velocityconduit.CommandsManager;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionTypeRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.CommandForms;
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
import com.bachcter.velocityconduit.editor.schema.ActionSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.editor.schema.FieldSpec;
import com.bachcter.velocityconduit.types.CommandFactory;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.types.CommandType;
import com.bachcter.velocityconduit.types.CommandTypeRegistry;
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
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * M8c pure-logic checks: the type-specific command forms and the action-list builder. No proxy, no Velocity runtime.
 *
 * <p>Covers the M8c acceptance criteria: only the fields valid for a command/action type are offered; a field that
 * does not belong to a type is refused; unknown fields survive an edit; and the action list can be added to, edited,
 * reordered and deleted through a validated draft. A drift guard links the editor schema to the real parsers so the
 * form can never offer a field the parser does not read, or a type it does not accept.
 */
public class M8cCheck {
   private static int passed;
   private static int failed;

   private static final String MANUAL_COMMANDS = """
      greet:
        command: greet [message:greedy_string]
        type: broadcast
        message: "Hello %player%"
        x-owner: ops-team
      """;

   public static void main(String[] args) throws Exception {
      section("drift: command schema matches CommandType and the parser", M8cCheck::commandSchemaDrift);
      section("drift: action schema matches ActionParser for a command sequence", M8cCheck::actionSchemaDrift);
      section("command form: only the type's fields, foreign fields kept", M8cCheck::commandFormView);
      section("apply form: unknown fields survive, values are written", M8cCheck::applyFormPreserves);
      section("type switch keeps every field; stale known fields become inactive", M8cCheck::typeSwitch);
      section("field restrictions and clearing", M8cCheck::fieldRestrictions);
      section("action builder: add, edit, delete, reorder", M8cCheck::actionBuilder);
      section("action builder: type/field/scope restrictions", M8cCheck::actionRestrictions);
      section("a builder session accumulates in one draft and saves once", M8cCheck::builderSession);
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

   private static Actor editor() {
      return actor(EditorPermission.BROWSE, EditorPermission.EDIT);
   }

   private static Path fresh() throws Exception {
      Path dir = Files.createTempDirectory("m8c-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      write(dir.resolve("commands/editor-manual.yml"), MANUAL_COMMANDS);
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
      return service.save(actor, operation.session(), operation.session().newConfirmation()).saved();
   }

   private static Problems parseCommand(String name, String yaml) throws Exception {
      Problems problems = new Problems();
      YamlDocument document = DraftDocuments.load(yaml);
      Section section = document.getSection(name);
      CommandFactory.create(name, section, "check > " + name, problems);
      return problems;
   }

   private static boolean mentions(Problems problems, String fragment) {
      return problems.entries().stream().anyMatch(entry -> entry.message().contains(fragment));
   }

   // ---- drift guards ---------------------------------------------------------------------------------

   private static void commandSchemaDrift() throws Exception {
      CommandTypeRegistry commands = RegistrySet.builtIns().build().commands();
      check(commands.ids().size() == CommandType.values().length, "the editor offers every CommandType and no more");
      boolean allParse = true;
      for (String type : commands.ids()) {
         allParse &= commands.find(type) != null;
      }

      check(allParse, "every editor command type is accepted by the registry");

      for (String type : commands.ids()) {
         Problems problems = parseCommand("alpha", commandSample(type));
         check(!problems.hasErrors(), "a " + type + " built from every schema field parses without errors");
         boolean unknownField = problems.entries().stream().anyMatch(entry -> entry.message().contains("unknown field"));
         check(!unknownField, "no schema field of a " + type + " is reported as unknown");
      }

      // A field that belongs to another type must not be offered, and the editor knows exactly the schema keys.
      check(!CommandSchema.allKnownKeys(commands).contains("x-owner"), "a foreign key is not part of the command schema");
      check(CommandSchema.allKnownKeys(commands).contains("view_permission") && !CommandSchema.typeSpecificKeys(commands, "message_self").contains("view_permission"),
         "view_permission is known, but not valid for message_self");
   }

   private static String commandSample(String type) {
      String commandLine = switch (type) {
         case "message_other_player" -> "/alpha [otherPlayer:player]";
         case "find" -> "/alpha [who:player]";
         case "reply" -> "/alpha [text:greedy_string]";
         default -> "/alpha";
      };
      String common = "  command: " + commandLine + "\n"
         + "  aliases: [a]\n"
         + "  permission: vc.alpha\n"
         + "  sound: ui.toast.in\n"
         + "  enabled: true\n";
      String body = switch (type) {
         case "broadcast" -> "  message: hello\n  view_permission: vc.view\n";
         case "message_self", "message_other_player" -> "  message: hello\n";
         case "sequence" -> "  actions:\n    - type: message\n      message: hello\n";
         case "console_command" -> "  to-run:\n    1:\n      executes-on: console\n      runs-on: velocity\n      command: say hi\n";
         case "server" -> "  server: lobby\n  message: hello\n";
         case "alias" -> "  runs: home\n";
         case "list" -> "  line: hello\n  header: hi\n  empty: none\n  server: [lobby]\n  with_permission: vc.staff\n  per_page: 5\n";
         case "find" -> "  message: hello\n  offline: gone\n";
         case "reply" -> "  message: hello\n  sent: sent\n  nobody: none\n";
         case "toggle" -> "  variable: alerts\n  message_on: on\n  message_off: off\n  starts_on: true\n".replace(": on\n", ": yes it is\n").replace(": off\n", ": no it is not\n");
         case "block" -> "  message: hello\n";
         default -> "";
      };
      return "alpha:\n  type: " + type + "\n" + common + body;
   }

   private static void actionSchemaDrift() throws Exception {
      List<String> offered = ActionSchema.types(RegistrySet.builtIns().build().actions(), ActionTypeRegistry.Scope.COMMAND);
      check(offered.contains("message") && offered.contains("delay"), "a command sequence offers the player actions and delay");
      check(offered.contains("run_trigger") && offered.contains("run_random"), "M43d: a command sequence offers the chain actions");
      check(offered.contains("console_command") && offered.contains("player_command"), "it offers console_command and player_command");

      for (String type : offered) {
         Problems problems = parseCommand("alpha", sequenceSample(actionSample(type)));
         check(!problems.hasErrors(), "a sequence with a '" + type + "' action parses without errors");
         boolean unknown = problems.entries().stream().anyMatch(entry -> entry.message().contains("unknown field"));
         check(!unknown, "no field of a '" + type + "' action is reported as unknown");
      }

      // A known field of a different type must be reported as unknown by the parser: the schema is not a superset.
      Problems smuggled = parseCommand("alpha", sequenceSample("- type: message\n  message: hi\n  view_permission: vc.view\n"));
      check(mentions(smuggled, "unknown field 'view_permission'"), "the parser refuses a field the schema does not allow for the type");

      Problems chain = parseCommand("alpha", sequenceSample("- type: run_trigger\n  trigger: other\n"));
      check(!chain.hasErrors(), "and the parser takes 'run_trigger' there");
      for (String commandAction : List.of("console_command", "player_command")) {
         Problems problems = parseCommand("alpha", sequenceSample("- type: " + commandAction + "\n  command: say hi\n"));
         check(!problems.hasErrors(), "the parser accepts '" + commandAction + "' inside a command sequence " + problems.entries());
      }
   }

   private static String sequenceSample(String actions) {
      return "alpha:\n  type: sequence\n  command: /alpha\n  enabled: true\n  actions:\n" + indent(actions, "    ");
   }

   private static String actionSample(String type) {
      return switch (type) {
         case "message" -> "- type: message\n  message: hello\n";
         case "broadcast" -> "- type: broadcast\n  message: hello\n  view_permission: vc.view\n";
         case "title" -> "- type: title\n  title: hi\n  subtitle: sub\n  fade-in: 10\n  stay: 70\n  fade-out: 20\n";
         case "actionbar" -> "- type: actionbar\n  message: hi\n";
         case "bossbar" -> "- type: bossbar\n  message: hi\n  color: yellow\n  overlay: progress\n  progress: 0.5\n  duration: 8s\n";
         case "sound" -> "- type: sound\n  sound: ui.toast.in\n  volume: 1.0\n  pitch: 1.0\n";
         case "delay" -> "- delay: 2s\n- type: message\n  message: after\n";
         default -> "- type: message\n  message: hi\n";
      };
   }

   private static String indent(String text, String prefix) {
      StringBuilder out = new StringBuilder();
      for (String line : text.split("\n", -1)) {
         if (line.isEmpty()) {
            continue;
         }

         out.append(prefix).append(line).append('\n');
      }

      return out.toString();
   }

   // ---- command form ---------------------------------------------------------------------------------

   private static void commandFormView() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: broadcast
           command: /alpha
           message: hi
           view_permission: vc.view
           x-owner: ops-team
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor reader = actor(EditorPermission.BROWSE);

      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)browser.commandForm(reader, DraftTarget.Kind.COMMAND, "alpha");
      check(form.type().equals("broadcast"), "the form reports the current type");
      boolean hasMessage = form.fields().stream().anyMatch(field -> field.key().equals("message"));
      boolean hasView = form.fields().stream().anyMatch(field -> field.key().equals("view_permission"));
      boolean hasActions = form.fields().stream().anyMatch(field -> field.key().equals("actions"));
      check(hasMessage && hasView && !hasActions, "a broadcast form shows message and view_permission, not actions");
      check(form.extraFields().stream().anyMatch(field -> field.key().equals("x-owner")), "the form lists x-owner as an extra field");

      // The same fields are offered with the schema's help text and current values.
      EditorBrowser.FormField message = form.fields().stream().filter(field -> field.key().equals("message")).findFirst().orElseThrow();
      check(message.value().equals("hi") && message.required(), "the message field shows its value and is marked required");

      Actor manualEditor = editor();
      EditorBrowser.CommandForm manual = (EditorBrowser.CommandForm)browser.commandForm(manualEditor, DraftTarget.Kind.COMMAND, "greet");
      check(manual.canEditHere(), "a hand-written command's form remains editable with edit permission");
   }

   private static void applyFormPreserves() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: message_self
           command: /alpha
           message: old
           enabled: false
           x-owner: ops-team
           x-meta:
             ticket: 4711
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();

      Map<String, Object> fields = new LinkedHashMap<>();
      fields.put("message", "new");
      fields.put("sound", "ui.toast.in");
      EditorBrowser.Operation operation = browser.applyCommandForm(actor, DraftTarget.Kind.COMMAND, "alpha", "message_self", fields);
      check(operation.validation().ok(), "the edited form validates");
      check(save(service, actor, operation), "the edited form saves");

      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("message: new") && managed.contains("sound: ui.toast.in"), "the new values are written");
      check(managed.contains("x-owner") && managed.contains("ticket"), "the unknown fields survive the form edit");

      String manualBefore = read(dir, "commands/editor-manual.yml");
      check(manualBefore.contains("greet"), "the hand-written file is untouched");
   }

   private static void typeSwitch() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: broadcast
           command: /alpha
           message: hi
           view_permission: vc.view
           x-owner: ops-team
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();

      EditorBrowser.Operation operation = browser.applyCommandForm(actor, DraftTarget.Kind.COMMAND, "alpha", "message_self", Map.of());
      EditorBrowser.CommandForm form = (EditorBrowser.CommandForm)browser.draftCommandForm(actor, DraftTarget.Kind.COMMAND, "alpha");
      check(form.inactiveFields().stream().anyMatch(f -> f.key().equals("view_permission")), "the form lists the kept field as inactive");
      check(form.fields().stream().noneMatch(f -> f.key().equals("view_permission")), "an inactive field is not offered as an active input");
      check(form.inactiveFields().stream().noneMatch(f -> f.key().equals("x-owner")), "an unknown field is not reported as inactive");
      check(form.parameters().isEmpty(), "a command without parameters shows none");

      check(operation.validation().ok() && save(service, actor, operation), "switching the type to message_self saves");
      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("type: message_self"), "the new type is written");
      check(managed.contains("message: hi"), "a field shared by both types is kept");
      check(managed.contains("view_permission: vc.view"), "a field only valid for the old type is kept, not removed");
      check(managed.contains("x-owner"), "an unknown field is still kept");

      EditorBrowser.Operation cleared = browser.clearCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "view_permission");
      check(cleared.validation().ok() && save(service, actor, cleared), "an inactive field is removed only by the explicit clear");
      check(!read(dir, "commands/_editor.yml").contains("view_permission"), "the cleared field is gone");
      check(read(dir, "commands/_editor.yml").contains("x-owner"), "clearing one field keeps the others");
   }

   private static void fieldRestrictions() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: broadcast
           command: /alpha
           message: hi
           x-owner: ops-team
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();
      Actor reader = actor(EditorPermission.BROWSE);

      check(expectMessage(() -> browser.setCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "actions", List.of("x"))).contains("not valid for a broadcast"),
         "setting a sequence-only field on a broadcast is refused");
      check(expectMessage(() -> browser.clearCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "x-owner")).contains("not an editor field"),
         "clearing a foreign field is refused");
      check(expectMessage(() -> browser.setCommandField(reader, DraftTarget.Kind.COMMAND, "alpha", "message", "x")).contains("permission"),
         "setting a field without edit permission is refused");
      EditorBrowser.Operation manualEdit = browser.setCommandField(actor, DraftTarget.Kind.COMMAND, "greet", "message", "updated");
      check(manualEdit.validation().ok()
            && manualEdit.session().target().sourceName().equals("commands/editor-manual.yml"),
         "editing a hand-written command stages changes against its original YAML source");
   }

   private static String expectMessage(Runnable action) {
      try {
         action.run();
         return "";
      } catch (RuntimeException e) {
         return e.getMessage() == null ? "" : e.getMessage();
      }
   }

   // ---- action builder -------------------------------------------------------------------------------

   private static void actionBuilder() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: sequence
           command: /alpha
           actions:
             - type: message
               message: first
               x-note: keep-me
             - type: sound
               sound: ui.toast.in
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();

      EditorBrowser.ActionList list = (EditorBrowser.ActionList)browser.actionList(actor, DraftTarget.Kind.COMMAND, "alpha");
      check(list.entries().size() == 2 && list.entries().get(0).type().equals("message"), "the list shows the entries in order");
      check(list.entries().get(0).foreignFields().contains("x-note"), "the list points out a foreign field inside an action");

      EditorBrowser.Operation edit = browser.editAction(actor, DraftTarget.Kind.COMMAND, "alpha", 0, null, Map.of("message", "second"));
      check(edit.validation().ok(), "editing an action's field validates");

      EditorBrowser.Operation add = browser.addAction(actor, DraftTarget.Kind.COMMAND, "alpha", "delay", Map.of("delay", "2s"));
      check(add.validation().ok(), "adding a delay validates");

      EditorBrowser.Operation move = browser.moveAction(actor, DraftTarget.Kind.COMMAND, "alpha", 0, 1);
      check(move.validation().ok(), "reordering validates");

      EditorBrowser.Operation remove = browser.deleteAction(actor, DraftTarget.Kind.COMMAND, "alpha", 0);
      check(remove.validation().ok(), "deleting validates");
      check(save(service, actor, remove), "the built action list saves");

      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("second"), "the edited value is written");
      check(managed.contains("x-note"), "the foreign field inside an action survives");
      check(managed.contains("delay: 2s"), "the added delay is written");
      check(!managed.contains("first"), "the deleted entry is gone");
      check(countOccurrences(managed, "- type:") + countOccurrences(managed, "- delay:") == 2, "two entries remain after add, move and delete");
   }

   private static int countOccurrences(String text, String needle) {
      int count = 0;
      int index = text.indexOf(needle);
      while (index >= 0) {
         count++;
         index = text.indexOf(needle, index + needle.length());
      }

      return count;
   }

   private static void actionRestrictions() throws Exception {
      Path dir = fresh();
      write(dir.resolve("commands/_editor.yml"), """
         alpha:
           type: sequence
           command: /alpha
           actions:
             - type: message
               message: hi
         beta:
           type: broadcast
           command: /beta
           message: nope
         """);
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();

      check(expectMessage(() -> browser.addAction(actor, DraftTarget.Kind.COMMAND, "beta", "message", Map.of("message", "x"))).contains("sequence"),
         "adding an action to a non-sequence command is refused");
      check(expectMessage(() -> browser.addAction(actor, DraftTarget.Kind.COMMAND, "alpha", "teleport", Map.of("trigger", "t"))).contains("not a valid action type"),
         "an action type that does not exist is refused inside a command sequence");
      check(expectMessage(() -> browser.addAction(actor, DraftTarget.Kind.COMMAND, "alpha", "title", Map.of("message", "x"))).contains("not valid for a title"),
         "a field of another action type is refused");
      check(expectMessage(() -> browser.deleteAction(actor, DraftTarget.Kind.COMMAND, "alpha", 9)).contains("no action at position"),
         "deleting an out-of-range entry is refused");

      // Required fields are refused before an incomplete action can enter the detached draft.
      check(expectMessage(() -> browser.addAction(actor, DraftTarget.Kind.COMMAND, "alpha", "message", Map.of()))
            .contains("required field 'message'"),
         "a message action without text is rejected by the shared editor operation");

      EditorBrowser.ActionList list = (EditorBrowser.ActionList)browser.actionList(actor, DraftTarget.Kind.COMMAND, "alpha");
      check(list.entries().size() == 1, "the rejected action was never added to the read view");
   }

   private static void builderSession() throws Exception {
      Path dir = fresh();
      EditorService service = service(dir);
      EditorBrowser browser = browser(dir, service);
      Actor actor = editor();

      // create -> form -> actions -> save, all in the same admin draft (one confirm writes it once).
      EditorBrowser.Operation created = browser.create(actor, DraftTarget.Kind.COMMAND, "gamma");
      browser.applyCommandForm(actor, DraftTarget.Kind.COMMAND, "gamma", "sequence", Map.of("command", "/gamma"));
      browser.addAction(actor, DraftTarget.Kind.COMMAND, "gamma", "message", Map.of("message", "hello"));
      EditorBrowser.Operation last = browser.addAction(actor, DraftTarget.Kind.COMMAND, "gamma", "sound", Map.of("sound", "ui.toast.in"));
      check(last.validation().ok(), "the accumulated draft validates");
      check(last.session() == created.session(), "every builder step stays in the same draft");
      check(save(service, actor, last), "one confirm saves the whole session");

      String managed = read(dir, "commands/_editor.yml");
      check(managed.contains("gamma:") && managed.contains("type: sequence"), "the new command is a sequence");
      check(managed.contains("- type: message") && managed.contains("- type: sound"), "both actions were written together");
   }
}
