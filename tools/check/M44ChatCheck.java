import com.bachcter.velocityconduit.LoadReport;
import com.bachcter.velocityconduit.actions.ChainSettings;
import com.bachcter.velocityconduit.commands.EditorCommand;
import com.bachcter.velocityconduit.configs.ConfigManager;
import com.bachcter.velocityconduit.editor.DefinitionCatalog;
import com.bachcter.velocityconduit.editor.DraftDocuments;
import com.bachcter.velocityconduit.editor.DraftTarget;
import com.bachcter.velocityconduit.editor.DraftValidator;
import com.bachcter.velocityconduit.editor.EditorBrowser;
import com.bachcter.velocityconduit.editor.EditorService;
import com.bachcter.velocityconduit.util.Problems;
import com.bachcter.velocityconduit.web.LiveFacts;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.ConsoleCommandSource;
import dev.dejvokep.boostedyaml.YamlDocument;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/**
 * M44a, the chat editor says what is there and brings it into the chat box: the editor itself, run with the default files as a
 * player and as the console. No button of any definition may lead to an error, and no screen may show raw data.
 */
public class M44ChatCheck {
   private static final String ROOT = "/velocityconduit editor ";
   private static int passed;
   private static int failed;

   public static void main(String[] args) throws Exception {
      M1Runtime.installFakePlugin();
      section("a new trigger", M44ChatCheck::fresh);
      section("what is there comes along", M44ChatCheck::filled);
      section("menus and dialogs", M44ChatCheck::pieces);
      section("the form of a command", M44ChatCheck::form);
      section("what the check has looked at", M44ChatCheck::looked);
      section("cancel", M44ChatCheck::cancel);
      section("changes in words", M44ChatCheck::words);
      section("every button of every default definition", M44ChatCheck::everywhere);
      System.out.println("\nM44ChatCheck: " + passed + " passed, " + failed + " failed");
      System.exit(failed == 0 ? 0 : 1);
   }

   private static void fresh() throws Exception {
      Env env = new Env();
      String said = env.say("new trigger night");
      check(said.contains("Create trigger 'night'"), "it is made");
      String keep = env.runs("trigger night").stream().findFirst().orElse("");
      said = env.say(keep.substring(ROOT.length()));
      check(said.contains("Trigger 'night'") && said.contains("on: (unset)"), "Keep editing opens it before it is saved: " + said);
      env.say("trigger night set on join, server_switch");
      env.say("trigger night condition add root permission network.vip");
      env.say("action add trigger.actions night message message=\"Hi there\"");
      said = env.say("trigger night");
      check(said.contains("on: join, server_switch") && said.contains("network.vip"), "and every part of it can be built: " + said);
      check(env.draft(DraftTarget.Kind.TRIGGER).contains("Hi there"), "with its actions");
      check(env.say("trigger nobody").contains("nobody"), "one that is nowhere is still refused");
   }

   private static void filled() throws Exception {
      Env env = new Env();
      env.say("action show trigger welcome-show 0");
      String text = env.types("text=").get(0);
      check(text.endsWith("text=\"<gold><bold>MY NETWORK</bold></gold>\""), "a text comes in quotes: " + text);
      check(env.types(" show=").get(0).endsWith("show=title"), "one word without them");
      check(env.say(text.substring(ROOT.length())).contains("welcome-show") && env.draftIsAsBefore(DraftTarget.Kind.TRIGGER), "sent off as it is, it changes nothing");

      env.say("cancel");
      env.discard();
      env.say("action edit trigger welcome-show 0 text=\"a \\\"b\\\" \\\\ [c] 'd'\"");
      env.say("action show trigger welcome-show 0");
      text = env.types(" text=").get(0);
      env.say(text.substring(ROOT.length()));
      check(env.draft(DraftTarget.Kind.TRIGGER).contains("a \"b\" \\ [c] 'd'"), "quotes, backslashes and brackets come back the same: " + text);

      env.say("action edit trigger welcome-show 0 text=\"" + "long ".repeat(60).trim() + "\"");
      env.say("action show trigger welcome-show 0");
      check(env.types(" text=").get(0).endsWith("text="), "a text longer than the chat box does not come, or its end would be lost");
      env.say("action edit trigger welcome-show 0 text=\"two  spaces\"");
      env.say("action show trigger welcome-show 0");
      check(env.types(" text=").get(0).endsWith("text="), "nor one the game would change");

      env.say("trigger rank-greeting");
      check(env.types(" set on ").get(0).endsWith(" set on join"), "the settings of a trigger bring theirs");
      env.say("action show trigger rank-greeting 0");
      check(env.types(" if 1 ").get(0).endsWith("if 1 permission: network.staff"), "and a branch its conditions " + env.types(" if "));
   }

   private static void pieces() throws Exception {
      Env env = new Env();
      String said = env.say("action show command menu 0");
      check(said.contains("Slot 11: The show · 1 action") && said.contains("[Slot 5: %player_name%]") && !said.contains("Branch") && !said.contains("weight"), "items by their place and name, also those without actions: " + said);
      check(said.contains("When it is closed without a click") && env.runs(" weight").isEmpty() && env.types("weight").isEmpty() && env.runs(" add").isEmpty(), "and only buttons that fit them");
      said = env.say("actions command.actions.1.items.1.actions menu");
      check(said.contains("nothing yet") && said.contains("[message]"), "an item that does nothing can be given something: " + said);
      env.say("action add command.actions.1.items.1.actions menu message message=hello");
      check(env.draft(DraftTarget.Kind.COMMAND).contains("message: hello"), "which goes into the draft");
      env.say("action branch command.actions menu 0 delete 2");
      said = env.say("action show command menu 0");
      check(!said.contains("The show") && said.contains("Slot 5: %player_name% · 1 action") && said.contains("Handbook"), "one item deleted, the others as they were: " + said);
      env.discard();

      said = env.say("action show command feedback 0");
      check(said.contains("2. slider: Stars") && said.contains("6. button: Send · 1 action") && said.contains("7. button: Not now · 0 actions"), "the parts of a dialog by what they are: " + said);
      env.say("action branch command.actions feedback 0 up 6");
      said = env.say("action show command feedback 0");
      check(said.contains("5. button: Send · 1 action") && said.contains("6. field: An idea of yours"), "moved, with everything in them: " + said);
      check(env.say("action branch command.actions feedback 0 weight 2 5").contains("delete N, up N, down N") && env.say("action branch command.actions feedback 0 up 1").contains("delete N"), "what does not fit says what does");
      check(env.say("actions command.actions.1.parts.1.actions feedback").contains("no longer there"), "a text has no actions");

      Console console = new Console();
      env.run(console, "action show command menu 0");
      check(console.plain().contains("Slot 5: %player_name% · 0 actions velocityconduit editor actions command.actions.1.items.1.actions menu"), "the console reads what to type " + console.plain());
   }

   private static void form() throws Exception {
      Env env = new Env();
      String said = env.say("form command menu");
      check(said.contains("type: sequence (from its actions)") && said.contains("actions: 1 action\n") && !said.contains("{type="), "the type it has, and a count instead of raw data: " + said);
      check(env.runs("actions command menu").size() == 2, "the count leads to the actions");
      said = env.say("form command network");
      said += env.say("sub show panel off");
      check(said.contains("actions: 2 actions") && !said.contains("{type="), "also in a subcommand " + said);
      said = env.say("form command network");
      check(env.runs("subcommands network").size() == 1 && !said.contains("extra, kept"), "a button to the subcommands " + said);
      env.say("set command menu conditions server: lobby, permission: network.vip");
      check(env.draft(DraftTarget.Kind.COMMAND).replaceAll("\\s+", " ").contains("conditions: - server: lobby - permission: network.vip"), "conditions are typed as in a branch " + env.draft(DraftTarget.Kind.COMMAND));
      said = env.say("form command menu");
      check(said.contains("conditions: ") && env.types(" conditions ").get(0).endsWith("conditions server: lobby, permission: network.vip"), "and come back the same " + env.types(" conditions "));
      check(env.say("set command menu actions nothing").contains("is a list and cannot be typed"), "a list says so, without speaking of an editor that is not there");
   }

   private static void looked() throws Exception {
      Env env = new Env();
      check(!env.say("new command hello").contains("No problems found") && env.plain().contains("does nothing"), "a command without a type is not called good " + env.plain());
      check(env.say("set command hello cooldown abc").contains("Nothing is checked yet"), "nor with a cooldown that is none");
      env.say("set command hello command /hello");
      env.say("set command hello type message_self");
      check(env.say("set command hello message Hi").contains("Not checked: it is switched off"), "one that is off says so " + env.plain());
      check(env.say("set command hello enabled true").contains("cooldown"), "switched on, its mistake is there " + env.plain());
      check(env.say("set command hello cooldown 5s").contains("No problems found"), "and gone once it is corrected " + env.plain());
   }

   private static void cancel() throws Exception {
      Env env = new Env();
      check(env.say("cancel").contains("No open draft"), "nothing open");
      env.say("set command menu cooldown 5s");
      env.say("trigger rank-greeting set cooldown 5s");
      String said = env.say("cancel");
      check(said.contains("'menu'") && said.contains("'rank-greeting'") && !said.toLowerCase().contains("token"), "both drafts, and no word of tokens: " + said);
      List<String> cancels = env.runs(" cancel ");
      env.say(cancels.get(0).substring(ROOT.length()));
      check(env.plain().contains("discarded") && env.open(DraftTarget.Kind.COMMAND) == null && env.open(DraftTarget.Kind.TRIGGER) != null, "the one that was meant goes, the other stays");
      Console console = new Console();
      env.run(console, "cancel");
      check(console.plain().contains("token"), "the console still types the code it was given");
   }

   private static void words() throws Exception {
      Env env = new Env();
      check(env.say("trigger rank-greeting set on join, server_switch").contains("~ rank-greeting.on".replace("rank-greeting.", "")) && env.plain().contains("join, server_switch"), "a list is written out " + env.plain());
      check(env.say("new command short").contains("+ short: enabled: false"), "a new definition says what it has " + env.plain());
      check(env.say("actions trigger rank-greeting").contains("(1 action)") && env.say("files commands").contains("1 YAML file\n"), "one is not many " + env.plain());
      env = new Env();
      check(env.say("action move trigger welcome-show 0 down").contains("action 1 of"), "an action has the number its screen gives it " + env.plain());
   }

   /** Presses what shows something, from each definition on; what changes, asks a name or goes to the web is left out. */
   private static void everywhere() throws Exception {
      Env env = new Env();
      Set<String> seen = new LinkedHashSet<>();
      List<String> next = new ArrayList<>();
      for (String line : List.of("", "commands", "triggers", "presets", "drafts", "help")) next.add(ROOT + line);
      List<String> wrong = new ArrayList<>(), raw = new ArrayList<>(), tooLong = new ArrayList<>();
      while (!next.isEmpty() && seen.size() < 2_000) {
         String command = next.remove(0).trim();
         if (!seen.add(command) || !command.startsWith(ROOT.trim())) continue;
         env.say(command.substring(ROOT.trim().length()).trim());
         String said = env.plain();
         if (said.isBlank() || env.reader.messages.size() == 1 && !command.endsWith("drafts")) wrong.add(command + " -> " + said);
         if (said.contains("{type=") || said.contains("[{")) raw.add(command);
         for (String typed : env.types("")) if (typed.length() > 256) tooLong.add(typed);
         for (String run : env.runs("")) if (run.matches("\\Q" + ROOT + "\\E((form|show|actions|action show|flow|subcommands|sub show|steps|step show|commands|triggers|files|presets|diff|drafts)( \\S+){0,4}|trigger \\S+)")) next.add(run);
      }
      check(seen.size() > 150, seen.size() + " screens opened by their buttons");
      check(wrong.isEmpty(), "each of them is a screen, none an error " + wrong);
      check(raw.isEmpty(), "none shows raw data " + raw);
      check(tooLong.isEmpty(), "no button asks for more than the chat box holds " + tooLong);
   }

   // ---------------------------------------------------------------- helpers

   private static final class Env {
      private final EditorService service;
      private final CommandDispatcher<CommandSource> dispatcher = new CommandDispatcher<>();
      final Reader reader = new Reader();

      Env() throws Exception {
         Path dir = Files.createTempDirectory("vc-chat44-");
         String commands = Files.readString(Path.of("src/main/resources/default-commands.yaml")), triggers = Files.readString(Path.of("src/main/resources/default-triggers.yaml"));
         Files.writeString(Files.createDirectories(dir.resolve("commands")).resolve("default.yaml"), commands, StandardCharsets.UTF_8);
         Files.writeString(Files.createDirectories(dir.resolve("triggers")).resolve("default.yaml"), triggers, StandardCharsets.UTF_8);
         YamlDocument c = DraftDocuments.load(commands), t = DraftDocuments.load(triggers);
         DraftValidator.Context context = new DraftValidator.Context(List.of(new ConfigManager.Source("commands/default.yaml", c.getSection("commands"))), List.of(new ConfigManager.Source("triggers/default.yaml", t.getSection("triggers"))), ChainSettings.DEFAULTS);
         this.service = new EditorService(dir, () -> context, () -> new LoadReport(true, 0, 0, 0, 0, 0, new Problems()));
         Supplier<DefinitionCatalog> catalog = () -> new DefinitionCatalog(context.commandSources(), context.triggerSources(), this.service.sources());
         this.dispatcher.register(LiteralArgumentBuilder.<CommandSource>literal("velocityconduit").then(new EditorCommand(new EditorBrowser(this.service, catalog), null).withLiveFacts(LiveFacts.NONE).build()));
      }

      String say(String line) {
         this.reader.messages.clear();
         this.run(this.reader, line);
         return this.plain();
      }

      void run(CommandSource source, String line) {
         try {
            this.dispatcher.execute(("velocityconduit editor " + line).trim(), source);
         } catch (com.mojang.brigadier.exceptions.CommandSyntaxException unfinished) {
            // the game says that itself
         }
      }

      String plain() {
         return this.reader.plain();
      }

      List<String> runs(String with) {
         return this.reader.clicks("run_command", with);
      }

      List<String> types(String with) {
         return this.reader.clicks("suggest_command", with);
      }

      com.bachcter.velocityconduit.editor.DraftSession open(DraftTarget.Kind kind) {
         return this.service.sessions().find(new UUID(0L, 0L), kind).orElse(null);
      }

      String draft(DraftTarget.Kind kind) throws Exception {
         return this.open(kind).document().dump();
      }

      boolean draftIsAsBefore(DraftTarget.Kind kind) {
         return this.open(kind) == null || com.bachcter.velocityconduit.editor.DraftDiff.between(this.open(kind).baseText(), this.open(kind).document()).empty();
      }

      void discard() {
         this.say("cancel");
         for (String one : this.runs(" cancel ")) this.say(one.substring(ROOT.length()));
      }
   }

   private static class Reader implements CommandSource {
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
         return String.join("\n", this.messages.stream().map(PlainTextComponentSerializer.plainText()::serialize).toList()) + "\n";
      }

      List<String> clicks(String action, String with) {
         List<String> all = new ArrayList<>();
         this.messages.forEach(one -> collect(one, action, all));
         return all.stream().filter(one -> one.contains(with)).toList();
      }

      private static void collect(Component component, String action, List<String> all) {
         ClickEvent click = component.clickEvent();
         if (click != null && Clicks.is(click, action)) all.add(Clicks.value(click));
         component.children().forEach(child -> collect(child, action, all));
      }
   }

   private static final class Console extends Reader implements ConsoleCommandSource {
   }

   private interface Part {
      void run() throws Exception;
   }

   private static void section(String name, Part part) throws Exception {
      System.out.println("-- " + name);
      part.run();
   }

   private static void check(boolean ok, String what) {
      if (ok) {
         passed++;
         System.out.println("  ok    " + (what.length() > 100 ? what.substring(0, 100).replace('\n', ' ') : what));
      } else {
         failed++;
         System.out.println("  FAIL  " + what);
      }
   }
}
