import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ActionSlotRegistry;
import com.bachcter.velocityconduit.actions.ChainSettings;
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
import com.bachcter.velocityconduit.editor.TriggerSchema;
import com.bachcter.velocityconduit.editor.schema.CommandSchema;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * M40d: simple first. A definition as YAML is what its file holds, letter by letter with its comments, and with an open draft
 * exactly what a save writes; reading it opens and changes nothing, and who may look may read it. Every part that Weditor puts
 * under More options has its own line that says when it is wanted, in English and Vietnamese.
 */
public final class M40SimpleCheck {
   private static final RegistrySet REGISTRIES = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      directory = Files.createTempDirectory("m40simple");
      try {
         section("a definition as it is saved", M40SimpleCheck::saved);
         section("the open draft", M40SimpleCheck::draft);
         section("the shipped files", M40SimpleCheck::shipped);
         section("over the web", M40SimpleCheck::web);
         section("the words of More options", M40SimpleCheck::words);
      } finally {
         try (Stream<Path> files = Files.walk(directory)) {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
         }
      }

      System.out.println("\nM40 simple first check: " + passed + " passed, " + failed + " failed");
      if (failed > 0) System.exit(1);
   }

   private static final String COMMANDS = """
      # my commands
      commands:

        # said to everybody who asks
        rules:
          type: message_self # the simplest one
          command: /rules
          message: |
            be: kind

            # to all
          subcommands:
            chat: {type: message_self, command: /chat, message: "no spam"}

        flat: {type: message_self, command: /flat, message: x}
        shared: &one
          type: message_self
          # lost on its own
          command: /shared
          message: y
        copy: *one
      """;
   private static final String TRIGGERS = "hello:\n    on: join\n    # first\n    actions:\n    - type: message\n      message: 'hi \"there\"'\n";

   private static void saved() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         EditorBrowser.Source rules = it.source(DraftTarget.Kind.COMMAND, "rules");
         String file = COMMANDS.substring(COMMANDS.indexOf("  # said"), COMMANDS.indexOf("\n  flat:"));
         check(rules.yaml().equals("commands:\n" + file) && rules.comments() && !rules.fromDraft(), "it is the text of the file, comments and all\n" + rules.yaml());
         check(rules.file().equals("commands/mine.yml"), "with the file it is in " + rules.file());
         EditorBrowser.Source flat = it.source(DraftTarget.Kind.COMMAND, "flat");
         check(same(flat.yaml(), "commands", "flat", COMMANDS), "one that is written on a single line " + flat);
         EditorBrowser.Source shared = it.source(DraftTarget.Kind.COMMAND, "shared");
         check(!shared.comments() && same(shared.yaml(), "commands", "shared", COMMANDS) && !shared.yaml().contains("&one"), "one with an anchor stands alone, and says that its comments are left out " + shared);
         EditorBrowser.Source hello = it.source(DraftTarget.Kind.TRIGGER, "hello");
         check(hello.yaml().startsWith("triggers:\n  hello:\n") && hello.yaml().contains("# first") && same(hello.yaml(), "triggers", "hello", "triggers:\n" + TRIGGERS.indent(2)), "a file without 'triggers:' at its top " + hello.yaml());
         check(refused(it, "nobody"), "one that is not there");
      }
      try (Editor windows = new Editor(COMMANDS.replace("\n", "\r\n"), TRIGGERS)) {
         check(!windows.source(DraftTarget.Kind.COMMAND, "rules").yaml().contains("\r"), "the line ends of Windows are no part of it");
      }
   }

   private static void draft() throws Exception {
      try (Editor it = new Editor(COMMANDS, TRIGGERS)) {
         byte[] before = Files.readAllBytes(it.folder.resolve("commands/mine.yml"));
         DraftSession draft = it.service.open(it.actor, new DraftTarget(DraftTarget.Kind.COMMAND, "rules", Path.of("commands/mine.yml")));
         draft.document().set("commands.rules.cooldown", "5m");
         String dump = draft.document().dump();
         int revision = draft.revision();
         EditorBrowser.Source open = it.source(DraftTarget.Kind.COMMAND, "rules");
         check(open.fromDraft() && open.yaml().contains("    cooldown: 5m\n") && open.yaml().contains("# the simplest one"), "the change is in it, and the rest as it was " + open.yaml());
         check(!it.source(DraftTarget.Kind.COMMAND, "flat").fromDraft() && !it.source(DraftTarget.Kind.TRIGGER, "hello").fromDraft(), "the others are read as saved");
         check(!it.browser.source(new Person(Set.of(EditorPermission.BROWSE)), DraftTarget.Kind.COMMAND, "rules").fromDraft(), "nobody sees the draft of another");
         check(draft.document().dump().equals(dump) && draft.revision() == revision && Arrays.equals(before, Files.readAllBytes(it.folder.resolve("commands/mine.yml"))), "neither the draft nor the file is touched");

         it.service.validate(it.actor, draft);
         var written = it.service.save(it.actor, draft, draft.newConfirmation());
         String now = Files.readString(it.folder.resolve("commands/mine.yml"));
         check(written.saved() && now.contains(open.yaml().substring("commands:\n".length())), "and it is what the save writes " + written.error());
      }
   }

   /** Every definition of the files the plugin brings, and of the longer ones from before 1.10. */
   private static void shipped() throws Exception {
      for (String[] pair : new String[][] {{"src/main/resources/default-commands.yaml", "src/main/resources/default-triggers.yaml"},
         {"tools/check/fixtures/example-commands.yaml", "tools/check/fixtures/example-triggers.yaml"}}) {
         String commands = Files.readString(Path.of(pair[0])), triggers = Files.readString(Path.of(pair[1]));
         try (Editor it = new Editor(commands, triggers)) {
            int count = 0;
            Set<String> wrong = new TreeSet<>();
            for (DraftTarget.Kind kind : DraftTarget.Kind.values()) {
               for (var entry : it.browser.catalog().all(kind)) {
                  EditorBrowser.Source one = it.source(kind, entry.name());
                  count++;
                  if (!one.comments() || !same(one.yaml(), kind.directory(), entry.name(), kind == DraftTarget.Kind.COMMAND ? commands : triggers)) wrong.add(entry.name());
               }
            }
            check(count > 0 && wrong.isEmpty(), count + " definitions of " + pair[0] + " and its triggers " + wrong);
         }
      }
   }

   private static void web() throws Exception {
      for (Set<String> permissions : List.of(Set.of(EditorPermission.BROWSE), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         try (Editor it = new Editor(COMMANDS, TRIGGERS, permissions)) {
            it.serve();
            JsonObject answer = it.json("GET", "/api/commands/rules/yaml", 200);
            check(answer.keySet().equals(Set.of("file", "yaml", "comments", "fromDraft")) && answer.get("yaml").getAsString().equals(it.source(DraftTarget.Kind.COMMAND, "rules").yaml()), "who may look may read it " + permissions);
            check(it.json("GET", "/api/commands/nobody/yaml", 404).toString().contains("noNamed2") && it.json("GET", "/api/triggers/rules/yaml", 404) != null, "one that is not there, or is of the other kind");
            check(it.send("POST", "/api/commands/rules/yaml").statusCode() == 405, "it is only read");
            Files.writeString(it.folder.resolve("commands/mine.yml"), "commands: [broken");
            check(it.json("GET", "/api/commands/rules/yaml", 422).toString().contains("diag.export.cannotShow"), "a file that broke meanwhile is said, not an error of the server");
         }
      }
      try (Editor it = new Editor(COMMANDS, TRIGGERS, Set.of(EditorPermission.BROWSE))) {
         it.serve();
         it.actor.permissions = Set.of();
         int status = it.send("GET", "/api/commands/rules/yaml").statusCode();
         check(status == 401 || status == 403, "who may no longer look reads nothing " + status);
      }
   }

   private static void words() throws Exception {
      Set<String> parts = new LinkedHashSet<>(List.of("subcommands"));
      for (String type : REGISTRIES.commands().ids()) {
         CommandSchema.form(REGISTRIES.commands(), type).fields().stream().filter(field -> !field.required() && !field.key().equals("enabled") && !field.key().equals("actions") && !field.key().equals("to-run")).forEach(field -> parts.add(field.key()));
      }
      TriggerSchema schema = new TriggerSchema(REGISTRIES);
      for (String[] scene : new String[][] {{"join", null}, {"schedule", "proxy"}}) {
         Set<String> groups = new LinkedHashSet<>();
         for (TriggerSchema.FieldView view : schema.fieldViews(Set.of(scene[0]), scene[1])) {
            if (!schema.rule(TriggerSchema.Field.valueOf(view.key().toUpperCase(Locale.ROOT)), Set.of(scene[0]), scene[1]).shown()) continue;
            if ((view.advanced() || view.group().equals(TriggerSchema.GROUP_AFTER_ACTIONS)) && groups.add(view.group())) parts.add(view.key());
         }
      }
      REGISTRIES.slots().all().stream().filter(slot -> slot.owner() == ActionSlotRegistry.Owner.TRIGGER && !slot.required()).forEach(slot -> parts.add(slot.key()));
      check(parts.containsAll(List.of("aliases", "view_permission", "message", "conditions", "proxy_conditions", "on_failure", "on_error", "then")), "the parts that can be empty " + parts);
      for (String language : List.of("en", "vi")) {
         YamlDocument words = DraftDocuments.load(Files.readString(Path.of("src/main/resources/lang/" + language + ".yml")));
         var why = words.getSection("ui.optionWhy");
         Set<String> have = new TreeSet<>(why.getRoutesAsStrings(false)), want = new TreeSet<>();
         parts.forEach(part -> want.add(part.replace('-', '_')));
         check(have.equals(want), language + ": each has its line, and no line is left over " + have + " " + want);
         check(have.stream().allMatch(key -> why.getString(key).length() <= 100 && !why.getString(key).endsWith(".")), language + ": a line is short");
      }
   }

   // ---- helpers ------------------------------------------------------------------------------------------------------------

   private static boolean same(String yaml, String wrapper, String name, String file) throws Exception {
      YamlDocument whole = DraftDocuments.load(file), alone = DraftDocuments.load(yaml);
      var one = alone.getSection(wrapper);
      var expected = whole.isSection(wrapper) ? whole.getSection(wrapper) : whole;
      if (one == null || one.getSection(name) == null) return false;
      return alone.getKeys().size() == 1 && one.getKeys().size() == 1 && plain(one.getSection(name)).equals(plain(expected.getSection(name)));
   }

   private static String plain(dev.dejvokep.boostedyaml.block.implementation.Section section) {
      return section.getStringRouteMappedValues(true).entrySet().stream().filter(entry -> !(entry.getValue() instanceof dev.dejvokep.boostedyaml.block.implementation.Section)).toList().toString();
   }

   private static boolean refused(Editor it, String name) throws Exception {
      try {
         it.source(DraftTarget.Kind.COMMAND, name);
         return false;
      } catch (EditorBrowser.EditorOperationException expected) {
         return true;
      }
   }

   private static final class Person implements EditorActor {
      private final UUID id = UUID.randomUUID();
      private volatile Set<String> permissions;

      Person(Set<String> permissions) {
         this.permissions = permissions;
      }

      @Override
      public UUID id() {
         return this.id;
      }

      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   /** One file of commands and one of triggers in a folder of their own, with the editor on top. */
   private static final class Editor implements AutoCloseable {
      final Path folder;
      final EditorService service;
      final EditorBrowser browser;
      final Person actor;
      private final HttpClient client = HttpClient.newHttpClient();
      private WebServer server;
      private String cookie;
      private String token;

      Editor(String commands, String triggers) throws Exception {
         this(commands, triggers, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
      }

      Editor(String commands, String triggers, Set<String> permissions) throws Exception {
         this.folder = Files.createTempDirectory(directory, "one");
         for (String kind : List.of("commands", "triggers")) {
            Files.createDirectories(this.folder.resolve(kind));
            Files.writeString(this.folder.resolve(kind + "/mine.yml"), kind.equals("commands") ? commands : triggers);
         }
         YamlDocument first = DraftDocuments.read(this.folder.resolve("commands/mine.yml")), second = DraftDocuments.read(this.folder.resolve("triggers/mine.yml"));
         ConfigManager.Source one = new ConfigManager.Source("commands/mine.yml", first.getSection("commands"));
         ConfigManager.Source two = new ConfigManager.Source("triggers/mine.yml", second.isSection("triggers") ? second.getSection("triggers") : second);
         DraftValidator.Context context = new DraftValidator.Context(List.of(one), List.of(two), ChainSettings.DEFAULTS, REGISTRIES);
         this.service = new EditorService(this.folder, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         this.browser = new EditorBrowser(this.service, () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources()));
         this.actor = new Person(permissions);
      }

      EditorBrowser.Source source(DraftTarget.Kind kind, String name) throws Exception {
         return this.browser.source(this.actor, kind, name);
      }

      void serve() throws Exception {
         WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 900_000L);
         this.server = new WebServer(this.browser, sessions, id -> this.actor, () -> config, message -> { }, message -> { }, System::currentTimeMillis);
         if (!this.server.start()) throw new IllegalStateException("the web server did not start");
         HttpRequest redeem = HttpRequest.newBuilder(this.uri("/api/session/redeem")).header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(this.actor.id()) + "\"}")).build();
         HttpResponse<String> signedIn = this.client.send(redeem, HttpResponse.BodyHandlers.ofString());
         this.cookie = signedIn.headers().firstValue("set-cookie").orElse("").split(";")[0];
         this.token = JsonParser.parseString(signedIn.body()).getAsJsonObject().get("csrfToken").getAsString();
      }

      private URI uri(String path) {
         return URI.create("http://127.0.0.1:" + this.server.port() + path);
      }

      HttpResponse<String> send(String method, String path) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(this.uri(path)).header("Cookie", this.cookie).header("X-CSRF-Token", this.token).header("Content-Type", "application/json")
            .method(method, method.equals("GET") ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString("{}"));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      JsonObject json(String method, String path, int status) throws Exception {
         HttpResponse<String> answer = this.send(method, path);
         if (answer.statusCode() != status) throw new IllegalStateException(method + " " + path + " " + answer.statusCode() + " " + answer.body());
         return JsonParser.parseString(answer.body()).getAsJsonObject();
      }

      @Override
      public void close() {
         if (this.server != null) this.server.stop();
      }
   }

   private static void section(String name, Body body) {
      System.out.println("-- " + name);
      try {
         body.run();
      } catch (Throwable error) {
         error.printStackTrace(System.out);
         failed++;
         System.out.println("  FAIL stopped by " + error);
      }
   }

   private static void check(boolean ok, String name) {
      System.out.println((ok ? "  ok   " : "  FAIL ") + name.lines().findFirst().orElse(""));
      if (!ok) System.out.println(name);
      if (ok) passed++; else failed++;
   }
}
