import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.VelocityConduit;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.ConsoleSlash;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.CheckUp;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DefinitionFileManager;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.ImportService;
import com.bachcter.velocityconduit.editor.ManagedFileWriter;
import com.bachcter.velocityconduit.editor.PresetFile;
import com.bachcter.velocityconduit.editor.PresetService;
import com.bachcter.velocityconduit.i18n.Text;
import com.bachcter.velocityconduit.registry.RegistrySet;
import com.bachcter.velocityconduit.util.Problems;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.event.command.CommandExecuteEvent;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.proxy.Player;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * M40a: the way into the plugin. Which server has nothing of its own yet, so that Weditor asks what it wants to do; that a
 * file nobody could read is named in the check-up; that the console takes the plugin's command with its slash; that a server
 * shortcut is called like the server it leads to; that no preset tells a player about a command that is not there; and that
 * whoever saved a first command is not warned about what is in order.
 */
public final class M40StartCheck {
   private static final RegistrySet VOCABULARY = RegistrySet.builtIns().build();
   private static int passed;
   private static int failed;
   private static Path directory;

   private interface Body {
      void run() throws Exception;
   }

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      directory = Files.createTempDirectory("m40start");
      section("a server with nothing of its own", M40StartCheck::fresh);
      section("a file that cannot be read", M40StartCheck::unread);
      section("a slash in the console", M40StartCheck::slash);
      section("a shortcut is called like its server", M40StartCheck::shortcut);
      section("a preset only speaks of what is there", M40StartCheck::pointless);
      section("a save warns of nothing that is in order", M40StartCheck::saved);
      try (Stream<Path> files = Files.walk(directory)) {
         for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(file);
      }

      System.out.println("\nM40StartCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---------------------------------------------------------------- nothing of its own

   private static final String SAY = "    type: message_self\n    command: /%s\n    message: hi\n";
   private static final String GREET = "    on: first_join\n    actions:\n    - type: message\n      message: hi\n";

   private static void fresh() throws Exception {
      String commands = shipped("commands"), triggers = shipped("triggers");
      check(isFresh(Map.of("commands/default.yaml", commands, "triggers/default.yaml", triggers)), "as it was installed");
      check(isFresh(Map.of("commands/default.yaml", commands, "triggers/default.yaml", "triggers:\n  welcome:\n    enabled: false\n" + GREET + "  rules:\n    enabled: false\n" + GREET)),
         "with the examples of 1.10, all switched off");
      check(isFresh(Map.of("commands/default.yaml", commands.replace("enabled: true", "enabled: false"), "triggers/default.yaml", triggers)), "with /showcase switched off");
      check(isFresh(Map.of()), "with no definition at all");
      check(!isFresh(Map.of("commands/default.yaml", commands, "triggers/default.yaml", "triggers:\n  welcome:\n" + GREET)), "no longer once an example is switched on");
      check(!isFresh(Map.of("commands/default.yaml", commands, "triggers/default.yaml", "triggers:\n  showcase:\n" + GREET)), "a trigger that happens to be called showcase is not the example");
      check(!isFresh(Map.of("commands/default.yaml", commands, "commands/spawn.yml", "commands:\n  spawn:\n" + SAY.formatted("spawn"))), "no longer with a command of its own");
      check(!isFresh(Map.of("commands/default.yaml", commands, "triggers/news.yml", "triggers:\n  news:\n    enabled: false\n" + GREET)), "nor with a trigger of its own that is switched off");

      Path data = folder(Map.of("commands/default.yaml", commands, "triggers/default.yaml", triggers, "triggers/mine.yml", "triggers: [\n"));
      ConfigManager config = loaded(data, new Problems());
      check(!browser(data, () -> context(config)).fresh(), "nor when it has a file that cannot be read");
   }

   private static boolean isFresh(Map<String, String> files) throws Exception {
      Path data = folder(files);
      List<ConfigManager.Source> commands = sources(files, "commands"), triggers = sources(files, "triggers");
      return browser(data, () -> new DraftValidator.Context(commands, triggers, ChainSettings.DEFAULTS, VOCABULARY)).fresh();
   }

   private static List<ConfigManager.Source> sources(Map<String, String> files, String kind) throws Exception {
      List<ConfigManager.Source> out = new ArrayList<>();
      for (Map.Entry<String, String> file : files.entrySet()) {
         if (file.getKey().startsWith(kind + "/")) out.add(new ConfigManager.Source(file.getKey(), DraftDocuments.load(file.getValue()).getSection(kind)));
      }
      return out;
   }

   // ---------------------------------------------------------------- files nobody could read

   private static void unread() throws Exception {
      Path data = folder(Map.of("commands/default.yaml", shipped("commands"), "commands/broken.yml", "commands:\n  spawn:\n   type: [\n", "triggers/default.yaml", shipped("triggers"),
         "triggers/empty.yml", "triggers:\n"));
      ConfigManager config = loaded(data, new Problems());
      List<String> files = config.getUnread().stream().map(entry -> entry.where().split(" > ")[0]).toList();
      check(files.equals(List.of("commands/broken.yml", "triggers/empty.yml")), "a start keeps why a file could not be read " + files);
      CheckUp.Result result = CheckUp.run(context(config), List.of("lobby"), List.of(), 0L);
      check(result.count(CheckUp.Level.FAULT) == 2 && result.findings().stream().map(CheckUp.Finding::file).toList().equals(files), "the check-up names each of them as a problem " + result.findings());
      check(result.findings().get(1).text().english().contains("triggers: {}"), "and says what an empty file holds: " + result.findings().get(1).text().english());

      Files.writeString(data.resolve("commands/broken.yml"), "commands:\n  spawn:\n" + SAY.formatted("spawn"));
      check(!config.reload(new Problems(), false) && config.getUnread().size() == 2, "a reload that is refused changes nothing");
      Files.writeString(data.resolve("triggers/empty.yml"), "triggers: {}\n");
      check(config.reload(new Problems(), false) && config.getUnread().isEmpty(), "once the files are right, nothing is left of it");
      check(CheckUp.run(context(config), List.of("lobby"), List.of(), 0L).findings().isEmpty(), "and the check-up is content");
      check(shipped("triggers").endsWith("\ntriggers: {}\n"), "the file a new server has says it the same way");
   }

   private static ConfigManager loaded(Path data, Problems problems) throws Exception {
      M1Runtime.setField(VelocityConduit.instance, "dataDirectory", data);
      ConfigManager config = new ConfigManager(VelocityConduit.instance);
      config.reload(problems, true);
      return config;
   }

   private static DraftValidator.Context context(ConfigManager config) {
      return new DraftValidator.Context(config.getSources(), config.getTriggerSources(), config.getChainSettings(), VOCABULARY, null, config.getUnread());
   }

   // ---------------------------------------------------------------- the console

   private static void slash() {
      ConsoleSlash both = new ConsoleSlash(List.of("velocityconduit", "vc"));
      CommandSource console = (ConsoleCommandSource) Proxy.newProxyInstance(M40StartCheck.class.getClassLoader(), new Class<?>[] {ConsoleCommandSource.class}, (proxy, method, given) -> null);
      CommandSource player = (Player) Proxy.newProxyInstance(M40StartCheck.class.getClassLoader(), new Class<?>[] {Player.class}, (proxy, method, given) -> null);
      check("vc weditor".equals(runs(both, console, "/vc weditor")), "/vc weditor works in the console");
      check("velocityconduit reload".equals(runs(both, console, "/velocityconduit reload")) && "VC".equals(runs(both, console, "/VC")), "the long name too, and in capitals");
      check(runs(both, console, "vc weditor") == null, "without a slash nothing changes");
      check(runs(both, console, "/vcs") == null && runs(both, console, "/server lobby") == null && runs(both, console, "/") == null && runs(both, console, "") == null, "every other command stays as it was typed");
      check(runs(both, player, "/vc weditor") == null, "a player's line is not touched");
      check(runs(new ConsoleSlash(List.of("velocityconduit")), console, "/vc weditor") == null, "nor is /vc when it belongs to another plugin");

      CommandExecuteEvent denied = new CommandExecuteEvent(console, "/vc weditor");
      denied.setResult(CommandExecuteEvent.CommandResult.denied());
      both.onCommand(denied);
      CommandExecuteEvent changed = new CommandExecuteEvent(console, "/vc weditor");
      changed.setResult(CommandExecuteEvent.CommandResult.command("glist"));
      both.onCommand(changed);
      check(!denied.getResult().isAllowed() && changed.getResult().getCommand().orElse("").equals("glist"), "what another plugin decided stays decided");
   }

   /** What the proxy runs instead of the line, or null when it runs the line itself. */
   private static String runs(ConsoleSlash listener, CommandSource source, String line) {
      CommandExecuteEvent event = new CommandExecuteEvent(source, line);
      listener.onCommand(event);
      return event.getResult().getCommand().orElse(null);
   }

   // ---------------------------------------------------------------- the name of a shortcut

   private static void shortcut() throws Exception {
      Map<String, String> files = Map.of("commands/mine.yml", "commands:\n  creative:\n" + SAY.formatted("creative"));
      Path data = folder(files);
      List<ConfigManager.Source> commands = sources(files, "commands");
      PresetService presets = browser(data, () -> new DraftValidator.Context(commands, List.of(), ChainSettings.DEFAULTS, VOCABULARY)).presets();
      PresetService.Preset shortcut = presets.find("server-shortcut", false, "en");
      for (String[] each : new String[][] {{"lobby", "lobby"}, {"Sky Block", "sky-block"}, {"SMP_1.21", "smp_1-21"}, {"creative", "creative-2"}, {"-hub-", "hub"}, {"!!!", "survival"}}) {
         String name = presets.freeName(shortcut, Map.of("server", each[0]));
         check(each[1].equals(name), "to '" + each[0] + "': " + name);
      }
      check(presets.freeName(shortcut, Map.of("server", "x".repeat(90))).length() == EditorBrowser.MAX_NAME_LENGTH, "a very long server name is cut");
      check(presets.freeName(shortcut, Map.of()).equals(shortcut.base()) && shortcut.base().equals("survival"), "before anybody chose, it is the one of the server it suggests");

      String preset = "preset:\n  format: 1\n  name: Go\n  base: %s\n  inputs:\n    place:\n      type: server\n      label: Where\n      default: lobby\n    words:\n      type: text\n      label: What\n      default: hello\n"
         + "commands:\n  go:\n    type: server\n    command: /go\n    server: ${place}\n";
      check(read(preset.formatted("${place}")).base(Map.of("place", "Hub")).equals("hub"), "a preset of one's own can do the same");
      check(read(preset.formatted("travel")).base(Map.of("place", "Hub")).equals("travel"), "or keep one name whatever is chosen");
      for (String bad : List.of("${words}", "${nothing}", "to-${place}")) {
         String refusal;
         try {
            refusal = "it was taken as " + read(preset.formatted("'" + bad + "'")).base(Map.of());
         } catch (Text.Refusal expected) {
            refusal = expected.text().key();
         }
         check(refusal.equals("diag.preset.markInHeader"), "'" + bad + "' is refused: " + refusal);
      }
   }

   private static PresetFile read(String text) {
      return PresetFile.read(text.getBytes(StandardCharsets.UTF_8), "test.yml");
   }

   // ---------------------------------------------------------------- words that lead nowhere

   /** A command in a sentence: a slash that belongs neither to a closing tag nor to an address. */
   private static final Pattern COMMAND = Pattern.compile("(?<![\\w<:/.])/([a-zA-Z][\\w-]*)");

   private static void pointless() throws Exception {
      check(commandsIn("Type <aqua>/rules</aqua>, or see https://example.com/shop").equals(Set.of("rules")), "(a command is told from a closing tag and from an address)");
      Path data = folder(Map.of());
      PresetService presets = browser(data, () -> new DraftValidator.Context(List.of(), List.of(), ChainSettings.DEFAULTS, VOCABULARY)).presets();
      for (String language : List.of("en", "vi")) {
         List<String> lost = new ArrayList<>();
         int looked = 0;
         for (Object ids : DraftDocuments.load(resource("/presets/index.yml")).getStringRouteMappedValues(false).values()) {
            for (Object id : (Collection<?>) ids) {
               PresetService.Preset preset = presets.find(String.valueOf(id), false, language);
               List<PresetFile.Filled> made = preset.file().fill(preset.file().answers(Map.of()), preset.base());
               Set<String> own = new TreeSet<>(), said = new LinkedHashSet<>();
               for (PresetFile.Filled definition : made) {
                  if (definition.body().get("command") != null) own.add(String.valueOf(definition.body().get("command")).split(" ")[0].substring(1).toLowerCase(Locale.ROOT));
                  for (String type : List.of("message", "title", "subtitle", "header", "footer")) collect(definition.body(), type, said);
               }
               looked++;
               Set<String> named = commandsIn(String.join("\n", said));
               named.removeAll(own);
               if (!named.isEmpty()) lost.add(id + " " + named);
            }
         }
         check(looked >= 22 && lost.isEmpty(), "none of the " + looked + " presets names a command that nobody made (" + language + ") " + lost);
      }
   }

   private static Set<String> commandsIn(String text) {
      Set<String> out = new TreeSet<>();
      Matcher found = COMMAND.matcher(text);
      while (found.find()) out.add(found.group(1).toLowerCase(Locale.ROOT));
      return out;
   }

   /** The texts under {@code key}, at any depth. */
   private static void collect(Object value, String key, Set<String> into) {
      if (value instanceof Map<?, ?> map) {
         if (map.get(key) instanceof String text) into.add(text);
         map.values().forEach(child -> collect(child, key, into));
      } else if (value instanceof Collection<?> list) {
         list.forEach(child -> collect(child, key, into));
      }
   }

   // ---------------------------------------------------------------- what is said after a save

   private record Editor(UUID id) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return node.equals(EditorPermission.BROWSE) || node.equals(EditorPermission.EDIT);
      }
   }

   /**
    * Java gives a file no identity on Windows, so Weditor cannot tell its own files there and takes them as written by hand. That
    * is decided and in the Wiki (M35). Up to 1.10 each new file came with a warning about it, which was not even true.
    */
   private static void saved() throws Exception {
      Path data = folder(Map.of("commands/default.yaml", shipped("commands"), "triggers/default.yaml", shipped("triggers")));
      EditorBrowser browser = browser(data, () -> reread(data));
      EditorService service = browser.service();
      Editor editor = new Editor(new UUID(4, 0));
      boolean tells = Files.readAttributes(data.resolve("commands/default.yaml"), BasicFileAttributes.class).fileKey() != null;
      String origin = tells ? "editor" : "manual";
      System.out.println("   (this system " + (tells ? "tells files apart" : "gives files no identity, so new files count as written by hand") + ")");

      PresetService.Preset welcome = browser.presets().find("first-join", false, "en");
      String plan = browser.presets().plan(editor, new PresetService.Use(welcome, "welcome", Map.of(), true)).plan().id();
      String review = ((ImportService.Issued) browser.imports().review(editor, plan)).ticket().token();
      String confirm = ((ImportService.Issued) browser.imports().advance(editor, plan, review)).ticket().token();
      ImportService.ApplyResult applied = browser.imports().apply(editor, plan, confirm, true);
      check(applied.applied() && applied.warning() == null && origin(service, DraftTarget.Kind.TRIGGER, "welcome.yml").equals(origin), "one made from a preset: " + applied.created() + " " + applied.warning());

      DefinitionFileManager.Mutation file = service.files().create(editor, DraftTarget.Kind.COMMAND, "mine.yml");
      check(file.changed() && file.origin().equals(origin) && file.text().key().equals("diag.fileManager.created"), "a new file: " + file.message());

      DraftSession session = service.open(editor, new DraftTarget(DraftTarget.Kind.COMMAND, "spawn", Path.of("commands/spawn.yml"), false, true));
      session.set("commands.spawn.type", "message_self", 1L);
      session.set("commands.spawn.command", "/spawn", 1L);
      session.set("commands.spawn.message", "hi", 1L);
      DraftValidator.Result valid = service.validate(editor, session);
      ManagedFileWriter.Outcome outcome = service.save(editor, session, session.newConfirmation());
      check(valid.ok() && outcome.saved() && outcome.warning() == null && origin(service, DraftTarget.Kind.COMMAND, "spawn.yml").equals(origin), "a new command in a file of its own: " + valid.errors() + " " + outcome.error() + " " + outcome.warning());

      EditorService.ImmediateToggleResult off = browser.setEnabledImmediately(editor, DraftTarget.Kind.COMMAND, "spawn", false);
      check(off.changed() && off.outcome().warning() == null && origin(service, DraftTarget.Kind.COMMAND, "spawn.yml").equals(origin), "and its switch: " + off.outcome().warning());
   }

   private static String origin(EditorService service, DraftTarget.Kind kind, String name) {
      return service.sources().classify(kind, name).label();
   }

   /** The configuration as it is on disk at each question, like the proxy's after a reload. */
   private static DraftValidator.Context reread(Path data) {
      try {
         return context(loaded(data, new Problems()));
      } catch (Exception e) {
         throw new IllegalStateException(e);
      }
   }

   // ---------------------------------------------------------------- helpers

   private static EditorBrowser browser(Path data, java.util.function.Supplier<DraftValidator.Context> context) {
      EditorService service = new EditorService(data, context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      return new EditorBrowser(service, () -> new DefinitionCatalog(context.get().commandSources(), context.get().triggerSources(), service.sources()));
   }

   private static Path folder(Map<String, String> files) throws Exception {
      Path data = Files.createTempDirectory(directory, "server");
      Files.createDirectories(data.resolve("commands"));
      Files.createDirectories(data.resolve("triggers"));
      for (Map.Entry<String, String> file : files.entrySet()) Files.writeString(data.resolve(file.getKey()), file.getValue(), StandardCharsets.UTF_8);
      return data;
   }

   private static String shipped(String kind) throws Exception {
      return new String(resource("/default-" + kind + ".yaml"), StandardCharsets.UTF_8).replace("\r\n", "\n");
   }

   private static byte[] resource(String name) throws Exception {
      try (var in = M40StartCheck.class.getResourceAsStream(name)) {
         if (in == null) throw new IllegalStateException(name + " is not on the classpath");
         return in.readAllBytes();
      }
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
      if (ok) passed++;
      else failed++;
   }
}
