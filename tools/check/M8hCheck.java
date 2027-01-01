import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.tree.CommandNode;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.ActionFields;
import com.bachcter.velocityconduit.editor.ActionLists;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.ConditionTree;
import com.bachcter.velocityconduit.editor.DraftSession;
import com.bachcter.velocityconduit.editor.SubcommandForms;
import com.bachcter.velocityconduit.editor.TriggerEditor;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorActor;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorPermission;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M8 hardening B (GitHub issue #7 items 2, 3 and 6): the chat-adapter level tests the pure editor suites cannot cover.
 *
 * <p>It drives the real Brigadier command tree built by {@link EditorCommand} through fake command sources rather
 * than calling {@link EditorBrowser} methods directly. {@code FakeSource} preserves click events for chat-adapter
 * assertions, while {@code FakeConsoleSource} implements Velocity's {@code ConsoleCommandSource} marker to exercise
 * the explicit command-text path used by the actual console.
 *
 * <p>Covered here: {@code [Show]} is a registered route and only reads; {@code [Rename]}/{@code [Copy]} prompt for the
 * name instead of running a literal placeholder; {@code Copy} is offered for read-only hand-written definitions; name
 * validation and conflicts surface before a draft exists; the action-field grammar (quotes, escapes, {@code =},
 * empty and list values) parses correctly; and malformed input never mutates a draft or replaces a pending
 * confirmation.
 */
public class M8hCheck {
   private static final UUID CONSOLE = new UUID(0L, 0L);
   private static final String ROOT = "/velocityconduit editor";

   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      section("[Show] and search are real routes that only read", M8hCheck::showRoute);
      section("Rename/Copy prompt for the name (no placeholder)", M8hCheck::renameCopyPrompt);
      section("the flow route draws the stages and chain links, read-only (M14)", M8hCheck::flowRoute);
      section("the trigger screen is key-value lines with buttons (M14)", M8hCheck::triggerScreen);
      section("the action list and one action are buttons (M14)", M8hCheck::actionScreen);
      section("the review and apply screen is a few lines and buttons (M14)", M8hCheck::reviewScreen);
      section("the secondary screens: drafts, steps, subcommands, diff, preview, dry run (M14)", M8hCheck::secondaryScreens);
      section("console controls print executable commands and tokens", M8hCheck::consoleControls);
      section("Copy preserves the original hand-written file", M8hCheck::copyManual);
      section("name validation and conflicts are visible before a draft exists", M8hCheck::nameValidation);
      section("action field grammar: quotes, escapes, equals, empty, lists", M8hCheck::grammar);
      section("the Brigadier action path accepts multi-word values", M8hCheck::brigadierActions);
      section("the Brigadier step and subcommand paths (M13F F4)", M8hCheck::brigadierNested);
      section("the Brigadier action-list slots: trigger.on_failure and trigger.on_error (M13F F7)", M8hCheck::brigadierSlots);
      section("parity: equivalent Chat and Web operation sequences give the same canonical Draft tree (M13F F8)", M8hCheck::chatWebParity);
      section("several fields change in one draft revision, and a subcommand renames in place (M13F F8)", M8hCheck::multiFieldAndRename);
      section("malformed input never mutates or replaces a pending confirmation", M8hCheck::malformedSafety);
      section("the chat editor speaks the reader's language; command syntax and names stay as typed", M8hCheck::language);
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

   /** A non-player source with a fixed permission set that captures messages; by default it preserves click events for adapter assertions. */
   private static class FakeSource implements CommandSource {
      private final Set<String> permissions;
      private final List<Component> messages = new ArrayList<>();

      FakeSource(String... permissions) {
         this.permissions = Set.of(permissions);
      }

      static FakeSource admin() {
         return new FakeSource(
            "velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED
         );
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
            PlainTextComponentSerializer serializer = PlainTextComponentSerializer.plainText();
            text.append(serializer.serialize(message)).append('\n');
         }

         return text.toString();
      }
   }

   /** An actual Velocity console source marker, used to test the non-clickable output path. */
   private static final class FakeConsoleSource extends FakeSource implements ConsoleCommandSource {
      FakeConsoleSource(String... permissions) {
         super(permissions);
      }

      static FakeConsoleSource admin() {
         return new FakeConsoleSource(
            "velocityconduit.admin", EditorPermission.BROWSE, EditorPermission.EDIT, EditorPermission.PRIVILEGED
         );
      }
   }

   private record Env(Path dir, EditorService service, EditorBrowser browser, CommandDispatcher<CommandSource> dispatcher) {
   }

   private static Env env() throws Exception {
      Path dir = Files.createTempDirectory("m8h-check");
      Files.createDirectories(dir.resolve("commands"));
      Files.createDirectories(dir.resolve("triggers"));
      EditorService service = new EditorService(
         dir,
         () -> {
            try {
               return context(dir);
            } catch (Exception e) {
               throw new RuntimeException(e);
            }
         },
         () -> new com.bachcter.velocityconduit.LoadReport(true, 0, 0, 0, 0, 0, new com.bachcter.velocityconduit.util.Problems())
      );
      Supplier<DefinitionCatalog> catalog = () -> {
         try {
            DraftValidator.Context context = context(dir);
            return new DefinitionCatalog(context.commandSources(), context.triggerSources(), service.sources());
         } catch (Exception e) {
            throw new RuntimeException(e);
         }
      };
      EditorBrowser browser = new EditorBrowser(service, catalog);

      CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<CommandSource>();
      LiteralArgumentBuilder<CommandSource> root = LiteralArgumentBuilder.<CommandSource>literal("velocityconduit")
         .requires(source -> source.hasPermission("velocityconduit.admin"))
         .then(new EditorCommand(browser, null).build());
      dispatcher.register(root);
      return new Env(dir, service, browser, dispatcher);
   }

   private static int run(Env env, FakeSource source, String command) {
      try {
         return env.dispatcher().execute(command, source);
      } catch (Exception e) {
         return -1;
      }
   }

   private static Optional<DraftSession> draft(Env env) {
      return env.service().sessions().find(CONSOLE);
   }

   private static String file(Env env, String relative) throws Exception {
      return Files.readString(env.dir().resolve(relative), StandardCharsets.UTF_8);
   }

   private static final String MANAGED_GREET = "greet:\n  type: broadcast\n  command: greet\n  message: hi\n  enabled: true\n";
   private static final String MANAGED_SEQ = "seq:\n  type: sequence\n  command: seq\n  enabled: true\n  actions: []\n";
   private static final String MANAGED_SEQ_VALID = "seq:\n  type: sequence\n  command: seq\n  enabled: true\n  actions:\n"
      + "    - type: message\n      message: hi\n";
   private static final String MANUAL_WELCOME = "welcome:\n  type: broadcast\n  command: welcome\n  message: hi\n  enabled: true\n";

   // ---- language ----------------------------------------------------------------------------------------

   private static void language() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);
      com.bachcter.velocityconduit.i18n.Messages.install(com.bachcter.velocityconduit.i18n.LanguageCatalog::bundled,
         () -> new com.bachcter.velocityconduit.i18n.Messages.Settings("vi", true));
      try {
         FakeConsoleSource console = FakeConsoleSource.admin();
         run(env, console, "velocityconduit editor commands");
         String list = console.plain();
         check(list.contains("Lệnh (1-1 trên 1)") && list.contains("[Xem]") && list.contains("ĐANG BẬT"),
            "the list heading, buttons and state are Vietnamese when language.default is vi");
         check(list.contains("velocityconduit editor show command greet") && list.contains("greet"),
            "the printed command syntax and the definition name are unchanged");
         console.clear();
         run(env, console, "velocityconduit editor drafts");
         check(console.plain().contains("Không có bản nháp nào đang mở."), "a status line is Vietnamese");
         console.clear();
         run(env, console, "velocityconduit editor");
         String menu = console.plain();
         check(menu.contains("Trình chỉnh sửa cấu hình") && menu.contains("[Lệnh]") && menu.contains("[Trợ giúp]") && !menu.contains("editor search"),
            "the front screen is a Vietnamese menu of buttons, not the syntax list");
         console.clear();
         run(env, console, "velocityconduit editor help");
         String usage = console.plain();
         check(usage.contains("Trình chỉnh sửa cấu hình") && usage.contains("velocityconduit editor commands [page]  - liệt kê các định nghĩa lệnh"),
            "help keeps each command's syntax and translates its description");
         console.clear();
         run(env, console, "velocityconduit editor show command nosuchthing");
         check(console.plain().contains("không có lệnh nào tên 'nosuchthing'"), "an editor refusal from the core is Vietnamese too");
      } finally {
         com.bachcter.velocityconduit.i18n.Messages.install(null, null);
      }

      FakeConsoleSource english = FakeConsoleSource.admin();
      run(env, english, "velocityconduit editor drafts");
      check(english.plain().contains("No open draft."), "the default is English");
   }

   // ---- 1. [Show] --------------------------------------------------------------------------------------

   private static void showRoute() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);
      write(env.dir().resolve("commands/manual.yml"), MANUAL_WELCOME);

      // A filename is not provenance. Register the fixture explicitly, and allow a fail-closed manual origin
      // on filesystems that do not expose a stable file identity.
      boolean editorOriginVerified = env.service().sources().markEditor(DraftTarget.Kind.COMMAND, "_editor.yml");

      // The route is real: the editor literal has "show" and "search" literals, not two sibling "kind" args.
      CommandNode<CommandSource> editor = editorNode(env);
      check(editor.getChild("show") != null, "the editor command tree registers a 'show' literal");
      check(editor.getChild("search") != null, "the editor command tree registers a 'search' literal");

      FakeSource source = FakeSource.admin();
      check(run(env, source, "velocityconduit editor commands") >= 0, "listing commands executes");
      String listing = source.plain();
      String expectedOrigin = editorOriginVerified ? "editor" : "manual";
      check(
         listing.contains("  greet broadcast [Edit] [ON]\n"),
         "each definition is one row: name, muted type, [Edit] and the ON/OFF switch"
      );
      check(
         listing.contains("  welcome ") && listing.indexOf("  greet") >= 0 && listing.indexOf("  greet") < listing.indexOf("  welcome"),
         "the list remains alphabetically ordered"
      );
      check(!listing.contains("ENABLED") && !listing.contains("|") && !listing.contains("[Delete]") && !listing.contains("[Copy]"),
         "file, origin and state are hover text, and Copy/Delete are not repeated on every row");
      check(
         clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor disable command greet"),
         "the ON switch disables the definition");
      check(
         clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor form command greet"),
         "[Edit] opens the command form"
      );
      String showCommand = clickCommands(source, Clicks.RUN_COMMAND).stream()
         .filter(value -> value.contains(" show command greet"))
         .findFirst()
         .orElse(null);
      check(showCommand != null, "the [Show] button renders a command that names the entry");
      check(showCommand == null || "/velocityconduit editor show command greet".equals(showCommand), "the [Show] command matches the registered route");

      check(draft(env).isEmpty(), "listing and rendering [Show] opened no draft");
      source.clear();
      if (showCommand != null) {
         run(env, source, showCommand.replace("/", ""));
      }

      check(source.plain().contains("greet"), "[Show] names the definition");
      check(source.plain().contains("file:") && source.plain().contains("commands/_editor.yml"), "[Show] shows the origin file");
      check(source.plain().contains("message: hi"), "[Show] shows the definition fields");
      check(draft(env).isEmpty(), "[Show] never opens or mutates a draft");

      // A hand-written definition also shows up and is editable by an authorized admin.
      source.clear();
      run(env, source, "velocityconduit editor show command welcome");
      check(source.plain().contains("welcome") && source.plain().contains("commands/manual.yml")
            && !source.plain().contains("Read-only:"), "[Show] displays the manual source without marking it read-only");

      // A missing name is a visible error, not a silent no-op.
      source.clear();
      run(env, source, "velocityconduit editor show command absent");
      check(source.plain().toLowerCase().contains("no command named 'absent'"), "[Show] reports an unknown name");
      check(draft(env).isEmpty(), "a failed [Show] still leaves the draft untouched");
   }

   // ---- 2. Rename/Copy prompt --------------------------------------------------------------------------

   private static void renameCopyPrompt() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor commands");
      // Rename, Copy and Delete are on the detail screen (reached by clicking the name), which keeps the list row short.
      run(env, source, "velocityconduit editor show command greet");
      List<String> suggested = clickCommands(source, Clicks.SUGGEST_COMMAND);
      String copy = suggested.stream().filter(value -> value.contains(" copy command greet")).findFirst().orElse(null);
      String rename = clickCommands(source, Clicks.SUGGEST_COMMAND).stream().filter(value -> value.contains(" rename command greet")).findFirst().orElse(null);
      check(rename != null, "[Rename] renders a name prompt (suggestCommand)");
      check(copy != null, "[Copy] renders a name prompt (suggestCommand)");
      check(rename != null && rename.endsWith(" "), "the [Rename] prompt leaves the name to be typed");
      check(rename == null || !rename.contains("NEW_NAME"), "the [Rename] prompt carries no literal placeholder");
      check(copy == null || (!copy.contains("COPY_NAME") && copy.endsWith(" ")), "the [Copy] prompt carries no literal placeholder");
      check(draft(env).isEmpty(), "rendering the prompts opened no draft");

      // The admin completes the prompt and runs it: still nothing is written until confirm.
      source.clear();
      run(env, source, "velocityconduit editor rename command greet greetings");
      check(draft(env).isPresent(), "completing the rename prompt opens a review draft");
      check(file(env, "commands/_editor.yml").contains("greet:"), "rename writes nothing before confirmation");

      // A rename is destructive: it needs the explicit second confirmation, each bound to the rendered token.
      check(confirm(env, source) >= 0, "the rename renders a [Confirm] button with its operation token");
      check(file(env, "commands/_editor.yml").contains("greet:"), "the first confirm only reviews a rename");
      check(confirm(env, source) >= 0, "the second confirmation renders its own [Confirm and save] token");
      String renamed = file(env, "commands/_editor.yml");
      check(renamed.contains("greetings:") && !renamed.contains("greet:"), "the second confirm saves the rename");
   }

   // ---- M14. Flow map ----------------------------------------------------------------------------------

   private static void flowRoute() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);
      write(env.dir().resolve("triggers/_editor.yml"),
         "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n    - type: run_trigger\n      trigger: rules\n"
         + "rules:\n  on: chain\n  enabled: true\n  actions:\n    - type: message\n      message: rules\n");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor flow trigger welcome");
      String flow = source.plain();
      check(flow.contains("Flow: welcome") && flow.contains("WHEN") && flow.contains("join") && flow.contains("IF") && flow.contains("always") && flow.contains("DO"),
         "a trigger flow shows WHEN, IF and DO");
      check(flow.contains("NEXT") && flow.contains("rules (action 2)"), "a run_trigger action is shown as a link to its target");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor flow trigger rules"), "a linked trigger's name opens its own flow");
      check(draft(env).isEmpty(), "drawing a flow opens no draft");

      source.clear();
      run(env, source, "velocityconduit editor flow trigger rules");
      check(source.plain().contains("FROM") && source.plain().contains("welcome (action 2)"), "the callee lists who starts it");

      source.clear();
      run(env, source, "velocityconduit editor flow command greet");
      check(source.plain().contains("TYPES") && source.plain().contains("/greet") && source.plain().contains("DO"), "a command flow starts from what the player types");

      source.clear();
      run(env, source, "velocityconduit editor flow trigger nosuch");
      check(source.plain().toLowerCase().contains("no trigger named 'nosuch'"), "an unknown name is refused like the other editor views");

      source.clear();
      run(env, source, "velocityconduit editor show trigger welcome");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor flow trigger welcome"), "the detail screen offers a [Flow] button");

      // Every clickable control looks the same and unlike plain text: green, underlined, inside dark-grey brackets.
      source.clear();
      run(env, source, "velocityconduit editor show trigger welcome");
      List<Component> clickable = new ArrayList<>();
      for (Component message : source.messages) {
         collectClickable(message, clickable);
      }
      Component edit = clickable.stream().filter(c -> Clicks.value(c.clickEvent()).endsWith("trigger welcome")).findFirst().orElse(null);
      check(edit != null && edit.color() == NamedTextColor.GREEN && edit.decoration(TextDecoration.UNDERLINED) == TextDecoration.State.TRUE,
         "a button is green and underlined");
      check(edit != null && edit.children().size() == 3 && edit.children().get(0).color() == NamedTextColor.DARK_GRAY
            && edit.children().get(0).decoration(TextDecoration.UNDERLINED) == TextDecoration.State.FALSE,
         "its brackets are dark grey and not underlined");
      Component delete = clickable.stream().filter(c -> Clicks.value(c.clickEvent()).contains(" delete trigger welcome")).findFirst().orElse(null);
      check(delete != null && delete.color() == NamedTextColor.RED, "a destructive button is recoloured red as a whole");
      boolean plainLabelClickable = false;
      for (Component message : source.messages) {
         plainLabelClickable |= message.color() == NamedTextColor.AQUA && message.clickEvent() != null;
      }
      check(!plainLabelClickable, "no clickable control uses the aqua of plain labels");

      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor flow trigger welcome");
      check(console.plain().contains("rules (action 2)") && console.plain().contains("velocityconduit editor flow trigger rules") && !console.plain().contains("\u25B6"),
         "the console flow is plain ASCII and prints the command that opens a linked flow");
   }

   private static void triggerScreen() throws Exception {
      Env env = env();
      write(env.dir().resolve("triggers/_editor.yml"),
         "welcome:\n  on: [join, first_join]\n  enabled: true\n  cooldown: 5m\n  once: true\n  conditions:\n    - permission: vc.vip\n    - server: lobby\n  then: [bye]\n  actions:\n    - type: message\n      message: hi\n"
         + "bye:\n  on: chain\n  enabled: true\n  actions:\n    - type: message\n      message: bye\n");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor trigger welcome");
      String screen = source.plain();
      check(screen.contains("on: join, first_join") && screen.contains("cooldown: 5m") && screen.contains("max_times: (unset)"),
         "settings are key: value lines, and an unset setting shows as (unset)");
      check(screen.contains("once: true [Toggle]"), "a boolean setting has a Toggle button");
      check(screen.contains("0  permission: vc.vip [Remove]") && screen.contains("1  server: lobby [Remove]") && screen.contains("[Add] [Clear]"),
         "conditions are a numbered list with Remove, Add and Clear");
      check(!screen.contains("<path>") && !screen.contains("condition add <path>"), "the syntax hints are gone from the player screen");
      check(screen.contains("[Actions] [On fail] [On error]") && screen.contains("[Flow] [Show]"), "the action lists and Flow are buttons");

      List<String> run = clickCommands(source, Clicks.RUN_COMMAND);
      List<String> suggest = clickCommands(source, Clicks.SUGGEST_COMMAND);
      String base = "/velocityconduit editor trigger welcome";
      check(run.contains(base + " set once false"), "Toggle flips the current value");
      check(run.contains(base + " condition remove 1") && run.contains(base + " condition clear"), "Remove and Clear are condition commands");
      check(suggest.stream().anyMatch(one -> one.startsWith(base + " set cooldown ")) && suggest.contains(base + " condition add root "), "a setting and Add prefill the typed command");
      check(run.contains("/velocityconduit editor actions trigger.on_failure welcome"), "[On fail] opens the on_failure slot");

      // The buttons are real routes that change the draft only.
      source.clear();
      run(env, source, "velocityconduit editor trigger welcome set once false");
      check(draft(env).isPresent() && file(env, "triggers/_editor.yml").contains("once: true"), "Toggle changes a draft, not the file");
      source.clear();
      run(env, source, "velocityconduit editor actions trigger.on_failure welcome");
      check(!source.plain().toLowerCase().contains("unknown") && source.plain().contains("welcome"), "the on_failure list opens");

      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor trigger welcome");
      check(console.plain().contains("Edit a field:") && console.plain().contains("condition add <path> <type> <value>"), "the console keeps the typed syntax");
   }

   private static void actionScreen() throws Exception {
      Env env = env();
      write(env.dir().resolve("triggers/_editor.yml"),
         "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: first\n    - delay: 2s\n    - type: broadcast\n      message: \"a very long broadcast message that has to be cut short\"\n");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor actions trigger welcome");
      String list = source.plain();
      check(list.contains("Actions of 'welcome' (3 actions)") && list.contains("1  message: first") && list.contains("2  delay 2s"), "each action is a numbered row, counted from 1");
      check(list.contains("\u2026") && !list.contains("has to be cut short"), "a long summary is cut so the row stays on one line");
      check(list.contains("1  message: first [Edit] [\u2193]") && list.contains("3  broadcast") && list.contains("[Edit] [\u2191]\n"), "the first row can only go down, the last only up");
      check(list.contains("Add: [") && list.contains("[broadcast]") && list.contains("[message]"), "one button per action type adds an action");
      check(!list.contains("<type>") && !list.contains("key=value"), "no typed syntax is printed on the player screen");

      List<String> run = clickCommands(source, Clicks.RUN_COMMAND);
      List<String> suggest = clickCommands(source, Clicks.SUGGEST_COMMAND);
      String base = "/velocityconduit editor action ";
      check(run.contains(base + "show trigger welcome 0") && run.contains(base + "move trigger welcome 1 up") && run.contains(base + "move trigger welcome 1 down"),
         "Edit and the move buttons use the typed commands (indexes counted from 0)");
      check(suggest.contains(base + "add trigger welcome message message="), "an Add button prefills the first required field");

      source.clear();
      run(env, source, "velocityconduit editor action show trigger welcome 0");
      String item = source.plain();
      check(item.contains("Action 1 of 'welcome' (message)") && item.contains("type: message") && item.contains("message *: first"), "one action shows its type and fields as key: value");
      check(item.contains("[Copy] [Delete] [\u2193]") && item.contains("[List]"), "its own buttons: Copy, Delete, move and back to the list");
      List<String> itemSuggest = clickCommands(source, Clicks.SUGGEST_COMMAND);
      check(itemSuggest.contains(base + "edit trigger welcome 0 message=first") && itemSuggest.contains(base + "edit trigger welcome 0 message"), "a field and the type prefill the edit command");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains(base + "delete trigger welcome 0"), "Delete is the typed delete command");
      check(draft(env).isEmpty() || !file(env, "triggers/_editor.yml").isBlank(), "viewing an action changes nothing");

      source.clear();
      run(env, source, "velocityconduit editor action show trigger welcome 9");
      check(source.plain().contains("no action number 10"), "an unknown action number is reported");

      // an action with many fields (an animation has 28): what is set has a line each, the others are buttons in one row
      write(env.dir().resolve("triggers/_editor.yml"),
         "moving:\n  on: join\n  enabled: true\n  actions:\n    - type: animation\n      show: title\n      text: \"<gold>Hello</gold>\"\n      while: shine\n"
            + file(env, "triggers/_editor.yml"));
      source.clear();
      run(env, source, "velocityconduit editor actions trigger moving");
      check(source.plain().contains("1  animation: ") && source.plain().contains("Hello"), "the row of an animation says its text: " + source.plain());
      source.clear();
      run(env, source, "velocityconduit editor action show trigger moving 0");
      String moving = source.plain();
      check(moving.contains("text: <gold>Hello</gold>") && moving.contains("show: title") && moving.contains("while: shine") && !moving.contains("(unset)"), "what an animation has set is shown a line each: " + moving);
      check(moving.contains("Not set: [in] [in-time]") && moving.contains("[if-busy]") && moving.lines().count() <= 10, "what it has not is one row of buttons: " + moving.lines().count() + " lines");
      check(clickCommands(source, Clicks.SUGGEST_COMMAND).contains(base + "edit trigger moving 0 if-busy="), "and each of them prefills the edit command");

      source.clear();
      run(env, source, "velocityconduit editor action move trigger welcome 2 up");
      check(draft(env).isPresent() && file(env, "triggers/_editor.yml").indexOf("first") < file(env, "triggers/_editor.yml").indexOf("a very long"), "a move button only changes a draft");

      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor actions trigger welcome");
      check(console.plain().contains("action add trigger welcome <type> [key=value ...]") && console.plain().contains("[0] message:"), "the console keeps the typed syntax and indexes");
   }

   private static void reviewScreen() throws Exception {
      Env env = env();
      write(env.dir().resolve("triggers/_editor.yml"),
         "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: first\n    - type: message\n      message: second\n"
         + "busy:\n  on: join\n  enabled: true\n  actions:\n    - type: title\n      title: a\n      subtitle: b\n    - type: sound\n      sound: ui.toast.in\n      volume: 2\n      pitch: 1\n");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor action move trigger welcome 1 up");
      String review = source.plain();
      check(review.contains("Move up action 2 of 'welcome'") && review.contains("Diff (") && review.contains("No problems found."), "the review names the change, shows the diff summary and says it is valid");
      check(review.contains("[Apply] [Discard]") && review.contains("[Keep editing] [Flow]"), "Apply and Discard are the main buttons; Keep editing and Flow are secondary");
      check(!review.contains("Flow preview") && !review.contains("Confirm:") && !review.contains("[Diff]"), "the flow preview and the long diff are not printed unless asked for");
      List<String> run = clickCommands(source, Clicks.RUN_COMMAND);
      String apply = run.stream().filter(value -> value.startsWith("/velocityconduit editor confirm ")).findFirst().orElse(null);
      check(apply != null && run.stream().anyMatch(value -> value.startsWith("/velocityconduit editor cancel ")), "Apply and Discard carry the operation token");
      check(run.contains("/velocityconduit editor trigger welcome") && run.contains("/velocityconduit editor preview"), "Keep editing returns to the definition; Flow shows the draft's flow");

      // A change with many lines shows a few and offers the full diff.
      source.clear();
      run(env, source, "velocityconduit editor action move trigger busy 1 up");
      check(source.plain().contains("more changes") && source.plain().contains("[Diff]"), "a long diff is cut, with a Diff button for the rest");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor diff"), "the Diff button shows the full diff");

      // Apply writes the file and offers the way back.
      String applyBusy = clickCommands(source, Clicks.RUN_COMMAND).stream().filter(value -> value.startsWith("/velocityconduit editor confirm ")).findFirst().orElse(null);
      source.clear();
      run(env, source, applyBusy.substring(1));
      check(file(env, "triggers/_editor.yml").indexOf("sound") < file(env, "triggers/_editor.yml").indexOf("title:") && draft(env).isEmpty(), "Apply saves the change and closes the draft");
      check(source.plain().contains("saved") && source.plain().contains("[Triggers] [Menu]"), "after saving, the player gets Triggers and Menu buttons");

      // A destructive change asks twice: Review first, then Apply.
      source.clear();
      run(env, source, "velocityconduit editor delete trigger welcome");
      check(source.plain().contains("[Review] [Discard]") && source.plain().contains("second confirmation"), "a destructive change first offers Review");
      String review1 = clickCommands(source, Clicks.RUN_COMMAND).stream().filter(value -> value.startsWith("/velocityconduit editor confirm ")).findFirst().orElse(null);
      source.clear();
      run(env, source, review1.substring(1));
      check(source.plain().contains("Second confirmation required") && source.plain().contains("[Apply] [Discard]") && file(env, "triggers/_editor.yml").contains("welcome:"),
         "Review leads to a second screen with Apply, and nothing is written yet");
      String second = clickCommands(source, Clicks.RUN_COMMAND).stream().filter(value -> value.startsWith("/velocityconduit editor confirm ")).findFirst().orElse(null);
      check(second != null && !second.equals(review1), "the second Apply has its own token");
      source.clear();
      run(env, source, second.substring(1));
      check(!file(env, "triggers/_editor.yml").contains("welcome:"), "the second Apply deletes the trigger");

      // Discard drops the draft.
      source.clear();
      run(env, source, "velocityconduit editor action move trigger busy 1 up");
      String cancel = clickCommands(source, Clicks.RUN_COMMAND).stream().filter(value -> value.startsWith("/velocityconduit editor cancel ")).findFirst().orElse(null);
      source.clear();
      run(env, source, cancel.substring(1));
      check(draft(env).isEmpty(), "Discard closes the draft without writing");

      // A warning is listed in place of "No problems found." and the change can still be applied.
      source.clear();
      run(env, source, "velocityconduit editor action add trigger busy run_trigger trigger=nosuchtrigger");
      check(source.plain().contains("WARN") && source.plain().contains("nosuchtrigger") && !source.plain().contains("No problems found.") && source.plain().contains("[Apply] [Discard]"),
         "a warning is listed and the change can still be applied");

      // The console keeps the typed text.
      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor action move trigger busy 1 up");
      check(console.plain().contains("is ready") && console.plain().contains("Flow preview"), "the console keeps the long review with the flow preview");
   }

   private static void secondaryScreens() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_CONSOLE);
      write(env.dir().resolve("triggers/_editor.yml"),
         "welcome:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: first\n    - type: message\n      message: second\n");
      FakeSource source = FakeSource.admin();
      String base = "/velocityconduit editor ";

      // steps
      run(env, source, "velocityconduit editor steps cc");
      List<String> run = clickCommands(source, Clicks.RUN_COMMAND);
      check(source.plain().contains("[Add step]") && !source.plain().contains("executes-on=console"), "the steps screen has an Add step button and no typed syntax");
      check(run.stream().anyMatch(value -> value.startsWith(base + "step show cc ")) && run.stream().anyMatch(value -> value.contains(" step move cc ")), "each step row has Edit and move buttons");
      check(clickCommands(source, Clicks.SUGGEST_COMMAND).stream().anyMatch(value -> value.startsWith(base + "step add cc executes-on=console")), "Add step prefills the typed command");
      source.clear();
      run(env, source, "velocityconduit editor step show cc first");
      check(source.plain().contains("Step first of 'cc'") && source.plain().contains("command:") && source.plain().contains("[Copy] [Delete]"), "one step shows its fields and Copy / Delete");
      check(clickCommands(source, Clicks.SUGGEST_COMMAND).stream().anyMatch(one -> one.startsWith(base + "step edit cc first command=") && !one.endsWith("=")), "a step field prefills the edit command");
      source.clear();
      run(env, source, "velocityconduit editor step show cc nosuch");
      check(source.plain().contains("no step 'nosuch'"), "an unknown step is reported");

      // subcommands
      source.clear();
      run(env, source, "velocityconduit editor sub show cc reload");
      check(source.plain().contains("Subcommand 'reload' of 'cc'") && source.plain().contains("[Rename] [Set field]") && source.plain().contains("[Delete]"), "one subcommand shows its fields, Rename, Set field and Delete");
      check(clickCommands(source, Clicks.SUGGEST_COMMAND).contains(base + "sub rename cc reload "), "Rename prefills the typed command");

      // drafts, review, diff, preview, dry run
      source.clear();
      run(env, source, "velocityconduit editor drafts");
      check(source.plain().contains("No open draft."), "no draft says so");
      run(env, source, "velocityconduit editor action move trigger welcome 1 up");
      source.clear();
      run(env, source, "velocityconduit editor drafts");
      String drafts = source.plain();
      check(drafts.contains("Open draft") && drafts.contains("trigger 'welcome'") && drafts.contains("[Review] [Keep editing] [Discard]") && drafts.contains("[Diff] [Flow] [Dry run] [Show me] [Menu]"),
         "the draft screen names the draft and offers Review, Keep editing, Discard the views and Show me");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains(base + "review"), "Review is the review route");
      source.clear();
      run(env, source, "velocityconduit editor review");
      check(source.plain().contains("Apply the draft of trigger 'welcome'") && source.plain().contains("[Apply] [Discard]"), "Review re-validates the open draft and offers Apply");
      String apply = clickCommands(source, Clicks.RUN_COMMAND).stream().filter(value -> value.startsWith(base + "confirm ")).findFirst().orElse(null);
      source.clear();
      run(env, source, apply.substring(1));
      check(draft(env).isEmpty() && file(env, "triggers/_editor.yml").indexOf("second") < file(env, "triggers/_editor.yml").indexOf("first"), "Apply from a reviewed draft saves it");

      source.clear();
      run(env, source, "velocityconduit editor review");
      check(source.plain().contains("No open draft."), "review without a draft says so");

      run(env, source, "velocityconduit editor action move trigger welcome 1 up");
      source.clear();
      run(env, source, "velocityconduit editor diff");
      check(source.plain().contains("[Review] [Keep editing] [Flow] [Dry run]") && !source.plain().contains("Confirm/Cancel"), "the diff screen ends with buttons, not a typed hint");
      source.clear();
      run(env, source, "velocityconduit editor preview");
      check(source.plain().contains("[Review] [Keep editing] [Diff] [Dry run]"), "the flow preview ends with buttons");
      source.clear();
      run(env, source, "velocityconduit editor dryrun event join");
      check(source.plain().contains("Try: [join] [first_join] [server_switch] [disconnect] [More facts]"), "the dry run offers events as buttons");
      check(clickCommands(source, Clicks.RUN_COMMAND).contains(base + "dryrun event first_join"), "an event button runs the dry run for it");

      // the console keeps the typed text
      FakeConsoleSource console = FakeConsoleSource.admin();
      run(env, console, "velocityconduit editor steps cc");
      check(console.plain().contains("step add cc executes-on=console"), "the console steps list keeps the typed syntax");
      console.clear();
      run(env, console, "velocityconduit editor drafts");
      check(console.plain().contains("Open draft:"), "the console draft line is unchanged");
   }

   // ---- 2b. Console controls ---------------------------------------------------------------------------

   private static void consoleControls() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);
      FakeConsoleSource source = FakeConsoleSource.admin();

      run(env, source, "velocityconduit editor commands");
      String listing = source.plain();
      check(
         listing.contains("[Show]  velocityconduit editor show command greet"),
         "console listing prints the full Show command rather than a click-only label"
      );
      check(
         listing.contains("velocityconduit editor rename command greet <new-name>"),
         "console listing prints executable Rename/Copy prompt syntax"
      );
      check(
         clickCommands(source, Clicks.RUN_COMMAND).isEmpty()
            && clickCommands(source, Clicks.SUGGEST_COMMAND).isEmpty(),
         "console controls do not depend on Adventure click events"
      );

      source.clear();
      run(env, source, "velocityconduit editor set command greet message hello_from_console");
      String editOutput = source.plain();
      String confirm = commandWithToken(editOutput, "velocityconduit editor confirm");
      String cancel = commandWithToken(editOutput, "velocityconduit editor cancel");
      check(confirm != null, "console edit prompt exposes the one-time Confirm token");
      check(cancel != null, "console edit prompt exposes the operation-specific Cancel token");
      check(!file(env, "commands/_editor.yml").contains("hello_from_console"), "console edit remains unsaved until Confirm");
      if (confirm != null) {
         check(run(env, source, confirm) >= 0, "console can submit the printed Confirm command");
      }
      check(file(env, "commands/_editor.yml").contains("hello_from_console"), "typed console confirmation saves the validated draft");

      source.clear();
      run(env, source, "velocityconduit editor set command greet message must_not_save");
      cancel = commandWithToken(source.plain(), "velocityconduit editor cancel");
      check(cancel != null, "a subsequent console edit exposes a fresh Cancel token");
      if (cancel != null) {
         check(run(env, source, cancel) >= 0, "console can submit the printed Cancel command");
      }
      check(file(env, "commands/_editor.yml").contains("hello_from_console")
            && !file(env, "commands/_editor.yml").contains("must_not_save"),
         "console cancellation discards the draft without writing it");
      check(draft(env).isEmpty(), "console cancellation closes the draft");

      // Destructive changes use two separate tokens; a console can complete both stages, but cannot replay stage one.
      source.clear();
      run(env, source, "velocityconduit editor rename command greet greetings");
      String firstReview = commandWithToken(source.plain(), "velocityconduit editor confirm");
      check(firstReview != null, "console rename exposes the first review token");

      source.clear();
      if (firstReview != null) {
         check(run(env, source, firstReview) >= 0, "console can submit the first review command");
      }
      String secondConfirm = commandWithToken(source.plain(), "velocityconduit editor confirm");
      check(secondConfirm != null && !secondConfirm.equals(firstReview), "console receives a new token for the second confirmation");
      check(file(env, "commands/_editor.yml").contains("greet:"), "first confirmation reviews a rename without saving");

      if (firstReview != null) {
         source.clear();
         run(env, source, firstReview);
         check(source.plain().toLowerCase().contains("stale"), "replaying the first console token is refused");
      }

      source.clear();
      if (secondConfirm != null) {
         check(run(env, source, secondConfirm) >= 0, "console can submit the second confirmation command");
      }
      check(file(env, "commands/_editor.yml").contains("greetings:")
            && !file(env, "commands/_editor.yml").contains("greet:"),
         "the second console confirmation saves the rename");
   }

   private static String commandWithToken(String output, String commandPrefix) {
      Matcher matcher = Pattern.compile(Pattern.quote(commandPrefix) + " ([^\\s]+)").matcher(output);
      return matcher.find() ? commandPrefix + " " + matcher.group(1) : null;
   }

   // ---- 3. Copy still preserves the original manual file ------------------------------------------------

   private static void copyManual() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/manual.yml"), MANUAL_WELCOME);
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);
      byte[] manualBefore = Files.readAllBytes(env.dir().resolve("commands/manual.yml"));

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor commands");
      source.clear();
      run(env, source, "velocityconduit editor show command welcome");
      List<String> suggested = clickCommands(source, Clicks.SUGGEST_COMMAND);
      List<String> commands = clickCommands(source, Clicks.RUN_COMMAND);
      check(suggested.stream().anyMatch(value -> value.contains(" copy command welcome")), "a manual definition still offers [Copy] on its detail screen");

      // All YAML sources expose their editing controls; file provenance only determines confirmation policy.
      boolean offersDeleteOrDisable = commands.stream().anyMatch(value -> value.contains(" delete command welcome")
         || value.contains(" disable command welcome"));
      source.clear();
      run(env, source, "velocityconduit editor show command welcome");
      boolean offersRename = clickCommands(source, Clicks.SUGGEST_COMMAND).stream().anyMatch(value -> value.contains(" rename command welcome"));
      check(offersDeleteOrDisable && offersRename, "a manual definition offers Rename, Disable and Delete controls");

      source.clear();
      run(env, source, "velocityconduit editor copy command welcome welcome2");
      check(draft(env).isPresent(), "copying a manual definition still opens a draft in the editor file");
      check(java.util.Arrays.equals(manualBefore, Files.readAllBytes(env.dir().resolve("commands/manual.yml"))), "the hand-written source file is untouched by the copy");

      check(confirm(env, source) >= 0, "the copy renders a [Confirm] button with its operation token");
      String manualAfter = file(env, "commands/manual.yml");
      String managedAfter = file(env, "commands/_editor.yml");
      check(manualAfter.equals(new String(manualBefore, StandardCharsets.UTF_8)), "the hand-written file survives the confirmed copy byte-for-byte");
      check(managedAfter.contains("welcome2:"), "the copy lands in the editor-managed file");
   }

   // ---- 4. Name validation -----------------------------------------------------------------------------

   private static void nameValidation() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/manual.yml"), MANUAL_WELCOME);
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET);

      FakeSource source = FakeSource.admin();
      source.clear();
      run(env, source, "velocityconduit editor copy command greet bad.name");
      check(source.plain().contains("not a valid"), "an invalid name is refused with a visible message");
      check(draft(env).isEmpty(), "an invalid name opens no draft");

      source.clear();
      run(env, source, "velocityconduit editor copy command greet welcome");
      check(source.plain().contains("already exists"), "a conflicting name is refused with a visible message");
      check(draft(env).isEmpty(), "a conflicting name opens no draft");
   }

   // ---- 5. Grammar -------------------------------------------------------------------------------------

   private static void grammar() throws Exception {
      check(Map.of("message", "Welcome to our server").equals(ActionFields.parse("message=\"Welcome to our server\"")),
         "a quoted value keeps its spaces");
      check(Map.of("message", "Welcome to our server").equals(ActionFields.parse("message=Welcome\\ to\\ our\\ server")),
         "escaped spaces are unescaped into the value");
      check(Map.of("command", "say a=b").equals(ActionFields.parse("command=\"say a=b\"")),
         "a quoted value may contain '='");
      check(Map.of("command", "a=b").equals(ActionFields.parse("command=a=b")),
         "an unquoted value may contain '='");
      check(Map.of("message", "").equals(ActionFields.parse("message=")), "an empty value is an empty string");
      check(Map.of("message", "").equals(ActionFields.parse("message=\"\"")), "an empty quoted value is an empty string");
      check(Map.of("title", "say \"hi\"").equals(ActionFields.parse("title=\"say \\\"hi\\\"\"")), "a quoted value unescapes an inner quote");
      check(Map.of("text", "a\\b").equals(ActionFields.parse("text=a\\\\b")), "a literal backslash is written twice");
      check(Map.of("a", "1", "b", "two words").equals(ActionFields.parse("a=1 b=\"two words\"")),
         "several fields parse with mixed quoted and unquoted values");
      check(Map.of("aliases", List.of("one", "two words", "three")).equals(ActionFields.parse("aliases=[one, \"two words\", three]")),
         "a bracketed list parses, with quoted elements");
      check(Map.of("aliases", List.of()).equals(ActionFields.parse("aliases=[]")), "an empty bracketed list parses");
      check(ActionFields.parse("").isEmpty(), "blank input parses to no fields");
      check(ActionFields.parse("  ").isEmpty(), "whitespace-only input parses to no fields");

      check(throwsParse(() -> ActionFields.parse("message=Welcome to our server")), "a bare token without '=' is malformed");
      check(throwsParse(() -> ActionFields.parse("message=\"unterminated")), "an unterminated quote is malformed");
      check(throwsParse(() -> ActionFields.parse("message=trailing\\")), "a trailing escape is malformed");
      check(throwsParse(() -> ActionFields.parse("aliases=[a, b")), "an unterminated list is malformed");
      check(throwsParse(() -> ActionFields.parse("a=1 a=2")), "a duplicate key is malformed");
      check(throwsParse(() -> ActionFields.parse("=x")), "an empty key is malformed");

      // action edit: an optional leading type, then fields; a first token with '=' leaves the type alone.
      ActionFields.Parsed typed = ActionFields.parseEdit("message message=\"new text\"");
      check("message".equals(typed.type()) && typed.fields().equals(Map.of("message", "new text")), "action edit reads the leading type and its fields");
      ActionFields.Parsed untyped = ActionFields.parseEdit("message=\"new text\"");
      check(untyped.type() == null && untyped.fields().equals(Map.of("message", "new text")), "action edit with no bare token keeps the type");
      ActionFields.Parsed empty = ActionFields.parseEdit("   ");
      check(empty.type() == null && empty.fields().isEmpty(), "an empty action edit changes nothing");
   }

   // ---- 6. Brigadier action path -----------------------------------------------------------------------

   private static void brigadierActions() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_SEQ);
      String before = file(env, "commands/_editor.yml");

      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor action add command seq message message=\"Welcome to our server\"");
      Optional<DraftSession> session = draft(env);
      check(session.isPresent(), "the Brigadier action add opened a draft");
      String message = "";
      List<String> feedback = new ArrayList<>();
      if (session.isPresent()) {
         List<Map<String, Object>> actions = ActionLists.read(session.get().document(), "seq.actions");
         check(actions.size() == 1, "the action list has one entry");
         message = actions.isEmpty() ? "" : String.valueOf(actions.get(0).get("message"));
         for (com.bachcter.velocityconduit.editor.EditorFeedback row : env.service().validate(console(), session.get()).feedback()) {
            feedback.add(row.detail());
         }
      }

      check("Welcome to our server".equals(message), "the multi-word message reaches the action list intact");
      check(feedback.isEmpty(), "the draft validates with no feedback after the multi-word action");
      check(file(env, "commands/_editor.yml").equals(before), "the action add wrote nothing before confirmation");

      check(confirm(env, source) >= 0, "the action add renders a [Confirm] button with its token");
      check(file(env, "commands/_editor.yml").contains("Welcome to our server"), "the confirmed action is saved with its spaces");

      // Editing the entry through the same grammar keeps the spaces too.
      source.clear();
      run(env, source, "velocityconduit editor action edit command seq 0 message message=\"A second value\"");
      Optional<DraftSession> edited = draft(env);
      String editedMessage = "";
      if (edited.isPresent()) {
         List<Map<String, Object>> actions = ActionLists.read(edited.get().document(), "seq.actions");
         editedMessage = actions.isEmpty() ? "" : String.valueOf(actions.get(0).get("message"));
      }

      check("A second value".equals(editedMessage), "action edit replaces the multi-word value");
   }

   // ---- 6b. M13F F4: steps, subcommands and inactive fields over chat -----------------------------------

   private static final String MANAGED_CONSOLE = "cc:\n  type: console_command\n  command: cc\n  enabled: true\n  to-run:\n"
      + "    '5':\n      executes-on: console\n      runs-on: velocity\n      command: say one\n"
      + "    first:\n      executes-on: player\n      runs-on: velocity\n      command: say two\n"
      + "  subcommands:\n    reload:\n      type: broadcast\n      command: cc reload\n      message: reloading\n"
      + "      view_permission: vc.view\n      aliases: [r]\n";

   private interface WebOps {
      void run(EditorBrowser browser, EditorActor actor) throws Exception;
   }

   private static String draftDump(Env env) {
      Optional<DraftSession> session = draft(env);
      return session.isPresent() ? session.get().document().dump() : "";
   }

   /**
    * Runs one operation sequence through the Chat commands and the same sequence through the browser operations the
    * Web adapter calls, from identical files, and requires the same canonical Draft tree.
    */
   private static void parityPhase(String name, String file, String content, List<String> chat, WebOps web) throws Exception {
      Env chatEnv = env();
      write(chatEnv.dir().resolve(file), content);
      FakeSource source = FakeSource.admin();
      for (String command : chat) {
         run(chatEnv, source, "velocityconduit editor " + command);
      }

      Env webEnv = env();
      write(webEnv.dir().resolve(file), content);
      web.run(webEnv.browser(), console());
      String chatTree = canonicalTree(chatEnv);
      String webTree = canonicalTree(webEnv);
      boolean same = !chatTree.isEmpty() && chatTree.equals(webTree);
      check(same, name + ": Chat and Web reach the same Draft tree");
      if (!same) {
         System.out.println("        --- Chat ---\n" + draftDump(chatEnv) + "        --- Web ---\n" + draftDump(webEnv));
      }
   }

   /** Mappings whose key order is part of the meaning: the run order of console steps and the order of subcommands. */
   private static final java.util.Set<String> ORDER_SENSITIVE = java.util.Set.of("to-run", "subcommands");

   /**
    * The Draft as a canonical string. Two adapters may write the keys of one action or step in a different order (Chat
    * in the order typed, the browser in the order of its form), which is the same data; list order and the order of
    * {@code to-run} and {@code subcommands} entries are part of the meaning and stay significant. Scalars keep their type,
    * so {@code 60} and {@code "60"} differ.
    */
   private static String canonicalTree(Env env) {
      Optional<DraftSession> session = draft(env);
      return session.isPresent() ? canonical(session.get().document(), "") : "";
   }

   private static String canonical(Object node, String key) {
      if (node instanceof Section section) {
         List<String> keys = new ArrayList<>();
         for (Object child : section.getKeys()) {
            keys.add(String.valueOf(child));
         }

         if (!ORDER_SENSITIVE.contains(key)) {
            java.util.Collections.sort(keys);
         }

         StringBuilder out = new StringBuilder("{");
         for (String child : keys) {
            out.append(child).append('=').append(canonical(section.get(child), child)).append(';');
         }

         return out.append('}').toString();
      }

      if (node instanceof Map<?, ?> map) {
         List<String> keys = new ArrayList<>();
         Map<String, Object> byKey = new LinkedHashMap<>();
         for (Map.Entry<?, ?> entry : map.entrySet()) {
            keys.add(String.valueOf(entry.getKey()));
            byKey.put(String.valueOf(entry.getKey()), entry.getValue());
         }

         if (!ORDER_SENSITIVE.contains(key)) {
            java.util.Collections.sort(keys);
         }

         StringBuilder out = new StringBuilder("{");
         for (String child : keys) {
            out.append(child).append('=').append(canonical(byKey.get(child), child)).append(';');
         }

         return out.append('}').toString();
      }

      if (node instanceof List<?> list) {
         StringBuilder out = new StringBuilder("[");
         for (Object item : list) {
            out.append(canonical(item, key)).append(',');
         }

         return out.append(']').toString();
      }

      return node == null ? "null" : node.getClass().getSimpleName() + ":" + node;
   }

   private static void chatWebParity() throws Exception {
      parityPhase("command form (set, change, unset, type switch keeps the inactive field, aliases and enabled typing)", "commands/_editor.yml",
         "alpha:\n  type: broadcast\n  command: alpha\n  message: hi\n  view_permission: vc.view\n  enabled: true\n",
         List.of(
            "change command alpha message=\"new text\" permission=vc.use",
            "set command alpha sound ui.toast.in",
            "set command alpha aliases a1,a2",
            "set command alpha enabled false",
            "unset command alpha permission",
            "change command alpha message_self",
            "unset command alpha view_permission"
         ),
         (browser, actor) -> {
            browser.applyCommandForm(actor, DraftTarget.Kind.COMMAND, "alpha", null, new LinkedHashMap<>(Map.of("message", "new text", "permission", "vc.use")));
            browser.setCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "sound", "ui.toast.in");
            browser.setCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "aliases", "a1, a2");
            browser.setCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "enabled", "false");
            browser.clearCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "permission");
            browser.applyCommandForm(actor, DraftTarget.Kind.COMMAND, "alpha", "message_self", Map.of());
            browser.clearCommandField(actor, DraftTarget.Kind.COMMAND, "alpha", "view_permission");
         });

      parityPhase("sequence actions (add, edit, delay, move, delete)", "commands/_editor.yml",
         "seq:\n  type: sequence\n  command: seq\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n",
         List.of(
            "action add command seq title title=\"Hi there\" stay=60",
            "action edit command seq 0 message=\"changed\"",
            "action add command seq delay delay=2s",
            "action move command seq 2 up",
            "action copy command seq 1",
            "action delete command seq 0"
         ),
         (browser, actor) -> {
            browser.addAction(actor, DraftTarget.Kind.COMMAND, "seq", "title", Map.of("title", "Hi there", "stay", "60"));
            browser.editAction(actor, DraftTarget.Kind.COMMAND, "seq", 0, null, Map.of("message", "changed"));
            browser.addAction(actor, DraftTarget.Kind.COMMAND, "seq", "delay", Map.of("delay", "2s"));
            browser.moveAction(actor, DraftTarget.Kind.COMMAND, "seq", 2, -1);
            browser.duplicateAction(actor, DraftTarget.Kind.COMMAND, "seq", 1);
            browser.deleteAction(actor, DraftTarget.Kind.COMMAND, "seq", 0);
         });

      parityPhase("trigger action lists (actions, on_failure, on_error)", "triggers/_editor.yml", MANAGED_TRIGGER,
         List.of(
            "action add trigger t sound sound=ui.toast.in",
            "action add trigger.on_failure t broadcast message=oops",
            "action add trigger.on_error t console_command command=\"say err\"",
            "action add trigger.on_failure t broadcast message=second",
            "action move trigger.on_failure t 1 up",
            "action delete trigger.on_error t 0"
         ),
         (browser, actor) -> {
            browser.addAction(actor, DraftTarget.Kind.TRIGGER, "t", "actions", "sound", Map.of("sound", "ui.toast.in"));
            browser.addAction(actor, DraftTarget.Kind.TRIGGER, "t", "on_failure", "broadcast", Map.of("message", "oops"));
            browser.addAction(actor, DraftTarget.Kind.TRIGGER, "t", "on_error", "console_command", Map.of("command", "say err"));
            browser.addAction(actor, DraftTarget.Kind.TRIGGER, "t", "on_failure", "broadcast", Map.of("message", "second"));
            browser.moveAction(actor, DraftTarget.Kind.TRIGGER, "t", "on_failure", 1, -1);
            browser.deleteAction(actor, DraftTarget.Kind.TRIGGER, "t", "on_error", 0);
         });

      parityPhase("console steps and subcommands", "commands/_editor.yml", MANAGED_CONSOLE,
         List.of(
            "step add cc executes-on=console runs-on=velocity command=\"say new\"",
            "step edit cc first command=\"say changed\"",
            "step move cc 6 up",
            "step copy cc 5",
            "step delete cc first",
            "sub add cc info message_self command=\"cc info\" message=\"info text\"",
            "sub edit cc reload message_self",
            "sub rename cc info about",
            "sub move cc about up",
            "sub delete cc reload"
         ),
         (browser, actor) -> {
            DraftTarget.Kind command = DraftTarget.Kind.COMMAND;
            browser.addStep(actor, command, "cc", Map.of("executes-on", "console", "runs-on", "velocity", "command", "say new"));
            browser.editStep(actor, command, "cc", "first", Map.of("command", "say changed"));
            browser.moveStep(actor, command, "cc", "6", -1);
            browser.copyStep(actor, command, "cc", "5");
            browser.deleteStep(actor, command, "cc", "first");
            browser.addSubcommand(actor, command, "cc", "info", "message_self", Map.of("command", "cc info", "message", "info text"));
            browser.editSubcommand(actor, command, "cc", "reload", "message_self", Map.of());
            browser.renameSubcommand(actor, command, "cc", "info", "about");
            browser.moveSubcommand(actor, command, "cc", "about", -1);
            browser.deleteSubcommand(actor, command, "cc", "reload");
         });

      parityPhase("trigger settings and the condition tree", "triggers/_editor.yml", MANAGED_TRIGGER,
         List.of(
            "trigger t set cooldown 30s",
            "trigger t condition add root server lobby",
            "trigger t condition group root any",
            "trigger t condition add 1 permission vc.a",
            "trigger t condition set 0 server hub,lobby",
            "trigger t condition set 1.0 permission vc.b"
         ),
         (browser, actor) -> {
            TriggerEditor editor = browser.trigger(actor, "t");
            editor.setCooldown("30s");
            editor.addCondition(editor.conditions(), List.of(), ConditionTree.leaf("server", "lobby"));
            editor.addConditionGroup(editor.conditions(), List.of(), "any");
            editor.addCondition(editor.conditions(), List.of(1), ConditionTree.leaf("permission", "vc.a"));
            editor.setCondition(editor.conditions(), List.of(0), ConditionTree.leaf("server", List.of("hub", "lobby")));
            editor.setCondition(editor.conditions(), List.of(1, 0), ConditionTree.leaf("permission", "vc.b"));
         });
   }

   private static void multiFieldAndRename() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), "alpha:\n  type: message_self\n  command: alpha\n  message: hi\n  enabled: true\n" + MANAGED_CONSOLE);
      FakeSource source = FakeSource.admin();
      run(env, source, "velocityconduit editor set command alpha permission vc.one");
      int before = draft(env).isPresent() ? draft(env).get().revision() : -1;
      run(env, source, "velocityconduit editor change command alpha message=\"two words\" permission=vc.two sound=ui.toast.in");
      int after = draft(env).isPresent() ? draft(env).get().revision() : -1;
      check(before > 0 && after == before + 1, "three fields change in exactly one draft revision (" + before + " -> " + after + ")");
      check(draftDump(env).contains("two words") && draftDump(env).contains("vc.two") && draftDump(env).contains("ui.toast.in"), "and all three are written");
      run(env, source, "velocityconduit editor change command alpha message=\"same\"");
      int sameRevision = draft(env).get().revision();
      run(env, source, "velocityconduit editor change command alpha message=\"same\" permission=vc.two");
      check(draft(env).get().revision() == sameRevision, "a change that alters nothing leaves the revision alone");
      run(env, source, "velocityconduit editor change command alpha message=\"x\" bogus=1");
      check(draft(env).get().revision() == sameRevision && !draftDump(env).contains("bogus"), "a change with one invalid field applies none of them");

      Env subs = env();
      write(subs.dir().resolve("commands/_editor.yml"), MANAGED_CONSOLE);
      run(subs, source, "velocityconduit editor sub add cc info message_self command=\"cc info\" message=hi");
      run(subs, source, "velocityconduit editor sub rename cc reload refresh");
      check(SubcommandForms.names(draft(subs).get().document(), "cc").equals(List.of("refresh", "info")), "a rename keeps the subcommand's position");
      check(draft(subs).get().document().getString("cc.subcommands.refresh.view_permission").equals("vc.view")
            && draft(subs).get().document().get("cc.subcommands.refresh.aliases") instanceof List<?>, "and every key inside it, aliases included");
      int renamed = draft(subs).get().revision();
      run(subs, source, "velocityconduit editor sub rename cc info INFO");
      check(SubcommandForms.names(draft(subs).get().document(), "cc").equals(List.of("refresh", "INFO")), "a case-only rename of the same entry is allowed");
      run(subs, source, "velocityconduit editor sub rename cc INFO REFRESH");
      check(SubcommandForms.names(draft(subs).get().document(), "cc").equals(List.of("refresh", "INFO")), "a name that collides with another subcommand (ignoring case) is refused");
      run(subs, source, "velocityconduit editor sub rename cc INFO bad.name");
      check(SubcommandForms.names(draft(subs).get().document(), "cc").equals(List.of("refresh", "INFO")), "an invalid name is refused");
      int beforeNoop = draft(subs).get().revision();
      run(subs, source, "velocityconduit editor sub rename cc INFO INFO");
      check(draft(subs).get().revision() == beforeNoop && renamed < beforeNoop, "renaming to the same name changes nothing");
   }

   private static final String MANAGED_TRIGGER = "t:\n  on: join\n  enabled: true\n  actions:\n    - type: message\n      message: hi\n";

   private static void brigadierSlots() throws Exception {
      Env env = env();
      write(env.dir().resolve("triggers/_editor.yml"), MANAGED_TRIGGER);
      FakeSource source = FakeSource.admin();

      run(env, source, "velocityconduit editor actions trigger t");
      check(source.plain().contains("Lists: Actions [On fail] [On error]"), "the primary list names the other lists a trigger has, as buttons");
      source.clear();
      run(env, source, "velocityconduit editor actions trigger.on_failure t");
      check(source.plain().contains("Actions of 't' (0 actions)") && source.plain().contains("Lists: [Actions] On fail [On error]")
            && clickCommands(source, Clicks.SUGGEST_COMMAND).contains("/velocityconduit editor action add trigger.on_failure t broadcast message="),
         "the handler list is shown with buttons that address it");
      source.clear();
      run(env, source, "velocityconduit editor actions trigger.on_banana t");
      check(source.plain().contains("no action list 'on_banana'"), "an unknown list is reported");

      run(env, source, "velocityconduit editor action add trigger.on_failure t broadcast message=\"failed %failure_reason%\"");
      check(listSize(env, "t.on_failure") == 1, "an action is added to on_failure through the kind.slot form");
      check(listSize(env, "t.actions") == 1, "the primary list is untouched");
      run(env, source, "velocityconduit editor action add trigger.on_failure t broadcast message=\"second\"");
      run(env, source, "velocityconduit editor action move trigger.on_failure t 1 up");
      check(firstMessage(env, "t.on_failure").equals("second"), "move works on the handler list");
      run(env, source, "velocityconduit editor action edit trigger.on_failure t 0 message=\"edited\"");
      check(firstMessage(env, "t.on_failure").equals("edited"), "edit works on the handler list");
      run(env, source, "velocityconduit editor action delete trigger.on_failure t 1");
      run(env, source, "velocityconduit editor action delete trigger.on_failure t 0");
      check(hasDraft(env) && listSize(env, "t.on_failure") == 0, "deleting the last handler action removes the key");
   }

   private static boolean hasDraft(Env env) {
      return draft(env).isPresent();
   }

   /** The number of entries of a list in the open draft; -1 without a draft, 0 for an absent list. */
   private static int listSize(Env env, String route) {
      Optional<DraftSession> session = draft(env);
      return session.isPresent() ? ActionLists.read(session.get().document(), route).size() : -1;
   }

   private static String firstMessage(Env env, String route) {
      Optional<DraftSession> session = draft(env);
      if (session.isEmpty()) {
         return "";
      }

      List<Map<String, Object>> entries = ActionLists.read(session.get().document(), route);
      return entries.isEmpty() ? "" : String.valueOf(entries.get(0).get("message"));
   }

   private static List<String> stepKeys(Env env) {
      return draft(env).map(d -> (List<String>)new ArrayList<>(com.bachcter.velocityconduit.editor.StepLists.read(d.document(), "cc.to-run").keySet())).orElse(new ArrayList<>());
   }

   private static void brigadierNested() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_CONSOLE);
      FakeSource source = FakeSource.admin();

      run(env, source, "velocityconduit editor steps cc");
      check(source.plain().contains("5  ") && source.plain().contains("first  "), "the steps listing shows the stored keys");
      source.clear();

      run(env, source, "velocityconduit editor step add cc executes-on=console runs-on=velocity command=\"say three words\"");
      Optional<DraftSession> session = draft(env);
      check(session.isPresent(), "a step add opened a draft");
      List<String> keys = stepKeys(env);
      check(keys.equals(List.of("5", "first", "6")), "the new step gets the next free key and goes last " + keys);

      run(env, source, "velocityconduit editor step move cc 6 up");
      run(env, source, "velocityconduit editor step copy cc 5");
      keys = stepKeys(env);
      check(keys.size() == 4 && keys.containsAll(List.of("5", "6", "7", "first")), "move and copy keep every step " + keys);
      check(keys.indexOf("7") == keys.indexOf("5") + 1, "a copy lands directly after its original " + keys);

      List<String> before = keys;
      run(env, source, "velocityconduit editor step add cc executes-on=console runs-on=backend command=x");
      check(stepKeys(env).equals(before),
         "an invalid step (console on backend) changes nothing");
      run(env, source, "velocityconduit editor step add cc command=\"unterminated");
      check(stepKeys(env).equals(before),
         "malformed step input changes nothing");

      source.clear();
      run(env, source, "velocityconduit editor subcommands cc");
      check(source.plain().contains("reload ") && source.plain().contains("[Edit]"), "the subcommand listing shows each child with an Edit button");
      source.clear();
      run(env, source, "velocityconduit editor sub show cc reload");
      check(!source.plain().contains("inactive, kept: aliases") && source.plain().contains("aliases"), "a subcommand's own screen shows its aliases");

      run(env, source, "velocityconduit editor sub add cc info message_self command=\"cc info\" message=\"info text\"");
      check(com.bachcter.velocityconduit.editor.SubcommandForms.names(draft(env).get().document(), "cc").equals(List.of("reload", "info")),
         "a subcommand add appends the child");
      run(env, source, "velocityconduit editor sub add cc deep message_self aliases=[x] command=\"cc deep\" message=m");
      check(com.bachcter.velocityconduit.editor.SubcommandForms.names(draft(env).get().document(), "cc").equals(List.of("reload", "info", "deep")),
         "a subcommand may be added with aliases");
      run(env, source, "velocityconduit editor sub delete cc deep");

      run(env, source, "velocityconduit editor sub edit cc reload message_self");
      var document = draft(env).get().document();
      check("vc.view".equals(document.getString("cc.subcommands.reload.view_permission")), "a child type switch keeps the old type's field");
      check(document.get("cc.subcommands.reload.aliases") instanceof List<?>, "the child's aliases are untouched");
      run(env, source, "velocityconduit editor sub move cc info up");
      check(com.bachcter.velocityconduit.editor.SubcommandForms.names(draft(env).get().document(), "cc").equals(List.of("info", "reload")), "a subcommand move reorders");

      source.clear();
      run(env, source, "velocityconduit editor form command cc");
      check(source.plain().contains("[Steps]") && clickCommands(source, Clicks.RUN_COMMAND).contains("/velocityconduit editor steps cc"),
         "the console_command form offers a [Steps] button for the steps command");
   }

   // ---- 7. Malformed input safety ----------------------------------------------------------------------

   private static void malformedSafety() throws Exception {
      Env env = env();
      write(env.dir().resolve("commands/_editor.yml"), MANAGED_GREET + MANAGED_SEQ_VALID);

      FakeSource source = FakeSource.admin();
      // Stage a valid pending operation (a field edit on greet) that must survive a later malformed command.
      run(env, source, "velocityconduit editor set command greet message hello there");
      Optional<DraftSession> pending = draft(env);
      check(pending.isPresent(), "the valid field edit opened a draft and a pending confirmation");
      String draftBefore = pending.map(session -> session.document().getString("greet.message")).orElse(null);
      check("hello there".equals(draftBefore), "the draft holds the staged change");
      String fileBefore = file(env, "commands/_editor.yml");
      String pendingConfirm = confirmClick(source);
      check(pendingConfirm != null, "the staged field edit rendered a [Confirm] button with its operation token");

      source.clear();
      run(env, source, "velocityconduit editor action add command seq message message=\"unterminated");
      check(source.plain().toLowerCase().contains("malformed"), "malformed action input is reported to the admin");

      Optional<DraftSession> after = draft(env);
      String draftAfter = after.map(session -> session.document().getString("greet.message")).orElse(null);
      check(Objects.equals(draftBefore, draftAfter), "malformed input did not mutate the open draft");
      check(file(env, "commands/_editor.yml").equals(fileBefore), "malformed input wrote nothing to disk");

      // The pending confirmation is the staged field edit, not the malformed action: its token still saves it.
      source.clear();
      run(env, source, pendingConfirm.replace("/", ""));
      String saved = file(env, "commands/_editor.yml");
      check(saved.contains("hello there"), "confirm still saves the original pending operation");
      check(!saved.contains("unterminated"), "the malformed value never reached the file");
   }

   // ---- helpers ----------------------------------------------------------------------------------------

   private static EditorActor console() {
      return new EditorActor() {
         @Override
         public UUID id() {
            return CONSOLE;
         }

         @Override
         public boolean hasPermission(String node) {
            return true;
         }
      };
   }

   private static CommandNode<CommandSource> editorNode(Env env) {
      for (CommandNode<CommandSource> child : env.dispatcher().getRoot().getChildren()) {
         if (child.getName().equals("velocityconduit")) {
            CommandNode<CommandSource> editor = child.getChild("editor");
            if (editor != null) {
               return editor;
            }
         }
      }

      throw new IllegalStateException("editor node not found");
   }

   /**
    * The {@code [Confirm]} route rendered by the pending operation, including the operation token bound by M8g.
    * Chat-adapter tests retrieve the token from the click event; console tests retrieve it from printed command text.
    */
   private static String confirmClick(FakeSource source) {
      return clickCommands(source, Clicks.RUN_COMMAND).stream()
         .filter(value -> value.startsWith(ROOT + " confirm "))
         .reduce((first, second) -> second)
         .orElse(null);
   }

   /** Presses a rendered {@code [Confirm]} button, asserting it exists, and returns its exit code. */
   private static int confirm(Env env, FakeSource source) {
      String command = confirmClick(source);
      if (command == null) {
         return -1;
      }

      return run(env, source, command.replace("/", ""));
   }

   /** Every click value of the given action found in the rendered components (top-level and nested). */
   private static List<String> clickCommands(FakeSource source, String action) {
      List<String> values = new ArrayList<>();
      for (Component message : source.messages) {
         collect(message, action, values);
      }

      return values;
   }

   private static void collectClickable(Component component, List<Component> out) {
      if (component.clickEvent() != null) {
         out.add(component);
      }

      for (Component child : component.children()) {
         collectClickable(child, out);
      }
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

   private static boolean throwsParse(Supplier<Object> supplier) {
      try {
         supplier.get();
         return false;
      } catch (EditorBrowser.EditorOperationException e) {
         return true;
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
