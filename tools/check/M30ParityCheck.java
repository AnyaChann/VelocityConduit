import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.DryRun;
import com.bachcter.velocityconduit.editor.DryRunInput;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.triggers.RunHistory;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.bachcter.velocityconduit.web.PlayerState;
import com.bachcter.velocityconduit.web.WebConfig;
import com.bachcter.velocityconduit.web.WebServer;
import com.bachcter.velocityconduit.web.WebSessions;
import dev.dejvokep.boostedyaml.YamlDocument;
import dev.dejvokep.boostedyaml.block.implementation.Section;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M30 checks: chat and Weditor do the same things. From chat: the YAML files of a kind (list, create, rename, delete,
 * with the same confirmation rules as Weditor), a new definition inside a chosen file, pinning a backup and testing a
 * trigger's conditions. From Weditor: a dry run of a trigger (saved or the open draft), one player's runs across every
 * trigger, and clearing a player's counters. Both sides call the shared editor core; these drive the real Brigadier
 * tree and the real HTTP server with fake sources, actors and player state.
 */
public class M30ParityCheck {
   private static final UUID CONSOLE = new UUID(0L, 0L);
   private static final String ROOT = "/velocityconduit editor";
   private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-0000000000a1");
   private static final UUID BEA = UUID.fromString("00000000-0000-0000-0000-0000000000b2");

   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("chat: the YAML files of a kind are listed with their origin and count", M30ParityCheck::filesList);
      section("chat: a YAML file is created, and a definition is added inside it", M30ParityCheck::filesCreate);
      section("chat: renaming a hand-written file asks first, with its fingerprint", M30ParityCheck::filesRename);
      section("chat: deleting asks first; a hand-written file is deleted only from the console", M30ParityCheck::filesDelete);
      section("chat: a file with the person's open draft is not renamed or deleted", M30ParityCheck::filesDraft);
      section("chat: files need the browse and edit permissions", M30ParityCheck::filesPermissions);
      section("chat: a backup is pinned and unpinned", M30ParityCheck::backupPin);
      section("chat: a trigger's conditions are tested against an online player or the online count", M30ParityCheck::conditionTest);
      section("core: a saved trigger is dry-run without opening a draft; conditions are read from the draft first", M30ParityCheck::coreDryRun);
      section("core: a chain into another file, conditions with no event assumed, actions named as in the YAML", M30ParityCheck::coreDryRunRows);
      section("web: a dry run of a trigger, saved or the open draft", M30ParityCheck::webDryRun);
      section("web: a dry run line carries its action and its conditions; a form's fields carry their kind", M30ParityCheck::webRows);
      section("web: one player's runs across every trigger", M30ParityCheck::webPlayerHistory);
      section("web: clearing a player's counters needs the edit permission", M30ParityCheck::webReset);
      section("chat: presets are listed, used through a plan, and saved from a definition (M38b)", M30ParityCheck::presetsChat);
      section("web: the same presets, with a preview that holds nothing (M38b)", M30ParityCheck::presetsWeb);
      System.out.println("\n" + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   // ---- harness ----------------------------------------------------------------------------------------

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

   private static class FakeSource implements CommandSource {
      private final Set<String> permissions;
      final List<Component> messages = new ArrayList<>();

      FakeSource(String... permissions) {
         this.permissions = Set.of(permissions);
      }

      static FakeSource admin() {
         return new FakeSource("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
      }

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.fromBoolean(this.permissions.contains(permission));
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      void clear() {
         this.messages.clear();
      }

      String plain() {
         StringBuilder text = new StringBuilder();
         for (Component message : this.messages) {
            text.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         }
         return text.toString();
      }
   }

   private static final class FakeConsole extends FakeSource implements ConsoleCommandSource {
      FakeConsole() {
         super("velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED);
      }
   }

   private record Actor(UUID id, Set<String> permissions) implements EditorActor {
      @Override
      public boolean hasPermission(String node) {
         return this.permissions.contains(node);
      }
   }

   private static Actor admin() {
      return new Actor(CONSOLE, Set.of(EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED));
   }

   /** Alex is online on lobby with vc.vip; Bea is online on survival with nothing; 7 players are online. */
   private static final LiveFacts FACTS = new LiveFacts() {
      @Override
      public List<String> servers() {
         return List.of("lobby", "survival");
      }

      @Override
      public List<ServerPlayers> playersByServer() {
         return List.of(new ServerPlayers("lobby", 4), new ServerPlayers("survival", 3));
      }

      @Override
      public List<String> players() {
         return List.of("Alex", "Bea");
      }

      @Override
      public Optional<OnlinePlayer> player(String name) {
         if ("alex".equalsIgnoreCase(name)) {
            return Optional.of(new OnlinePlayer("Alex", "lobby", node -> node.equals("vc.vip"), ALEX));
         }
         if ("bea".equalsIgnoreCase(name)) {
            return Optional.of(new OnlinePlayer("Bea", "survival", node -> false, BEA));
         }
         return Optional.empty();
      }

      @Override
      public int onlinePlayers() {
         return 7;
      }
   };

   private static final String MANUAL_COMMANDS = "commands:\n  hello:\n    type: broadcast\n    command: hello\n    message: hi\n    enabled: true\n";
   private static final String WELCOME = "triggers:\n"
      + "  welcome:\n"
      + "    on: join\n"
      + "    conditions:\n"
      + "    - server: lobby\n"
      + "    - permission: vc.vip\n"
      + "    actions:\n"
      + "    - type: message\n"
      + "      message: hi there\n"
      + "  announce:\n"
      + "    on: interval\n"
      + "    scope: proxy\n"
      + "    every: 30m\n"
      + "    proxy_conditions:\n"
      + "    - online_players:\n"
      + "        min: 5\n"
      + "    actions:\n"
      + "    - type: broadcast\n"
      + "      message: busy\n";

   private static final class Env {
      final Path dir;
      final EditorService service;
      final EditorBrowser browser;
      final CommandDispatcher<CommandSource> dispatcher;

      Env(Path dir, EditorService service, EditorBrowser browser, CommandDispatcher<CommandSource> dispatcher) {
         this.dir = dir;
         this.service = service;
         this.browser = browser;
         this.dispatcher = dispatcher;
      }

      int run(FakeSource source, String command) {
         if (command.startsWith("/")) {
            command = command.substring(1); // a clicked button's command, as the client sends it
         }
         try {
            return this.dispatcher.execute(command, source);
         } catch (Exception e) {
            return -1;
         }
      }
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m30-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/manual.yml"), MANUAL_COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/welcome.yml"), WELCOME, StandardCharsets.UTF_8);
      EditorService service = new EditorService(dir, () -> {
         try {
            return context(dir);
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      }, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      EditorBrowser browser = new EditorBrowser(service, catalog);
      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin"))
         .then(new EditorCommand(browser, null).withLiveFacts(FACTS).build()));
      return new Env(dir, service, browser, dispatcher);
   }

   private static ConfigManager.Source source(Path dir, Path file) throws Exception {
      YamlDocument document = DraftDocuments.load(Files.readAllBytes(file));
      String rel = dir.relativize(file).toString().replace('\\', '/');
      String key = rel.startsWith("commands") ? "commands" : "triggers";
      Section definitions = document.contains(key) ? document.getSection(key) : document;
      return new ConfigManager.Source(rel, definitions);
   }

   private static List<ConfigManager.Source> sources(Path dir, String kind) throws Exception {
      List<ConfigManager.Source> result = new ArrayList<>();
      try (Stream<Path> listing = Files.list(dir.resolve(kind))) {
         for (Path file : listing.filter(Files::isRegularFile)
            .filter(path -> {
               String name = path.getFileName().toString().toLowerCase();
               return (name.endsWith(".yml") || name.endsWith(".yaml")) && !name.startsWith(".");
            })
            .sorted(Comparator.comparing(path -> path.getFileName().toString().toLowerCase()))
            .toList()) {
            result.add(source(dir, file));
         }
      }
      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   private static List<String> clicks(FakeSource source, String action) {
      List<String> values = new ArrayList<>();
      for (Component message : source.messages) {
         collect(message, action, values);
      }
      return values;
   }

   private static void collect(Component component, String action, List<String> values) {
      ClickEvent click = component.clickEvent();
      if (click != null && Clicks.is(click, action)) {
         values.add(Clicks.value(click));
      }
      for (Component child : component.children()) {
         collect(child, action, values);
      }
   }

   private static String firstClick(FakeSource source, String action, String prefix) {
      return clicks(source, action).stream().filter(value -> value.startsWith(prefix)).findFirst().orElse(null);
   }

   /** Opens the actor's draft of welcome by removing one of its player conditions (0: server, 1: permission). */
   private static void removeCondition(Env env, EditorActor actor, int index) {
      com.bachcter.velocityconduit.editor.TriggerEditor editor = env.browser.trigger(actor, "welcome");
      editor.removeCondition(editor.conditions(), List.of(index));
   }

   private static String read(Path file) throws Exception {
      return Files.readString(file, StandardCharsets.UTF_8);
   }

   // ---- chat: YAML files -------------------------------------------------------------------------------

   private static void filesList() throws Exception {
      Env env = env();
      FakeSource player = FakeSource.admin();
      check(env.run(player, "velocityconduit editor files commands") == 1, "editor files commands runs");
      String text = player.plain();
      check(text.contains("commands: 1 YAML files"), "the heading names the kind and the count");
      check(text.contains("manual.yml") && text.contains("manual, 1 definitions"), "a row names the file, its origin and how many definitions it holds");
      check(firstClick(player, Clicks.SUGGEST_COMMAND, ROOT + " new command <name> manual.yml") != null, "a row offers Add inside that file");
      check(firstClick(player, Clicks.SUGGEST_COMMAND, ROOT + " file rename command manual.yml ") != null, "a row offers Rename");
      check(firstClick(player, Clicks.RUN_COMMAND, ROOT + " file delete command manual.yml") != null, "a row offers Delete (which asks first)");
      check(firstClick(player, Clicks.SUGGEST_COMMAND, ROOT + " file create command ") != null, "the list offers a new YAML file");

      FakeSource triggers = FakeSource.admin();
      env.run(triggers, "velocityconduit editor files triggers");
      check(triggers.plain().contains("welcome.yml") && triggers.plain().contains("2 definitions"), "the trigger files are listed the same way");

      FakeConsole console = new FakeConsole();
      env.run(console, "velocityconduit editor files commands");
      check(console.plain().contains("manual.yml") && console.plain().contains("velocityconduit editor file create|rename|delete command <file>"),
         "the console gets the rows and the typed syntax instead of buttons");
   }

   private static void filesCreate() throws Exception {
      Env env = env();
      FakeSource player = FakeSource.admin();
      check(env.run(player, "velocityconduit editor file create command lobby.yml") == 1, "file create runs");
      check(Files.isRegularFile(env.dir.resolve("commands/lobby.yml")), "the YAML file exists");
      check(read(env.dir.resolve("commands/lobby.yml")).startsWith("commands:"), "it is an empty commands file");
      check(player.plain().contains("lobby.yml") && player.plain().contains("commands: 2 YAML files"), "the file list is shown again with the new file");

      player.clear();
      env.run(player, "velocityconduit editor file create command lobby.yml");
      check(!Files.exists(env.dir.resolve("commands/lobby (1).yml")) && player.plain().toLowerCase().contains("already exists"), "an existing name is refused");
      player.clear();
      env.run(player, "velocityconduit editor file create command ../escape.yml");
      check(!Files.exists(env.dir.resolve("escape.yml")), "a path outside the directory is refused");

      player.clear();
      check(env.run(player, "velocityconduit editor new command spark lobby.yml") == 1, "new <kind> <name> <file> runs");
      var draft = env.service.sessions().find(CONSOLE);
      check(draft.isPresent() && draft.get().target().name().equals("spark") && draft.get().target().sourceName().equals("commands/lobby.yml"),
         "the new definition's draft targets the chosen file");
      check(read(env.dir.resolve("commands/lobby.yml")).startsWith("commands:") && !read(env.dir.resolve("commands/lobby.yml")).contains("spark"),
         "creating a definition writes nothing until it is saved");

      FakeSource other = FakeSource.admin();
      Env second = env();
      second.run(other, "velocityconduit editor new trigger later welcome.yml");
      var triggerDraft = second.service.sessions().find(CONSOLE);
      check(triggerDraft.isPresent() && triggerDraft.get().target().sourceName().equals("triggers/welcome.yml"), "a trigger can be added inside a chosen file too");
   }

   private static void filesRename() throws Exception {
      Env env = env();
      FakeSource player = FakeSource.admin();
      env.run(player, "velocityconduit editor file rename command manual.yml staff.yml");
      check(Files.exists(env.dir.resolve("commands/manual.yml")) && !Files.exists(env.dir.resolve("commands/staff.yml")),
         "renaming a hand-written file asks first and changes nothing");
      String confirm = firstClick(player, Clicks.RUN_COMMAND, ROOT + " file rename command manual.yml staff.yml confirm ");
      check(confirm != null && confirm.matches(".* confirm \\S{16,}"), "the confirmation button carries the file's fingerprint");

      player.clear();
      check(env.run(player, confirm) == 1, "the confirmation runs (a fingerprint has ':' in it)");
      check(!Files.exists(env.dir.resolve("commands/manual.yml")) && Files.exists(env.dir.resolve("commands/staff.yml")), "the file is renamed");
      check(read(env.dir.resolve("commands/staff.yml")).equals(MANUAL_COMMANDS), "its content is unchanged");
      check(player.plain().contains("staff.yml"), "the file list is shown again");

      // a stale confirmation: the file changed after the question
      Env stale = env();
      FakeSource asker = FakeSource.admin();
      stale.run(asker, "velocityconduit editor file rename command manual.yml staff.yml");
      String staleConfirm = firstClick(asker, Clicks.RUN_COMMAND, ROOT + " file rename command manual.yml staff.yml confirm ");
      Files.writeString(stale.dir.resolve("commands/manual.yml"), MANUAL_COMMANDS + "  # edited by hand\n", StandardCharsets.UTF_8);
      asker.clear();
      stale.run(asker, staleConfirm);
      check(Files.exists(stale.dir.resolve("commands/manual.yml")) && !Files.exists(stale.dir.resolve("commands/staff.yml")),
         "a file changed since the question is not renamed");
   }

   private static void filesDelete() throws Exception {
      Env env = env();
      FakeSource player = FakeSource.admin();
      env.run(player, "velocityconduit editor file delete command manual.yml");
      String asked = player.plain();
      check(Files.exists(env.dir.resolve("commands/manual.yml")), "the first delete only asks");
      check(asked.contains("Delete manual.yml?") && asked.contains("1 definitions"), "it says what would go");
      check(asked.contains("only from the console") && asked.contains("velocityconduit editor file delete command manual.yml confirm "),
         "a hand-written file is deleted only from the console, and the command to run there is shown");
      check(firstClick(player, Clicks.RUN_COMMAND, ROOT + " file delete command manual.yml confirm ") == null, "no confirm button for a game client");

      Matcher fingerprint = Pattern.compile("file delete command manual\\.yml confirm (\\S+)").matcher(asked);
      check(fingerprint.find(), "the console command carries the fingerprint");
      player.clear();
      env.run(player, "velocityconduit editor file delete command manual.yml confirm " + fingerprint.group(1));
      check(Files.exists(env.dir.resolve("commands/manual.yml")) && player.plain().contains("only from the console"),
         "the same confirmation typed by a player is refused");

      FakeConsole console = new FakeConsole();
      env.run(console, "velocityconduit editor file delete command manual.yml confirm " + fingerprint.group(1));
      check(!Files.exists(env.dir.resolve("commands/manual.yml")), "the console's confirmation deletes the file");
      try (Stream<Path> backups = Files.walk(env.dir.resolve("commands"))) {
         check(backups.anyMatch(path -> path.toString().contains(".editor-backups") && path.getFileName().toString().startsWith("manual.yml")),
            "a backup of the deleted file is kept");
      }

      FakeConsole wrong = new FakeConsole();
      Env other = env();
      other.run(wrong, "velocityconduit editor file delete trigger welcome.yml confirm 0000000000000000000000");
      check(Files.exists(other.dir.resolve("triggers/welcome.yml")), "a wrong fingerprint deletes nothing");

      FakeSource unknown = FakeSource.admin();
      other.run(unknown, "velocityconduit editor file delete trigger nothing.yml");
      check(unknown.plain().contains("There is no YAML file named nothing.yml"), "an unknown file is named in the error");
   }

   private static void filesDraft() throws Exception {
      Env env = env();
      FakeConsole console = new FakeConsole();
      removeCondition(env, admin(), 1);
      env.run(console, "velocityconduit editor file rename trigger welcome.yml joins.yml confirm x");
      check(Files.exists(env.dir.resolve("triggers/welcome.yml")) && console.plain().contains("open draft in welcome.yml"),
         "a file with the person's open draft is not renamed");
      console.clear();
      env.run(console, "velocityconduit editor file delete trigger welcome.yml confirm x");
      check(Files.exists(env.dir.resolve("triggers/welcome.yml")) && console.plain().contains("open draft in welcome.yml"),
         "nor deleted");
   }

   private static void filesPermissions() throws Exception {
      Env env = env();
      FakeSource none = new FakeSource("velocityconduit.admin");
      env.run(none, "velocityconduit editor files commands");
      check(!none.plain().contains("manual.yml"), "without the browse permission no file is listed");
      FakeSource browse = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE);
      env.run(browse, "velocityconduit editor file create command lobby.yml");
      check(!Files.exists(env.dir.resolve("commands/lobby.yml")), "creating a file needs the edit permission");
      browse.clear();
      env.run(browse, "velocityconduit editor file rename command manual.yml staff.yml confirm x");
      check(Files.exists(env.dir.resolve("commands/manual.yml")), "renaming needs the edit permission");
   }

   // ---- chat: backups ----------------------------------------------------------------------------------

   private static void backupPin() throws Exception {
      Env env = env();
      Path backups = env.dir.resolve("triggers/.editor-backups");
      Files.createDirectories(backups);
      Files.writeString(backups.resolve("welcome.yml.20260101T000000001.bak"), WELCOME, StandardCharsets.UTF_8);
      Files.writeString(backups.resolve("welcome.yml.20260101T000000002.bak"), WELCOME.replace("hi there", "hello"), StandardCharsets.UTF_8);
      var items = env.service.backups().backups(admin(), DraftTarget.Kind.TRIGGER, "welcome.yml", 1, 10).items();
      check(items.size() == 2 && items.stream().noneMatch(backup -> backup.protectedSnapshot()), "two unpinned versions to start with");
      String id = items.get(0).id();

      FakeSource player = FakeSource.admin();
      env.run(player, "velocityconduit editor backups snapshots trigger welcome.yml");
      check(firstClick(player, Clicks.RUN_COMMAND, ROOT + " backups pin ") != null, "each version offers Pin");

      player.clear();
      check(env.run(player, "velocityconduit editor backups pin " + id) == 1, "backups pin runs");
      check(player.plain().contains("Pinned:"), "it says the version is kept");
      check(env.service.backups().backups(admin(), DraftTarget.Kind.TRIGGER, "welcome.yml", 1, 10).items().stream()
         .anyMatch(backup -> backup.id().equals(id) && backup.protectedSnapshot()), "the version is pinned in the shared backup service (as Weditor sees it)");

      player.clear();
      env.run(player, "velocityconduit editor backups snapshots trigger welcome.yml");
      check(player.plain().contains("★") && firstClick(player, Clicks.RUN_COMMAND, ROOT + " backups unpin " + id) != null,
         "a pinned version is marked and offers Unpin");
      FakeConsole console = new FakeConsole();
      env.run(console, "velocityconduit editor backups snapshots trigger welcome.yml");
      check(console.plain().contains("pinned"), "the console row says pinned");

      player.clear();
      env.run(player, "velocityconduit editor backups unpin " + id);
      check(player.plain().contains("Unpinned:") && env.service.backups().backups(admin(), DraftTarget.Kind.TRIGGER, "welcome.yml", 1, 10).items().stream()
         .noneMatch(backup -> backup.protectedSnapshot()), "unpin lets the clean-up remove it again");

      FakeSource browse = new FakeSource("velocityconduit.admin", EditorPermission.BROWSE);
      env.run(browse, "velocityconduit editor backups pin " + id);
      check(env.service.backups().backups(admin(), DraftTarget.Kind.TRIGGER, "welcome.yml", 1, 10).items().stream()
         .noneMatch(backup -> backup.protectedSnapshot()), "pinning needs the edit permission");
      browse.clear();
      env.run(browse, "velocityconduit editor backups snapshots trigger welcome.yml");
      check(firstClick(browse, Clicks.RUN_COMMAND, ROOT + " backups pin ") == null, "without it no Pin button is offered");

      player.clear();
      env.run(player, "velocityconduit editor backups pin 0123456789abcdef0123456789abcdef");
      check(!player.plain().contains("Pinned:"), "an unknown version is not pinned");
   }

   // ---- chat: condition test ---------------------------------------------------------------------------

   private static void conditionTest() throws Exception {
      Env env = env();
      FakeSource player = FakeSource.admin();
      check(env.run(player, "velocityconduit editor trigger welcome condition test Alex") == 1, "condition test <player> runs");
      String alex = player.plain();
      check(alex.contains("Conditions of welcome for Alex on lobby: pass"), "Alex (lobby, vc.vip) passes");
      check(alex.contains("✔") && !alex.contains("✘"), "each row is marked as passing");
      check(alex.contains("Nothing ran"), "it says nothing ran");

      player.clear();
      env.run(player, "velocityconduit editor trigger welcome condition test Bea");
      String bea = player.plain();
      check(bea.contains("Conditions of welcome for Bea on survival: do not pass") && bea.contains("✘"), "Bea (survival, no permission) does not pass");

      player.clear();
      env.run(player, "velocityconduit editor trigger welcome condition test Nobody");
      check(player.plain().contains("Nobody is not online."), "a player who is not online is named");

      player.clear();
      env.run(player, "velocityconduit editor trigger welcome condition test");
      check(player.plain().contains("Name an online player"), "a non-player source must name a player");

      player.clear();
      check(env.run(player, "velocityconduit editor trigger announce proxy test") == 1, "proxy test runs");
      check(player.plain().contains("Conditions of announce with 7 players online: pass"), "the proxy conditions are tested against the online count");

      player.clear();
      env.run(player, "velocityconduit editor trigger announce condition test Alex");
      check(player.plain().contains("announce has no player conditions"), "a trigger without player conditions says so");

      // the open draft comes first: an edit to the conditions is tested before it is saved
      FakeConsole console = new FakeConsole();
      env.run(console, "velocityconduit editor trigger welcome condition remove 1");
      check(env.service.sessions().find(CONSOLE).isPresent(), "removing a condition from chat opens a draft");
      console.clear();
      env.run(console, "velocityconduit editor trigger welcome condition test Bea");
      check(console.plain().contains("Conditions of welcome for Bea on survival: do not pass"), "the draft still has the server condition");
      check(read(env.dir.resolve("triggers/welcome.yml")).equals(WELCOME), "testing writes nothing");

      FakeSource none = new FakeSource("velocityconduit.admin");
      env.run(none, "velocityconduit editor trigger welcome condition test Alex");
      check(!none.plain().contains("Conditions of welcome"), "testing needs the browse permission");
   }

   // ---- core -------------------------------------------------------------------------------------------

   private static void coreDryRun() throws Exception {
      Env env = env();
      Actor browse = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
      DryRunInput.Result facts = DryRunInput.parse("event join player Alex server lobby permission vc.vip");
      check(facts.ok(), "the facts parse");
      EditorBrowser.View view = env.browser.dryRunSaved(browse, "welcome", facts.context());
      check(view instanceof EditorBrowser.DryRunView, "a saved trigger is dry-run with only the browse permission");
      EditorBrowser.DryRunView dry = (EditorBrowser.DryRunView)view;
      check(dry.trace().match() == DryRun.State.PASS, "the event and conditions match");
      check(dry.trace().lines().stream().anyMatch(line -> line.state() == DryRun.State.WOULD_EXECUTE), "the message action would run");
      check(env.browser.currentDraft(browse).isEmpty(), "no draft was opened");

      DryRunInput.Result wrong = DryRunInput.parse("event join player Bea server survival");
      EditorBrowser.DryRunView miss = (EditorBrowser.DryRunView)env.browser.dryRunSaved(browse, "welcome", wrong.context());
      check(miss.trace().match() == DryRun.State.FAIL, "another server does not match");
      check(env.browser.dryRunSaved(browse, "missing", facts.context()) instanceof EditorBrowser.Failure, "an unknown trigger is a failure, not an exception");

      Object saved = env.browser.conditionsOf(browse, "welcome", false);
      check(saved instanceof List<?> list && list.size() == 2, "the saved conditions are read");
      check(env.browser.conditionsOf(browse, "welcome", true) == null, "no proxy conditions is null");
      Actor editor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      removeCondition(env, editor, 1);
      Object drafted = env.browser.conditionsOf(editor, "welcome", false);
      check(drafted instanceof List<?> list && list.size() == 1, "the person's open draft is read first");
      check(env.browser.conditionsOf(browse, "welcome", false) instanceof List<?> list && list.size() == 2, "someone else still sees the saved conditions");
   }

   /** M36e: two triggers in two files, the first starting the second as its last action. */
   private static void chains(Path dir) throws Exception {
      Files.writeString(dir.resolve("triggers/opener.yml"), "triggers:\n  opener:\n    on: join\n    conditions:\n    - server: lobby\n    actions:\n"
         + "    - type: set_var\n      name: visits\n      value: 1\n      op: add\n    - type: run_trigger\n      trigger: rules\n", StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/rules.yml"), "triggers:\n  rules:\n    on: chain\n    conditions:\n    - permission: vc.rules\n    actions:\n"
         + "    - type: message\n      message: the rules\n", StandardCharsets.UTF_8);
   }

   private static DryRun.Trace trace(Env env, String name, String facts) {
      Actor browse = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE));
      return ((EditorBrowser.DryRunView)env.browser.dryRunSaved(browse, name, DryRunInput.parse(facts).context())).trace();
   }

   private static void coreDryRunRows() throws Exception {
      Env env = env();
      chains(env.dir);
      DryRun.Trace allowed = trace(env, "opener", "event join player Alex server lobby permission vc.rules");
      List<Object> types = allowed.lines().stream().filter(line -> line.action() != null).map(line -> line.action().get("type")).toList();
      check(types.equals(List.of("set_var", "run_trigger", "message")), "each action line carries its YAML entry, those of the other file included " + types);
      check(allowed.lines().stream().anyMatch(line -> line.message().english().equals("1. set_var")), "an action is named by its type in the YAML, not by its class");
      check(allowed.lines().stream().filter(line -> line.conditions() != null).count() == 2, "the conditions of the chained trigger are read from its own file");
      check(allowed.lines().get(allowed.lines().size() - 1).state() == DryRun.State.WOULD_EXECUTE, "with every condition met the trace ends with the chained trigger's action");

      DryRun.Trace refused = trace(env, "opener", "event join player Alex server lobby permission none");
      check(refused.match() == DryRun.State.PASS && refused.lines().stream().noneMatch(line -> line.action() != null && "message".equals(line.action().get("type"))),
         "a chained trigger whose condition refuses predicts no action of its own");
      check(refused.lines().stream().noneMatch(line -> line.message().english().toLowerCase(java.util.Locale.ROOT).contains("remaining")),
         "nothing is said about remaining actions when the call was the last one");

      check(trace(env, "opener", "server survival").match() == DryRun.State.FAIL, "with no event assumed, a condition that refuses is still found");
      DryRun.Trace open = trace(env, "opener", "server lobby");
      check(open.match() == DryRun.State.UNDETERMINED && open.lines().stream().allMatch(line -> line.action() == null),
         "with no event assumed and the conditions met, the result stays open and no action is predicted");
   }

   // ---- web --------------------------------------------------------------------------------------------

   private static final class Fake implements PlayerState {
      final List<String> resets = new ArrayList<>();

      @Override
      public Optional<UUID> resolve(String nameOrId) {
         if ("alex".equalsIgnoreCase(nameOrId) || ALEX.toString().equals(nameOrId)) {
            return Optional.of(ALEX);
         }
         if ("bea".equalsIgnoreCase(nameOrId)) {
            return Optional.of(BEA);
         }
         return Optional.empty();
      }

      @Override
      public boolean resetTriggers(UUID player, String trigger) {
         this.resets.add(player + "/" + trigger);
         return player.equals(ALEX);
      }
   }

   private static final class Web implements AutoCloseable {
      final Env env;
      final WebServer server;
      final WebSessions sessions;
      final Actor actor;
      final Fake state = new Fake();
      final HttpClient client = HttpClient.newHttpClient();
      String csrf;
      String cookie;

      Web(Set<String> permissions) throws Exception {
         this.env = env();
         this.sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
         this.actor = new Actor(UUID.randomUUID(), permissions);
         Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
         actors.put(this.actor.id(), this.actor);
         WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
         this.server = new WebServer(this.env.browser, this.sessions, actors::get, () -> config, message -> { }, message -> { });
         RunHistory history = new RunHistory(System::currentTimeMillis);
         history.record("welcome", ALEX, "Alex", "join", RunHistory.Outcome.RAN, null);
         history.record("announce", null, null, "interval", RunHistory.Outcome.RAN, null);
         history.record("other", ALEX, "Alex", "leave", RunHistory.Outcome.SKIPPED, null);
         history.record("welcome", BEA, "Bea", "join", RunHistory.Outcome.SKIPPED, null);
         this.server.setRunHistory(history, List::of);
         this.server.setPlayerState(this.state);
         if (!this.server.start()) {
            throw new IllegalStateException("web server did not start");
         }
         HttpResponse<String> redeem = this.send("POST", "/api/session/redeem", "{\"pairingToken\":\"" + this.sessions.startPairing(this.actor.id()) + "\"}");
         this.csrf = json(redeem.body()).getAsJsonObject().get("csrfToken").getAsString();
         String setCookie = redeem.headers().firstValue("set-cookie").orElse("");
         this.cookie = setCookie.contains(";") ? setCookie.substring(0, setCookie.indexOf(';')) : setCookie;
      }

      HttpResponse<String> send(String method, String path, String body) throws Exception {
         HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + this.server.port() + path));
         if (body != null) {
            request.header("Content-Type", "application/json");
         }
         if (this.csrf != null) {
            request.header("X-CSRF-Token", this.csrf);
         }
         if (this.cookie != null && !this.cookie.isEmpty()) {
            request.header("Cookie", this.cookie);
         }
         request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
         return this.client.send(request.build(), HttpResponse.BodyHandlers.ofString());
      }

      @Override
      public void close() {
         this.server.stop();
      }
   }

   private static JsonElement json(String body) {
      return JsonParser.parseString(body);
   }

   private static void webDryRun() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         HttpResponse<String> pass = web.send("POST", "/api/triggers/welcome/dryrun",
            "{\"event\":\"join\",\"player\":\"Alex\",\"server\":\"lobby\",\"permissions\":[\"vc.vip\"],\"online\":3}");
         check(pass.statusCode() == 200, "a browse-only session can dry-run (got " + pass.statusCode() + ")");
         JsonObject out = json(pass.body()).getAsJsonObject();
         check(out.get("name").getAsString().equals("welcome") && !out.get("fromDraft").getAsBoolean(), "the saved trigger is traced");
         check(out.get("match").getAsString().equals("PASS"), "Alex on lobby with vc.vip would run it");
         JsonArray lines = out.getAsJsonArray("lines");
         boolean shaped = lines.size() > 0;
         boolean wouldRun = false;
         for (JsonElement line : lines) {
            JsonObject row = line.getAsJsonObject();
            shaped &= row.has("depth") && row.has("state") && row.has("message") && row.get("text").isJsonObject();
            wouldRun |= row.get("state").getAsString().equals("WOULD_EXECUTE");
         }
         check(shaped, "each line has a depth, a state, an English message and a translatable text");
         check(wouldRun, "the action that would run is in the trace");
         check(out.get("notes").isJsonArray(), "notes are a list");

         JsonObject fail = json(web.send("POST", "/api/triggers/welcome/dryrun", "{\"event\":\"join\",\"player\":\"Bea\",\"server\":\"survival\",\"permissions\":[]}").body()).getAsJsonObject();
         check(fail.get("match").getAsString().equals("FAIL"), "Bea on survival would not");

         HttpResponse<String> bad = web.send("POST", "/api/triggers/welcome/dryrun", "{\"event\":\"join\",\"online\":\"many\"}");
         check(bad.statusCode() == 400, "an unreadable fact is refused with 400");
         check(web.send("POST", "/api/triggers/missing/dryrun", "{}").statusCode() == 404, "an unknown trigger is 404");
         check(web.send("GET", "/api/triggers/welcome/dryrun", null).statusCode() == 405, "only POST");
         check(web.send("POST", "/api/commands/hello/dryrun", "{}").statusCode() == 200, "a command has a dry run route too (M31)");
         check(read(web.env.dir.resolve("triggers/welcome.yml")).equals(WELCOME), "a dry run writes nothing");
      }

      try (Web web = new Web(Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         removeCondition(web.env, web.actor, 0); // the server condition goes: vc.vip alone is left
         JsonObject draft = json(web.send("POST", "/api/triggers/welcome/dryrun", "{\"event\":\"join\",\"player\":\"Bea\",\"server\":\"survival\",\"permissions\":[\"vc.vip\"]}").body()).getAsJsonObject();
         check(draft.get("fromDraft").getAsBoolean(), "with an open draft of this trigger, the draft is traced");
         check(draft.get("match").getAsString().equals("PASS"), "the draft's changed condition is what is checked");
         JsonObject other = json(web.send("POST", "/api/triggers/announce/dryrun", "{\"online\":9}").body()).getAsJsonObject();
         check(!other.get("fromDraft").getAsBoolean() && other.get("name").getAsString().equals("announce"), "another trigger is traced as saved");
      }
   }

   private static void webRows() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         chains(web.env.dir);
         JsonObject out = json(web.send("POST", "/api/triggers/opener/dryrun", "{\"event\":\"join\",\"player\":\"Alex\",\"server\":\"lobby\",\"permissions\":[]}").body()).getAsJsonObject();
         JsonObject action = null;
         JsonElement conditions = null;
         for (JsonElement line : out.getAsJsonArray("lines")) {
            JsonObject row = line.getAsJsonObject();
            action = action == null && row.has("action") ? row.getAsJsonObject("action") : action;
            conditions = conditions == null && row.has("conditions") ? row.get("conditions") : conditions;
         }
         check(action != null && action.get("type").getAsString().equals("set_var") && action.get("label").getAsString().equals("Set a variable")
               && action.get("line").getAsString().startsWith("visits") && action.has("effect"),
            "an action line carries the type, its name, what it is set to and its effect: " + action);
         check(conditions != null && conditions.toString().equals("[{\"server\":\"lobby\"}]"), "a conditions line carries the conditions as written: " + conditions);

         JsonObject command = json(web.send("GET", "/api/commands/hello", null).body()).getAsJsonObject();
         java.util.Map<String, String> kinds = new java.util.HashMap<>();
         for (JsonElement field : command.getAsJsonObject("form").getAsJsonArray("fields")) {
            kinds.put(field.getAsJsonObject().get("key").getAsString(), field.getAsJsonObject().get("kind").getAsString());
         }
         check("MULTILINE_TEXT".equals(kinds.get("message")) && "BOOLEAN".equals(kinds.get("enabled")) && "STRING_LIST".equals(kinds.get("aliases")) && "STRING".equals(kinds.get("permission")),
            "a command form says which fields are switches, lists and texts of several lines, for someone who only looks too: " + kinds);
      }
   }

   private static void webPlayerHistory() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         HttpResponse<String> alex = web.send("GET", "/api/history?player=Alex", null);
         check(alex.statusCode() == 200, "history?player= answers");
         JsonObject out = json(alex.body()).getAsJsonObject();
         JsonArray entries = out.getAsJsonArray("entries");
         check(out.get("player").getAsString().equals("Alex") && out.get("available").getAsBoolean(), "it names the player");
         check(entries.size() == 2 && out.get("total").getAsInt() == 2, "Alex's two runs, across two triggers");
         List<String> triggers = new ArrayList<>();
         for (JsonElement entry : entries) {
            triggers.add(entry.getAsJsonObject().get("trigger").getAsString());
         }
         check(triggers.contains("welcome") && triggers.contains("other"), "each row names its trigger");
         check(entries.get(0).getAsJsonObject().get("trigger").getAsString().equals("other"), "newest first");

         JsonObject byId = json(web.send("GET", "/api/history?player=" + ALEX, null).body()).getAsJsonObject();
         check(byId.getAsJsonArray("entries").size() == 2, "a UUID finds the same runs");
         JsonObject unknown = json(web.send("GET", "/api/history?player=Carol", null).body()).getAsJsonObject();
         check(unknown.getAsJsonArray("entries").size() == 0, "a player with no runs has an empty list");
         check(web.send("GET", "/api/history?player=" + "x".repeat(65), null).statusCode() == 400, "an over-long name is refused");
         JsonObject trigger = json(web.send("GET", "/api/history?trigger=welcome", null).body()).getAsJsonObject();
         check(trigger.getAsJsonArray("entries").size() == 2, "?trigger= still lists one trigger's runs");
      }
   }

   private static void webReset() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         HttpResponse<String> refused = web.send("POST", "/api/triggers/welcome/reset", "{\"player\":\"Alex\"}");
         check(refused.statusCode() == 403 && web.state.resets.isEmpty(), "a browse-only session cannot clear counters");
      }

      try (Web web = new Web(Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         HttpResponse<String> done = web.send("POST", "/api/triggers/Welcome/reset", "{\"player\":\"Alex\"}");
         check(done.statusCode() == 200, "an editor clears Alex's counters (got " + done.statusCode() + ")");
         JsonObject out = json(done.body()).getAsJsonObject();
         check(out.get("changed").getAsBoolean() && out.get("player").getAsString().equals("Alex"), "it says something changed");
         check(web.state.resets.equals(List.of(ALEX + "/welcome")), "the state store is asked for that player and the trigger's lower-case name");

         JsonObject nothing = json(web.send("POST", "/api/triggers/welcome/reset", "{\"player\":\"Bea\"}").body()).getAsJsonObject();
         check(!nothing.get("changed").getAsBoolean(), "nothing to clear says so");
         check(web.send("POST", "/api/triggers/welcome/reset", "{\"player\":\"Carol\"}").statusCode() == 404, "an unknown player is 404");
         check(web.send("POST", "/api/triggers/welcome/reset", "{}").statusCode() == 400, "no player is 400");
         check(web.send("POST", "/api/commands/hello/reset", "{\"player\":\"Alex\"}").statusCode() == 404, "commands have no counters route");
         check(read(web.env.dir.resolve("triggers/welcome.yml")).equals(WELCOME), "the trigger itself is not changed");
      }
   }

   // ---- M38b: presets --------------------------------------------------------------------------------------

   private static void presetsChat() throws Exception {
      Env env = env();
      FakeSource source = FakeSource.admin();
      check(env.run(source, "velocityconduit editor presets") == 1 && source.plain().contains("Presets: 23") && source.plain().contains("Every day"), "the list has the groups and the count");
      check(source.plain().contains("rank-up  Rank-up message (needs luckperms)") && source.plain().contains("uses the console"), "it says what a preset needs and that it uses the console");
      check(clicks(source, "run_command").contains(ROOT + " presets use announcement"), "each has a Use button");

      source.clear();
      env.run(source, "velocityconduit editor presets use announcement message=\"Vote now, please\" every=45m name=vote");
      check(source.plain().contains("message = Vote now, please  (Message)") && source.plain().contains("min = 5  (Players needed)"), "the questions are shown with their answers, defaults included");
      check(source.plain().contains("triggers/vote.yml") && clicks(source, "run_command").contains(ROOT + " import review"), "it makes the plan that import review and confirm save");
      check(clicks(source, "suggest_command").stream().anyMatch(command -> command.contains("message=\"Vote now, please\" every=45m min=5")), "Change fills the chat box with every answer");
      source.clear();
      env.run(source, "velocityconduit editor import review");
      Matcher token = Pattern.compile("import confirm (\\S+)").matcher(String.join("\n", clicks(source, "run_command")));
      check(token.find() && env.run(source, "velocityconduit editor import confirm " + token.group(1)) == 1 && read(env.dir.resolve("triggers/vote.yml")).contains("Vote now, please"), "and it is saved from chat");

      source.clear();
      env.run(source, "velocityconduit editor presets use announcement name=VOTE every=soon");
      check(source.plain().contains("already defined in triggers/vote.yml") && source.plain().contains("Try name=VOTE-2") && source.plain().contains("every: Write a time such as"), "a taken name and a wrong answer are said, with a free name");
      source.clear();
      env.run(source, "velocityconduit editor presets use announcement colour=red");
      check(source.plain().contains("'colour' is not a question") && source.plain().contains("name, message, every, min"), "an unknown answer names the questions");
      source.clear();
      env.run(source, "velocityconduit editor presets use announcement message=two words");
      check(source.plain().contains("'words' is not input=value"), "a value with spaces needs quotes, and the message says so");

      source.clear();
      env.run(source, "velocityconduit editor presets save my-welcome from trigger welcome");
      check(source.plain().contains("Saved as the preset “my-welcome”") && source.plain().contains("server (lobby), permission (vc.vip)"), "a definition is kept, asking for its server and permission");
      source.clear();
      env.run(source, "velocityconduit editor presets use my-welcome server=survival");
      check(source.plain().contains("name = welcome-2") && source.plain().contains("server = survival"), "and used at once under a free name");
      source.clear();
      env.run(source, "velocityconduit editor presets save My-Welcome from trigger welcome");
      check(source.plain().contains("already have a preset"), "the name is checked as on the page");

      Files.createDirectories(env.dir.resolve("imports"));
      Files.writeString(env.dir.resolve("imports/shared.yml"), read(env.dir.resolve("presets/my-welcome.yml")).replace("name: my-welcome", "name: Shared one"), StandardCharsets.UTF_8);
      source.clear();
      env.run(source, "velocityconduit editor import shared.yml");
      check(source.plain().contains("shared.yml is a preset") && clicks(source, "run_command").contains(ROOT + " presets keep shared.yml"), "import recognises a preset file and offers to keep it");
      source.clear();
      env.run(source, "velocityconduit editor presets keep shared.yml");
      check(source.plain().contains("Shared one") && Files.exists(env.dir.resolve("presets/shared-one.yml")), "it is kept");
      check(env.run(new FakeSource("velocityconduit.admin", EditorPermission.BROWSE), "velocityconduit editor presets") == -1, "a browse-only person has no presets command");
      FakeConsole console = new FakeConsole();
      env.run(console, "velocityconduit editor presets use link");
      check(clicks(console, "run_command").isEmpty() && console.plain().contains("velocityconduit editor presets use link name=store"), "the console gets the command to type instead of buttons");
   }

   private static String preset(String id, String rest) {
      return "{\"id\":\"" + id + "\"," + rest + "}";
   }

   private static void presetsWeb() throws Exception {
      try (Web web = new Web(Set.of(EditorPermission.BROWSE))) {
         check(web.send("GET", "/api/presets", null).statusCode() == 403, "presets need the edit permission");
      }
      try (Web web = new Web(Set.of(EditorPermission.BROWSE, EditorPermission.EDIT))) {
         web.server.setLiveFacts(FACTS);
         JsonObject list = json(web.send("GET", "/api/presets?lang=vi", null).body()).getAsJsonObject();
         check(list.getAsJsonArray("presets").size() == 23 && list.getAsJsonArray("servers").size() == 2 && !list.get("canPrivileged").getAsBoolean(), "the list comes with the proxy's servers and what the person may do");
         check(list.toString().contains("Lối tắt tới server"), "in the language the page asks for");

         HttpResponse<String> looked = web.send("POST", "/api/presets/preview", preset("server-reminder", "\"answers\":{\"server\":\"survival\"}"));
         JsonObject preview = json(looked.body()).getAsJsonObject();
         check(looked.statusCode() == 200 && preview.get("name").getAsString().equals("reminder") && preview.get("nameProblem").isJsonNull(), "without a name the server suggests a free one");
         JsonObject definition = preview.getAsJsonArray("definitions").get(0).getAsJsonObject();
         check(definition.getAsJsonArray("items").size() == 1 && definition.toString().contains("survival") && preview.get("yaml").getAsString().contains("server: survival"), "the preview has the rows, the details and the YAML");
         JsonObject news = json(web.send("POST", "/api/presets/preview", preset("announcement", "\"answers\":{\"min\":\"7\"}")).body()).getAsJsonObject().getAsJsonArray("definitions").get(0).getAsJsonObject();
         check(news.toString().contains("\"min\":7") && news.get("details").toString().equals("[\"30m\"]") && list.getAsJsonObject("conditionSchema").has("proxy"), "conditions travel as they are, with what the page needs to word them");
         check(!preview.getAsJsonObject("plan").has("planId") && json(web.send("GET", "/api/import/plan", null).body()).getAsJsonObject().get("plan").isJsonNull(), "and holds no plan");
         JsonObject wrong = json(web.send("POST", "/api/presets/preview", preset("server-reminder", "\"name\":\"Welcome\",\"answers\":{\"every\":\"x\"}")).body()).getAsJsonObject();
         check(wrong.get("nameProblem").toString().contains("already defined") && wrong.get("free").getAsString().equals("Welcome-2") && wrong.getAsJsonObject("answers").has("every") && wrong.get("plan").isJsonNull(), "a taken name and a wrong answer come back by field");

         JsonObject plan = json(web.send("POST", "/api/presets/plan", preset("server-reminder", "\"name\":\"hint\",\"enabled\":false")).body()).getAsJsonObject().getAsJsonObject("plan");
         String id = plan.get("planId").getAsString();
         String token = json(web.send("POST", "/api/import/review", "{\"planId\":\"" + id + "\"}").body()).getAsJsonObject().get("token").getAsString();
         check(web.send("POST", "/api/import/apply", "{\"planId\":\"" + id + "\",\"token\":\"" + token + "\"}").statusCode() == 200 && read(web.env.dir.resolve("triggers/hint.yml")).contains("enabled: false"), "the import's own routes save it");

         JsonObject source = json(web.send("POST", "/api/presets/source", "{\"kind\":\"triggers\",\"name\":\"welcome\"}").body()).getAsJsonObject();
         check(source.getAsJsonArray("pieces").size() == 1 && source.getAsJsonArray("candidates").size() == 3, "the save dialog gets the definitions and the values that look like answers");
         String save = "{\"kind\":\"triggers\",\"name\":\"welcome\",\"title\":\"Mine\",\"pieces\":[\"triggers/welcome\"],\"asks\":[{\"type\":\"server\",\"value\":\"lobby\",\"label\":\"Where?\"}]}";
         check(web.send("POST", "/api/presets/save", save).statusCode() == 200 && web.send("POST", "/api/presets/save", save).statusCode() == 400, "it is saved once; the same name again is refused");
         check(web.send("POST", "/api/presets/save", save.replace("\"title\"", "\"replaces\":\"mine\",\"title\"")).statusCode() == 200, "or replaced when the person says so");
         HttpResponse<String> file = web.send("GET", "/api/presets/own/mine", null);
         check(file.statusCode() == 200 && file.body().contains("label: Where?") && file.headers().firstValue("content-disposition").orElse("").contains("mine.yml"), "an own preset is downloaded");
         check(web.send("GET", "/api/presets/own/..%2F..%2Fconfig", null).statusCode() >= 400 && web.send("DELETE", "/api/presets/own/link", null).statusCode() >= 400, "a path is no id, and a built-in one is not deleted");

         HttpResponse<String> upload = web.send("POST", "/api/import/plan?name=x.yml", file.body().replace("name: Mine", "name: Theirs"));
         check(upload.statusCode() == 200 && json(upload.body()).getAsJsonObject().getAsJsonObject("preset").get("name").getAsString().equals("Theirs"), "the import says that a file is a preset");
         check(web.send("POST", "/api/presets/preview", "{\"upload\":true}").statusCode() == 200, "it can be used without keeping it");
         check(web.send("POST", "/api/presets/keep", "{}").statusCode() == 200 && Files.exists(web.env.dir.resolve("presets/theirs.yml")), "or kept");
         check(web.send("DELETE", "/api/presets/own/theirs", null).statusCode() == 200 && !Files.exists(web.env.dir.resolve("presets/theirs.yml")), "and deleted");
         String csrf = web.csrf;
         web.csrf = null;
         check(web.send("DELETE", "/api/presets/own/mine", null).statusCode() == 403 && Files.exists(web.env.dir.resolve("presets/mine.yml")), "not without the CSRF header");
         web.csrf = csrf;
      }
   }
}
