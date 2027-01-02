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
import com.bachcter.velocityconduit.util.Problems;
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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M31 checks: a dry run of a command. The line a player types is parsed by the very Brigadier tree the proxy
 * registers, so the arguments (word, string, greedy, optional), the aliases and the subcommands come out as on the
 * proxy; the permission of the command that matched is checked against the assumed permissions; what it would do is
 * described with the typed values filled in and nothing else. From the core, from chat (the open draft) and from
 * Weditor ({@code POST /api/commands/<name>/dryrun}, the open draft or the command as saved).
 */
public class M31CommandDryRunCheck {
   private static final UUID CONSOLE = new UUID(0L, 0L);
   private static final String ROOT = "/velocityconduit editor";

   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("input: the typed line comes last and takes the rest", M31CommandDryRunCheck::input);
      section("a line is read as the proxy reads it: arguments, aliases, greedy and optional ones", M31CommandDryRunCheck::parsing);
      section("a line that does not fit, another command, or no line at all", M31CommandDryRunCheck::refusals);
      section("the permission of the command that matched", M31CommandDryRunCheck::permissions);
      section("a subcommand has its own permission and parameters", M31CommandDryRunCheck::subcommands);
      section("what each type would do, with the typed values filled in", M31CommandDryRunCheck::types);
      section("console steps: not simulated, and a value with a space is refused as on the proxy", M31CommandDryRunCheck::console);
      section("a sequence is traced like a trigger's actions", M31CommandDryRunCheck::sequence);
      section("the open draft is traced before the saved command; nothing is written", M31CommandDryRunCheck::draft);
      section("chat: dryrun line for a command draft, and the Dry run button", M31CommandDryRunCheck::chat);
      section("a trigger's dry run names the facts still to assume", M31CommandDryRunCheck::triggerFacts);
      section("web: POST /api/commands/<name>/dryrun", M31CommandDryRunCheck::web);
      section("M44d: a condition nobody can work out here is supposed to hold, or not to", M31CommandDryRunCheck::supposed);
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

   private static void check(boolean ok, String name, Object detail) {
      check(ok, ok ? name : name + " -> " + detail);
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

   private static final String COMMANDS = String.join("\n",
      "commands:",
      "  warp:",
      "    type: server",
      "    command: /warp [target:word] [note:greedy_string?]",
      "    aliases: [w]",
      "    permission: vc.warp",
      "    server: \"%target%\"",
      "    message: \"Off to %target%: %note%\"",
      "  hello:",
      "    type: message_self",
      "    command: /hello [name:word?]",
      "    message: \"Hi %name%, I am %player_name%\"",
      "  alert:",
      "    type: broadcast",
      "    command: /alert [message:greedy_string]",
      "    view_permission: vc.view",
      "    message: \"<red>%message%\"",
      "  tellto:",
      "    type: message_other_player",
      "    command: /tellto [otherPlayer:player] [message:greedy_string]",
      "    message: \"psst: %message%\"",
      "  quote:",
      "    type: message_self",
      "    command: /quote [text:string] [by:word]",
      "    message: \"%text% (%by%)\"",
      "  punish:",
      "    type: console_command",
      "    command: /punish [who:string] [reason:greedy_string]",
      "    to-run:",
      "      '1':",
      "        executes-on: console",
      "        runs-on: velocity",
      "        command: kick %who%",
      "      '2':",
      "        executes-on: console",
      "        runs-on: velocity",
      "        command: alert %reason%",
      "      '3':",
      "        executes-on: player",
      "        runs-on: backend",
      "        command: /say %reason%",
      "  h:",
      "    type: alias",
      "    command: /h [home:word?]",
      "    runs: \"hello %home%\"",
      "  info:",
      "    type: message_self",
      "    command: /info",
      "    message: menu",
      "    subcommands:",
      "      rules:",
      "        type: message_self",
      "        command: /rules",
      "        permission: vc.rules",
      "        message: the rules",
      "      page:",
      "        type: message_self",
      "        command: /page [number:word]",
      "        message: \"page %number%\"",
      "  demo:",
      "    type: sequence",
      "    command: /demo",
      "    sound: entity.player.levelup",
      "    actions:",
      "    - type: message",
      "      message: hi",
      "    - type: console_command",
      "      command: \"eco give %player_name% 5\"",
      "  off:",
      "    type: message_self",
      "    command: /off",
      "    message: nope",
      "    enabled: false",
      "");
   private static final String TRIGGERS = String.join("\n",
      "triggers:",
      "  welcome:",
      "    on: chain",
      "    conditions:",
      "    - server: lobby",
      "    actions:",
      "    - type: message",
      "      message: welcome",
      "  greet:",
      "    on: [join, first_join]",
      "    conditions:",
      "    - server: lobby",
      "    - not:",
      "      - permission: vc.skip",
      "    - first_join: true",
      "    actions:",
      "    - type: message",
      "      message: hello",
      "  lucky:",
      "    on: join",
      "    conditions:",
      "    - chance: 10%",
      "    actions:",
      "    - type: message",
      "      message: lucky",
      "  maybe:",
      "    on: join",
      "    conditions:",
      "    - any:",
      "      - var: coins >= 5",
      "      - not:",
      "        - chance: 10%",
      "    actions:",
      "    - type: message",
      "      message: one",
      "      if:",
      "      - var: vip = yes",
      "    - type: choose",
      "      branches:",
      "      - if:",
      "        - chance: 20%",
      "        actions:",
      "        - type: message",
      "          message: two",
      "      else:",
      "      - type: message",
      "        message: three",
      "    - type: for_each",
      "      players: everyone",
      "      matching:",
      "      - var: vip = yes",
      "      actions:",
      "      - type: message",
      "        message: four",
      "");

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
         try {
            return this.dispatcher.execute(command.startsWith("/") ? command.substring(1) : command, source);
         } catch (Exception e) {
            return -1;
         }
      }
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m31-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      Files.writeString(dir.resolve("commands/shop.yml"), COMMANDS, StandardCharsets.UTF_8);
      Files.writeString(dir.resolve("triggers/chain.yml"), TRIGGERS, StandardCharsets.UTF_8);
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
         .then(new EditorCommand(browser, null).build()));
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
            .filter(path -> path.getFileName().toString().endsWith(".yml"))
            .sorted(Comparator.comparing(path -> path.getFileName().toString()))
            .toList()) {
            result.add(source(dir, file));
         }
      }
      return result;
   }

   private static DraftValidator.Context context(Path dir) throws Exception {
      return new DraftValidator.Context(sources(dir, "commands"), sources(dir, "triggers"), ChainSettings.DEFAULTS);
   }

   /** The trace of a saved command for the facts typed as in chat. */
   private static DryRun.Trace trace(Env env, String name, String facts) {
      DryRunInput.Result input = DryRunInput.parse(facts);
      if (!input.ok()) {
         throw new IllegalArgumentException(input.problems().toString());
      }
      EditorBrowser.View view = env.browser.dryRunSaved(admin(), DraftTarget.Kind.COMMAND, name, input.context());
      if (!(view instanceof EditorBrowser.DryRunView dry)) {
         throw new IllegalStateException("no trace for " + name + ": " + view);
      }
      return dry.trace();
   }

   private static String text(DryRun.Trace trace) {
      return String.join("\n", trace.render()) + "\n" + String.join("\n", trace.notes());
   }

   private static boolean has(DryRun.Trace trace, DryRun.State state, String text) {
      return trace.lines().stream().anyMatch(line -> line.state() == state && line.text().contains(text));
   }

   // ---- input ------------------------------------------------------------------------------------------

   private static void input() {
      DryRunInput.Result parsed = DryRunInput.parse("player Steve permission vc.warp line /warp lobby  fast please");
      check(parsed.ok() && "/warp lobby fast please".equals(parsed.context().line()), "line takes the rest of the words", parsed.context().line());
      check("Steve".equals(parsed.context().playerName()) && parsed.context().hasPermission("vc.warp"), "the facts before it are read as before");
      check(!DryRunInput.parse("player Steve line").ok(), "line needs a value");
      check(DryRunInput.parse("event join").context().line() == null, "without line there is no line");
      check(parsed.context().describe().stream().anyMatch(line -> line.startsWith("line: /warp")), "the assumed line is listed with the facts");
      check(DryRunInput.USAGE.contains("line </command ...>"), "the usage names it");
   }

   // ---- parsing ----------------------------------------------------------------------------------------

   private static void parsing() throws Exception {
      Env env = env();
      DryRun.Trace warp = trace(env, "warp", "player Steve server survival permission vc.warp line /warp lobby fast please");
      check(warp.match() == DryRun.State.PASS, "a fitting line with the permission would run", text(warp));
      check(has(warp, DryRun.State.PASS, "matches /warp"), "it matches /warp");
      check(warp.lines().stream().anyMatch(line -> line.text().equals("target (word) = \"lobby\"")), "a word takes one word", text(warp));
      check(warp.lines().stream().anyMatch(line -> line.text().equals("note (greedy_string) = \"fast please\"")), "a greedy string takes the rest");

      DryRun.Trace alias = trace(env, "warp", "permission vc.warp line w lobby");
      check(has(alias, DryRun.State.PASS, "matches /w") && alias.match() == DryRun.State.PASS, "an alias is read as the command, without a leading /", text(alias));
      check(alias.lines().stream().anyMatch(line -> line.text().equals("note: left out (empty)")), "an optional parameter left out says so");

      DryRun.Trace shorter = trace(env, "warp", "permission vc.warp line /warp lobby");
      check(shorter.match() == DryRun.State.PASS, "a line may end before an optional last parameter (the proxy used to refuse /warp lobby)", text(shorter));

      DryRun.Trace upper = trace(env, "warp", "permission vc.warp line /WARP lobby");
      check(upper.match() == DryRun.State.PASS, "the command name is read without regard to case, as Velocity does");

      DryRun.Trace quoted = trace(env, "quote", "line /quote \"to be or not\" Hamlet");
      check(quoted.lines().stream().anyMatch(line -> line.text().equals("text (string) = \"to be or not\"")), "a string takes a quoted phrase", text(quoted));
      check(has(quoted, DryRun.State.WOULD_EXECUTE, "to be or not (Hamlet)"), "and the message gets it");
   }

   private static void refusals() throws Exception {
      Env env = env();
      DryRun.Trace missing = trace(env, "warp", "permission vc.warp line /warp");
      check(missing.match() == DryRun.State.FAIL && has(missing, DryRun.State.FAIL, "the line stops too early: <target> still to come"),
         "a required argument left out is named, in words", text(missing));
      check(missing.lines().stream().noneMatch(line -> line.text().contains("<--[HERE]")), "no raw parser message");
      check(missing.notes().stream().anyMatch(note -> note.contains("/warp <target> [note]")), "the note says what the command accepts");
      check(missing.lines().stream().noneMatch(line -> line.state() == DryRun.State.WOULD_EXECUTE), "and nothing would run");

      DryRun.Trace extra = trace(env, "hello", "line /hello Bob and more");
      check(extra.match() == DryRun.State.FAIL && has(extra, DryRun.State.FAIL, "\"and more\" is more than this command takes"), "words too many are named", text(extra));
      DryRun.Trace two = trace(env, "punish", "line /punish Griefer");
      check(has(two, DryRun.State.FAIL, "the line stops too early: <reason> still to come"), "only what is still missing is named", text(two));
      DryRun.Trace unclosed = trace(env, "quote", "line /quote \"to be");
      check(unclosed.match() == DryRun.State.FAIL && unclosed.lines().stream().anyMatch(line -> line.text().contains("does not fit here")), "a value that cannot be read says where", text(unclosed));

      DryRun.Trace other = trace(env, "warp", "line /spawn");
      check(other.match() == DryRun.State.FAIL && has(other, DryRun.State.FAIL, "/spawn is not /warp"), "another command's line is refused", text(other));

      DryRun.Trace none = trace(env, "warp", "permission vc.warp");
      check(none.match() == DryRun.State.UNDETERMINED && none.notes().stream().anyMatch(note -> note.contains("/warp <target> [note]")),
         "with no line, a command that needs arguments cannot be told", text(none));
      DryRun.Trace alone = trace(env, "hello", "player Steve");
      check(alone.match() == DryRun.State.PASS && alone.lines().stream().anyMatch(line -> line.text().contains("/hello, typed alone")),
         "with no line, a command that runs alone is typed alone", text(alone));

      EditorBrowser.View off = env.browser.dryRunSaved(admin(), DraftTarget.Kind.COMMAND, "off", DryRunInput.parse("line /off").context());
      check(off instanceof EditorBrowser.DryRunView dry && dry.trace().match() == DryRun.State.FAIL
         && dry.trace().lines().get(0).text().contains("disabled"), "a disabled command is not traced", off);
      check(env.browser.dryRunSaved(admin(), DraftTarget.Kind.COMMAND, "missing", DryRunInput.parse("").context()) instanceof EditorBrowser.Failure,
         "an unknown command is a failure");
   }

   private static void permissions() throws Exception {
      Env env = env();
      DryRun.Trace unknown = trace(env, "warp", "line /warp lobby");
      check(unknown.match() == DryRun.State.UNKNOWN && has(unknown, DryRun.State.UNKNOWN, "permission vc.warp: not assumed"), "permissions not assumed: cannot tell", text(unknown));
      check(unknown.lines().stream().noneMatch(line -> line.state() == DryRun.State.WOULD_EXECUTE), "and nothing is predicted");
      DryRun.Trace refused = trace(env, "warp", "permission none line /warp lobby");
      check(refused.match() == DryRun.State.FAIL && has(refused, DryRun.State.FAIL, "permission vc.warp: not held"), "known to have none: it does not run", text(refused));
      DryRun.Trace other = trace(env, "warp", "permission vc.other line /warp lobby");
      check(other.match() == DryRun.State.FAIL, "another permission is not this one");
      DryRun.Trace all = trace(env, "warp", "permission all line /warp lobby");
      check(all.match() == DryRun.State.PASS && has(all, DryRun.State.PASS, "permission vc.warp: held (every permission assumed)"), "permission all holds every permission", text(all));
      check(DryRunInput.parse("permission *").context().hasAllPermissions(), "* means the same");
      DryRun.Trace free = trace(env, "hello", "line /hello");
      check(free.match() == DryRun.State.PASS && has(free, DryRun.State.PASS, "permission: none needed"), "a command without a permission runs for anyone");
   }

   private static void subcommands() throws Exception {
      Env env = env();
      DryRun.Trace rules = trace(env, "info", "line /info rules");
      check(has(rules, DryRun.State.PASS, "matches /info rules") && rules.match() == DryRun.State.UNKNOWN, "a subcommand is matched, and its own permission is needed", text(rules));
      DryRun.Trace held = trace(env, "info", "permission vc.rules line /info rules");
      check(held.match() == DryRun.State.PASS && has(held, DryRun.State.WOULD_EXECUTE, "the rules"), "with it, the subcommand's message would be sent", text(held));
      DryRun.Trace page = trace(env, "info", "line /info page 3");
      check(page.lines().stream().anyMatch(line -> line.text().equals("number (word) = \"3\"")) && has(page, DryRun.State.WOULD_EXECUTE, "page 3"),
         "a subcommand's parameters are read and filled", text(page));
      DryRun.Trace root = trace(env, "info", "line /info");
      check(root.match() == DryRun.State.PASS && has(root, DryRun.State.WOULD_EXECUTE, "menu"), "the command alone runs the parent");
      DryRun.Trace unknown = trace(env, "info", "line /info nothing");
      check(unknown.match() == DryRun.State.FAIL && has(unknown, DryRun.State.FAIL, "\"nothing\" is not a subcommand of /info (it has: rules, page)"),
         "an unknown subcommand is named with the ones there are", text(unknown));
      DryRun.Trace pageAlone = trace(env, "info", "line /info page");
      check(has(pageAlone, DryRun.State.FAIL, "the line stops too early: <number> still to come"), "a subcommand's missing argument is named", text(pageAlone));
   }

   private static void types() throws Exception {
      Env env = env();
      DryRun.Trace hello = trace(env, "hello", "player Steve line /hello Bob");
      check(has(hello, DryRun.State.WOULD_EXECUTE, "message to Steve: Hi Bob, I am %player_name%"), "message_self fills its own arguments and nothing else", text(hello));
      check(hello.notes().stream().anyMatch(note -> note.contains("filled only when it really runs")), "a placeholder left as written is pointed out");
      DryRun.Trace anyone = trace(env, "hello", "line /hello Bob");
      check(has(anyone, DryRun.State.WOULD_EXECUTE, "message to the player:"), "without a player name it says the player");

      DryRun.Trace alert = trace(env, "alert", "line /alert server restarts soon");
      check(has(alert, DryRun.State.WOULD_EXECUTE, "broadcast to everyone with vc.view: <red>server restarts soon"), "broadcast with view_permission", text(alert));

      DryRun.Trace tell = trace(env, "tellto", "line /tellto Alex meet me at spawn");
      check(has(tell, DryRun.State.WOULD_EXECUTE, "message to Alex: psst: meet me at spawn")
         && tell.notes().stream().anyMatch(note -> note.contains("only if they are online")), "message_other_player names the target and the online condition", text(tell));

      DryRun.Trace warp = trace(env, "warp", "player Steve server survival permission vc.warp line /warp lobby now");
      check(has(warp, DryRun.State.WOULD_EXECUTE, "send Steve to lobby") && has(warp, DryRun.State.WOULD_EXECUTE, "then, once they arrive: Off to lobby: now"),
         "server sends the player, then shows its message", text(warp));
      check(warp.notes().stream().anyMatch(note -> note.contains("lobby exists, is up")), "whether the server is up is not claimed");
      DryRun.Trace there = trace(env, "warp", "player Steve server lobby permission vc.warp line /warp lobby");
      check(has(there, DryRun.State.WOULD_EXECUTE, "Steve is already on lobby"), "a player already there is told so", text(there));

      DryRun.Trace alias = trace(env, "h", "player Steve line /h base");
      check(has(alias, DryRun.State.NOT_SIMULATED, "Steve runs /hello base") && alias.notes().stream().anyMatch(note -> note.contains("/hello base is one of these commands")),
         "alias is not simulated, and a target that is one of these commands is pointed out", text(alias));
   }

   private static void console() throws Exception {
      Env env = env();
      DryRun.Trace plain = trace(env, "punish", "player Steve line /punish Griefer for breaking the spawn");
      check(has(plain, DryRun.State.NOT_SIMULATED, "1. the console runs: kick Griefer") && !text(plain).contains("(NOT_SIMULATED)"),
         "a console step is not simulated, with its line filled (the state is not repeated in the text)", text(plain));
      check(has(plain, DryRun.State.NOT_SIMULATED, "2. the console runs: alert for breaking the spawn"), "a greedy value that ends a console line may have spaces");
      check(has(plain, DryRun.State.NOT_SIMULATED, "3. Steve runs on their server: /say for breaking the spawn"), "a player step on the backend says where it runs");
      DryRun.Trace spaced = trace(env, "punish", "line /punish \"Bad Guy\" spam");
      check(has(spaced, DryRun.State.FAIL, "1. skipped: the value of %who% has a space"), "a value with a space in the middle of a console line is refused, as on the proxy", text(spaced));
      check(has(spaced, DryRun.State.NOT_SIMULATED, "2. the console runs: alert spam"), "the other steps still run");
   }

   private static void sequence() throws Exception {
      Env env = env();
      DryRun.Trace demo = trace(env, "demo", "player Steve line /demo");
      check(demo.match() == DryRun.State.PASS, "a sequence command runs", text(demo));
      check(has(demo, DryRun.State.WOULD_EXECUTE, "1. message"), "its actions are listed as for a trigger");
      check(has(demo, DryRun.State.NOT_SIMULATED, "2. console_command 'eco give %player_name% 5'"), "a console action in it is not simulated", text(demo));
      check(has(demo, DryRun.State.WOULD_EXECUTE, "plays the sound entity.player.levelup"), "its sound is listed");
   }

   private static void draft() throws Exception {
      Env env = env();
      String before = Files.readString(env.dir.resolve("commands/shop.yml"), StandardCharsets.UTF_8);
      env.browser.clearCommandField(admin(), DraftTarget.Kind.COMMAND, "warp", "permission");
      EditorBrowser.View view = env.browser.dryRun(admin(), DryRunInput.parse("permission none line /warp lobby").context());
      check(view instanceof EditorBrowser.DryRunView dry && dry.trace().match() == DryRun.State.PASS
         && dry.trace().lines().stream().anyMatch(line -> line.text().contains("permission: none needed")), "the draft without the permission is traced", view);
      DryRun.Trace saved = trace(env, "warp", "permission none line /warp lobby");
      check(saved.match() == DryRun.State.FAIL, "the saved command still needs it");
      check(Files.readString(env.dir.resolve("commands/shop.yml"), StandardCharsets.UTF_8).equals(before), "nothing was written");
   }

   // ---- trigger facts ----------------------------------------------------------------------------------

   private static DryRun.Trace triggerTrace(Env env, String name, String facts) {
      EditorBrowser.View view = env.browser.dryRunSaved(admin(), name, DryRunInput.parse(facts).context());
      if (!(view instanceof EditorBrowser.DryRunView dry)) {
         throw new IllegalStateException("no trace for " + name + ": " + view);
      }
      return dry.trace();
   }

   private static void triggerFacts() throws Exception {
      Env env = env();
      DryRun.Trace bare = triggerTrace(env, "greet", "event join player Steve");
      check(bare.match() == DryRun.State.UNKNOWN && has(bare, DryRun.State.UNKNOWN, "still to assume: the server, the permissions, whether it is their first visit"),
         "an unknown result names the facts the form asks for", text(bare));
      DryRun.Trace first = triggerTrace(env, "greet", "event first_join player Steve server lobby permission none");
      check(first.match() == DryRun.State.PASS && "first_join".equals(DryRunInput.parse("event first_join").context().event())
         && Boolean.TRUE.equals(DryRunInput.parse("event first_join").context().firstJoin()), "a first_join event is a first visit without saying so", text(first));
      check(Boolean.FALSE.equals(DryRunInput.parse("event first_join firstjoin false").context().firstJoin()), "unless said otherwise");
      DryRun.Trace admin = triggerTrace(env, "greet", "event first_join server lobby permission all");
      check(admin.match() == DryRun.State.FAIL, "permission all holds vc.skip, so 'not permission' fails", text(admin));
      DryRun.Trace lucky = triggerTrace(env, "lucky", "event join player Steve");
      check(has(lucky, DryRun.State.NOT_SIMULATED, "a dry run cannot assume: a random draw"), "a fact a dry run cannot assume is named as such", text(lucky));
      check(!has(lucky, DryRun.State.UNKNOWN, "still to assume"), "and not asked for");
   }

   // ---- chat -------------------------------------------------------------------------------------------

   private static class FakeSource implements CommandSource {
      final List<Component> messages = new ArrayList<>();

      @Override
      public Tristate getPermissionValue(String permission) {
         return Tristate.TRUE;
      }

      @Override
      public void sendMessage(Component message) {
         this.messages.add(message);
      }

      String plain() {
         StringBuilder text = new StringBuilder();
         for (Component message : this.messages) {
            text.append(PlainTextComponentSerializer.plainText().serialize(message)).append('\n');
         }
         return text.toString();
      }

      List<String> clicks() {
         List<String> values = new ArrayList<>();
         for (Component message : this.messages) {
            collect(message, values);
         }
         return values;
      }

      private static void collect(Component component, List<String> values) {
         ClickEvent click = component.clickEvent();
         if (click != null) {
            values.add(Clicks.value(click));
         }
         for (Component child : component.children()) {
            collect(child, values);
         }
      }
   }

   private static final class FakeConsole extends FakeSource implements ConsoleCommandSource {
   }

   private static void chat() throws Exception {
      Env env = env();
      FakeSource player = new FakeSource();
      env.run(player, "velocityconduit editor unset command warp permission");
      player.messages.clear();
      env.run(player, "velocityconduit editor diff");
      check(player.clicks().contains(ROOT + " dryrun"), "a command draft's views offer Dry run, as a trigger's do", player.clicks());

      FakeSource dry = new FakeSource();
      check(env.run(dry, "velocityconduit editor dryrun player Steve line /warp lobby fast") == 1, "dryrun line runs for a command draft");
      String text = dry.plain();
      check(text.contains("matches /warp") && text.contains("send Steve to lobby") && text.contains("line: /warp lobby fast"), "it shows the trace and the assumed line", text);
      check(dry.clicks().contains(ROOT + " dryrun line /warp"), "it offers to try the command alone");
      check(dry.clicks().stream().anyMatch(click -> click.startsWith(ROOT + " dryrun permission all line /warp")), "and to type more facts before the line, every permission assumed");

      FakeConsole console = new FakeConsole();
      Env other = env();
      other.run(console, "velocityconduit editor unset command hello permission");
      console.messages.clear();
      other.run(console, "velocityconduit editor dryrun line /hello Bob");
      check(console.plain().contains("message to the player: Hi Bob"), "the console gets the same trace", console.plain());
   }

   // ---- web --------------------------------------------------------------------------------------------

   private static JsonElement json(String body) {
      return JsonParser.parseString(body);
   }

   /** The trace of the trigger "maybe", with these answers; the conditions it asks about are named by the lines that have them. */
   private static DryRun.Trace maybe(Env env, Map<?, ?> answers) {
      return ((EditorBrowser.DryRunView)env.browser.dryRunSaved(admin(), DraftTarget.Kind.TRIGGER, "maybe",
         DryRunInput.parse("event join player Steve").context().supposing(answers))).trace();
   }

   private static String asks(DryRun.Trace trace) {
      StringBuilder out = new StringBuilder();
      trace.lines().forEach(line -> line.asks().forEach(ask -> out.append(ask.key()).append(ask.holds() == null ? "? " : ask.holds() ? "+ " : "- ")));
      return out.toString().trim();
   }

   private static void supposed() throws Exception {
      Env env = env();
      DryRun.Trace trace = maybe(env, Map.of());
      check(trace.match() != DryRun.State.PASS && asks(trace).equals("var: coins >= 5? chance: 10%?"), "each condition that cannot be worked out is asked about, also inside groups", asks(trace));
      check(maybe(env, Map.of("var: coins >= 5", true)).match() == DryRun.State.PASS, "one that holds is enough for 'any'");
      check(asks(maybe(env, Map.of("var: coins >= 5", true))).startsWith("var: coins >= 5+ var: vip = yes?"), "once it is settled, only the answers that were given are shown there", asks(maybe(env, Map.of("var: coins >= 5", true))));
      check(maybe(env, Map.of("chance: 10%", false)).match() == DryRun.State.PASS, "'not' turns the answer around");
      check(maybe(env, Map.of("var: coins >= 5", false, "chance: 10%", true)).match() == DryRun.State.FAIL, "and with both against it, it would not run");

      trace = maybe(env, Map.of("var: coins >= 5", true, "var: vip = yes", true, "chance: 20%", false));
      check(has(trace, DryRun.State.PASS, "runs, as its conditions are supposed to hold"), "an action says that it runs because of an answer, or that could not be taken back", text(trace));
      check(!text(trace).contains("two") && asks(trace).contains("chance: 20%-"), "a branch whose condition does not hold is passed by", text(trace));
      check(asks(trace).endsWith("var: vip = yes+"), "the same condition has the same answer for everybody it is asked of", asks(trace));
      trace = maybe(env, Map.of("var: coins >= 5", true, "var: vip = yes", false));
      check(has(trace, DryRun.State.FAIL, "left out") && asks(trace).contains("var: vip = yes-"), "an action is left out, and its answer stays in sight", text(trace));
      check(maybe(env, Map.of("nothing: here", true, 5, true, "var: coins >= 5", "yes")).match() != DryRun.State.PASS, "what is no answer changes nothing");
   }

   private static void web() throws Exception {
      Env env = env();
      Actor actor = new Actor(UUID.randomUUID(), Set.of(EditorPermission.BROWSE, EditorPermission.EDIT));
      WebSessions sessions = new WebSessions(600_000L, 300_000L, System::currentTimeMillis);
      Map<UUID, EditorActor> actors = new ConcurrentHashMap<>();
      actors.put(actor.id(), actor);
      WebConfig config = new WebConfig(true, "127.0.0.1", 0, "", 600_000L, 300_000L, 300_000L);
      WebServer server = new WebServer(env.browser, sessions, actors::get, () -> config, message -> { }, message -> { });
      if (!server.start()) {
         throw new IllegalStateException("web server did not start");
      }
      try {
         HttpClient client = HttpClient.newHttpClient();
         HttpResponse<String> redeem = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + "/api/session/redeem"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString("{\"pairingToken\":\"" + sessions.startPairing(actor.id()) + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
         String csrf = json(redeem.body()).getAsJsonObject().get("csrfToken").getAsString();
         String cookie = redeem.headers().firstValue("set-cookie").orElse("").split(";")[0];
         java.util.function.BiFunction<String, String, HttpResponse<String>> post = (path, body) -> {
            try {
               HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.port() + path))
                  .header("X-CSRF-Token", csrf).header("Cookie", cookie);
               request = body == null ? request.GET() : request.header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body));
               return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         };

         HttpResponse<String> ok = post.apply("/api/commands/warp/dryrun", "{\"player\":\"Steve\",\"permissions\":[\"vc.warp\"],\"line\":\"/warp lobby now\"}");
         check(ok.statusCode() == 200, "a command can be dry-run (got " + ok.statusCode() + ")", ok.body());
         JsonObject out = json(ok.body()).getAsJsonObject();
         check(out.get("name").getAsString().equals("warp") && !out.get("fromDraft").getAsBoolean() && out.get("match").getAsString().equals("PASS"), "the saved command would run", out);
         JsonArray lines = out.getAsJsonArray("lines");
         boolean sends = false;
         for (JsonElement line : lines) {
            sends |= line.getAsJsonObject().get("message").getAsString().equals("send Steve to lobby");
         }
         check(sends, "the trace says where the player is sent");
         check(json(post.apply("/api/commands/warp/dryrun", "{\"permissions\":[],\"line\":\"/warp lobby\"}").body()).getAsJsonObject().get("match").getAsString().equals("FAIL"),
            "with no permissions it would not run");
         check(json(post.apply("/api/commands/warp/dryrun", "{\"permissions\":[\"*\"],\"line\":\"/warp lobby\"}").body()).getAsJsonObject().get("match").getAsString().equals("PASS"),
            "every permission (\"*\") lets it run");
         check(json(post.apply("/api/commands/warp/dryrun", "{}").body()).getAsJsonObject().get("match").getAsString().equals("UNDETERMINED"),
            "with no line it cannot tell");
         check(post.apply("/api/commands/warp/dryrun", "{\"line\":\"" + "x".repeat(257) + "\"}").statusCode() == 400, "an over-long line is refused");
         check(post.apply("/api/commands/warp/reset", "{\"player\":\"Alex\"}").statusCode() == 404, "commands still have no counters to reset");
         check(post.apply("/api/commands/warp/dryrun", null).statusCode() == 405, "only POST");

         JsonObject open = json(post.apply("/api/triggers/lucky/dryrun", "{\"event\":\"join\"}").body()).getAsJsonObject();
         String asked = open.getAsJsonArray("lines").toString();
         check(asked.contains("\"asks\":[{\"key\":\"chance: 10%\",\"conditions\":[{\"chance\":\"10%\"}]}]"), "M44d: the page gets each condition to ask about", asked);
         open = json(post.apply("/api/triggers/lucky/dryrun", "{\"event\":\"join\",\"suppose\":{\"chance: 10%\":true}}").body()).getAsJsonObject();
         check(open.get("match").getAsString().equals("PASS") && open.getAsJsonArray("lines").toString().contains("\"holds\":true"), "M44d: and answers it", open);

         env.browser.clearCommandField(actor, DraftTarget.Kind.COMMAND, "warp", "permission");
         JsonObject draft = json(post.apply("/api/commands/warp/dryrun", "{\"permissions\":[],\"line\":\"/warp lobby\"}").body()).getAsJsonObject();
         check(draft.get("fromDraft").getAsBoolean() && draft.get("match").getAsString().equals("PASS"), "with an open draft of the command, the draft is traced", draft);
      } finally {
         server.stop();
      }
   }
}
